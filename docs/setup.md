# Local setup

This repo is a Turborepo with a Profile Share-only Next.js web app that also hosts the API, shared localization, and Prisma/Postgres wiring, plus a native Android app (Kotlin, Jetpack Compose) in `apps/android` that is built with Gradle rather than pnpm.

Because this is a new application, use current stable APIs and package names by default. Do not add legacy or compatibility APIs unless a current API is blocked and the reason plus removal path are documented.

Before extending the mobile/API stack, read ADRs `0010`, `0011`, `0012`, `0013`, `0014`, and `0015`. They define the Next.js-hosted tRPC backend, lazy Clerk-to-Stylist identity model, the v1 stack, the native Android app that replaced the original Expo app, how mutations that check before they write stay consistent, and how a request that is sent again or a save from an out-of-date form is handled. The limits on text and amounts that every input shares are in `packages/api/src/input.ts`.

For building, configuring, and running the Android app, including a local backend that needs no provider credentials, read `apps/android/README.md`.

What the server logs (one wide event per request) and how code adds to it: `docs/observability.md`.

For v1 acceptance, Android QA, localization ownership, optional provider behavior, and future-agent entry points, read `docs/v1-acceptance.md`.

## Human setup checkpoints

Run these steps locally when you are ready to wire providers:

1. Use the project Node runtime.

   The project targets the latest stable Node release for local development. On June 5, 2026, the official Node download page lists Node `26.3.0` as the latest release.

   Production runs on Vercel, which offers Node 24 as its newest version, so the code has to run there too. That is why `package.json` asks for Node `>=24` while `.mise.toml` pins the newer one for local work.

   ```sh
   mise install
   node -v
   ```

   If `node -v` does not print `v26.3.0`, activate `mise` in your shell and restart the terminal:

   ```sh
   echo 'eval "$(mise activate zsh)"' >> ~/.zshrc
   ```

   `mise exec -- <command>` is only a fallback for non-interactive shells that do not load the activation hook.

2. Enable the project package manager:

   ```sh
   corepack enable
   corepack prepare pnpm@10.33.0 --activate
   pnpm -v
   ```

3. Install dependencies:

   ```sh
   pnpm install
   ```

   pnpm may report ignored dependency build scripts and suggest `pnpm approve-builds`. Treat that as a human checkpoint: review the listed packages before approving scripts.

4. Create a Clerk application for Stylist auth.

   Configure Clerk for email/password authentication only. Do not enable Google or other social sign-in methods for v1 auth.

   This project is intended to be linked to Clerk application `app_3EmiNCZ348vVMAzBiVMPhvFd0CG`. If you use the Clerk CLI, authenticate first and then initialize the existing project:

   ```sh
   clerk auth login
   clerk init --app app_3EmiNCZ348vVMAzBiVMPhvFd0CG
   clerk doctor
   ```

5. Copy environment variables:

   ```sh
   cp .env.example .env
   ```

