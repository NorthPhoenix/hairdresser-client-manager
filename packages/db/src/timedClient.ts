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
    const connecting = traced("db.connect", () => {
      let settle: (error: Error | null) => void = () => undefined;
      const opened = new Promise<pg.Client>((resolve, reject) => {
        settle = (error) => (error ? reject(error) : resolve(this));
      });

      // pg answers as it does without this class. Whatever it throws at once (a malformed port)
      // reaches the caller at once, as before; the span then ends with it.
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
      return connecting;
    }

    // The callback has the failure.
    connecting.catch(() => undefined);
  }
}
