package com.northphoenix.hairdresserclientmanager.auth

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.clerk.api.Clerk
import com.clerk.api.ClerkConfigurationOptions
import com.clerk.api.network.model.error.ClerkErrorResponse
import com.clerk.api.network.serialization.ClerkResult
import com.clerk.api.network.serialization.successOrNull
import com.clerk.api.session.GetTokenOptions
import com.clerk.api.signin.SignIn
import com.clerk.api.user.User
import com.clerk.api.user.update
import com.northphoenix.hairdresserclientmanager.BuildConfig
import com.northphoenix.hairdresserclientmanager.data.ApiException
import com.northphoenix.hairdresserclientmanager.data.TokenNote
import com.northphoenix.hairdresserclientmanager.data.TokenUnavailable
import com.northphoenix.hairdresserclientmanager.data.isConnectionFailure
import com.northphoenix.hairdresserclientmanager.ui.screens.SignInScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Email/password Stylist auth through Clerk (ADR 0004). The sign-in screens are the app's own: see [SignInFlow]. */
class ClerkAuthGateway(
    private val context: Context,
    private val publishableKey: String,
    private val scope: CoroutineScope,
) : AuthGateway {
    private val startFailure = MutableStateFlow<String?>(null)

    init {
        start()
    }

    // Swaps of the session (swapSession) and sign-outs, one at a time, and the sign-in held meanwhile.
    private val swaps = SessionSwaps(ClerkSessionCalls, scope)

    override val state: StateFlow<AuthState> =
        combine(
            startFailure,
            Clerk.isInitialized,
            Clerk.initializationError,
            Clerk.isAuthFlowCompleteFlow,
            Clerk.userFlow,
        ) { failure, initialized, initializationError, authComplete, user ->
            when {
                failure != null -> AuthState.Failed(failure)
                // Clerk hands over the failure of its own start-up request as it was thrown.
                !initialized && initializationError != null ->
                    AuthState.Failed(
                        initializationError.message ?: "Clerk failed to start.",
                        isNetwork = initializationError.isConnectionFailure(),
                    )
                !initialized -> AuthState.Loading
                authComplete && user != null ->
                    AuthState.SignedIn(userId = user.id, email = user.primaryEmailAddress?.emailAddress.orEmpty())
                else -> AuthState.SignedOut
            }
        }.combine(swaps.held, ::stateDuringSwap)
            .stateIn(scope, SharingStarted.Eagerly, AuthState.Loading)

    // Clerk keeps its copy of the user up to date from every answer it gets, the answer to a saved name among them.
    // During a swap Clerk has no user for a moment: the name stays, as the sign-in does (stateDuringSwap).
    override val accountName: StateFlow<AccountName?> =
        combine(Clerk.userFlow, swaps.held) { user, held -> user to held }
            .scan(null as AccountName?) { last, (user, held) ->
                when {
                    user != null -> AccountName(user.firstName.orEmpty(), user.lastName.orEmpty())
                    held != null -> last
                    else -> null
                }
            }
            .stateIn(scope, SharingStarted.Eagerly, null)

    // Lives as long as the app does, so a request that is on its way survives the screen being recreated.
    private val signIn = SignInFlow(ClerkSignInBackend(), scope)

    init {
        // Someone has signed in: whoever signs in next starts at the first step, with nothing left of this time.
        scope.launch { state.filterIsInstance<AuthState.SignedIn>().collect { signIn.reset() } }
    }

    private fun start() {
        try {
            Clerk.initialize(
                context.applicationContext,
                publishableKey,
                ClerkConfigurationOptions(enableDebugMode = BuildConfig.DEBUG),
            )
            startFailure.value = null
        } catch (error: Exception) {
            // A malformed publishable key throws synchronously instead of reporting through the flow.
            startFailure.value = error.message ?: "Invalid Clerk publishable key."
        }
    }

    override fun retry() {
        Clerk.reset()
        start()
    }

    override suspend fun token(fresh: Boolean): String? {
        // A token of the session being traded away would soon be no good: the new session's.
        untilSwapped()

        return askingAgainWhenDropped {
            val result = Clerk.auth.getToken(GetTokenOptions(skipCache = fresh))

            // Why there is none, so that the request can tell the server (TokenNote), which sees
            // only that a request came without a token. Clerk keeps no more than whether there was
            // a session: its fetch of a token writes what went wrong to its own log and answers
            // with a failure of its own making ("local-error"), without the exception or status.
            (result as? ClerkResult.Failure<*>)?.let { failure ->
                val noSession = Clerk.session == null || (failure.error as? ClerkErrorResponse)?.clerkTraceId == "no-session"

                throw TokenUnavailable(if (noSession) TokenNote.NO_SESSION else TokenNote.FAILED)
            }

            result.successOrNull()
        }
    }

    // Not in the middle of a swap, whose new session would come after the sign-out and stay.
    override suspend fun signOut() = swaps.signingOut {
        val thrown =
            try {
                Clerk.auth.signOut()
                null
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                error
            }

        // Clerk forgets the session on this device also when its servers did not answer, so what it returns says
        // little. What counts is whether someone is still signed in here, which Clerk knows by the time it returns.
        if (Clerk.user != null) {
            throw ApiException("Clerk did not sign out.", code = SIGN_OUT_FAILED, cause = thrown)
        }
    }

    /** An empty part takes that part of the name off the account. */
    override suspend fun saveAccountName(name: AccountName) {
        // Saved to the account of the session there will be once a swap has ended.
        untilSwapped()

        val user = Clerk.user ?: throw ApiException("Nobody is signed in.", code = ACCOUNT_NAME_NOT_SAVED)
        val result = user.update(User.UpdateParams(firstName = name.first, lastName = name.last))

        if (result is ClerkResult.Failure) {
            throw ApiException(
                "Clerk did not save the name.",
                code = ACCOUNT_NAME_NOT_SAVED,
                isNetwork = result.throwable?.isConnectionFailure() == true,
                cause = result.throwable,
            )
        }
    }

    override suspend fun checkSession(): SessionCheck {
        // Asked about the session there will be once a swap has ended.
        untilSwapped()

        // Skipping the cache makes Clerk ask its servers for a token. Clerk itself drops a session
        // that can no longer issue one; any other failure leaves the session in place.
        val token = Clerk.auth.getToken(GetTokenOptions(skipCache = true))

        return when {
            Clerk.session == null -> SessionCheck.ENDED
            token is ClerkResult.Success<*> -> SessionCheck.ALIVE
            // No token and the session is still there: Clerk did not answer. That is also why a
            // request got no new token, before it went out or after the server refused it (see
            // SignInTokens).
            else -> SessionCheck.UNREACHABLE
        }
    }

    override fun session(): SessionInfo? = Clerk.session?.let { SessionInfo(it.id, it.createdAt, Clerk.clientFlow.value?.id) }

    override suspend fun swapSession(oldSessionId: String, ticket: String): SessionSwap {
        val held = state.value as? AuthState.SignedIn ?: return SessionSwap.KEPT

        return swaps.swap(held, oldSessionId, ticket)
    }

    private suspend fun untilSwapped() = swaps.untilSwapped()

    /** Clerk, for the swaps of the session ([SessionSwaps]). */
    private object ClerkSessionCalls : SessionCalls {
        override fun sessionId(): String? = Clerk.session?.id

        override fun sessionIds(): Flow<String?> = Clerk.sessionFlow.map { it?.id }

        override fun userId(): String? = Clerk.user?.id

        // Ended by its id, which keeps this device's Clerk client: a sign-out of everyone would start a new one.
        override suspend fun remove(sessionId: String): Boolean = Clerk.auth.signOut(sessionId) !is ClerkResult.Failure<*>

        override suspend fun signInWithTicket(ticket: String): TicketSignIn {
            val result =
                try {
                    askingAgainWhenDropped { Clerk.auth.signInWithTicket(ticket) }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: ApiException) {
                    // Dropped twice by Clerk: whether it reached its servers is not known.
                    return TicketSignIn.Failed(connectionFailure = true, status = null)
                }
            val signIn = result.successOrNull()
            val failure = result as? ClerkResult.Failure<*>

            return when {
                signIn?.status == SignIn.Status.COMPLETE -> TicketSignIn.Complete(signIn.createdSessionId)
                signIn != null -> TicketSignIn.NotComplete
                else -> ticketSignInFailed(failure)
            }
        }

        override suspend fun activate(sessionId: String) {
            Clerk.auth.setActive(sessionId)
        }

        override suspend fun reportedSignedIn(userId: String): Boolean =
            withTimeoutOrNull(SESSION_WAIT_MILLIS) {
                combine(Clerk.isAuthFlowCompleteFlow, Clerk.userFlow) { complete, user -> complete && user?.id == userId }.first { it }
            } == true

        override suspend fun refreshClient(): Boolean =
            try {
                Clerk.refreshClient() is ClerkResult.Success<*>
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // Not reached, or Clerk not started: the client stays as the device has it.
                false
            }
    }

    @Composable
    override fun SignInContent(modifier: Modifier) {
        SignInScreen(signIn, modifier)
    }

    private companion object {
        // How long Clerk takes to report the new session, at most, before the swap counts it as started anyway.
        const val SESSION_WAIT_MILLIS = 10_000L
    }
}

/**
 * A ticket sign-in Clerk did not answer with a sign-in. The status is that of Clerk's answer, also
 * of one whose body Clerk could not read: an error page from the servers in front of Clerk (502,
 * 503) comes with no [ClerkResult.Failure.code], only the response in its tags.
 */
internal fun ticketSignInFailed(failure: ClerkResult.Failure<*>?): TicketSignIn.Failed =
    TicketSignIn.Failed(
        connectionFailure = failure?.throwable?.isConnectionFailure() == true,
        status = failure?.code ?: (failure?.tags?.get(okhttp3.Response::class) as? okhttp3.Response)?.code,
    )