6. Fill in Clerk keys:

   ```sh
   CLERK_PUBLISHABLE_KEY=
   NEXT_PUBLIC_CLERK_PUBLISHABLE_KEY=
   CLERK_SECRET_KEY=
   ```

   Clerk CLI writes `CLERK_PUBLISHABLE_KEY`. The Android app reads the same publishable key from `apps/android/local.properties` as `hcm.clerkPublishableKey`. Enable the Native API for the Clerk application in the Clerk dashboard so the Android SDK can sign in.

   `CLERK_JWT_KEY` is optional: the instance's public key, from the Clerk dashboard's API keys ("JWT public key", the PEM; a value with `\n` for its line breaks works too). With it the API checks the sign-in of a request without a call to Clerk. Without it Clerk fetches its signing keys from its API on the first request of each server instance, and again after 5 minutes, and the request waits for that (140-300 ms in production). Only a token in the `Authorization` header (the app's) is checked with it. The key has to be the one of the instance whose keys are set beside it: a token the key does not check, or one that another instance issued, is checked again with the keys from Clerk's API, so the app's sign-in still works with a key that is out of date or another instance's, as it does without the key, and the server records `clerk_jwt_key_out_of_date` (docs/observability.md). When Clerk's keys are changed (rotated in the dashboard, say after a leak), set the new key or remove the variable at once: until then a server instance that has seen no token of the new key still lets in tokens signed with the old one.

7. Create a PostgreSQL database (the project is linked to a Neon project) and fill in `packages/db/.env`:

   ```sh
   DATABASE_URL=
   DATABASE_URL_UNPOOLED=
   ```

   `DATABASE_URL` is what the app connects with; on Neon use the pooled connection string (the `-pooler` host). `DATABASE_URL_UNPOOLED` is the direct connection string and is optional: when it is set, `pnpm db:push` uses it, because schema pushes must not go through a connection pooler. With the Neon CLI (`mise exec -- neon`), `neon link` and `neon env pull` write both variables to `.env.local` at the repository root; copy them from there.

   The server keeps a database connection it is not using open for 4 minutes (`packages/db/src/index.ts`), so that the requests of the Stylist's next return to the app find it open. That is shorter than the 5 minutes after which Neon suspends the compute of a database that nobody uses, which can end its connections; if the database is set to suspend sooner, make the server's time shorter than that too.

8. Validate and push the Prisma schema:

   ```sh
   pnpm --filter @hcm/db lint
   pnpm db:push
   ```

   `db:push` is the v1 schema-application path instead of committed migrations. Run it yourself for shared databases after reviewing the schema change; agents should only run it against local or throwaway databases.

9. Configure UploadThing when Appointment Photos should be stored.

   Create an UploadThing app for Appointment Photos and set this in `apps/web/.env.local`:

   ```sh
   UPLOADTHING_TOKEN=
   UPLOADTHING_CALLBACK_URL=http://127.0.0.1:3000/api/uploadthing
   ```

   Keep `UPLOADTHING_TOKEN` server-only. The API reads the UploadThing app id from the same token and accepts as an Appointment Photo only a file of that app (`https://<app id>.ufs.sh/f/<file key>`), so without the token no photo can be stored. `UPLOADTHING_CALLBACK_URL` is not secret; it is needed for local Android emulator testing because the device calls the web app through `10.0.2.2`, while UploadThing's local dev callback must reach the host Next.js server. The Android app uploads through the web app's `/api/uploadthing` endpoint, using the same base URL as `hcm.apiBaseUrl`. UploadThing has no Android SDK, so the app implements the upload protocol itself; keep `UploadThingClient.CLIENT_VERSION` in step with the `uploadthing` package version.

10. Run the apps:

   ```sh
   pnpm --filter @hcm/web dev
   cd apps/android && ./gradlew :app:installDebug
   ```

   The Android app needs the Android SDK and a JDK; `apps/android/README.md` lists the exact packages and the `local.properties` keys. From an emulator the host's web app is reachable at `http://10.0.2.2:3000`, which is the default `hcm.apiBaseUrl`.

## Expected missing-env behavior

The Android app intentionally renders a clear setup screen when no Clerk publishable key is configured.

The web app exposes only public pages: a home page that says what the product is, in Russian or with `?lang=en` in English, and Profile Share pages with their Share Images and photos. Clerk is installed for future shared auth/provider compatibility, but the v1 web app does not create a Stylist management surface.

Every answer of the web app carries security headers and no `X-Powered-By` (`apps/web/next.config.mjs`). Profile Share addresses also answer `X-Robots-Tag: noindex, nofollow`; `/robots.txt` closes only `/api/`, because a search engine reads "noindex" only where it may read the address. Outside `/api/` the web app answers only `GET` and `HEAD` and refuses the other standard methods with 405: a page in `apps/web/proxy.ts`, which runs only before pages (docs/adr/0010), and a Share Image and a Profile Share's photos in their routes (`apps/web/server/refuseMethod.ts`). `TRACE` never reaches the proxy, so it is refused in `apps/web/instrumentation.ts`, which works where the app runs on Node's HTTP server (`next dev`, `next start`); a host that hands requests over in another way has to refuse `TRACE` itself.

Profile Share pages and Share Images name the Stylist with the first and last name of the Stylist's Clerk user. The app signs up with an email address and a password only, so a Clerk user has no name until it is given one (in the Clerk dashboard, or through Clerk's user API); until then, and whenever Clerk does not answer within three seconds, a share shows no Stylist name and still works. The name is read from Clerk with the server's `CLERK_SECRET_KEY`; public share pages and pictures reuse it for one minute, while a Share Image the signed-in Stylist generates asks Clerk every time, so a name that was just entered is on it. The share page does not link to photo storage: the server passes each shared photo on from storage under the share's own link, which stops with a revoke. A Share Image embeds the shared Appointment Photos: the server reads each from photo storage and shrinks it with `sharp` (a dependency of `apps/web`); a photo it cannot read is counted in the picture as not shown.

UploadThing and Stylist Reminder push notification credentials are optional provider setup points; Calendar Integration needs none (ADR 0003). Until those providers are configured, core Client, Appointment, Service, Color Formula, Contact Import, Profile Share, Share Image, and Client Reminder SMS compose flows should remain usable, while provider-specific controls should show clear setup or unavailable behavior.

## Dependency versions

Each `package.json` names a range of versions (`"next": "^16.5.3"`) or one exact version, never `latest`, and the versions installed are the ones in `pnpm-lock.yaml`: Vercel installs with `pnpm install --frozen-lockfile`. `pnpm -r update` (at the root; without `-r` it updates only the root `package.json`) moves each dependency within its range (for `^16.5.3`, to any later 16.x), which is how security fixes come in. `uploadthing` is named exactly in `apps/web/package.json`, because the Android app's upload client sends that version with each upload (`CLIENT_VERSION` in `data/UploadThingClient.kt`): the two move together, by hand. So do the exact versions in `apps/dev-backend/package.json` (`@trpc/server`, `uploadthing` and `zod` among them), which serves the same API router locally and follows the versions of the web app and the API. Moving to a new major (`pnpm -r update --latest <name>`, or a new range written by hand) is a change of its own, in its own pull request: a new major of `@trpc/server` can change the HTTP protocol that the installed Android apps speak with their own client (`apps/android`, `data/TrpcClient.kt`), and the API has to stay compatible with them; a new major of Next.js, React, Clerk or Prisma changes how the server is built, checks the app's sign-in or reaches the database.

## Verification

After dependencies are installed, run the durable verification commands:

```sh
pnpm lint
pnpm build
```

These commands validate the Prisma schema, build the shared and API packages, and build the public Profile Share web route. The Android app is verified separately:

```sh
cd apps/android
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

The first `testDebugUnitTest` on a machine downloads Robolectric's Android framework (about 200 MB) for the Compose UI tests, from inside the tests rather than through Gradle, so it needs the network even where Gradle's own caches are filled (see `apps/android/README.md`, "Compose UI tests").

For a faster web-only build check while working on Profile Share pages, use:

```sh
pnpm --filter @hcm/web build
```
