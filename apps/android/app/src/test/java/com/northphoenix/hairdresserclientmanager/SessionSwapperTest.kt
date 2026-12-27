package com.northphoenix.hairdresserclientmanager

import com.northphoenix.hairdresserclientmanager.auth.AuthState
import com.northphoenix.hairdresserclientmanager.auth.SessionCalls
import com.northphoenix.hairdresserclientmanager.auth.SessionSwap
import com.northphoenix.hairdresserclientmanager.auth.SessionSwapper
import com.northphoenix.hairdresserclientmanager.auth.SessionSwaps
import com.northphoenix.hairdresserclientmanager.auth.SwapResult
import com.northphoenix.hairdresserclientmanager.auth.TicketSignIn
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The swap of a session for a renewed one (docs/adr/0021), and the swaps and sign-outs around it, against a provider that answers as each test says. */
@OptIn(ExperimentalCoroutinesApi::class)
class SessionSwapperTest {
    private val held = AuthState.SignedIn(userId = "user_1", email = "stylist@example.com")

    /**
     * Clerk as the swap sees it: the device's session and user, and what its servers have, which a
     * refresh of the client brings to the device. Each call is recorded.
     */
    private class Provider : SessionCalls {
        val sessions = MutableStateFlow<String?>("sess_old")
        var session: String?
            get() = sessions.value
            set(value) {
                sessions.value = value
            }
        var user: String? = "user_1"

        // What Clerk's servers have: the device's session after a refresh.
        var serverSession: String? = null
        var removal: () -> Boolean = { session = null; serverSession = null; true }
        val signIns = ArrayDeque<suspend () -> TicketSignIn>()
        val calls = mutableListOf<String>()
        var duringRefresh: () -> Unit = {}

        override fun sessionId(): String? = session

        override fun sessionIds(): StateFlow<String?> = sessions

        override fun userId(): String? = user

        override suspend fun remove(sessionId: String): Boolean {
            calls += "remove $sessionId"
            return removal()
        }

        override suspend fun signInWithTicket(ticket: String): TicketSignIn {
            calls += "ticket $ticket"
            return signIns.removeFirst()()
        }

        override suspend fun activate(sessionId: String) {
            calls += "activate $sessionId"
            session = sessionId
        }

        override suspend fun reportedSignedIn(userId: String): Boolean = session != null && user == userId

        override suspend fun refreshClient() {
            calls += "refresh"
            duringRefresh()
            session = serverSession
        }

        /** The ticket signs in, with Clerk's servers and the device on the new session. */
        fun signsIn(): TicketSignIn {
            session = "sess_new"
            serverSession = "sess_new"
            return TicketSignIn.Complete("sess_new")
        }
    }

    private fun TestScope.swapper(provider: Provider) = SessionSwapper(provider, elapsedRealtime = { currentTime })

    private fun TestScope.swaps(provider: Provider) = SessionSwaps(provider, backgroundScope, elapsedRealtime = { currentTime })

    // --- the swap's own steps ---

    @Test
    fun `the old session ends, then the ticket signs in with the new one`() =
        runTest {
            val provider = Provider()
            provider.signIns += { provider.signsIn() }

            assertEquals(SwapResult(SessionSwap.SWAPPED, "sess_new"), swapper(provider).swap(held, "sess_old", "sit_1"))
            assertEquals(listOf("remove sess_old", "ticket sit_1"), provider.calls)
            assertEquals("sess_new", provider.session)
        }

    @Test
    fun `a sign-in that left the new session unchosen chooses it`() =
        runTest {
            val provider = Provider()
            provider.signIns += { provider.serverSession = "sess_new"; TicketSignIn.Complete("sess_new") }

            assertEquals(SwapResult(SessionSwap.SWAPPED, "sess_new"), swapper(provider).swap(held, "sess_old", "sit_1"))
            assertEquals("activate sess_new", provider.calls.last())
        }

    @Test
    fun `a removal Clerk refused keeps the old session, and the ticket is not used`() =
        runTest {
            val provider = Provider()
            provider.serverSession = "sess_old"
            provider.removal = { false }

            assertEquals(SessionSwap.KEPT, swapper(provider).swap(held, "sess_old", "sit_1").swap)
            assertEquals(listOf("remove sess_old", "refresh"), provider.calls)
        }

