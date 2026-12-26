package com.northphoenix.hairdresserclientmanager

import com.northphoenix.hairdresserclientmanager.auth.askingAgainWhenDropped
import com.northphoenix.hairdresserclientmanager.data.ApiException
import com.northphoenix.hairdresserclientmanager.data.SignInTokens
import com.northphoenix.hairdresserclientmanager.data.TokenNote
import com.northphoenix.hairdresserclientmanager.data.TokenUnavailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// The fake clock of the token waits is the test's scheduler.
@OptIn(ExperimentalCoroutinesApi::class)
class SignInTokensTest {
    private val refusal = ApiException("Authentication required.", code = "UNAUTHORIZED")

    /** A server that refuses every token in [refused] and no token at all, and answers with the token otherwise. */
    private fun server(vararg refused: String): suspend (String?) -> String = { token ->
        if (token == null || token in refused) throw refusal
        "answered with $token"
    }

    @Test
    fun `a refusal after a new token was issued asks for another one`() = runTest {
        var kept: String? = null
        var issued = 0
        val tokens = SignInTokens { fresh -> if (fresh) "token-${++issued}" else kept }

        assertEquals("answered with token-1", tokens.sending(server()))

        // The provider now keeps that one, and the server refuses it later on (it ran out, say).
        kept = "token-1"
        assertEquals("answered with token-2", tokens.sending(server("token-1")))
        assertEquals(2, issued)
    }

    @Test
    fun `a request refused with the token another one was just given asks for a new one`() = runTest {
        var kept: String? = null
        var keptAsked = 0
        var issued = 0
        val keptLate = CompletableDeferred<Unit>()
        val tokens = SignInTokens { fresh ->
            when {
                fresh -> "token-${++issued}"
                // The first request is slow to get the kept token: by then another one has had a new token issued.
                keptAsked++ == 0 -> {
                    keptLate.await()
                    kept
                }
                else -> kept
            }
        }

        val slow = async { tokens.sending(server("token-1")) }
        runCurrent()
        assertEquals("answered with token-1", tokens.sending(server()))

        kept = "token-1"
        keptLate.complete(Unit)

        // Sent with token-1 and refused: not sent again with it.
        assertEquals("answered with token-2", slow.await())
        assertEquals(2, issued)
    }

    @Test
    fun `with nobody signed in, a kept token the provider fails to give is sent as none, and then a new one`() = runTest {
        val sent = mutableListOf<String?>()
        val tokens = SignInTokens { fresh ->
            if (fresh) "token-2" else throw ApiException("The sign-in provider dropped the token request.", code = "TOKEN_REQUEST_DROPPED")
        }

        assertEquals("answered with token-2", tokens.sending { token -> sent += token; server()(token) })
        assertEquals(listOf(null, "token-2"), sent)
    }

    @Test
    fun `a request whose kept token is missing while signed in asks for a new one before it goes out`() = runTest {
        val sent = mutableListOf<String?>()
        var freshAsked = 0
        val tokens = SignInTokens(account = { "user-a" }) { fresh ->
            if (fresh) "token-${++freshAsked}" else throw ApiException("The sign-in provider dropped the token request.", code = "TOKEN_REQUEST_DROPPED")
        }

        assertEquals("answered with token-1", tokens.sending { token -> sent += token; server()(token) })
        assertEquals(listOf<String?>("token-1"), sent)
        assertEquals(1, freshAsked)
    }

    @Test
    fun `a new token asked for before the request went out and then refused is followed by another one`() = runTest {
        val sent = mutableListOf<String?>()
        var freshAsked = 0
        val tokens = SignInTokens(account = { "user-a" }) { fresh -> if (fresh) "token-${++freshAsked}" else null }

        assertEquals("answered with token-2", tokens.sending { token -> sent += token; server("token-1")(token) })
        assertEquals(listOf("token-1", "token-2"), sent)
        assertEquals(2, freshAsked)
    }

    @Test
    fun `an account that changed while the kept token was asked for gets no new token for the request`() = runTest {
        var account: String? = "user-a"
        var freshAsked = 0
        val sent = mutableListOf<String?>()
        val tokens = SignInTokens(account = { account }) { fresh ->
            if (fresh) {
                freshAsked++
                "token-of-$account"
            } else {
                // While the kept token is asked for.
                account = "user-b"
                null
            }
        }

        val refused = runCatching { tokens.sending { token -> sent += token; server()(token) } }

        assertEquals(refusal, refused.exceptionOrNull())
        assertEquals(listOf<String?>(null), sent)
        assertEquals(0, freshAsked)
    }

