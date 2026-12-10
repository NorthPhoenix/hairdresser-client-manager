import { traced } from "@hcm/telemetry";
import pg from "pg";

type ConnectCallback = ((error: Error) => void) | ((error: null, client: pg.Client) => void);

/**
 * A database connection whose opening is timed: each one the pool opens is a `db.connect` span of
 * the request or task it is opened for, which add up to the event's `db.connect_count` and
 * `db.connect_ms` (docs/observability.md). A Prisma query takes a connection from the pool and
 * opens one when none is free, inside the query's own span, so its time alone cannot tell
 * connecting (a new server instance, a connection closed after its idle time, the database's
 * compute waking up) from the query. Opening it is the only thing timed; the queries on it are not.
 * Its `pg` is the one @prisma/adapter-pg makes its pool with (one copy in the lockfile); keep the
 * two in step when either moves to another major version.
 */
export class TimedClient extends pg.Client {
  override connect(): Promise<pg.Client>;
  override connect(callback: ConnectCallback): void;
  override connect(callback?: ConnectCallback): Promise<pg.Client> | void {
    const connecting = () => traced("db.connect", () => {
      let settle: (error: Error | null) => void = () => undefined;
      const opened = new Promise<pg.Client>((resolve, reject) => {
        settle = (error) => (error ? reject(error) : resolve(this));
      });

      // pg answers as it does without this class. What it throws at once (a malformed port) reaches
      // a caller with a callback at once, as pg's own `connect(callback)` does; the span ends with it.
      super.connect(((...answer: [Error | null, pg.Client?]) => {
        settle(answer[0]);
        // Called right away with what pg answered, not a promise step later: the pool listens for
        // the connection's errors from inside it, and an error the server sends right after the
        // connection is ready would otherwise find nobody listening and end the process.
        (callback as ((...args: unknown[]) => void) | undefined)?.(...answer);
      }) as ConnectCallback);

      return opened;
    });

    if (!callback) {
      // As pg's own `connect()`, which only ever answers with its promise.
      try {
        return connecting();
      } catch (error) {
        return Promise.reject(error);
      }
    }

    // The callback has the failure.
    connecting().catch(() => undefined);
  }
}