    @Test
    fun `a removal whose answer was lost is seen done, and the ticket signs in`() =
        runTest {
            val provider = Provider()
            // Removed at Clerk's servers; the device still has it until the client is refreshed.
            provider.removal = { false }
            provider.signIns += { provider.signsIn() }

            assertEquals(SessionSwap.SWAPPED, swapper(provider).swap(held, "sess_old", "sit_1").swap)
            assertEquals(listOf("remove sess_old", "refresh", "ticket sit_1"), provider.calls)
        }

    @Test
    fun `a ticket that did not reach Clerk is tried again later, and signs in`() =
        runTest {
            val provider = Provider()
            provider.signIns += { TicketSignIn.Failed(connectionFailure = true, status = null) }
            provider.signIns += { TicketSignIn.Failed(connectionFailure = false, status = 503) }
            provider.signIns += { provider.signsIn() }

            assertEquals(SessionSwap.SWAPPED, swapper(provider).swap(held, "sess_old", "sit_1").swap)
            assertEquals(3, provider.calls.count { it.startsWith("ticket") })
            // 1 s, then 2 s.
            assertEquals(3_000L, currentTime)
        }

    @Test
    fun `a ticket Clerk refused leaves the Stylist signed out, after one look at the client`() =
        runTest {
            val provider = Provider()
            provider.signIns += { TicketSignIn.Failed(connectionFailure = false, status = 422) }

            assertEquals(SessionSwap.SIGNED_OUT, swapper(provider).swap(held, "sess_old", "sit_1").swap)
            assertEquals(listOf("remove sess_old", "ticket sit_1", "refresh"), provider.calls)
        }

    @Test
    fun `a sign-in whose answer was lost is found on Clerk's servers, though the next try finds the ticket used`() =
        runTest {
            val provider = Provider()
            provider.signIns += { provider.serverSession = "sess_new"; TicketSignIn.Failed(connectionFailure = true, status = null) }
            provider.signIns += { TicketSignIn.Failed(connectionFailure = false, status = 422) }

            assertEquals(SwapResult(SessionSwap.SWAPPED, "sess_new"), swapper(provider).swap(held, "sess_old", "sit_1"))
            assertEquals("sess_new", provider.session)
        }

    @Test
    fun `a sign-in that wants more than the ticket is not tried again`() =
        runTest {
            val provider = Provider()
            provider.signIns += { TicketSignIn.NotComplete }

            assertEquals(SessionSwap.SIGNED_OUT, swapper(provider).swap(held, "sess_old", "sit_1").swap)
            assertEquals(1, provider.calls.count { it.startsWith("ticket") })
        }

    @Test
    fun `a connection that stays down ends the swap within a minute, by what the device has`() =
        runTest {
            val provider = Provider()
            repeat(20) { provider.signIns += { TicketSignIn.Failed(connectionFailure = true, status = null) } }

            assertEquals(SessionSwap.SIGNED_OUT, swapper(provider).swap(held, "sess_old", "sit_1").swap)
            assertTrue(currentTime <= SessionSwapper.SWAP_LIMIT_MILLIS)
        }

    @Test
    fun `Clerk that never answers holds the app's requests for a minute at most`() =
        runTest {
            val provider = Provider()
            provider.signIns += { awaitCancellation() }

            assertEquals(SessionSwap.SIGNED_OUT, swapper(provider).swap(held, "sess_old", "sit_1").swap)
            assertEquals(SessionSwapper.SWAP_LIMIT_MILLIS, currentTime)
        }

    @Test
    fun `a failure no one expected ends the swap by the client as Clerk's servers have it`() =
        runTest {
            val provider = Provider()
            provider.serverSession = "sess_old"
            provider.removal = { throw IllegalStateException("Clerk broke") }

            assertEquals(SessionSwap.KEPT, swapper(provider).swap(held, "sess_old", "sit_1").swap)
            assertEquals(listOf("remove sess_old", "refresh"), provider.calls)
        }

    // --- swaps, sign-outs and the watch after a swap ---