    @Test
    fun `requests whose kept token is missing at the same moment share one new token`() = runTest {
        val sent = mutableListOf<String?>()
        var freshAsked = 0
        val answer = CompletableDeferred<String?>()
        val tokens = SignInTokens(account = { "user-a" }) { fresh ->
            if (fresh) {
                freshAsked++
                answer.await()
            } else {
                null
            }
        }

        val requests = List(3) { async { tokens.sending { token -> sent += token; server()(token) } } }
        runCurrent()
        answer.complete("token-1")

        requests.forEach { assertEquals("answered with token-1", it.await()) }
        assertEquals(List(3) { "token-1" }, sent)
        assertEquals(1, freshAsked)
    }

    @Test
    fun `with no new token before it goes out, a request refused without one asks once more`() = runTest {
        val sent = mutableListOf<String?>()
        var freshAsked = 0
        val firstAnswer = CompletableDeferred<String?>()
        val tokens = SignInTokens(account = { "user-a" }) { fresh ->
            when {
                !fresh -> null
                freshAsked++ == 0 -> firstAnswer.await()
                else -> "token-$freshAsked"
            }
        }

        val requests = List(3) { async { tokens.sending { token -> sent += token; server()(token) } } }
        runCurrent()
        // The provider's servers do not answer at first, and do by the time the refusals come back.
        firstAnswer.complete(null)

        requests.forEach { assertEquals("answered with token-2", it.await()) }
        assertEquals(List(3) { null }, sent.take(3))
        assertEquals(List(3) { "token-2" }, sent.drop(3))
        assertEquals(2, freshAsked)
    }

    @Test
    fun `a new token asked for before the request goes out is not used after a sign-out or another sign-in`() = runTest {
        listOf(null, "user-b").forEach { signedInMeanwhile ->
            var account: String? = "user-a"
            var freshAsked = 0
            val sent = mutableListOf<String?>()
            val tokens = SignInTokens(account = { account }) { fresh ->
                if (fresh) {
                    freshAsked++
                    // While the new token is on its way.
                    account = signedInMeanwhile
                    "token-of-user-a"
                } else {
                    null
                }
            }

            val refused = runCatching { tokens.sending { token -> sent += token; server()(token) } }

            assertEquals(refusal, refused.exceptionOrNull())
            assertEquals(listOf<String?>(null), sent)
            // Nor is another one asked for after the refusal.
            assertEquals(1, freshAsked)
        }
    }

    @Test
    fun `requests waiting behind a cancelled one for a new token before they go out ask for it themselves`() = runTest {
        var freshAsked = 0
        val sent = mutableListOf<String?>()
        val tokens = SignInTokens(account = { "user-a" }) { fresh ->
            if (fresh && freshAsked++ == 0) awaitCancellation()
            if (fresh) "token-$freshAsked" else null
        }

        val first = launch { tokens.sending { token -> sent += token; server()(token) } }
        runCurrent()
        val second = async { tokens.sending { token -> sent += token; server()(token) } }
        runCurrent()
        first.cancel()

        assertEquals("answered with token-2", second.await())
        assertEquals(listOf<String?>("token-2"), sent)
        assertEquals(2, freshAsked)
    }

    @Test
    fun `a request refused with an old kept token and one with no kept token at the same moment share one new token`() = runTest {
        var keptAsked = 0
        var freshAsked = 0
        val answer = CompletableDeferred<String>()
        val sent = mutableListOf<String?>()
        val tokens = SignInTokens(account = { "user-a" }) { fresh ->
            when {
                fresh -> {
                    freshAsked++
                    answer.await()
                }
                // The first request gets the kept token, which has run out; the second gets none.
                keptAsked++ == 0 -> "kept-token"
                else -> null
            }
        }

        val requests = List(2) { async { tokens.sending { token -> sent += token; server("kept-token")(token) } } }
        runCurrent()
        answer.complete("token-1")

        requests.forEach { assertEquals("answered with token-1", it.await()) }
        assertEquals(listOf("kept-token", "token-1", "token-1"), sent)
        assertEquals(1, freshAsked)
    }

