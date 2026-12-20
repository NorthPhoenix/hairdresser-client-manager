package com.northphoenix.hairdresserclientmanager.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The sign-in tokens that the app's requests to the server carry, from the sign-in provider
 * through [provider] (`fresh` asks it for a new one instead of the one it keeps). The app has one,
 * shared by its API client and its upload client.
 *
 * The token the provider keeps can be missing or out of date while the session is alive. When the
 * app opens after a long pause, the provider can fail to give it: Clerk shares one fetch of it
 * among everyone who asks at the same moment and drops them all when that fetch is cancelled or
 * fails, while a request for a new token is not shared. So a request that gets no kept token while
 * someone is signed in asks for a new one before it goes out, and one that the server refuses
 * for its sign-in is sent once more with a new token (see [sending]). The server refuses a
 * request without a valid token before it does any of it (`protectedProcedure`,
 * `authorizePhotoUpload`), so a change is not made twice. A second refusal, or no new token, is
 * the caller's to report (see `AppViewModel.report`), which asks the provider whether the
 * session has ended.
 *
 * A kept token that is still good comes from the provider's memory at once. One that does not
 * come within [keptPatienceMs] is being fetched over the network, and Clerk can drop that fetch:
 * as the app comes back to the front it refreshes its state and restarts its own token refresh,
 * which cancels the shared fetch it began on the return, dropping every request that waits on it
 * (some 0.2-0.7 s after the return, seen in the server logs on about one app open in seven). So a
 * request whose kept token has not come by then, while someone is signed in, also asks for a new
 * one alongside it, and goes out with whichever token comes first.
 *
 * Why a request went out without a token, or waited for a new one, happens on the phone, where
 * the server cannot see it: a request to the API says it in a [TokenNote] (see
 * [sendingWithNote]). A photo upload's request does not; the upload route would not read it.
 */