    @Test
    fun `while a swap runs the sign-in is held and requests wait, until it ends`() =
        runTest {
            val provider = Provider()
            val answer = CompletableDeferred<Unit>()
            provider.signIns += { answer.await(); provider.signsIn() }
            val swaps = swaps(provider)

            val swap = async { swaps.swap(held, "sess_old", "sit_1") }
            runCurrent()
            assertEquals(held, swaps.held.value)

            var waited = false
            launch { swaps.untilSwapped(); waited = true }
            runCurrent()
            assertFalse(waited)

            answer.complete(Unit)
            assertEquals(SessionSwap.SWAPPED, swap.await())
            runCurrent()
            assertTrue(waited)
            assertNull(swaps.held.value)
        }

    @Test
    fun `only the session there is is swapped`() =
        runTest {
            val provider = Provider()
            provider.session = "sess_other"

            assertEquals(SessionSwap.KEPT, swaps(provider).swap(held, "sess_old", "sit_1"))
            assertEquals(emptyList<String>(), provider.calls)
        }

    @Test
    fun `a swap does not start during a sign-out`() =
        runTest {
            val provider = Provider()
            val signedOut = CompletableDeferred<Unit>()
            val swaps = swaps(provider)

            launch { swaps.signingOut { signedOut.await() } }
            runCurrent()

            assertEquals(SessionSwap.KEPT, swaps.swap(held, "sess_old", "sit_1"))
            assertEquals(emptyList<String>(), provider.calls)
            signedOut.complete(Unit)
        }

    @Test
    fun `a sign-out asked for during a swap waits for it, and stops the watch after it`() =
        runTest {
            val provider = Provider()
            val answer = CompletableDeferred<Unit>()
            provider.signIns += { answer.await(); provider.signsIn() }
            val swaps = swaps(provider)

            val swap = async { swaps.swap(held, "sess_old", "sit_1") }
            runCurrent()
            val signOut = launch { swaps.signingOut { provider.calls += "sign out"; provider.session = null; provider.serverSession = null } }
            runCurrent()
            assertFalse("sign out" in provider.calls)

            answer.complete(Unit)
            swap.await()
            signOut.join()
            assertEquals("sign out", provider.calls.last())

            // A late answer brings the old session back: what a sign-out leaves is not put right.
            provider.session = "sess_old"
            runCurrent()
            assertEquals("sign out", provider.calls.last())
            assertNull(swaps.held.value)
        }

    @Test
    fun `after a swap, the old session a late answer brings back is put right while the sign-in is held`() =
        runTest {
            val provider = Provider()
            provider.signIns += { provider.signsIn() }
            val swaps = swaps(provider)

            swaps.swap(held, "sess_old", "sit_1")
            runCurrent()

            var heldMeanwhile: AuthState.SignedIn? = null
            provider.duringRefresh = { heldMeanwhile = swaps.held.value }
            provider.calls.clear()
            provider.session = "sess_old"
            runCurrent()

            assertEquals(listOf("refresh"), provider.calls)
            assertEquals("sess_new", provider.session)
            assertEquals(held, heldMeanwhile)
            assertNull(swaps.held.value)
        }

    @Test
    fun `after a swap, a late answer with no session is put right too`() =
        runTest {
            val provider = Provider()
            provider.signIns += { provider.signsIn() }
            val swaps = swaps(provider)

            swaps.swap(held, "sess_old", "sit_1")
            runCurrent()
            provider.session = null
            runCurrent()

            assertEquals("sess_new", provider.session)
        }

    @Test
    fun `the old session back before the swap ended is swapped, and then put right`() =
        runTest {
            val provider = Provider()
            // The ticket signs in, and a late answer has brought the old session back before the swap looks.
            provider.signIns += { provider.serverSession = "sess_new"; provider.session = "sess_old"; TicketSignIn.Complete("sess_new") }
            val swaps = swaps(provider)

            assertEquals(SessionSwap.SWAPPED, swaps.swap(held, "sess_old", "sit_1"))
            runCurrent()

            assertEquals("refresh", provider.calls.last())
            assertEquals("sess_new", provider.session)
        }

    @Test
    fun `the watch ends once Clerk's own refresh would have given up`() =
        runTest {
            val provider = Provider()
            provider.signIns += { provider.signsIn() }
            val swaps = swaps(provider)

            swaps.swap(held, "sess_old", "sit_1")
            advanceTimeBy(SessionSwaps.CLIENT_WATCH_MILLIS + 1)
            provider.calls.clear()
            provider.session = "sess_old"
            runCurrent()

            assertEquals(emptyList<String>(), provider.calls)
        }
}