    @Test
    fun `with nobody signed in, a missing kept token goes out as none without asking for a new one first`() = runTest {
        val steps = mutableListOf<String>()
        val tokens = SignInTokens { fresh ->
            steps += if (fresh) "asked for a new token" else "asked for the kept token"
            null
        }

        val refused = runCatching { tokens.sending { token -> steps += "sent with $token"; server()(token) } }

        assertEquals(refusal, refused.exceptionOrNull())
        assertEquals(listOf("asked for the kept token", "sent with null", "asked for a new token"), steps)
    }

    @Test
    fun `a request refused after a sign-out or another sign-in is not sent again`() = runTest {
        listOf(null, "user-b").forEach { signedInMeanwhile ->
            var account: String? = "user-a"
            var freshAsked = 0
            val sent = mutableListOf<String?>()
            // The kept token has run out: the server refuses it.
            val tokens = SignInTokens(account = { account }) { fresh -> if (fresh) "token-of-$account".also { freshAsked++ } else "kept-of-user-a" }

            val refused = runCatching {
                tokens.sending { token ->
                    sent += token
                    // While the request is on its way.
                    account = signedInMeanwhile
                    server("kept-of-user-a")(token)
                }
            }

            assertEquals(refusal, refused.exceptionOrNull())
            assertEquals(listOf<String?>("kept-of-user-a"), sent)
            assertEquals(0, freshAsked)
        }
    }

    @Test
    fun `a request refused while signed in is not sent again after a sign-out or another sign-in while the new token comes`() = runTest {
        listOf(null, "user-b").forEach { signedInMeanwhile ->
            var account: String? = "user-a"
            val sent = mutableListOf<String?>()
            val tokens = SignInTokens(account = { account }) { fresh ->
                if (fresh) {
                    // While the new token is on its way.
                    account = signedInMeanwhile
                    "token-of-user-a"
                } else {
                    "kept-of-user-a"
                }
            }

            val refused = runCatching { tokens.sending { token -> sent += token; server("kept-of-user-a")(token) } }

            assertEquals(refusal, refused.exceptionOrNull())
            assertEquals(listOf<String?>("kept-of-user-a"), sent)
        }
    }

    @Test
    fun `a new token asked for one account is not shared with a request of the next one`() = runTest {
        var account: String? = "user-a"
        var freshAsked = 0
        val answer = CompletableDeferred<Unit>()
        val sent = mutableListOf<String?>()
        val tokens = SignInTokens(account = { account }) { fresh ->
            when {
                !fresh -> null
                freshAsked++ == 0 -> {
                    answer.await()
                    "token-of-user-a"
                }
                else -> "token-of-$account"
            }
        }

        val ofUserA = async { runCatching { tokens.sending { token -> sent += token; server()(token) } } }
        runCurrent()
        // The Stylist signs out and someone else signs in while user-a's new token is on its way.
        account = "user-b"
        val ofUserB = async { tokens.sending { token -> sent += token; server()(token) } }
        runCurrent()
        answer.complete(Unit)

        assertEquals(refusal, ofUserA.await().exceptionOrNull())
        assertEquals("answered with token-of-user-b", ofUserB.await())
        assertEquals(listOf(null, "token-of-user-b"), sent)
    }

    @Test
    fun `a provider that gives the same token again has none newer, and the refusal stands`() = runTest {
        var sent = 0
        val tokens = SignInTokens { "token-1" }

        val refused = runCatching { tokens.sending { token -> sent++; server("token-1")(token) } }

        assertEquals(refusal, refused.exceptionOrNull())
        assertEquals(1, sent)
    }

    @Test
    fun `requests that waited behind a cancelled one ask for a new token themselves`() = runTest {
        var freshAsked = 0
        val tokens = SignInTokens { fresh ->
            if (fresh && freshAsked++ == 0) awaitCancellation()
            if (fresh) "token-1" else null
        }

        val first = launch { tokens.sending(server()) }
        runCurrent()
        val second = async { tokens.sending(server()) }
        runCurrent()
        first.cancel()

        assertEquals("answered with token-1", second.await())
        assertEquals(2, freshAsked)
    }

    @Test
    fun `requests refused while a new token was asked for share what it got, also nothing`() = runTest {
        var freshAsked = 0
        val answer = CompletableDeferred<String?>()
        val tokens = SignInTokens { fresh ->
            if (fresh) {
                freshAsked++
                answer.await()
            } else {
                null
            }
        }

        val requests = List(3) { async { runCatching { tokens.sending(server()) } } }
        runCurrent()
        // The provider's servers did not answer.
        answer.complete(null)

        requests.forEach { assertEquals(refusal, it.await().exceptionOrNull()) }
        assertEquals(1, freshAsked)
    }