class SignInTokens(
    /**
     * Who is signed in now, null for nobody: a request without a kept token asks for a new one
     * first only while someone is, and a new token goes only to a request of whoever was signed in
     * when it was asked for and when it came.
     */
    private val account: () -> String? = { null },
    /** Milliseconds on a clock that only goes forward: how long a request waited for its token. */
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
    /** How long a request waits for the kept token before it also asks for a new one, in milliseconds. */
    private val keptPatienceMs: Long = KEPT_PATIENCE_MS,
    private val provider: suspend (fresh: Boolean) -> String?,
) {
    private val issuing = Mutex()

    // The last request for a new token: how many there have been, what it was given (null for nothing), and for whom. Written under [issuing].
    @Volatile
    private var issued = Issued(count = 0, token = null, missing = null, account = null)

    /**
     * Runs [send] with the token the provider keeps, and once more with a new one when the server
     * refuses it for its sign-in. When the provider fails to give the token it keeps (it can drop
     * the request as the app comes back to the front, see `askingAgainWhenDropped`) while someone
     * is signed in, a new one is asked for first, so the request does not go out without one only
     * to be refused; requests in the same position at the same moment share that new token. So
     * does a request whose kept token is slow to come, which goes with whichever comes first. With
     * nobody signed in, or no new token either, the request goes out without one.
     */
    suspend fun <T> sending(send: suspend (token: String?) -> T): T = sendingWithNote { token, _ -> send(token) }

    /**
     * As [sending], and [send] is also given what the request tells the server about how it came
     * by its token: the [TokenNote] as its header value, null when it carries the token the
     * provider kept, given at once. A request sent again after a refusal says it, and how long it
     * waited for the new token.
     */
    suspend fun <T> sendingWithNote(send: suspend (token: String?, note: String?) -> T): T {
        val seenAtStart = issued.count
        val sender = account()
        val note = TokenNote()
        val before = beforeSending(seenAtStart, sender, note)
        val token = before.token
        // A refusal from here on asks again, unless another request has asked since.
        val seen = before.seen

        return try {
            send(token, note.header())
        } catch (refused: ApiException) {
            if (!refused.isUnauthorized) {
                throw refused
            }

            // Signed out since, or someone else signed in: their token would make the change in their account.
            if (account() != sender) {
                throw refused
            }

            val retryAskedAt = now()
            // A provider that gives the same token again (the debug builds' dev sign-in does) has none newer.
            val fresh = issuedSince(seen, refusedToken = token, sender).token?.takeUnless { it == token }

            // Also while the new token was on its way.
            if (fresh == null || account() != sender) {
                throw refused
            }

            note.retryMs = now() - retryAskedAt
            send(fresh, note.header())
        }
    }

    /**
     * The token a request goes out with, null for none, as [sendingWithNote] says, and what
     * [Before.seen] says. [seen] is the count of new tokens asked for when the request began, and
     * [sender] who was signed in then; [note] is told what happened.
     */
    private suspend fun beforeSending(seen: Int, sender: String?, note: TokenNote): Before =
        coroutineScope {
            val keptAskedAt = now()
            val keptAsk = async { ask(fresh = false) }
            val kept = withTimeoutOrNull(keptPatienceMs) { keptAsk.await() }

            when {
                kept != null -> afterKept(kept, keptAskedAt, seen, sender, note)
                // Nobody to ask a new token for: the kept one is waited for, however long it takes.
                sender == null || account() != sender -> afterKept(keptAsk.await(), keptAskedAt, seen, sender, note)
                else -> alongside(keptAsk, keptAskedAt, seen, sender, note)
            }
        }

    /** The kept token came: the request goes with it, or asks for a new one when it is missing and someone is signed in. */
    private suspend fun afterKept(kept: Answer, keptAskedAt: Long, seen: Int, sender: String?, note: TokenNote): Before {
        if (kept.token != null) {
            return Before(kept.token, seen)
        }

        note.kept = kept.missing
        note.keptMs = now() - keptAskedAt

        // An account that changed while the kept token was asked for gets no new token for this request.
        if (sender == null || account() != sender) {
            note.fresh = TokenNote.NOT_ASKED
            return Before(null, seen)
        }

        val freshAskedAt = now()
        val latest = issuedSince(seen, refusedToken = null, sender)
        // Someone else signed in meanwhile: this request was meant for the account it began with.
        val token = latest.token?.takeIf { account() == sender }

        note.fresh = freshWord(latest, token)
        note.freshMs = now() - freshAskedAt
        return Before(token, latest.count)
    }

    /**
     * The kept token has not come within [keptPatienceMs]: a new one is asked for alongside it
     * (shared with the requests asking at the same moment, see [issuedSince]), and the request goes
     * with whichever token comes first; the other ask is cancelled. When the first one comes
     * without a token, the request waits for the other.
     *
     * A kept ask cancelled here can be the one that began the fetch Clerk shares: the requests
     * waiting on that fetch are then dropped from it, as when Clerk cancels it, and ask Clerk again
     * (`askingAgainWhenDropped`), which by then keeps the new token and gives it from memory. One
     * dropped already once gives up ([TokenNote.DROPPED]) and goes with the new token it shares.
     */
    private suspend fun CoroutineScope.alongside(keptAsk: Deferred<Answer>, keptAskedAt: Long, seen: Int, sender: String, note: TokenNote): Before {
        val freshAskedAt = now()
        val freshAsk = async { issuedSince(seen, refusedToken = null, sender) }
        var keptAnswer: Answer? = null
        var keptAt = 0L
        var freshAnswer: Issued? = null
        var freshAt = 0L

        while (true) {
            select {
                if (keptAnswer == null) keptAsk.onAwait { keptAnswer = it; keptAt = now() }
                if (freshAnswer == null) freshAsk.onAwait { freshAnswer = it; freshAt = now() }
            }

            val kept = keptAnswer
            val fresh = freshAnswer
            // Someone else signed in meanwhile: the new token was meant for the account the request began with.
            val freshToken = fresh?.token?.takeIf { account() == sender }

            when {
                kept?.token != null -> {
                    freshAsk.cancel()
                    note.kept = TokenNote.LATE
                    note.keptMs = keptAt - keptAskedAt
                    note.fresh = fresh?.let { freshWord(it, token = null) } ?: TokenNote.UNUSED
                    note.freshMs = (if (fresh != null) freshAt else keptAt) - freshAskedAt
                    return Before(kept.token, fresh?.count ?: seen)
                }
                fresh != null && freshToken != null -> {
                    keptAsk.cancel()
                    note.kept = kept?.missing ?: TokenNote.SLOW
                    note.keptMs = (if (kept != null) keptAt else freshAt) - keptAskedAt
                    note.fresh = TokenNote.OK
                    note.freshMs = freshAt - freshAskedAt
                    return Before(freshToken, fresh.count)
                }
                kept != null && fresh != null -> {
                    note.kept = kept.missing
                    note.keptMs = keptAt - keptAskedAt
                    note.fresh = freshWord(fresh, token = null)
                    note.freshMs = freshAt - freshAskedAt
                    return Before(null, fresh.count)
                }
            }
        }
    }

    /** What came of asking for the new token [latest], of which the request took [token]. */
    private fun freshWord(latest: Issued, token: String?): String =
        when {
            token != null -> TokenNote.OK
            latest.token != null -> TokenNote.ACCOUNT_CHANGED
            else -> latest.missing ?: TokenNote.NONE
        }

    /**
     * A new token for a request refused with [refusedToken] (null also for a request that has not
     * gone out yet), with a null token when the provider gave none. Requests asking at the same
     * moment (the app reloads its lists all at once) share one request for it: when a new token has
     * been asked for since [seen] for the same [sender], this one takes what that request got, also
     * nothing. It asks for another only when that token is the one it was refused with (the
     * provider already kept it when this request went out).
     */
    private suspend fun issuedSince(seen: Int, refusedToken: String?, sender: String?): Issued =
        issuing.withLock {
            val latest = issued

            if (latest.count != seen && latest.account == Account(sender) && (latest.token == null || latest.token != refusedToken)) {
                latest
            } else {
                val answer = ask(fresh = true)

                // After a sign-out or another sign-in on the way, the token is no one's to share.
                Issued(latest.count + 1, answer.token, answer.missing, Account(sender).takeIf { account() == sender }).also { issued = it }
            }
        }

    private suspend fun ask(fresh: Boolean): Answer =
        try {
            provider(fresh)?.let { Answer(it, missing = null) } ?: Answer(null, TokenNote.NONE)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Answer(null, TokenNote.missingReason(error))
        }

    /** What the provider gave: a token, or none and why ([TokenNote.kept] says which words). */
    private class Answer(val token: String?, val missing: String?)

    /**
     * The token a request goes out with, null for none, and [seen], the count of new tokens asked
     * for that a refusal of it compares with: one asked for since then is shared (see [issuedSince]).
     */
    private class Before(val token: String?, val seen: Int)

    /**
     * [account] is who asked for [token] and was still signed in when it came, null when that is
     * not known. [missing] is why there is no token.
     */
    private data class Issued(val count: Int, val token: String?, val missing: String?, val account: Account?)

    /** An account, [id] null for nobody signed in. */
    private data class Account(val id: String?)

    companion object {
        /**
         * How long a request waits for the kept token before it also asks for a new one: a kept
         * token that is still good comes from the provider's memory well within it, and Clerk drops
         * the fetch of one that is not 0.2-0.7 s after a return to the app.
         */
        const val KEPT_PATIENCE_MS = 100L
    }
}

