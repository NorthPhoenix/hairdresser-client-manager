import { traced, traceRequest } from "@hcm/telemetry";
import { setUpTelemetry, tearDownTelemetry } from "@hcm/telemetry/testing";
import pg from "pg";
import { afterEach, describe, expect, it, vi } from "vitest";
import { TimedClient } from "./timedClient";

afterEach(() => {
  vi.restoreAllMocks();
  tearDownTelemetry();
});

/** pg's own opening of a connection, standing in for a database: it takes [ms] and then succeeds or fails. */
function connectingTakes(ms: number, failure?: Error) {
  return vi.spyOn(pg.Client.prototype, "connect").mockImplementation(function (this: pg.Client) {
    return new Promise<pg.Client>((resolve, reject) => setTimeout(() => (failure ? reject(failure) : resolve(this)), ms));
  } as never);
}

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

  it("answers the pool's callback as pg does, also when opening fails", async () => {
    const { events } = setUpTelemetry();
    const refused = Object.assign(new Error("connect ECONNREFUSED 127.0.0.1:5432"), { code: "ECONNREFUSED" });

    await traced("db.warm_up", async () => {
      connectingTakes(1);
      const opened = new TimedClient();
      const answer = await new Promise<unknown[]>((resolve) => opened.connect((...args: unknown[]) => resolve(args)));

      expect(answer).toEqual([null, opened]);

      connectingTakes(1, refused);
      const failure = await new Promise<unknown[]>((resolve) => new TimedClient().connect((...args: unknown[]) => resolve(args)));

      expect(failure).toEqual([refused]);
    });

    expect(events()[0]).toMatchObject({ event: "hcm.task", name: "db.warm_up", "db.connect_count": 2 });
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