    @Test
    fun `a kept token that comes within the wait goes out without asking for a new one`() = runTest {
        var freshAsked = 0
        val sent = mutableListOf<String?>()
        val tokens = SignInTokens(account = { "user-a" }, now = { testScheduler.currentTime }) { fresh ->
            if (fresh) {
                freshAsked++
                "token-1"
            } else {
                delay(SignInTokens.KEPT_PATIENCE_MS - 1)
                "kept-token"
            }
        }

        assertEquals(listOf<String?>(null), notesOf(tokens) { token -> sent += token; server()(token) })
        assertEquals(listOf<String?>("kept-token"), sent)
        assertEquals(0, freshAsked)
    }

    @Test
    fun `a kept token slow to come gets a new one asked for alongside, and the request goes with the new one when it comes first`() = runTest {
        var keptDropped = false
        val sent = mutableListOf<Pair<Long, String?>>()
        val tokens = SignInTokens(account = { "user-a" }, now = { testScheduler.currentTime }) { fresh ->
            if (fresh) {
                delay(200)
                "token-1"
            } else {
                // Clerk drops its shared fetch as the app comes back to the front.
                delay(450)
                keptDropped = true
                throw ApiException("The sign-in provider dropped the token request.", code = "TOKEN_REQUEST_DROPPED")
            }
        }

        val notes = notesOf(tokens) { token -> sent += testScheduler.currentTime to token; server()(token) }

        assertEquals(listOf("kept=slow;kept_ms=300;fresh=ok;fresh_ms=200"), notes)
        // Out at 100 + 200 ms, not at 450 + 200.
        assertEquals(listOf<Pair<Long, String?>>(300L to "token-1"), sent)
        // The kept token was not waited for any longer.
        advanceUntilIdle()
        assertEquals(false, keptDropped)
    }

    @Test
    fun `a kept token that comes after the wait but before the new one is the one the request carries`() = runTest {
        var freshCame = false
        val sent = mutableListOf<Pair<Long, String?>>()
        val tokens = SignInTokens(account = { "user-a" }, now = { testScheduler.currentTime }) { fresh ->
            if (fresh) {
                delay(400)
                freshCame = true
                "token-1"
            } else {
                delay(250)
                "kept-token"
            }
        }

        val notes = notesOf(tokens) { token -> sent += testScheduler.currentTime to token; server()(token) }

        assertEquals(listOf("kept=late;kept_ms=250;fresh=unused;fresh_ms=150"), notes)
        assertEquals(listOf<Pair<Long, String?>>(250L to "kept-token"), sent)
        // The new token was not waited for any longer.
        advanceUntilIdle()
        assertEquals(false, freshCame)
    }

    @Test
    fun `a slow kept token that comes without one leaves the request waiting for the new one`() = runTest {
        val tokens = SignInTokens(account = { "user-a" }, now = { testScheduler.currentTime }) { fresh ->
            if (fresh) {
                delay(500)
                "token-1"
            } else {
                delay(200)
                throw ApiException("The sign-in provider dropped the token request.", code = "TOKEN_REQUEST_DROPPED")
            }
        }

        assertEquals(listOf("kept=dropped;kept_ms=200;fresh=ok;fresh_ms=500"), notesOf(tokens))
    }

    @Test
    fun `a new token asked for alongside that comes without one leaves the request waiting for the slow kept one`() = runTest {
        val sent = mutableListOf<String?>()
        val tokens = SignInTokens(account = { "user-a" }, now = { testScheduler.currentTime }) { fresh ->
            if (fresh) {
                delay(50)
                throw TokenUnavailable(TokenNote.FAILED)
            } else {
                delay(300)
                "kept-token"
            }
        }

        assertEquals(listOf("kept=late;kept_ms=300;fresh=failed;fresh_ms=50"), notesOf(tokens) { token -> sent += token; server()(token) })
        assertEquals(listOf<String?>("kept-token"), sent)
    }

