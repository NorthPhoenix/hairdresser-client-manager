import { z } from "zod";
import { appReleases, releasesSince } from "../appReleases";
import { sessionRenewalTicket } from "../sessionRenewal";
import { annotate } from "@hcm/telemetry";
import { createTRPCRouter, protectedProcedure, publicProcedure, stylistProcedure } from "../trpc";

const renewSessionInput = z.object({
  // The Clerk client (`client_…`) of the device that asks: a ticket is given only for a session on it.
  clientId: z.string().max(100).optional()
});

const releasesInput = z
  .object({
    // Only the releases newer than this version code. Left out: every release.
    sinceVersionCode: z.number().int().min(0).max(2_100_000_000).optional()
  })
  .optional();

/** What a crash report can say it was: a crash of the app's code, a freeze Android ended ("App isn't responding"), or a crash below it. */
export const appCrashKinds = ["crash", "anr", "native_crash"] as const;

// One line of a stack, or one exception's class: what the app sends is never longer.
const crashLine = z.string().max(1000);

// What a class name and a frame look like (`gz1`, `java.lang.IllegalStateException`; `s4.d.b(Unknown Source:43)`,
// `java.lang.Thread.sleep(Native method)`, `a.B$c.<init>(B.kt:12)`): ASCII names, as the app's code and its
// libraries have. The app sends nothing else. A line of another shape (a message, Russian text) is left out
// of the event and counted; this checks the shape only, the app keeps what was typed out of a report.
const className = /^[A-Za-z0-9_$.-]+$/;
const frameLine = /^[A-Za-z0-9_$.<>-]+\([A-Za-z0-9_$. :-]*\)$/;

// What the Android app found on the phone about a crash or a freeze (data/CrashReports.kt). Only
// class names and code locations: never an exception's message, which can hold what was typed.
// Anything but the kind and the time is left out when it cannot be read, rather than refusing the
// report: the app drops a report the API refuses, so a refusal would lose it.
const reportCrashInput = z.object({
  kind: z.string().max(40),
  // When it happened, by the phone's clock, in milliseconds since 1970 (the largest a Date holds).
  happenedAt: z.number().int().min(0).max(8_640_000_000_000_000),
  // The app's version that crashed, when the app knows it (Android does not say it for a freeze): a
  // test build has the version code of the release it was made from and a name of its own.
  versionCode: z.number().int().min(0).max(2_100_000_000).optional().catch(undefined),
  versionName: z
    .string()
    .regex(/^[0-9A-Za-z.+-]{1,50}$/)
    .optional()
    .catch(undefined),
  // The exception and its causes, outermost first.
  exceptions: z.array(crashLine).max(50).optional().catch(undefined),
  // The top of the stack where it broke: the innermost cause's, or the main thread's in a freeze.
  frames: z.array(crashLine).max(200).optional().catch(undefined),
  thread: z.enum(["main", "background"]).optional().catch(undefined),
  inForeground: z.boolean().optional().catch(undefined),
  // Reports the phone did not keep because more were waiting than it keeps.
  droppedCount: z.number().int().min(0).max(1_000_000).optional().catch(undefined)
});

// What the app says with `app.wake`. Anything it cannot read is left out rather than refused: nobody reads the answer.
const wakeInput = z
  .object({
    // How long the app had asked the server nothing before this, in whole minutes. Left out: it had asked nothing since it started.
    quietMinutes: z.number().int().min(0).max(1_000_000).optional().catch(undefined)
  })
  .optional()
  .catch(undefined);

