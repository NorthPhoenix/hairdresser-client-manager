package com.northphoenix.hairdresserclientmanager.auth

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Trades the sign-in session for a new one once it is [renewAfterMillis] old (a day), at a start
 * of the app or a return to it, so that a Stylist who uses the app is never asked to sign in
 * (docs/adr/0021). Clerk's free plan ends a session 7 days after its sign-in, however much it is
 * used; a renewed session has 7 days of its own. A Stylist who does not open the app for about a
 * week signs in again, as before.
 *
 * The server gives the ticket (`app.renewSession` through [ticket], for the session on this
 * device's client, which it names), and the gateway trades the
 * session for it ([AuthGateway.swapSession]); nothing on screen changes. A renewal that cannot be
 * done now (no answer, a refusal) leaves the session as it is: the next start or return asks again,
 * except about a session the server refused, which the phone's clock may think older than it is.
 *
 * Runs in [scope], the app's own, so that a screen that goes away does not stop a swap half-way.
 * [renewIfDue] is called on the main thread, and [scope] runs there too.
 */
class SessionRenewal(
    private val auth: AuthGateway,
    private val ticket: suspend (clientId: String) -> String?,
    private val scope: CoroutineScope,
    private val renewAfterMillis: Long = DAY_MILLIS,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private var running: Job? = null
    private var refusedSessionId: String? = null

    /** What the last renewal came to, for the tests. */
    internal var lastOutcome: Outcome? = null
        private set

    /** Starts a renewal when the session is due one and none is under way. Returns at once: the renewal, or null. */
    fun renewIfDue(): Job? {
        if (running?.isActive == true) {
            return null
        }

        val session = auth.session() ?: return null
        // The server gives a ticket only for a session on the client that asks.
        val clientId = session.clientId ?: return null

        if (session.id == refusedSessionId || now() - session.createdAtMillis < renewAfterMillis) {
            return null
        }

        return scope.launch { lastOutcome = renew(session, clientId) }.also { running = it }
    }

    private suspend fun renew(session: SessionInfo, clientId: String): Outcome {
        val ticket =
            try {
                ticket(clientId)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // No answer, or a failure: the session stays, and the next start or return asks again.
                return Outcome.NOT_ASKED
            }

        if (ticket == null) {
            refusedSessionId = session.id
            return Outcome.REFUSED
        }

        return when (auth.swapSession(session.id, ticket)) {
            SessionSwap.SWAPPED -> Outcome.RENEWED
            SessionSwap.KEPT -> Outcome.KEPT
            SessionSwap.SIGNED_OUT -> Outcome.SIGNED_OUT
        }
    }

    internal enum class Outcome { RENEWED, KEPT, REFUSED, NOT_ASKED, SIGNED_OUT }

    companion object {
        const val DAY_MILLIS = 24 * 60 * 60 * 1000L
    }
}