    @Test
    fun `when neither a slow kept token nor the new one comes, the request goes without one and says why for each`() = runTest {
        val sent = mutableListOf<String?>()
        var freshAsked = 0
        val tokens = SignInTokens(account = { "user-a" }, now = { testScheduler.currentTime }) { fresh ->
            if (fresh) {
                freshAsked++
                delay(300)
                null
            } else {
                delay(12_000)
                throw TokenUnavailable(TokenNote.FAILED)
            }
        }

        val refused = runCatching { tokens.sendingWithNote { token, note -> sent += "$token $note"; server()(token) } }

        assertEquals(refusal, refused.exceptionOrNull())
        // Out after the kept token's 12 s, not 12 s and then the new one's wait.
        assertEquals(listOf("null kept=failed;kept_ms=12000;fresh=none;fresh_ms=300"), sent)
        // Once alongside, and once more after the refusal, as for a request whose kept token failed at once.
        assertEquals(2, freshAsked)
    }

    @Test
    fun `with nobody signed in, a slow kept token is waited for without asking for a new one`() = runTest {
        var freshAsked = 0
        val tokens = SignInTokens(now = { testScheduler.currentTime }) { fresh ->
            if (fresh) {
                freshAsked++
                "token-1"
            } else {
                delay(1_000)
                "kept-token"
            }
        }

        assertEquals("answered with kept-token", tokens.sending(server()))
        assertEquals(0, freshAsked)
    }

    @Test
    fun `requests whose kept token is slow at the same moment share one new token`() = runTest {
        var freshAsked = 0
        val sent = mutableListOf<String?>()
        val tokens = SignInTokens(account = { "user-a" }) { fresh ->
            if (fresh) {
                freshAsked++
                delay(200)
                "token-1"
            } else {
                awaitCancellation()
            }
        }

        val requests = List(3) { async { tokens.sending { token -> sent += token; server()(token) } } }

        requests.forEach { assertEquals("answered with token-1", it.await()) }
        assertEquals(List(3) { "token-1" }, sent)
        assertEquals(1, freshAsked)
    }

    @Test
    fun `a late kept token that the server refuses is followed by a new one, though the one asked for alongside was not waited for`() = runTest {
        var freshAsked = 0
        val sent = mutableListOf<String?>()
        val tokens = SignInTokens(account = { "user-a" }, now = { testScheduler.currentTime }) { fresh ->
            when {
                !fresh -> {
                    delay(250)
                    "kept-token"
                }
                freshAsked++ == 0 -> {
                    delay(400)
                    "token-1"
                }
                else -> "token-2"
            }
        }

        val notes = notesOf(tokens) { token -> sent += token; server("kept-token")(token) }

        assertEquals(listOf("kept=late;kept_ms=250;fresh=unused;fresh_ms=150", "kept=late;kept_ms=250;fresh=unused;fresh_ms=150;retry_ms=0"), notes)
        assertEquals(listOf("kept-token", "token-2"), sent)
        assertEquals(2, freshAsked)
    }

    @Test
    fun `a new token asked for alongside a slow kept one is not used after another sign-in`() = runTest {
        var account: String? = "user-a"
        val sent = mutableListOf<String?>()
        val tokens = SignInTokens(account = { account }, now = { testScheduler.currentTime }) { fresh ->
            if (fresh) {
                delay(50)
                // While the new token is on its way.
                account = "user-b"
                "token-of-user-a"
            } else {
                delay(1_000)
                null
            }
        }

        val refused = runCatching { tokens.sendingWithNote { token, note -> sent += "$token $note"; server()(token) } }

        assertEquals(refusal, refused.exceptionOrNull())
        assertEquals(listOf("null kept=none;kept_ms=1000;fresh=account_changed;fresh_ms=50"), sent)
    }

    /**
     * The kept token as Clerk gives it: from memory when it has one, else from one fetch shared by
     * everyone asking at the same moment, which everyone waiting on is dropped from when the one who
     * began it is cancelled; asked through `askingAgainWhenDropped`, as `ClerkAuthGateway` does.
     */
    private class FakeClerk(private val fetchMs: Long, private val freshMs: Long) {
        var kept: String? = null
        var fetches = 0
        var freshAsked = 0
        private var shared: CompletableDeferred<String?>? = null

        suspend fun token(fresh: Boolean): String? =
            askingAgainWhenDropped {
                if (fresh) {
                    freshAsked++
                    delay(freshMs)
                    "token-$freshAsked".also { kept = it }
                } else {
                    kept ?: shared?.await() ?: fetch()
                }
            }

