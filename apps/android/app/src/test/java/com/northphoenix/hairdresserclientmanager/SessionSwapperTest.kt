package com.northphoenix.hairdresserclientmanager

import com.northphoenix.hairdresserclientmanager.auth.AuthState
import com.northphoenix.hairdresserclientmanager.auth.SessionCalls
import com.northphoenix.hairdresserclientmanager.auth.SessionSwap
import com.northphoenix.hairdresserclientmanager.auth.SessionSwapper
import com.northphoenix.hairdresserclientmanager.auth.TicketSignIn
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** The swap of a session for a renewed one (docs/adr/0021) against a provider that answers as each test says. */
@OptIn(ExperimentalCoroutinesApi::class)
class SessionSwapperTest {
    private val held = AuthState.SignedIn(userId = "user_1", email = "stylist@example.com")

    /**
     * Clerk as the swap sees it: the device's session and user, and what its servers have, which a
     * refresh of the client brings to the device. Each call is recorded.
     */
    private class Provider(var session: String? = "sess_old") : SessionCalls {
        var user: String? = "user_1"

        // What Clerk's servers have: the device's session after a refresh.
        var serverSession: String? = null
        var removal: () -> Boolean = { session = null; serverSession = null; true }
        val signIns = ArrayDeque<suspend () -> TicketSignIn>()
        val calls = mutableListOf<String>()

        override fun sessionId(): String? = session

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

    @Test
    fun `the old session ends, then the ticket signs in with the new one`() =
        runTest {
            val provider = Provider()
            provider.signIns += { provider.signsIn() }

            assertEquals(SessionSwap.SWAPPED, swapper(provider).swap(held, "sess_old", "sit_1"))
            assertEquals(listOf("remove sess_old", "ticket sit_1"), provider.calls)
            assertEquals("sess_new", provider.session)
        }

    @Test
    fun `a sign-in that left the new session unchosen chooses it`() =
        runTest {
            val provider = Provider()
            provider.signIns += { provider.serverSession = "sess_new"; TicketSignIn.Complete("sess_new") }

            assertEquals(SessionSwap.SWAPPED, swapper(provider).swap(held, "sess_old", "sit_1"))
            assertEquals("activate sess_new", provider.calls.last())
        }

    @Test
    fun `a removal Clerk refused keeps the old session, and the ticket is not used`() =
        runTest {
            val provider = Provider()
            provider.serverSession = "sess_old"
            provider.removal = { false }

            assertEquals(SessionSwap.KEPT, swapper(provider).swap(held, "sess_old", "sit_1"))
            assertEquals(listOf("remove sess_old", "refresh"), provider.calls)
        }

    @Test
    fun `a removal whose answer was lost is seen done, and the ticket signs in`() =
        runTest {
            val provider = Provider()
            // Removed at Clerk's servers; the device still has it until the client is refreshed.
            provider.removal = { false }
            provider.signIns += { provider.signsIn() }

            assertEquals(SessionSwap.SWAPPED, swapper(provider).swap(held, "sess_old", "sit_1"))
            assertEquals(listOf("remove sess_old", "refresh", "ticket sit_1"), provider.calls)
        }

    @Test
    fun `a ticket that did not reach Clerk is tried again later, and signs in`() =
        runTest {
            val provider = Provider()
            val unreached = TicketSignIn.Failed(connectionFailure = true, status = null)
            provider.signIns += listOf<suspend () -> TicketSignIn>({ unreached }, { TicketSignIn.Failed(connectionFailure = false, status = 503) }, { provider.signsIn() })

            assertEquals(SessionSwap.SWAPPED, swapper(provider).swap(held, "sess_old", "sit_1"))
            assertEquals(3, provider.calls.count { it.startsWith("ticket") })
            // 1 s, then 2 s.
            assertEquals(3_000L, currentTime)
        }

    @Test
    fun `a ticket Clerk refused leaves the Stylist signed out, after one look at the client`() =
        runTest {
            val provider = Provider()
            provider.signIns += { TicketSignIn.Failed(connectionFailure = false, status = 422) }

            assertEquals(SessionSwap.SIGNED_OUT, swapper(provider).swap(held, "sess_old", "sit_1"))
            assertEquals(listOf("remove sess_old", "ticket sit_1", "refresh"), provider.calls)
        }

    @Test
    fun `a sign-in whose answer was lost is found on Clerk's servers, though the next try finds the ticket used`() =
        runTest {
            val provider = Provider()
            provider.signIns += listOf<suspend () -> TicketSignIn>({ provider.serverSession = "sess_new"; TicketSignIn.Failed(connectionFailure = true, status = null) }, { TicketSignIn.Failed(connectionFailure = false, status = 422) })

            assertEquals(SessionSwap.SWAPPED, swapper(provider).swap(held, "sess_old", "sit_1"))
            assertEquals("sess_new", provider.session)
        }

    @Test
    fun `a sign-in that wants more than the ticket is not tried again`() =
        runTest {
            val provider = Provider()
            provider.signIns += { TicketSignIn.NotComplete }

            assertEquals(SessionSwap.SIGNED_OUT, swapper(provider).swap(held, "sess_old", "sit_1"))
            assertEquals(1, provider.calls.count { it.startsWith("ticket") })
        }

    @Test
    fun `a connection that stays down ends the swap within a minute, by what the device has`() =
        runTest {
            val provider = Provider()
            repeat(20) { provider.signIns += { TicketSignIn.Failed(connectionFailure = true, status = null) } }

            assertEquals(SessionSwap.SIGNED_OUT, swapper(provider).swap(held, "sess_old", "sit_1"))
            assertEquals(true, currentTime <= SessionSwapper.SWAP_LIMIT_MILLIS)
        }

    @Test
    fun `Clerk that never answers holds the app's requests for a minute at most`() =
        runTest {
            val provider = Provider()
            provider.signIns += { awaitCancellation() }

            assertEquals(SessionSwap.SIGNED_OUT, swapper(provider).swap(held, "sess_old", "sit_1"))
            assertEquals(SessionSwapper.SWAP_LIMIT_MILLIS, currentTime)
        }

    @Test
    fun `a failure no one expected ends the swap by the client as Clerk's servers have it`() =
        runTest {
            val provider = Provider()
            provider.serverSession = "sess_old"
            provider.removal = { throw IllegalStateException("Clerk broke") }

            assertEquals(SessionSwap.KEPT, swapper(provider).swap(held, "sess_old", "sit_1"))
            assertEquals(listOf("remove sess_old", "refresh"), provider.calls)
        }
}