export const appReleaseRouter = createTRPCRouter({
  /**
   * The Android app's releases and what each one changed (releases.json), and where the app is
   * downloaded from. The app compares the latest release with its own version to offer an update,
   * and shows the notes of the releases it was updated past ("Что нового").
   *
   * Only the releases up to the published one count, and the download is that release's own file
   * (docs/adr/0018). While the server cannot tell what is published, nothing newer than the app
   * that asks is offered (every app that asks, from 1.4.0, says its version). A server without a
   * download server (development) counts every release.
   */
  releases: stylistProcedure.input(releasesInput).query(async ({ ctx, input }) => {
    const published = ctx.publishedRelease ? await ctx.publishedRelease() : undefined;
    const upTo = published === undefined ? undefined : (published?.versionCode ?? ctx.appVersion?.code);

    const result = releasesSince(appReleases, input?.sinceVersionCode, upTo);
    const downloadUrl = published?.downloadUrl ?? ctx.appDownloadUrl ?? null;

    // releasesSince records what it listed (release.*); this is what is decided here.
    annotate(() => ({
      // "unknown": the server could not tell what is published, so nothing newer than the app is offered.
      "release_list.published_source": !ctx.publishedRelease ? "not_configured" : published === undefined ? "unknown" : published === null ? "none" : "published",
      "release_list.up_to_version_code": upTo,
      "release_list.has_download_url": downloadUrl !== null
    }));

    return { ...result, downloadUrl };
  }),

  /**
   * Sent by the Android app without a sign-in token, beside the first request it makes after a
   * quiet spell (data/TrpcClient.kt), before that request has its token: after a pause the phone
   * fetches a new one first, which takes ~0.4-1 s. A new server instance starts its database
   * connections as it loads, waking the database when it is asleep (apps/web
   * server/warmDatabase.ts); this request waits until they are open, so that the instance is not
   * stopped half-way (Vercel stops one once its requests are answered). So the instance and the
   * database start while the app still waits for its token, rather than after it. Nothing is read
   * or written, and on an instance that was running already it answers at once (`app.wake.warm_up`
   * `warm`): a request that is not signed in asks nothing of the database.
   */
  wake: publicProcedure.input(wakeInput).query(async ({ ctx, input }) => {
    const warmUp = ctx.whileDatabaseWarmsUp ? await ctx.whileDatabaseWarmsUp() : "not_configured";

    annotate({
      "app.wake.warm_up": warmUp,
      "app.wake.quiet_minutes": input?.quietMinutes
    });

    return { awake: true };
  }),

  /**
   * A crash or a freeze of the Android app, sent by the app on a later start, once someone is
   * signed in (data/CrashReports.kt). Nothing is stored: the request's wide event is the record
   * (`app.crash.*`, docs/observability.md), so a crash on the Stylist's phone is in the server log
   * beside her requests. The frames of a release build are obfuscated; the R8 mapping kept for each
   * published release turns them back into code (docs/releasing.md).
   */
  reportCrash: protectedProcedure.input(reportCrashInput).mutation(({ input }) => {
    const kind = (appCrashKinds as readonly string[]).includes(input.kind) ? input.kind : "other";
    const exceptions = input.exceptions?.filter((line) => className.test(line));
    const frames = input.frames?.filter((line) => frameLine.test(line));
    const unreadable = (input.exceptions?.length ?? 0) - (exceptions?.length ?? 0) + (input.frames?.length ?? 0) - (frames?.length ?? 0);

    annotate({
      "app.crash.kind": kind,
      "app.crash.happened_at": new Date(input.happenedAt).toISOString(),
      "app.crash.age_minutes": Math.round((Date.now() - input.happenedAt) / 60_000),
      "app.crash.version_code": input.versionCode,
      "app.crash.version": input.versionName,
      "app.crash.exceptions": exceptions?.slice(0, 5),
      "app.crash.frames": frames?.slice(0, 20),
      "app.crash.unreadable_line_count": unreadable > 0 ? unreadable : undefined,
      "app.crash.thread": input.thread,
      "app.crash.in_foreground": input.inForeground,
      "app.crash.dropped_count": input.droppedCount
    });

    return { recorded: true };
  }),

  /**
   * A sign-in ticket with which the Android app trades its sign-in session for a new one, once
   * the session is a day old (auth/SessionRenewal.kt, docs/adr/0021): Clerk's free plan ends a
   * session 7 days after its sign-in, however much it is used. `ticket` is null when the session
   * may not be renewed (see `sessionRenewalTicket`); the app then keeps the session it has.
   */
  renewSession: protectedProcedure.input(renewSessionInput).mutation(async ({ ctx, input }) => ({
    ticket: await sessionRenewalTicket(ctx.clerkAuth, ctx.signInProvider, input.clientId)
  }))
});