        private suspend fun fetch(): String? {
            val fetch = CompletableDeferred<String?>().also { shared = it }

            return try {
                fetches++
                delay(fetchMs)
                "fetched-$fetches".also {
                    kept = it
                    fetch.complete(it)
                }
            } catch (cancelled: CancellationException) {
                fetch.cancel(cancelled)
                throw cancelled
            } finally {
                if (shared === fetch) shared = null
            }
        }
    }

    @Test
    fun `requests waiting on a kept token fetch that a request with a new token cancels go out with the new token`() = runTest {
        val clerk = FakeClerk(fetchMs = 450, freshMs = 200)
        val tokens = SignInTokens(account = { "user-a" }, now = { testScheduler.currentTime }, provider = clerk::token)
        val sent = mutableListOf<Pair<Long, String?>>()
        val notes = mutableListOf<String?>()

        // The first request begins Clerk's fetch of the kept token, and the others wait on it.
        val requests = List(3) {
            async { tokens.sendingWithNote { token, note -> sent += testScheduler.currentTime to token; notes += note; server()(token) } }
        }

        requests.forEach { assertEquals("answered with token-1", it.await()) }
        assertEquals(List(3) { 300L to "token-1" }, sent)
        // The first had the new token first; the others, dropped from its fetch, either that or the new token kept by Clerk.
        assertEquals("kept=slow;kept_ms=300;fresh=ok;fresh_ms=200", notes.first())
        notes.drop(1).forEach { note ->
            assertTrue(note, note.orEmpty().matches(Regex("""kept=(slow|late);kept_ms=300;fresh=(ok|unused);fresh_ms=200""")))
        }
        assertEquals(1, clerk.freshAsked)
        // The fetch was cancelled with the request that began it, and none was begun again.
        assertEquals(1, clerk.fetches)
    }

    @Test
    fun `a request cancelled while it waits for a slow kept token and a new one leaves the next request free to ask`() = runTest {
        var freshAsked = 0
        val tokens = SignInTokens(account = { "user-a" }) { fresh ->
            when {
                !fresh -> awaitCancellation()
                freshAsked++ == 0 -> awaitCancellation()
                else -> "token-$freshAsked"
            }
        }

        val first = launch { tokens.sending(server()) }
        delay(150)
        first.cancel()
        first.join()

        assertEquals("answered with token-2", tokens.sending(server()))
        assertEquals(2, freshAsked)
    }

    @Test
    fun `a sign-out while the kept token is slow leaves the request waiting for it without asking for a new one`() = runTest {
        var account: String? = "user-a"
        var freshAsked = 0
        val tokens = SignInTokens(account = { account }) { fresh ->
            if (fresh) {
                freshAsked++
                "token-1"
            } else {
                delay(500)
                "kept-token"
            }
        }

        launch {
            delay(50)
            account = null
        }

        assertEquals("answered with kept-token", tokens.sending(server()))
        assertEquals(0, freshAsked)
    }

    /** The notes [tokens] gave the requests that [sending] sent, in order: one for each time it went out. */
    private suspend fun notesOf(tokens: SignInTokens, answer: suspend (token: String?) -> String = server()): List<String?> {
        val notes = mutableListOf<String?>()
        runCatching { tokens.sendingWithNote { token, note -> notes += note; answer(token) } }
        return notes
    }

    @Test
    fun `a request with the token the provider keeps tells the server nothing about it`() = runTest {
        val tokens = SignInTokens(account = { "user-a" }, now = { testScheduler.currentTime }) { fresh -> if (fresh) "token-2" else "token-1" }

        assertEquals(listOf<String?>(null), notesOf(tokens))
    }

    @Test
    fun `a request whose kept token was dropped says so, and how long it waited for each token`() = runTest {
        val tokens = SignInTokens(account = { "user-a" }, now = { testScheduler.currentTime }) { fresh ->
            if (fresh) {
                delay(150)
                "token-1"
            } else {
                delay(5)
                throw ApiException("The sign-in provider dropped the token request.", code = "TOKEN_REQUEST_DROPPED")
            }
        }

        assertEquals(listOf<String?>("kept=dropped;kept_ms=5;fresh=ok;fresh_ms=150"), notesOf(tokens))
    }

