package com.northphoenix.hairdresserclientmanager.auth

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.northphoenix.hairdresserclientmanager.data.ApiException
import com.northphoenix.hairdresserclientmanager.data.TOKEN_REQUEST_DROPPED
import com.northphoenix.hairdresserclientmanager.domain.OneLine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

sealed interface AuthState {
    data object Loading : AuthState

    data object SignedOut : AuthState

    data class SignedIn(val userId: String, val email: String) : AuthState

    /** The provider did not start. [isNetwork] means it could not be reached, as opposed to a broken setup. */
    data class Failed(val message: String, val isNetwork: Boolean = false) : AuthState
}

/** What the sign-in provider says about the session after the API refused its token. */
enum class SessionCheck {
    /** The provider has dropped the session, and [AuthGateway.state] becomes [AuthState.SignedOut]. */
    ENDED,

    /** The provider still issues tokens for the session. */
    ALIVE,

    /** The provider could not be asked. It has not ended anything, and it is why the request had no valid token. */
    UNREACHABLE,
}

/**
 * The sign-in session on this device as the provider has it: its id, when it began (the sign-in,
 * or the renewal that made it), in milliseconds since 1970 by the provider's clock, and the
 * provider's client it is on (this device's: Clerk's `client_…`), which the server checks before
 * it renews the session.
 */
data class SessionInfo(val id: String, val createdAtMillis: Long, val clientId: String? = null)

/** How [AuthGateway.swapSession] ended. */
enum class SessionSwap {
    /** Signed in with the new session. */
    SWAPPED,

    /** Nothing changed: still signed in with the session there was (it could not be ended, or it was not the one to trade). */
    KEPT,

    /** The old session ended and the new one did not start: signed out, as when a session ends on its own. */
    SIGNED_OUT,
}

/**
 * The first and last name on the Stylist's sign-in account. Clients see it on Profile Shares and
 * Share Images; the account's email address never stands in for it. An account without a name
 * has two empty parts.
 */
data class AccountName(val first: String = "", val last: String = "") {
    companion object {
        /** How long one part can be. The Share Image has one line for the whole name. */
        const val MAX_LENGTH = 50

        /** What a field of the name holds while it is typed into: no more than [MAX_LENGTH] characters, and no half of a character that takes two. */
        fun typed(text: String): String =
            if (text.length <= MAX_LENGTH) text else text.take(if (text[MAX_LENGTH - 1].isHighSurrogate()) MAX_LENGTH - 1 else MAX_LENGTH)

        /** The name as it is saved, from what the Stylist typed: each part on one line, without spaces at its ends. */
        fun of(first: String, last: String): AccountName = AccountName(OneLine.clean(typed(first)), OneLine.clean(typed(last)))
    }
}

/** The app's only dependency on an identity provider. Clerk in production. */
interface AuthGateway {
    val state: StateFlow<AuthState>

    /** The name on the signed-in account. Null when nobody is signed in or the provider keeps no names. */
    val accountName: StateFlow<AccountName?> get() = NoAccountName

    /** Saves [name] on the signed-in account. Throws an [ApiException] when it was not saved. */
    suspend fun saveAccountName(name: AccountName) {
        throw ApiException("This sign-in provider keeps no names.", code = ACCOUNT_NAME_NOT_SAVED)
    }

    /**
     * Session token sent as `Authorization: Bearer <token>`. [fresh] asks the provider's servers
     * for a new one instead of taking the one it keeps, as for a request that got no kept token
     * or that the server refused for its sign-in (see `SignInTokens`). Without one, when signed
     * out or when the provider gave none, it returns null or throws a `TokenUnavailable` that
     * says why (Clerk's does, also when signed out), which an API request tells the server
     * (`TokenNote`). So it is no test of whether someone is signed in: [state] is.
     */
    suspend fun token(fresh: Boolean): String?

    /**
     * Ends the session on this device. Throws an [ApiException] ([SIGN_OUT_FAILED]) when it did
     * not and the Stylist is still signed in, and only then: whoever asked takes a failure to
     * mean that [state] stays as it is.
     */
    suspend fun signOut()

