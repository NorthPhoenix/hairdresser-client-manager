package com.northphoenix.hairdresserclientmanager.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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
     * to be refused; requests in the same position at the same moment share that new token. With
     * nobody signed in, or no new token either, the request goes out without one.
     */
    suspend fun <T> sending(send: suspend (token: String?) -> T): T = sendingWithNote { token, _ -> send(token) }

    /**
     * As [sending], and [send] is also given what the request tells the server about how it came
     * by its token: the [TokenNote] as its header value, null when it carries the token the
     * provider kept. A request sent again after a refusal says it, and how long it waited for the
     * new token.
     */
    suspend fun <T> sendingWithNote(send: suspend (token: String?, note: String?) -> T): T {
        var seen = issued.count
        val sender = account()
        val note = TokenNote()
        val keptAskedAt = now()
        val kept = ask(fresh = false)
        var token = kept.token

        if (token == null) {
            note.kept = kept.missing
            note.keptMs = now() - keptAskedAt
        }

        // An account that changed while the kept token was asked for gets no new token for this request.
        if (token == null && sender != null && account() == sender) {
            val freshAskedAt = now()
            val latest = issuedSince(seen, refusedToken = null, sender)

            // A refusal from here on asks again, unless another request has asked since.
            seen = latest.count
            // Someone else signed in meanwhile: this request was meant for the account it began with.
            token = latest.token?.takeIf { account() == sender }
            note.fresh =
                when {
                    token != null -> TokenNote.OK
                    latest.token != null -> TokenNote.ACCOUNT_CHANGED
                    else -> latest.missing ?: TokenNote.NONE
                }
            note.freshMs = now() - freshAskedAt
        } else if (token == null) {
            note.fresh = TokenNote.NOT_ASKED
        }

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
     * [account] is who asked for [token] and was still signed in when it came, null when that is
     * not known. [missing] is why there is no token.
     */
    private data class Issued(val count: Int, val token: String?, val missing: String?, val account: Account?)

    /** An account, [id] null for nobody signed in. */
    private data class Account(val id: String?)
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
     * [FAILED] (it failed and says no more), or another word of its [TokenUnavailable]. Null when
     * it gave one.
     */
    var kept: String? = null

    /** How long the request waited for the kept token, when it got none. */
    var keptMs: Long? = null

    /**
     * The new token asked for before the request went out, after no kept token: [OK], or why
     * there is none (as for [kept]); [NOT_ASKED] when nobody was signed in, or another account was
     * by the time the kept token was missed; [ACCOUNT_CHANGED] when one came after another account
     * had signed in, so the request went without it.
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