    @Test
    fun `a request that went out without a token says why, and the one sent again after the refusal also how long the new token took`() = runTest {
        var freshAsked = 0
        val tokens = SignInTokens(account = { "user-a" }, now = { testScheduler.currentTime }) { fresh ->
            when {
                !fresh -> throw TokenUnavailable(TokenNote.FAILED)
                freshAsked++ == 0 -> {
                    delay(20)
                    throw TokenUnavailable(TokenNote.NO_SESSION)
                }
                else -> {
                    delay(9_800)
                    "token-2"
                }
            }
        }

        assertEquals(
            listOf(
                "kept=failed;kept_ms=0;fresh=no_session;fresh_ms=20",
                "kept=failed;kept_ms=0;fresh=no_session;fresh_ms=20;retry_ms=9800",
            ),
            notesOf(tokens),
        )
    }

    @Test
    fun `a request refused with its kept token says how long the new one took when it goes again`() = runTest {
        val tokens = SignInTokens(account = { "user-a" }, now = { testScheduler.currentTime }) { fresh ->
            if (fresh) {
                delay(300)
                "token-2"
            } else {
                "token-1"
            }
        }

        assertEquals(listOf(null, "retry_ms=300"), notesOf(tokens, server("token-1")))
    }

    @Test
    fun `a request without a kept token says when no new one was asked for, or one came for another account`() = runTest {
        // Nobody signed in, and a provider without a kept token to give.
        val signedOut = SignInTokens(now = { testScheduler.currentTime }) { fresh -> if (fresh) "token-2" else null }
        assertEquals(listOf("kept=none;kept_ms=0;fresh=not_asked", "kept=none;kept_ms=0;fresh=not_asked;retry_ms=0"), notesOf(signedOut))

        // Another account signed in while the new token was on its way: the request goes without it.
        var account: String? = "user-a"
        val switched = SignInTokens(account = { account }, now = { testScheduler.currentTime }) { fresh ->
            if (fresh) {
                account = "user-b"
                "token-of-user-a"
            } else {
                null
            }
        }
        assertEquals(listOf<String?>("kept=none;kept_ms=0;fresh=account_changed;fresh_ms=0"), notesOf(switched))
    }

    @Test
    fun `requests that share a new token each say how long they waited for it`() = runTest {
        val answer = CompletableDeferred<String?>()
        val tokens = SignInTokens(account = { "user-a" }, now = { testScheduler.currentTime }) { fresh -> if (fresh) answer.await() else null }
        val notes = mutableListOf<String?>()

        val first = async { tokens.sendingWithNote { token, note -> notes += note; server()(token) } }
        runCurrent()
        delay(1_000)
        val second = async { tokens.sendingWithNote { token, note -> notes += note; server()(token) } }
        runCurrent()
        delay(500)
        answer.complete("token-1")

        assertEquals("answered with token-1", first.await())
        assertEquals("answered with token-1", second.await())
        assertEquals(listOf("kept=none;kept_ms=0;fresh=ok;fresh_ms=1500", "kept=none;kept_ms=0;fresh=ok;fresh_ms=500"), notes)
    }

    @Test
    fun `why a provider gave no token is said in words of the note`() {
        assertEquals("dropped", TokenNote.missingReason(ApiException("The sign-in provider dropped the token request.", code = "TOKEN_REQUEST_DROPPED")))
        assertEquals("no_session", TokenNote.missingReason(TokenUnavailable("no_session")))
        assertEquals("odd_reason_2", TokenNote.missingReason(TokenUnavailable("Odd Reason-2!")))
        assertEquals("failed", TokenNote.missingReason(TokenUnavailable("42")))
        assertEquals("failed", TokenNote.missingReason(IllegalStateException("No session.")))
        assertEquals("failed", TokenNote.missingReason(ApiException("Network request failed.", code = "NETWORK", isNetwork = true)))

        assertNull(TokenNote.word(""))
        assertNull(TokenNote.word("___"))
        assertNull(TokenNote.word("9abc"))
        assertEquals("a".repeat(40), TokenNote.word("a".repeat(60)))
        assertEquals("abc", TokenNote.word("abc" + "_".repeat(37) + "def"))
    }

    @Test
    fun `a note gives no wait below zero or beyond what the server reads`() {
        val note = TokenNote().apply {
            kept = "none"
            keptMs = -5
            retryMs = 99_999_999
        }

        assertEquals("kept=none;kept_ms=0;retry_ms=9999999", note.header())
        assertNull(TokenNote().header())
    }
}
