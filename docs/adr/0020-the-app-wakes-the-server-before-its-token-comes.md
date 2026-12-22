# The app wakes the server before its sign-in token comes

After a pause, a return to the Android app waits twice, one wait after the other. First the phone fetches a new sign-in token, because the one Clerk keeps lasts a minute: 0.4-1.05 s on the four returns of 2026-12-21, the first day the app said so (`auth.app_sign_in.kept` `late`). Then each of the return's requests starts a new server instance, which waits about a second for Neon to wake the database (`db.warm_up_wait`, ~1.1 s of each 1.2-1.4 s request). Neon suspends the database after 5 minutes unused, and Vercel stops idle instances: in the 30 days to 2026-12-21, 149 of the 153 returns after 10 minutes or more started new instances, and 115 of them waited over half a second for the database.

## The wake needs no sign-in

So the first request after 5 minutes without one, after the app starts, or after a wake that got no answer (no network yet), sends `app.wake` beside it at once (`apps/android/.../data/ServerWake.kt`, `TrpcClient`), without a token and without waiting for an answer. The tRPC route starts the database's warm-up as it loads, for any request (`apps/web/server/warmDatabase.ts`), and `app.wake` waits until that warm-up has ended (at most 10 s), because on Vercel an instance stops once its requests are answered and its warm-up would stop with it. The instance starts and the database wakes while the phone still waits for its token; the requests that come with the token start instances of their own, which find the database awake or waking. Neon wakes once for the whole project, so whichever instance asks first wakes it for all. A model of this (the compiled route loaded as Vercel loads it, behind a proxy that holds connections for 1 s) had the request's instance ready 0.39, 0.67 and 0.97 s sooner for token waits of 0.4, 0.7 and 1.05 s.

`app.wake` is the first procedure that answers without a sign-in (ADR 0010 says the API is authenticated). It reads and writes nothing and always answers `{ awake: true }`. Whether the API should have one is the maintainer's to decide, so the change that added it waited for the maintainer's review. On an instance that is already running it answers at once and asks nothing of the database, so it cannot be used to keep the database awake: an unsigned request could already start an instance, and with it the warm-up, before this procedure existed. What it adds is that a new instance can be kept running for up to 10 s after it starts by a request that is not signed in (before, its first request kept it running while it read the published release, up to 2 s).

## What it does not cover

- A return after 5-10 minutes (13 of 172 returns after 4 minutes or more in 30 days) found the instance still running but the database asleep (connecting took 0.8-1.4 s on average). There the wake answers `warm` and wakes nothing, since running a query for an unsigned request would let anyone keep the database awake.
- Whatever the database takes to wake beyond the token wait is still waited for.

## Alternatives

- **Keep the database awake** with a ping every few minutes during working hours, or a longer scale-to-zero delay at Neon. Removes the wait altogether, but costs compute hours: the maintainer's call, not code's.
- **Run a query in `app.wake` on a running instance too.** Covers the 5-10 minute returns, but any caller could keep the database awake. A wake that carries the app's last (expired) token, checked by signature with a few days' grace, could allow it later.
- **Send a return's requests as one batch** (tRPC's batch link): one instance instead of about ten, each opening 4 connections. A larger change to the app's client and to the server's one event per request.