/**
 * Thrown by a sign-in provider that gave no token, with [reason], one of the words of
 * [TokenNote.kept]: the server records it, so it is never what the provider said in its own words.
 */
class TokenUnavailable(val reason: String, cause: Throwable? = null) : Exception("The sign-in provider gave no token ($reason).", cause)

/**
 * What a request tells the server about how it came by its sign-in token, when it did not simply
 * carry the token the provider kept: the `X-App-Sign-In` header, which the server records with
 * the request (`auth.app_sign_in.*` in docs/observability.md). Pairs of `key=value` joined by
 * `;`, of words of lowercase letters, digits and `_`, and whole milliseconds: never a token, nor
 * anything the provider said in its own words. The server sees that a request came without a
 * token or was refused, but not why the phone had none, nor how long it waited for a new one.
 */
class TokenNote {
    /**
     * Why the provider gave no kept token: [NONE] (it had none to give), [DROPPED] (it dropped the
     * request twice, see `askingAgainWhenDropped`), [NO_SESSION] (it had no session on the phone),
     * [FAILED] (it failed and says no more), or another word of its [TokenUnavailable]. [SLOW] when
     * it had not answered by the time the new token asked for alongside it came (see
     * [SignInTokens.KEPT_PATIENCE_MS]), and [LATE] when it gave its token after that wait, which
     * the request carries. Null when it gave one at once.
     */
    var kept: String? = null

