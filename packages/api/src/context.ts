import { db, type Prisma } from "@hcm/db";
import type { AppVersion } from "./appReleases";
import type { PublishedReleaseReader } from "./publishedRelease";
import type { SharePhotoReader } from "./shareImage";

export type ClerkAuth = {
  userId: string | null;
  /**
   * The sign-in session the request's token belongs to (the token's `sid`), when it names one.
   * Only `app.renewSession` reads it. Left out (the dev backend, tests): no session is renewed.
   */
  sessionId?: string | null;
};

/**
 * A sign-in session as the sign-in provider (Clerk) has it now: whose it is, whether it is still
 * active (`active`; Clerk also says `revoked`, `ended`, `expired`, `removed`, `replaced`,
 * `abandoned`), and when it began, in milliseconds since 1970.
 */
export type ProviderSession = {
  userId: string;
  status: string;
  createdAt: number;
  /** Someone else is signed in as the user (Clerk's impersonation, an actor on the session). */
  impersonated?: boolean;
  /** The client the session is on: the device that signed in (Clerk's `client_…`). */
  clientId?: string;
};

/**
 * What `app.renewSession` asks of the sign-in provider (apps/web's `clerkSignInProvider`).
 * Both may throw when the provider cannot be asked.
 */
export type SignInProvider = {
  /** The session [sessionId] as the provider has it now, or null when it knows no such session. */
  session: (sessionId: string) => Promise<ProviderSession | null>;
  /**
   * A sign-in ticket for [userId]: signs that user in once, without a password, within a few
   * minutes (Clerk's sign-in tokens, the `ticket` strategy).
   */
  signInTicket: (userId: string) => Promise<string>;
};

export type CreateTRPCContextOptions = {
  auth: () => Promise<ClerkAuth>;
  /**
   * The origins of this server's photo storage: the only places a stored Appointment Photo may
   * point at. The web app names its UploadThing app (`getUploadThingOrigins`), the dev backend the
   * storage service it emulates. Left out: no stored photo is accepted.
   */
  photoOrigins?: string[];
  /**
   * Deletes files from this server's photo storage, by file key. It is called with the files of
   * deleted Appointment Photos; see `deleteUnusedFiles`. Left out: no file is deleted.
   */
  deleteStoredFiles?: (fileKeys: string[]) => Promise<unknown>;
  /**
   * The name on a Stylist's account at the sign-in provider, by Clerk user id, or null when the
   * account has none. It is shown to Clients on Profile Shares and Share Images, so it is the
   * name and never the email address. Left out: no Stylist name is shown.
   */
  accountName?: (clerkId: string) => Promise<string | null>;
  /**
   * Reads one stored Appointment Photo for a Share Image, see `SharePhotoReader`. It is only
   * called with URLs in `photoOrigins`. Left out: a Share Image embeds no photo and says so.
   */
  readSharePhoto?: SharePhotoReader;
  /**
   * The version of the Android app that sent the request (`appVersionFromHeaders`). Left out or
   * null, as for every app before 1.4.0: the Stylist's last seen app version is not written.
   */
  appVersion?: AppVersion | null;
  /**
   * Where the Android app is downloaded from (APP_DOWNLOAD_URL), which `app.releases` hands to
   * the app for its "Update" button. Left out or empty: the app offers no download.
   */
  appDownloadUrl?: string | null;
  /**
   * The release whose APK the download server has (`createPublishedReleaseReader`), which caps
   * what `app.releases` offers. Left out: every release in releases.json counts as published.
   */
  publishedRelease?: PublishedReleaseReader | null;
  /**
   * For `app.wake`: waits while this server instance is opening its first database connections
   * (apps/web's `whileDatabaseWarmsUp`) and says how that went, or says `warm` at once when it has
   * done so already. Left out (the dev backend, tests): there is nothing to wait for.
   */
  whileDatabaseWarmsUp?: (() => Promise<DatabaseWarmUp>) | null;
  /**
   * The sign-in provider, for `app.renewSession`. Left out (the dev backend, tests): no session
   * is renewed.
   */
  signInProvider?: SignInProvider | null;
};

/**
 * What `app.wake` found of this instance's warm-up: `waited` (under way, and it waited for it to
 * end), `warm` (it had ended before: an instance that was running already), `timed_out` (still
 * under way 10 s after it started: answered then, or at once by a later wake on that instance),
 * `failed` (it ended with a failed query, before or while `app.wake` waited, also said by every
 * later wake on that instance: its requests open their own connections).
 */
export type DatabaseWarmUp = "waited" | "warm" | "timed_out" | "failed";

/**
 * What a request tells about the app that sent it. Optional in the context too: a context made
 * without it (a test, a host that does not read the headers) is one of no app version and no
 * download address.
 */
type AppRequestContext = {
  appVersion?: AppVersion | null;
  appDownloadUrl?: string | null;
  publishedRelease?: PublishedReleaseReader | null;
};

/**
 * What the server instance offers a request beside the database. Optional in the context too: a
 * context made without it (a test) has nothing to wait for, and no sign-in provider.
 */
type InstanceContext = {
  whileDatabaseWarmsUp?: (() => Promise<DatabaseWarmUp>) | null;
  signInProvider?: SignInProvider | null;
};

export async function createTRPCContext({
  auth,
  photoOrigins = [],
  deleteStoredFiles = async () => undefined,
  accountName = async () => null,
  readSharePhoto = async () => null,
  appVersion = null,
  appDownloadUrl = null,
  publishedRelease = null,
  whileDatabaseWarmsUp = null,
  signInProvider = null
}: CreateTRPCContextOptions) {
  const clerkAuth = await auth();
  const app: AppRequestContext = {
    appVersion,
    appDownloadUrl: appDownloadUrl?.trim() || null,
    publishedRelease
  };
  const instance: InstanceContext = { whileDatabaseWarmsUp, signInProvider };

  return {
    db,
    clerkAuth,
    photoOrigins,
    deleteStoredFiles,
    accountName,
    readSharePhoto,
    ...app,
    ...instance
  };
}

export type TRPCContext = Awaited<ReturnType<typeof createTRPCContext>>;

/** The database client, or a transaction opened on it. */
export type Db = Prisma.TransactionClient;
