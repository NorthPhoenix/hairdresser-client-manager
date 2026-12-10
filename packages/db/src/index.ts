import { PrismaPg } from "@prisma/adapter-pg";
import { PrismaClient } from "@prisma/client";
import { config } from "dotenv";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { TimedClient } from "./timedClient";

// Local development keeps the database address in packages/db/.env. A host such as Vercel sets it
// in the environment and has no such file, which is fine: a missing file is skipped.
// The first path is put together at run time on purpose. Written as
// `new URL("../.env", import.meta.url)`, a bundler takes it for a file it has to find while
// building, and the build fails where there is none.
// `quiet` keeps dotenv from printing a line of advice each time, which on a host is every cold start.
config({ path: join(dirname(fileURLToPath(import.meta.url)), "..", ".env"), quiet: true });
config({ path: "packages/db/.env", quiet: true });
config({ path: "../../packages/db/.env", quiet: true });

const globalForPrisma = globalThis as unknown as {
  hcmPrisma?: PrismaClient;
};

const databaseUrl = process.env.DATABASE_URL;

if (!databaseUrl) {
  throw new Error("DATABASE_URL is required. Set it in packages/db/.env.");
}

/**
 * How long a connection the pool is not using stays open. pg closes one after 10 s by default, but
 * the Stylist comes back to the app a minute or so apart while working, and each return sends a
 * dozen requests at once, which then all connected again, up to four connections for one request
 * (Prisma runs a read's relation queries side by side). Kept for 4 minutes, they are there for the
 * next return. Not longer: Neon suspends the database's compute after 5 minutes unused, which can
 * end its connections, and network gateways (AWS's, after 350 s) drop an idle connection without a
 * word. An instance frozen between requests (Vercel) runs no timer meanwhile; the overdue one
 * usually fires as it wakes, before a request takes the connection (a tRPC request first waits for
 * its sign-in check). A connection the database ended while the instance was frozen is dropped as
 * it wakes, and its requests connect again (tried with a stopped local server, past this time and
 * within it).
 */
const idleConnectionMs = 4 * 60_000;

const adapter = new PrismaPg({
  connectionString: databaseUrl,
  idleTimeoutMillis: idleConnectionMs,
  // Each connection the pool opens is timed in the server log (`db.connect`).
  Client: TimedClient,
  // A process that is done but never disconnects (an ad-hoc script) exits at once rather than when its last connection times out.
  allowExitOnIdle: true
});

export const db = globalForPrisma.hcmPrisma ?? new PrismaClient({ adapter });

if (process.env.NODE_ENV !== "production") {
  globalForPrisma.hcmPrisma = db;
}

export type { Language, Prisma, Stylist } from "@prisma/client";
