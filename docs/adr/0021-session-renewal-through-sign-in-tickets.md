# The app renews its sign-in with a ticket from the server

The Stylist had to sign in again every week, although the app was in use every day. Clerk's free plan ends every session 7 days after its sign-in, whatever the user does in between; a session that ends on inactivity instead (or lasts longer) needs Clerk's Pro plan, and the setting applies only to sessions made after it is changed. The server's events show it: in December 2026 two sessions of the Stylist in a row ended exactly 7 days after their sign-in, on days the app was in use.

## A new session before the old one ends

So the app replaces a session that is a day old or more with a new one, at its start and on each return (`SessionRenewal.renewIfDue`, from `AppViewModel`). It asks the server for a sign-in ticket (`app.renewSession`), and the server asks Clerk for one (`signInTokens.createSignInToken`, valid 5 minutes, one use) only when:

- the request's session (`sid` of its token) is `active` at Clerk, so a revoked or ended session is not revived;
- the session belongs to the token's own user, and a ticket is only ever for that user;
- the session is on the Clerk client that the app names in the request (`clientId`, its device's `client_…`), which the token does not carry, so a token found on its own and used elsewhere gets no ticket;
- nobody else is signed in as the user in it (Clerk's impersonation), which a ticket would turn into an ordinary session;
- the session is 12 hours old or more, so a session made by a renewal is not renewed again soon after. The old session can still be asked about again while it stays active: by the app when its swap kept it, or by whoever has a token of it and its client id.

Anything else answers `{ ticket: null }`, and the app keeps its session and does not ask about it again while it runs. When Clerk cannot be asked, the request fails instead, and the app asks again at its next start or return. The event says which case it was (`auth.renewal.result`, `auth.renewal.session_age_minutes`).

ADR 0004 has the Stylist sign in with email and password. A ticket is a second way in, but only this server gives one, and only for a session that is already signed in that way or renewed from one.

## The swap on the phone

With a ticket the app first removes its old session (`Clerk.auth.signOut(sessionId)`, which keeps the device's Clerk client) and then signs in with the ticket (`Clerk.auth.signInWithTicket`). Clerk's Android SDK keeps one session at a time, and a second session on the same client needs Pro's multi-session mode, so the order is remove, then sign in (`SessionSwapper`). A ticket that may not have reached Clerk, or that Clerk could not take just then (429, 5xx), is tried again for up to 45 s, within the swap's 50 s (`ticketRetryDelay`); one Clerk refused is not. Before the app concludes that the removal or the sign-in did not happen, or when the swap runs out of time or fails in a way no one expected, it asks Clerk for its client, because an answer may have been lost on the way back; that question too is asked again until Clerk answers, within the same time. If the device is then not on the new session, the app asks Clerk once more before it lets the app's requests go.

During the swap the app keeps showing the signed-in Stylist and the account's name (`stateDuringSwap`), and holds its requests for a token, a save of the name and a sign-out until the new session is there, so the screen stays as it is and nothing is cleared. A swap holds them for a minute at most (50 s for its own steps, 10 s for the last look at the client). A swap does not start during a sign-out, nor a sign-out during a swap.

Clerk takes the client from every answer it gets, also from a late answer to a refresh that went out before or during the swap (its own at the return, or when the connection comes back), which has the old session or none; its next token for the old session would find it removed and sign the Stylist out. So for 35 s after a swap (Clerk's refresh gives up after 30), any session but the new one (the one the ticket's sign-in made) makes the app hold its sign-in again and ask Clerk for its client as its servers have it. The watch starts before the swap lets a sign-out through, and a sign-out ends it.

A session now ends only when the app is not opened for 6 to 7 days (it is renewed at the first opening a day after its last renewal), which was the request: sign in again only after a long time away.

## What it costs

- A ticket is a full Clerk session for the user, with a first factor just verified: besides this API, it can change the account's email address and password through Clerk. So whoever has a token in its minute of life and the client id of the phone it came from can get tickets, one for each time the token is used in that minute, and each ticket a new 7-day session that can renew itself in turn: the account, with no end date, where before a leaked token gave at most a minute of requests to this API. The client id is no secret like a token: it goes with the app's requests to Clerk and with its renewal requests here, so whoever can read those has both. A token on its own (in a log, a crash report, a copied request to another procedure) gets nothing. A sign-out in the app ends only the session on the phone; sessions made elsewhere end when the user's sessions are revoked in Clerk's dashboard, and once more 5 minutes later, since a ticket given before the first revocation can still be used until then. Each ticket is in the server's events (`issued`, one request each: the tRPC route takes no batches) while every event is kept (`HCM_TELEMETRY_SAMPLE_RATE` 1, the default). A token travels only between the phone, Clerk and this server, and is never logged; a phone that is taken over gives away Clerk's own client token, which lasts far longer.
- Between the removal of the old session and the sign-in with the ticket (under a second on the emulator) the phone has no session. If Android ends the app in that moment, or the connection stays down through the tries, the Stylist signs in again, as at the end of a session before this change.
- While a swap is under way, the app's requests wait for it: usually a second or two, on a connection that is down up to a minute. A sign-out tapped then waits as long, with nothing on screen to say so.
- If a session other than the new one comes back after a swap and Clerk cannot be reached then, the Stylist signs in again.
- The first-factor age of a renewed session starts again (`auth.first_factor_age_minutes`), so it no longer tells when the Stylist last typed a password. Nothing in this repository checks it; Clerk's own checks for recent verification count the ticket.
- Two requests to Clerk's Backend API for each renewal, about one renewal a day per device; a renewal that fails, or whose swap kept the old session, is asked again at the next start or return. A signed-in account that calls `app.renewSession` over and over costs one or two requests to Clerk each time, as other procedures cost the database. Well inside the free plan's limits.

## Alternatives

- **Clerk Pro** ($25 a month, $20 billed yearly): an inactivity timeout and a longer lifetime, set in Clerk's dashboard, with no code and none of the costs above. The maintainer's call; this ADR is the free way.
- **Keep a second session and switch to it.** Needs Pro's multi-session mode.
- **The server revokes the old session as it gives the ticket**, so a session gets one ticket only. A ticket lost on the way back would then sign the Stylist out, and the phone's own requests for a token of the old session could do so too before the swap starts. It would not make one ticket any less than the account.
- **One ticket per session, kept in the database.** The same: one ticket is already the account.
- **The phone proves it holds its Clerk client** (Clerk's Backend API can verify a client token). Clerk's Android SDK keeps that token to itself.
- **The app's own long-lived tokens** beside Clerk's. A second sign-in system to keep safe.
