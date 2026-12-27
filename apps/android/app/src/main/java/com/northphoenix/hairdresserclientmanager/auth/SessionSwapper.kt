package com.northphoenix.hairdresserclientmanager.auth

import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** What [SessionSwapper] asks of the sign-in provider: Clerk in [ClerkAuthGateway], a fake in tests. */
internal interface SessionCalls {
    /** The session the provider has on this device now, if any. */
    fun sessionId(): String?

    /** The user the provider has signed in on this device now, if any. */
    fun userId(): String?

    /** Ends [sessionId] at the provider's servers and on the device: false when the provider says it did not. */
    suspend fun remove(sessionId: String): Boolean

    suspend fun signInWithTicket(ticket: String): TicketSignIn

    /** Makes [sessionId], which the device has, the one it is signed in with. */
    suspend fun activate(sessionId: String)

    /** Waits, for a few seconds at most, for the provider to report [userId] signed in: whether it did. */
    suspend fun reportedSignedIn(userId: String): Boolean

    /** Takes the client (the device's sessions) as the provider's servers have it now. Throws nothing but a cancellation. */
    suspend fun refreshClient()
}

/** What came of signing in with a ticket. */
internal sealed interface TicketSignIn {
    /** Signed in: [sessionId] is the new session, when the provider said which. */
    data class Complete(val sessionId: String?) : TicketSignIn

    /** The provider answered, but the sign-in wants more than the ticket. */
    data object NotComplete : TicketSignIn

    /** The provider refused the ticket ([status] 4xx: used, run out), could not take it ([status] 429, 5xx), or was not reached ([connectionFailure]). */
    data class Failed(val connectionFailure: Boolean, val status: Int?) : TicketSignIn
}

/**
 * Trades the session for a new one with a sign-in ticket (docs/adr/0021): ends the old session,
 * then signs in with the ticket, since Clerk's free plan keeps one session on a device. An answer
 * can be lost on the way back, so before it concludes that the removal or the sign-in did not
 * happen it takes the client as the provider's servers have it. It ends within
 * [SWAP_LIMIT_MILLIS] and [FINAL_REFRESH_MILLIS], however the provider answers: the app's requests
 * wait for it.
 */
internal class SessionSwapper(
    private val calls: SessionCalls,
    private val elapsedRealtime: () -> Long = SystemClock::elapsedRealtime,
) {
    /** Throws nothing but a cancellation of the caller. */
    suspend fun swap(held: AuthState.SignedIn, oldSessionId: String, ticket: String): SessionSwap {
        val swap =
            try {
                withTimeoutOrNull(SWAP_LIMIT_MILLIS) { swapped(held, oldSessionId, ticket) }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            }

        return swap ?: endedAs(oldSessionId)
    }

    private suspend fun swapped(held: AuthState.SignedIn, oldSessionId: String, ticket: String): SessionSwap {
        if (!calls.remove(oldSessionId)) {
            // The provider's servers may have removed it though the answer did not come back.
            calls.refreshClient()

            if (calls.sessionId() != null) {
                return onDevice(oldSessionId)
            }
        }

        val began = elapsedRealtime()
        var attempt = 0

        signingIn@ while (true) {
            when (val signIn = calls.signInWithTicket(ticket)) {
                is TicketSignIn.Complete -> return started(held, signIn.sessionId)
                TicketSignIn.NotComplete -> break@signingIn
                is TicketSignIn.Failed ->
                    delay(ticketRetryDelay(attempt++, elapsedRealtime() - began, signIn.connectionFailure, signIn.status) ?: break@signingIn)
            }
        }

        // The sign-in may have been made though its answer did not come back (another try then
        // finds the ticket used): the provider's servers know.
        calls.refreshClient()

        val sessionId = calls.sessionId()

        return if (sessionId != null && sessionId != oldSessionId && calls.userId() == held.userId) started(held, sessionId) else SessionSwap.SIGNED_OUT
    }

    /** Waits for the provider to report the session the ticket started, as signed in for [held]'s account. */
    private suspend fun started(held: AuthState.SignedIn, sessionId: String?): SessionSwap {
        if (calls.sessionId() == null && sessionId != null) {
            calls.activate(sessionId)
        }

        return if (calls.reportedSignedIn(held.userId) || calls.sessionId() != null) SessionSwap.SWAPPED else SessionSwap.SIGNED_OUT
    }

    /** What a swap that could not finish left, by the client as the provider's servers have it when they answer in time. */
    private suspend fun endedAs(oldSessionId: String): SessionSwap {
        withTimeoutOrNull(FINAL_REFRESH_MILLIS) { calls.refreshClient() }

        return onDevice(oldSessionId)
    }

    private fun onDevice(oldSessionId: String): SessionSwap =
        when (calls.sessionId()) {
            null -> SessionSwap.SIGNED_OUT
            oldSessionId -> SessionSwap.KEPT
            else -> SessionSwap.SWAPPED
        }

    companion object {
        // The longest the swap's own steps take, and then the last look at the client: under a
        // minute together, well within the ticket's 5 minutes.
        const val SWAP_LIMIT_MILLIS = 50_000L
        const val FINAL_REFRESH_MILLIS = 10_000L
    }
}
