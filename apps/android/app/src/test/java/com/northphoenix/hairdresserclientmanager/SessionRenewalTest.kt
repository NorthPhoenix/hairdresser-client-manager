package com.northphoenix.hairdresserclientmanager

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.northphoenix.hairdresserclientmanager.auth.AuthGateway
import com.northphoenix.hairdresserclientmanager.auth.AuthState
import com.northphoenix.hairdresserclientmanager.auth.SessionInfo
import com.northphoenix.hairdresserclientmanager.auth.SessionRenewal
import com.northphoenix.hairdresserclientmanager.auth.SessionSwap
import com.northphoenix.hairdresserclientmanager.auth.TICKET_PATIENCE_MILLIS
import com.northphoenix.hairdresserclientmanager.auth.stateDuringSwap
import com.northphoenix.hairdresserclientmanager.auth.ticketRetryDelay
import com.northphoenix.hairdresserclientmanager.data.ApiException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SessionRenewalTest {
    private val hour = 60 * 60 * 1000L
    private val now = 1_800_000_000_000L
    private val signedIn = AuthState.SignedIn(userId = "user_1", email = "stylist@example.com")

    /** A gateway signed in with [session], whose swaps end in [swap] and are recorded. */
    private class Gateway(var session: SessionInfo?, var swap: SessionSwap = SessionSwap.SWAPPED) : AuthGateway {
        val swaps = mutableListOf<Pair<String, String>>()
        override val state: StateFlow<AuthState> = MutableStateFlow(AuthState.SignedIn("user_1", "stylist@example.com"))

        override suspend fun token(fresh: Boolean): String = "token"

        override suspend fun signOut() {}

        override fun session(): SessionInfo? = session

        override suspend fun swapSession(oldSessionId: String, ticket: String): SessionSwap {
            swaps += oldSessionId to ticket
            return swap
        }

        @Composable
        override fun SignInContent(modifier: Modifier) {}
    }

    private fun TestScope.renewal(gateway: Gateway, ticket: suspend (clientId: String) -> String?) = SessionRenewal(gateway, ticket, this, renewAfterMillis = 24 * hour, now = { now })

    private fun sessionOf(ageHours: Long, id: String = "sess_1", clientId: String? = "client_1") = SessionInfo(id, now - ageHours * hour, clientId)

    @Test
    fun `a session a day old is traded for a new one with the server's ticket`() =
        runTest {
            val gateway = Gateway(sessionOf(24))
            val asked = mutableListOf<String>()
            val renewal = renewal(gateway) { clientId -> asked += clientId; "sit_1" }

            assertNotNull(renewal.renewIfDue())
            advanceUntilIdle()

            // For the session on this device's client.
            assertEquals(listOf("client_1"), asked)
            assertEquals(listOf("sess_1" to "sit_1"), gateway.swaps)
            assertEquals(SessionRenewal.Outcome.RENEWED, renewal.lastOutcome)
        }

    @Test
    fun `a session younger than a day is left as it is, without asking the server`() =
        runTest {
            val gateway = Gateway(sessionOf(23))
            var asked = 0

            assertNull(renewal(gateway) { asked++; "sit_1" }.renewIfDue())
            advanceUntilIdle()

            assertEquals(0, asked)
            assertEquals(emptyList<Pair<String, String>>(), gateway.swaps)
        }

    @Test
    fun `nothing is renewed without a session, as with the dev sign-in or nobody signed in`() =
        runTest {
            var asked = 0

            assertNull(renewal(Gateway(session = null)) { asked++; "sit_1" }.renewIfDue())
            assertEquals(0, asked)
        }

    @Test
    fun `nothing is asked while Clerk has not said which client the session is on`() =
        runTest {
            var asked = 0

            assertNull(renewal(Gateway(sessionOf(30, clientId = null))) { asked++; "sit_1" }.renewIfDue())
            advanceUntilIdle()
            assertEquals(0, asked)
        }

    @Test
    fun `a session the server would not renew is not asked about again, a new one is`() =
        runTest {
            val gateway = Gateway(sessionOf(30))
            var asked = 0
            val renewal = renewal(gateway) { asked++; null }

            renewal.renewIfDue()
            advanceUntilIdle()
            assertEquals(SessionRenewal.Outcome.REFUSED, renewal.lastOutcome)
            assertNull(renewal.renewIfDue())
            advanceUntilIdle()

            assertEquals(1, asked)
            assertEquals(emptyList<Pair<String, String>>(), gateway.swaps)

            // Signed in again meanwhile, say: another session, asked about once more.
            gateway.session = sessionOf(30, id = "sess_2")
            assertNotNull(renewal.renewIfDue())
            advanceUntilIdle()
            assertEquals(2, asked)
        }

    @Test
    fun `a request for the ticket that fails leaves the session, and the next start or return asks again`() =
        runTest {
            val gateway = Gateway(sessionOf(30))
            var asked = 0
            val renewal = renewal(gateway) { asked++; throw ApiException("No connection.", isNetwork = true) }

            renewal.renewIfDue()
            advanceUntilIdle()
            assertEquals(SessionRenewal.Outcome.NOT_ASKED, renewal.lastOutcome)
            assertNotNull(renewal.renewIfDue())
            advanceUntilIdle()

            assertEquals(2, asked)
            assertEquals(emptyList<Pair<String, String>>(), gateway.swaps)
        }

    @Test
    fun `one renewal at a time, also when a start and a return come close together`() =
        runTest {
            val gateway = Gateway(sessionOf(30))
            val answer = CompletableDeferred<String?>()
            var asked = 0
            val renewal = renewal(gateway) { asked++; answer.await() }

            assertNotNull(renewal.renewIfDue())
            runCurrent()
            assertNull(renewal.renewIfDue())

            answer.complete("sit_1")
            advanceUntilIdle()

            assertEquals(1, asked)
            assertEquals(listOf("sess_1" to "sit_1"), gateway.swaps)
        }

    @Test
    fun `a swap that kept the old session is tried again at the next start or return`() =
        runTest {
            val gateway = Gateway(sessionOf(30), swap = SessionSwap.KEPT)
            val renewal = renewal(gateway) { "sit_1" }

            renewal.renewIfDue()
            advanceUntilIdle()
            assertEquals(SessionRenewal.Outcome.KEPT, renewal.lastOutcome)
            assertNotNull(renewal.renewIfDue())
            advanceUntilIdle()

            assertEquals(2, gateway.swaps.size)
        }

    @Test
    fun `a swap that ends signed out says so, and with no session left nothing more is asked`() =
        runTest {
            val gateway = Gateway(sessionOf(30), swap = SessionSwap.SIGNED_OUT)
            var asked = 0
            val renewal = renewal(gateway) { asked++; "sit_1" }

            renewal.renewIfDue()
            advanceUntilIdle()
            assertEquals(SessionRenewal.Outcome.SIGNED_OUT, renewal.lastOutcome)

            gateway.session = null
            assertNull(renewal.renewIfDue())
            assertEquals(1, asked)
        }

    @Test
    fun `while a session is swapped the app stays signed in, and then shows what the provider has`() {
        // Clerk has no session for a moment between ending the old one and starting the new one.
        assertEquals(signedIn, stateDuringSwap(AuthState.SignedOut, held = signedIn))
        assertEquals(signedIn, stateDuringSwap(AuthState.Loading, held = signedIn))
        // The new session is signed in: its own state, the same account.
        assertEquals(signedIn, stateDuringSwap(signedIn.copy(), held = signedIn))
        // No swap under way: whatever the provider says, a sign-out too.
        assertEquals(AuthState.SignedOut, stateDuringSwap(AuthState.SignedOut, held = null))
        assertEquals(signedIn, stateDuringSwap(signedIn, held = null))
    }

    @Test
    fun `a ticket that may not have reached Clerk is tried again, sooner and then less often, within its patience`() {
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L, 8_000L), (0..4).map { ticketRetryDelay(it, elapsedMillis = 0, connectionFailure = true, status = null) })
        // Clerk could not take it just then.
        assertEquals(1_000L, ticketRetryDelay(0, elapsedMillis = 0, connectionFailure = false, status = 429))
        assertEquals(2_000L, ticketRetryDelay(1, elapsedMillis = 0, connectionFailure = false, status = 503))
        // Not past the patience, which leaves most of the ticket's 5 minutes.
        assertEquals(8_000L, ticketRetryDelay(5, elapsedMillis = TICKET_PATIENCE_MILLIS - 8_000, connectionFailure = true, status = null))
        assertNull(ticketRetryDelay(5, elapsedMillis = TICKET_PATIENCE_MILLIS - 7_999, connectionFailure = true, status = null))
    }

    @Test
    fun `a ticket Clerk refused, or a sign-in that wants more than it, is not tried again`() {
        // Used or run out.
        assertNull(ticketRetryDelay(0, elapsedMillis = 0, connectionFailure = false, status = 400))
        assertNull(ticketRetryDelay(0, elapsedMillis = 0, connectionFailure = false, status = 422))
        // A sign-in that answered and is not complete: no failure at all.
        assertNull(ticketRetryDelay(0, elapsedMillis = 0, connectionFailure = false, status = null))
    }
}
