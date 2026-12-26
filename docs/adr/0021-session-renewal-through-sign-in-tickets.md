# The app renews its sign-in with a ticket from the server

The Stylist had to sign in again every week, although the app was in use every day. Clerk's free plan ends every session 7 days after its sign-in, whatever the user does in between; a session that ends on inactivity instead (or lasts longer) needs Clerk's Pro plan, and the setting applies only to sessions made after it is changed. The server's events show it: the sessions of 2026-12-10 12:35 and 2026-12-17 14:38 Central ended exactly 7 days later, on days the app was in use.

## A new session before the old one ends

So the app replaces a session that is a day old or more with a new one, at its start and on each return (`SessionRenewal.renewIfDue`, from `AppViewModel`). It asks the server for a sign-in ticket (`app.renewSession`), and the server asks Clerk for one (`signInTokens.createSignInToken`, valid 5 minutes, one use) only when:

- the request's session (`sid` of its token) is `active` at Clerk, so a revoked or ended session is not revived;
- the session belongs to the token's own user, and a ticket is only ever for that user;
- the session is 12 hours old or more, so a session that was just renewed is not renewed again by another device or a retry.

Anything else answers `{ ticket: null }`, never an error, and the app keeps its session; it does not ask again for the same session while the process runs. The event says which case it was (`auth.renewal.result`, `auth.renewal.session_age_minutes`).

With a ticket the app first removes its old session (`Clerk.auth.signOut(sessionId)`, which keeps the device's Clerk client) and then signs in with the ticket (`Clerk.auth.signInWithTicket`). Clerk's Android SDK keeps one session at a time, and a second session on the same client needs Pro's multi-session mode, so the order is remove, then sign in. A sign-in that fails on the connection is tried twice more; any other failure leaves the app signed out, the same as the session ending would have. During the swap the app keeps showing the signed-in Stylist (`stateDuringSwap`) and holds its requests for a token until the new session is there, so no screen changes and nothing is cleared.

A session now ends only when the app is not opened for 6 to 7 days (it is renewed at the first opening a day after its last renewal), which was the request: sign in again only after a long time away.

## What it costs

- A token that leaks in its minute of life can get a ticket, and the ticket a new 7-day session. Before, it gave at most a minute of requests. The limits above keep it to the token's own user and to a session that is still active, and each ticket is logged. Revoking all of the user's sessions at Clerk ends a session made this way too.
- The first-factor age of a renewed session starts again (`auth.first_factor_age_minutes`), so it no longer tells when the Stylist last typed a password. Nothing checks it.
- At most two requests to Clerk's Backend API a day per device, well inside the free plan's limits.

## Alternatives

- **Clerk Pro** ($25 a month, $20 billed yearly): an inactivity timeout and a longer lifetime, set in Clerk's dashboard, with no code. The maintainer's call; this ADR is the free way.
- **Keep a second session and switch to it.** Needs Pro's multi-session mode.
- **The app's own long-lived tokens** beside Clerk's. A second sign-in system to keep safe.