    /** Asks the provider about the session after the API refused its token. */
    suspend fun checkSession(): SessionCheck = SessionCheck.ALIVE

    /**
     * The session this device is signed in with, or null when there is none, or when the provider
     * says nothing of it: such a session is never renewed (see [SessionRenewal]).
     */
    fun session(): SessionInfo? = null

    /**
     * Trades the session [oldSessionId] for a new one, signed in with [ticket], a sign-in ticket
     * from `app.renewSession` (see [SessionRenewal]). [state] stays the [AuthState.SignedIn] it was
     * all along, also while the provider has no session for a moment, and a token, a session check
     * or a sign-out asked for meanwhile waits for the swap to end. Throws nothing but a cancellation.
     */
    suspend fun swapSession(oldSessionId: String, ticket: String): SessionSwap = SessionSwap.KEPT

    /** Retries provider start-up after [AuthState.Failed]. */
    fun retry() {}

    @Composable
    fun SignInContent(modifier: Modifier)
}

private val NoAccountName: StateFlow<AccountName?> = MutableStateFlow(null)

/**
 * What [AuthGateway.state] says while a session is traded for a new one ([held]: the sign-in from
 * before the swap; null when none is under way): the provider has no session for a moment, which
 * the app must not take for a sign-out. Once the provider has a sign-in again, that one.
 */
internal fun stateDuringSwap(provider: AuthState, held: AuthState.SignedIn?): AuthState =
    if (held != null && provider !is AuthState.SignedIn) held else provider

/** How long a swap goes on trying its ticket after the first try ([ticketRetryDelay]), or asking for the client, at most: within [SessionSwapper.SWAP_LIMIT_MILLIS]. */
internal const val TICKET_PATIENCE_MILLIS = 45_000L

/**
 * How long a swap waits before it tries its ticket again after try [attempt] (from 0) failed,
 * [elapsedMillis] after the first began, or null to stop. Only a ticket that may not have reached
 * the provider ([connectionFailure]), or that it could not take just then ([status] 429 or 5xx),
 * is tried again: 1, 2 and 4 s later, then every 8 s, for [TICKET_PATIENCE_MILLIS], well within the
 * ticket's 5 minutes. A ticket the provider refused (used, or run out) would be refused again.
 */
internal fun ticketRetryDelay(attempt: Int, elapsedMillis: Long, connectionFailure: Boolean, status: Int?): Long? {
    val worthAnother = connectionFailure || status == 429 || (status != null && status in 500..599)
    val wait = 1_000L shl attempt.coerceIn(0, 3)

    return wait.takeIf { worthAnother && elapsedMillis + it <= TICKET_PATIENCE_MILLIS }
}

/** The code of the failure of [AuthGateway.saveAccountName] when the provider refused or failed to save the name. */
const val ACCOUNT_NAME_NOT_SAVED = "ACCOUNT_NAME_NOT_SAVED"

/** The code of the failure of [AuthGateway.signOut]: the Stylist is still signed in. */
const val SIGN_OUT_FAILED = "SIGN_OUT_FAILED"

/**
 * Asks the sign-in provider through [ask] on behalf of a request. A provider that shares one
 * token request between everyone who asks at the same moment can cancel that request for reasons
 * of its own (Clerk does when it restarts its token refresh as the app comes back to the front),
 * and everyone who waited is then thrown a cancellation that nobody asked for. Passed on, it would
 * end the caller's coroutine without a word. So the provider is asked once more, and a second
 * cancellation becomes a failure the caller reports. The caller's own cancellation is passed on.
 */
internal suspend fun <T> askingAgainWhenDropped(ask: suspend () -> T): T {
    try {
        return ask()
    } catch (error: CancellationException) {
        currentCoroutineContext().ensureActive()
    }

    return try {
        ask()
    } catch (error: CancellationException) {
        currentCoroutineContext().ensureActive()
        throw ApiException("The sign-in provider dropped the token request.", code = TOKEN_REQUEST_DROPPED, cause = error)
    }
}
