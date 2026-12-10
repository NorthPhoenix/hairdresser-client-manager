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
 */
export class TimedClient extends pg.Client {
  override connect(): Promise<pg.Client>;
  override connect(callback: ConnectCallback): void;
  override connect(callback?: ConnectCallback): Promise<pg.Client> | void {
    const connecting = traced("db.connect", () => super.connect());

    if (!callback) {
      return connecting;
    }

    // The pool passes a callback. It is called as pg calls it, with nothing else thrown or left unhandled.
    connecting.then(
      (client) => (callback as (error: null, client: pg.Client) => void)(null, client),
      (error: unknown) => (callback as (error: Error) => void)(error instanceof Error ? error : new Error(String(error)))
    );
  }
}
