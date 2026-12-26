/// <reference types="node" />

import { setUpTelemetry, tearDownTelemetry } from "@hcm/telemetry/testing";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { DatabaseWarmUp } from "./context";

// How a new instance of the web app's tRPC route starts the database (apps/web/server/warmDatabase.ts):
// the first signed-in request waits for that warm-up, and `app.wake` keeps the instance running until
// it has ended. The web app has no test runner of its own.

type WarmDatabase = {
  untilDatabaseWarmedUp: () => Promise<void> | undefined;
  whileDatabaseWarmsUp: () => Promise<DatabaseWarmUp>;
};

/** Each query of the warm-up waits for [answer], which a test settles. */
function databaseAnswering() {
  let answer!: (ok: boolean) => void;
  const answered = new Promise<boolean>((resolve) => {
    answer = resolve;
  });
  const queryRaw = vi.fn(async () => {
    if (!(await answered)) {
      throw new Error("connect ECONNREFUSED");
    }

    return [{ "?column?": 1 }];
  });

  return { queryRaw, answer };
}

/** A new server instance: the module loaded afresh, as Vercel loads it, with its database's queries answered by [queryRaw]. */
async function newInstance(queryRaw: () => Promise<unknown>): Promise<WarmDatabase> {
  vi.doMock("@hcm/db", () => ({ db: { $queryRaw: queryRaw } }));

  return (await import(/* @vite-ignore */ new URL("../../../apps/web/server/warmDatabase.ts", import.meta.url).href)) as WarmDatabase;
}

/** Whether [promise] has settled by now, after the callbacks waiting to run. */
async function hasSettled(promise: Promise<unknown>) {
  let settled = false;
  void promise.then(
    () => {
      settled = true;
    },
    () => {
      settled = true;
    }
  );
  await vi.advanceTimersByTimeAsync(0);
  return settled;
}

beforeEach(() => {
  setUpTelemetry();
  // As on Vercel: the route serves requests (not `next build` collecting page data).
  vi.stubEnv("NEXT_RUNTIME", "nodejs");
  vi.stubEnv("NEXT_PHASE", "");
  vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout", "performance", "Date"] });
});

afterEach(() => {
  vi.useRealTimers();
  tearDownTelemetry();
  vi.unstubAllEnvs();
  vi.doUnmock("@hcm/db");
  vi.resetModules();
});

describe("app.wake on a new instance", () => {
  it("answers once the warm-up has ended, and a later wake at once, asking nothing of the database itself", async () => {
    const database = databaseAnswering();
    const instance = await newInstance(database.queryRaw);
    const wake = instance.whileDatabaseWarmsUp();

    await vi.advanceTimersByTimeAsync(900);
    expect(await hasSettled(wake)).toBe(false);

    database.answer(true);
    await expect(wake).resolves.toBe("waited");
    await expect(instance.whileDatabaseWarmsUp()).resolves.toBe("warm");
    // The warm-up's 4 connections, and nothing for the wakes.
    expect(database.queryRaw).toHaveBeenCalledTimes(4);
  });

  it("leaves the first signed-in request to wait for the warm-up and take its connections", async () => {
    const database = databaseAnswering();
    const instance = await newInstance(database.queryRaw);
    const wake = instance.whileDatabaseWarmsUp();

    const firstSignedIn = instance.untilDatabaseWarmedUp();
    expect(firstSignedIn).toBeInstanceOf(Promise);
    // Only the first one waits; the others open connections of their own.
    expect(instance.untilDatabaseWarmedUp()).toBeUndefined();

    database.answer(true);
    await expect(firstSignedIn).resolves.toBeUndefined();
    await expect(wake).resolves.toBe("waited");
  });

  it("answers after 10 s from the warm-up's start when the database has not answered, and at once after that", async () => {
    const database = databaseAnswering();
    const instance = await newInstance(database.queryRaw);

    await vi.advanceTimersByTimeAsync(4_000);
    const wake = instance.whileDatabaseWarmsUp();

    await vi.advanceTimersByTimeAsync(5_999);
    expect(await hasSettled(wake)).toBe(false);
    await vi.advanceTimersByTimeAsync(1);
    await expect(wake).resolves.toBe("timed_out");

    // A later wake on that instance does not hold it another 10 s.
    const later = instance.whileDatabaseWarmsUp();
    expect(await hasSettled(later)).toBe(true);
    await expect(later).resolves.toBe("timed_out");

    // The database answers at last.
    database.answer(true);
    await vi.advanceTimersByTimeAsync(0);
    await expect(instance.whileDatabaseWarmsUp()).resolves.toBe("warm");
  });

  it("says when the warm-up failed, while it waited or before", async () => {
    const database = databaseAnswering();
    const instance = await newInstance(database.queryRaw);
    const wake = instance.whileDatabaseWarmsUp();

    database.answer(false);
    await expect(wake).resolves.toBe("failed");
    await expect(instance.whileDatabaseWarmsUp()).resolves.toBe("failed");
  });
});
