// Starts the database as the tRPC route's module loads, as soon as the database client has loaded.
// Imported right after server/telemetry at the top of that route, whose signed-in requests call
// `untilDatabaseWarmedUp`.
//
// A new server instance spends its first query starting Prisma and opening a connection to the
// database (and waking the database when it was asleep), and the requests that come meanwhile wait
// for it. On Vercel the first request comes at once: the framework calls the route's handler as
// soon as its module has loaded. Started here, as soon as the database client has loaded, that work
// is under way or done by the time the first request needs the database. That request waits for
// what is left of it and then takes the connections it opened, rather than opening its own beside
// them; requests that come along meanwhile go ahead as they would without it. The time it takes
// is the `db.warm_up` task in the server log (docs/observability.md).
import type { DatabaseWarmUp } from "@hcm/api";
import { db } from "@hcm/db";
import { recordError, traced } from "@hcm/telemetry";

/** How long after the warm-up started a request still waits for it; after that it connects on its own, as it would without one. */
const waitAtMostMs = 2_000;

/**
 * How many connections the warm-up opens: as many as one read uses at once. Prisma runs a read's
 * relation queries side by side, each on a connection of its own, and the Appointment reads
 * (`appointment.home`, `.list`, `.get`) and the Client list use up to 4. With one connection open,
 * the first of them on a new instance opened the other 3 itself, after the warm-up it had waited
 * for (production, 2026-12-11: 3 connections in each such read, 90-500 ms of connecting between
 * them, the read taking 155-320 ms against 45 ms with its connections open). Opened side by side
 * with the first one, they are ready when the warm-up ends. Each stays open while it is used, until
 * the pool closes it after its idle time (`packages/db/src/index.ts`). A read that comes to use more
 * at once shows in the server log as connections its first request on a new instance opened
 * (`db.connect_count` above 0 with `db.warm_up_wait`).
 */
const connections = 4;

/** Starts the database and opens [connections] connections; says whether every query of it was answered. */
function warmUp(): Promise<boolean> {
  return traced("db.warm_up", async () => {
    // At the same moment, so that each query takes a connection of its own: the pool opens one for
    // every query that finds none free. One after another, they would all use the first.
    const answers = await Promise.allSettled(Array.from({ length: connections }, () => db.$queryRaw`SELECT 1`));
    const failed = answers.find((answer) => answer.status === "rejected");

    if (failed) {
      // Handled: it stops nothing, as each request's own query connects again. Recorded once: the
      // others failed the same way, or opened their connections all the same.
      recordError(failed.reason, { handled: true, reason: "database_warm_up_failed" });
    }

    return !failed;
  });
}

/**
 * How long after the warm-up started `app.wake` still waits for it: nobody waits for its answer,
 * but its instance has to be kept running until the database answers, also when it wakes slowly.
 * Counted from the warm-up's start, so that on an instance whose warm-up never ends only the wakes
 * of its first 10 s wait.
 */
const wakeWaitsAtMostMs = 10_000;

let settled = false;
let awaited = false;
// How the warm-up ended: `ok`, `failed` (a query of it failed, or never got that far), or undefined while it is under way.
let ended: "ok" | "failed" | undefined;

function waitingAtMost<T>(work: Promise<T>, ms: number): Promise<void> {
  let timer: ReturnType<typeof setTimeout> | undefined;

  return Promise.race([
    work.then(() => undefined),
    new Promise<void>((resolve) => {
      timer = setTimeout(resolve, ms);
    })
  ]).finally(() => clearTimeout(timer));
}

const warmUpStartedAt = performance.now();

// Ends when the warm-up has ended, whether or not it reached the database, and never fails. Ended at
// once while `next build` loads the modules to collect page data: that serves no requests, so
// nothing is started.
const warmUpRun: Promise<void> = (
  process.env.NEXT_RUNTIME === "nodejs" && process.env.NEXT_PHASE !== "phase-production-build" ? warmUp().catch(() => false) : Promise.resolve(true)
).then((ok) => {
  ended = ok ? "ok" : "failed";
});

// Settles when the warm-up has ended, or after [waitAtMostMs].
const warmedUp: Promise<void> = waitingAtMost(warmUpRun, waitAtMostMs).then(() => {
  settled = true;
});

/**
 * For a request, before it uses the database: the first one to ask while the warm-up is under way
 * waits for it, in a span of its own (`db.warm_up_wait`), whose time counts towards the request's
 * `slowest_span`. Nothing for every other request, nor once the warm-up has ended or
 * [waitAtMostMs] have passed: a request waiting behind another would only open its own connections
 * later than it could have.
 */
export function untilDatabaseWarmedUp(): Promise<void> | undefined {
  if (settled || awaited) {
    return undefined;
  }

  awaited = true;

  return traced("db.warm_up_wait", () => warmedUp);
}

/**
 * For `app.wake`, the request the Android app sends without a sign-in token when it starts asking
 * after a quiet spell (packages/api/src/routers/app.ts): while this instance's warm-up is under way,
 * waits for it to end (until [wakeWaitsAtMostMs] after it started), in a span of its own
 * (`db.warm_up_wait`). On Vercel an instance stops running once it has answered its requests, so
 * without this wait the connections, and the database's waking up, would stop half-way. Says how
 * the warm-up went (`DatabaseWarmUp`). Once it has ended (usually an instance that was running
 * already) it answers at once: nothing is asked of the database for a request that is not signed
 * in. A signed-in request that comes meanwhile still waits for the warm-up itself and takes its
 * connections, as [untilDatabaseWarmedUp] says.
 */
export async function whileDatabaseWarmsUp(): Promise<DatabaseWarmUp> {
  if (ended) {
    return ended === "ok" ? "warm" : "failed";
  }

  const leftMs = wakeWaitsAtMostMs - (performance.now() - warmUpStartedAt);

  if (leftMs <= 0) {
    return "timed_out";
  }

  await traced("db.warm_up_wait", () => waitingAtMost(warmUpRun, leftMs));

  // Read again: the wait has changed it.
  const now = ended as "ok" | "failed" | undefined;

  return now === undefined ? "timed_out" : now === "ok" ? "waited" : "failed";
}