    /** How long the request waited for the kept token, when it got none at once. */
    var keptMs: Long? = null

    /**
     * The new token asked for before the request went out, after no kept token or alongside a slow
     * one: [OK], or why there is none (as for [kept]); [NOT_ASKED] when nobody was signed in, or
     * another account was by the time the kept token was missed; [ACCOUNT_CHANGED] when one came
     * after another account had signed in, so the request went without it; [UNUSED] when the kept
     * token came first and the request did not wait for it.
     */
    var fresh: String? = null

    /** How long the request waited for [fresh], shared with other requests or its own. */
    var freshMs: Long? = null

    /** On a request sent again after the server refused its sign-in: how long it waited for the new token. */
    var retryMs: Long? = null

    /** The header's value, null when there is nothing to tell. */
    fun header(): String? =
        listOfNotNull(
            kept?.let { "kept=$it" },
            keptMs?.let { "kept_ms=${millis(it)}" },
            fresh?.let { "fresh=$it" },
            freshMs?.let { "fresh_ms=${millis(it)}" },
            retryMs?.let { "retry_ms=${millis(it)}" },
        ).joinToString(";").ifEmpty { null }

    companion object {
        /** The header that carries the note. */
        const val HEADER = "X-App-Sign-In"

        const val OK = "ok"
        const val NONE = "none"
        const val DROPPED = "dropped"
        const val NO_SESSION = "no_session"
        const val FAILED = "failed"
        const val NOT_ASKED = "not_asked"
        const val ACCOUNT_CHANGED = "account_changed"
        const val SLOW = "slow"
        const val LATE = "late"
        const val UNUSED = "unused"

        /** The longest wait the server takes: 9,999,999 ms is nearly three hours. */
        private const val MAX_MILLIS = 9_999_999L

        private fun millis(value: Long): Long = value.coerceIn(0, MAX_MILLIS)

        /** Why a provider that threw [error] gave no token. */
        fun missingReason(error: Exception): String =
            when {
                error is TokenUnavailable -> word(error.reason) ?: FAILED
                error is ApiException && error.code == TOKEN_REQUEST_DROPPED -> DROPPED
                else -> FAILED
            }

        /**
         * [text] as a word of the note: lowercase letters, digits and `_`, at most 40 characters,
         * starting with a letter; null when nothing of it is left.
         */
        fun word(text: String): String? =
            text.lowercase().replace(Regex("[^a-z0-9_]+"), "_").trim('_').take(40).trimEnd('_').takeIf { it.firstOrNull()?.isLetter() == true }
    }
}

/** The code of the failure the sign-in provider threw when it dropped a token request twice (see `askingAgainWhenDropped`). */
const val TOKEN_REQUEST_DROPPED = "TOKEN_REQUEST_DROPPED"
