package com.northphoenix.hairdresserclientmanager.auth

import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** What [SessionSwapper] asks of the sign-in provider: Clerk in [ClerkAuthGateway], a fake in tests. */
internal interface SessionCalls {
    /** The session the provider has on this device now, if any. */
    fun sessionId(): String?

    /** [sessionId] as it changes, the current one first. */
    fun sessionIds(): Flow<String?>

    /** The user the provider has signed in on this device now, if any. */
    fun userId(): String?

    /** Ends [sessionId] at the provider's servers and on the device: false when the provider says it did not. */
    suspend fun remove(sessionId: String): Boolean

    suspend fun signInWithTicket(ticket: String): TicketSignIn

    /** Makes [sessionId], which the device has, the one it is signed in with. */
    suspend fun activate(sessionId: String)

    /** Waits, for a few seconds at most, for the provider to report [userId] signed in: whether it did. */
    suspend fun reportedSignedIn(userId: String): Boolean

    /** Takes the client (the device's sessions) as the provider's servers have it now: whether they answered. Throws nothing but a cancellation. */
    suspend fun refreshClient(): Boolean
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

/** How a swap ended, and the session it signed in with when it did. */
internal data class SwapResult(val swap: SessionSwap, val newSessionId: String? = null)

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
    suspend fun swap(held: AuthState.SignedIn, oldSessionId: String, ticket: String): SwapResult {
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

    private suspend fun swapped(held: AuthState.SignedIn, oldSessionId: String, ticket: String): SwapResult {
        if (!calls.remove(oldSessionId)) {
            // The provider's servers may have removed it though the answer did not come back: kept
            // only when they answer that they have it (else, by the device, when they never do).
            if (!refreshed() || calls.sessionId() != null) {
                return onDevice(oldSessionId)
            }
        }

        val began = elapsedRealtime()
        var attempt = 0

        signingIn@ while (true) {
            when (val signIn = calls.signInWithTicket(ticket)) {
                is TicketSignIn.Complete -> return started(held, oldSessionId, signIn.sessionId)
                TicketSignIn.NotComplete -> break@signingIn
                is TicketSignIn.Failed ->
                    delay(ticketRetryDelay(attempt++, elapsedRealtime() - began, signIn.connectionFailure, signIn.status) ?: break@signingIn)
            }
        }

        // The sign-in may have been made though its answer did not come back (another try then
        // finds the ticket used): the provider's servers know.
        refreshed()

        val sessionId = calls.sessionId()

        return if (sessionId != null && sessionId != oldSessionId && calls.userId() == held.userId) started(held, oldSessionId, sessionId) else SwapResult(SessionSwap.SIGNED_OUT)
    }

    /**
     * Waits for the provider to report the session the ticket started ([sessionId], when it said),
     * as signed in for [held]'s account. Swapped with that session, also when a late answer has
     * brought the old one back on the device meanwhile, which [SessionSwaps] then puts right.
     */
    private suspend fun started(held: AuthState.SignedIn, oldSessionId: String, sessionId: String?): SwapResult {
        val newSessionId = sessionId ?: calls.sessionId()?.takeIf { it != oldSessionId }

        if (calls.sessionId() == null && newSessionId != null) {
            calls.activate(newSessionId)
        }

        calls.reportedSignedIn(held.userId)

        return if (newSessionId != null) SwapResult(SessionSwap.SWAPPED, newSessionId) else onDevice(oldSessionId)
    }

    /** Refreshes the client until the provider's servers answer, tried again as a ticket is ([ticketRetryDelay]): whether they did. */
    private suspend fun refreshed(): Boolean {
        val began = elapsedRealtime()
        var attempt = 0

        while (!calls.refreshClient()) {
            delay(ticketRetryDelay(attempt++, elapsedRealtime() - began, connectionFailure = true, status = null) ?: return false)
        }

        return true
    }

    /** What a swap that could not finish left, by the client as the provider's servers have it when they answer in time. */
    private suspend fun endedAs(oldSessionId: String): SwapResult {
        withTimeoutOrNull(FINAL_REFRESH_MILLIS) { calls.refreshClient() }

        return onDevice(oldSessionId)
    }

    private fun onDevice(oldSessionId: String): SwapResult =
        when (val sessionId = calls.sessionId()) {
            null -> SwapResult(SessionSwap.SIGNED_OUT)
            oldSessionId -> SwapResult(SessionSwap.KEPT)
            else -> SwapResult(SessionSwap.SWAPPED, sessionId)
        }

    companion object {
        // The longest the swap's own steps take, and then the last look at the client: under a
        // minute together, well within the ticket's 5 minutes.
        const val SWAP_LIMIT_MILLIS = 50_000L
        const val FINAL_REFRESH_MILLIS = 10_000L
    }
}

/**
 * The swaps of the session ([SessionSwapper]) and the sign-outs on this device, one at a time: a
 * swap that began while a sign-out was on its way would sign in again after it. While a swap is
 * under way, [held] is the sign-in from before it, which the app keeps showing, and the app's
 * requests for a token wait ([untilSwapped]).
 *
 * The provider takes the client from every answer it gets, also from a late one to a refresh that
 * went out before or during the swap (Clerk's own at a return to the app, or when the connection
 * comes back), which has the old session or none. Its next token for the old session would find it
 * removed and sign the Stylist out. So for [CLIENT_WATCH_MILLIS] after a swap, any session but the
 * new one is put right with the client as the provider's servers have it, while the sign-in is held
 * again. A sign-out ends that watch.
 */
internal class SessionSwaps(
    private val calls: SessionCalls,
    private val scope: CoroutineScope,
    elapsedRealtime: () -> Long = SystemClock::elapsedRealtime,
) {
    private val swapper = SessionSwapper(calls, elapsedRealtime)
    private val lock = Mutex()
    private val holding = MutableStateFlow<AuthState.SignedIn?>(null)
    private var watch: Job? = null

    /** The sign-in from before a swap while one is under way, or while its watch puts the client right; else null. */
    val held: StateFlow<AuthState.SignedIn?> = holding.asStateFlow()

    suspend fun untilSwapped() {
        holding.first { it == null }
    }

    /** Trades [oldSessionId], [signedIn]'s session, for a new one with [ticket]: kept when a sign-out or another swap is under way. */
    suspend fun swap(signedIn: AuthState.SignedIn, oldSessionId: String, ticket: String): SessionSwap {
        if (!lock.tryLock()) {
            return SessionSwap.KEPT
        }

        try {
            // Only the session there is.
            if (calls.sessionId() != oldSessionId) {
                return SessionSwap.KEPT
            }

            holding.value = signedIn

            val result =
                try {
                    swapper.swap(signedIn, oldSessionId, ticket).also { result ->
                        // Swapped, but the device is not on the new session (the answer to its
                        // activation was lost, or a late answer brought back the old one): put right
                        // before the app sees it.
                        if (result.swap == SessionSwap.SWAPPED && calls.sessionId() != result.newSessionId) {
                            withTimeoutOrNull(SessionSwapper.FINAL_REFRESH_MILLIS) { calls.refreshClient() }
                        }
                    }
                } finally {
                    holding.value = null
                }

            // Started while the lock is held, so that a sign-out waiting for this swap stops it.
            if (result.swap == SessionSwap.SWAPPED) {
                watch(signedIn, result.newSessionId)
            }

            return result.swap
        } finally {
            lock.unlock()
        }
    }

    /** Runs [signOut] once no swap is under way, after stopping the watch of the last one. */
    suspend fun <T> signingOut(signOut: suspend () -> T): T =
        lock.withLock {
            watch?.cancel()
            signOut()
        }

    private fun watch(signedIn: AuthState.SignedIn, newSessionId: String?) {
        watch?.cancel()
        watch =
            scope.launch {
                withTimeoutOrNull(CLIENT_WATCH_MILLIS) {
                    calls.sessionIds().collect { sessionId ->
                        if (sessionId != newSessionId) {
                            // After the swap, or a sign-out that stops this watch first.
                            lock.withLock {
                                if (calls.sessionId() != newSessionId) {
                                    holding.value = signedIn
                                    try {
                                        withTimeoutOrNull(SessionSwapper.FINAL_REFRESH_MILLIS) { calls.refreshClient() }
                                    } finally {
                                        holding.value = null
                                    }
                                }
                            }
                        }
                    }
                }
            }
    }

    companion object {
        // Clerk's refresh gives up after 30 s.
        const val CLIENT_WATCH_MILLIS = 35_000L
    }
}
