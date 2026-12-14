import { recordError, traced, traceRequest } from "@hcm/telemetry";
import { setUpTelemetry, tearDownTelemetry } from "@hcm/telemetry/testing";
import pg from "pg";
import { afterEach, describe, expect, it, vi } from "vitest";
import { TimedClient } from "./timedClient";

afterEach(() => {
  vi.restoreAllMocks();
  tearDownTelemetry();
});

type Answer = (...args: unknown[]) => void;

/**
 * pg's own opening of a connection, standing in for a database: after [ms] it calls back as pg
 * does, with the client or with [failure]. [then] runs right after that call, inside pg's turn.
 */
function connectingTakes(ms: number, failure?: Error, then?: () => void) {
  return vi.spyOn(pg.Client.prototype, "connect").mockImplementation(function (this: pg.Client, callback?: Answer) {
    setTimeout(() => {
      callback?.(...(failure ? [failure] : [null, this]));
      then?.();
    }, ms);
  } as never);
}

const refused = () => Object.assign(new Error("connect ECONNREFUSED 127.0.0.1:5432"), { code: "ECONNREFUSED" });

describe("TimedClient", () => {
  it("opens its connection in a db.connect span of the request it is opened for", async () => {
    const { events } = setUpTelemetry();
    const connect = connectingTakes(25);

    await traceRequest({ method: "POST", route: "/api/trpc/[trpc]" }, async () => {
      const client = new TimedClient();

      await expect(client.connect()).resolves.toBe(client);

      return new Response("ok", { status: 200 });
    });

    expect(connect).toHaveBeenCalledTimes(1);
    expect(events()[0]).toMatchObject({ event: "hcm.request", outcome: "success", "db.connect_count": 1, "slowest_span.name": "db.connect" });
    expect(events()[0]?.["db.connect_ms"]).toBeGreaterThanOrEqual(20);
  });

  it("answers the pool's callback with what pg answered, within pg's own turn", async () => {
    setUpTelemetry();
    let calledBack = false;
    let calledBackInPgsTurn: boolean | undefined;

    connectingTakes(1, undefined, () => (calledBackInPgsTurn = calledBack));
    const opened = new TimedClient();
    const answer = await new Promise<unknown[]>((resolve) =>
      opened.connect((...args: unknown[]) => {
        calledBack = true;
        resolve(args);
      })
    );

    expect(answer).toEqual([null, opened]);
    // The pool starts listening for the connection's errors in this callback, so it may not wait for a promise step.
    expect(calledBackInPgsTurn).toBe(true);

    const failure = refused();

    connectingTakes(1, failure);
    const failed = await new Promise<unknown[]>((resolve) => new TimedClient().connect((...args: unknown[]) => resolve(args)));

    expect(failed).toEqual([failure]);
  });

  it("leaves a failure the code handles handled, and counts the connection", async () => {
    const { events } = setUpTelemetry();
    const failure = refused();

    connectingTakes(1, failure);
    // As apps/web/server/warmDatabase.ts does when the database is away: 4 connections opened side
    // by side, and the failure recorded once.
    await traced("db.warm_up", async () => {
      const answers = await Promise.allSettled(Array.from({ length: 4 }, () => new TimedClient().connect()));
      const failed = answers.find((answer) => answer.status === "rejected");

      if (failed) {
        recordError(failed.reason, { handled: true, reason: "database_warm_up_failed" });
      }
    });

    expect(events()[0]).toMatchObject({
      event: "hcm.task",
      name: "db.warm_up",
      outcome: "success",
      "error.reason": "database_warm_up_failed",
      "error.handled": true,
      "error.count": 1,
      "db.connect_count": 4
    });
  });

  it("throws at once what pg throws at once, or rejects with it when asked for a promise", async () => {
    const { events } = setUpTelemetry();
    const callback = vi.fn();

    vi.spyOn(pg.Client.prototype, "connect").mockImplementation(() => {
      throw new RangeError("Port should be >= 0 and < 65536.");
    });

    await traced("db.warm_up", async () => {
      expect(() => new TimedClient().connect(callback)).toThrow(RangeError);
      expect(callback).not.toHaveBeenCalled();
      await expect(new TimedClient().connect()).rejects.toThrow(RangeError);
    });

    // Both tries are counted, and neither is the task's error.
    expect(events()[0]).toMatchObject({ outcome: "success", "db.connect_count": 2 });
  });

  it("ends its span with pg's answer also when the pool's callback throws, which reaches pg as before", async () => {
    const { events } = setUpTelemetry();
    let reachedPg: unknown;

    vi.spyOn(pg.Client.prototype, "connect").mockImplementation(function (this: pg.Client, callback: Answer) {
      setTimeout(() => {
        try {
          callback(null, this);
        } catch (error) {
          reachedPg = error;
        }
      }, 1);
    } as never);

    await traceRequest({ method: "POST", route: "/api/trpc/[trpc]" }, async () => {
      new TimedClient().connect(() => {
        throw new Error("The pool's callback failed.");
      });
      await new Promise((resolve) => setTimeout(resolve, 20));

      return new Response("ok", { status: 200 });
    });

    expect(reachedPg).toBeInstanceOf(Error);
    expect(events()[0]).toMatchObject({ outcome: "success", "db.connect_count": 1 });
  });

  it("is the connection a pool opens", async () => {
    const { events } = setUpTelemetry();

    connectingTakes(1);
    const pool = new pg.Pool({ Client: TimedClient, max: 2 });

    await traceRequest({ method: "POST", route: "/api/trpc/[trpc]" }, async () => {
      const [first, second] = await Promise.all([pool.connect(), pool.connect()]);

      expect(first).toBeInstanceOf(TimedClient);
      first.release();
      second.release();
      // Taken again: the pool keeps it open, so nothing is opened.
      (await pool.connect()).release();

      return new Response("ok", { status: 200 });
    });

    await pool.end();

    expect(events()[0]).toMatchObject({ "db.connect_count": 2 });
  });
});
