package com.northphoenix.hairdresserclientmanager.auth

import android.content.Context
import android.os.SystemClock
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

    // The sign-in from before a swap of the session (swapSession), while it is under way.
    private val swapping = MutableStateFlow<AuthState.SignedIn?>(null)

    // A sign-out and a swap, one at a time: a swap that began while a sign-out was on its way would
    // sign in again after it.
    private val sessionChange = Mutex()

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
        }.combine(swapping, ::stateDuringSwap)
            .stateIn(scope, SharingStarted.Eagerly, AuthState.Loading)

    // Clerk keeps its copy of the user up to date from every answer it gets, the answer to a saved name among them.
    // During a swap Clerk has no user for a moment: the name stays, as the sign-in does (stateDuringSwap).
    override val accountName: StateFlow<AccountName?> =
        combine(Clerk.userFlow, swapping) { user, held -> user to held }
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
    override suspend fun signOut() = sessionChange.withLock {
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

    override fun session(): SessionInfo? = Clerk.session?.let { SessionInfo(it.id, it.createdAt) }

    override suspend fun swapSession(oldSessionId: String, ticket: String): SessionSwap {
        val held = state.value as? AuthState.SignedIn ?: return SessionSwap.KEPT

        // Not during a sign-out or another swap, and only of the session there is.
        if (!sessionChange.tryLock()) {
            return SessionSwap.KEPT
        }

        val swap =
            try {
                if (Clerk.session?.id != oldSessionId) {
                    return SessionSwap.KEPT
                }

                swapping.value = held

                try {
                    // Requests wait for the swap: however Clerk's servers answer, it ends.
                    withTimeoutOrNull(SWAP_LIMIT_MILLIS) { swapped(held, oldSessionId, ticket) } ?: endedAs(oldSessionId)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    endedAs(oldSessionId)
                } finally {
                    swapping.value = null
                }
            } finally {
                sessionChange.unlock()
            }

        if (swap == SessionSwap.SWAPPED) {
            watchForOldSession(held, oldSessionId)
        }

        return swap
    }

    private suspend fun swapped(held: AuthState.SignedIn, oldSessionId: String, ticket: String): SessionSwap {
        // Clerk's free plan keeps one session on a device, so the old one ends before the new one
        // starts. Ended by its id, which keeps this device's Clerk client: a sign-out of everyone
        // would start a new one.
        if (Clerk.auth.signOut(oldSessionId) is ClerkResult.Failure<*>) {
            // Clerk's servers may have removed it though the answer did not come back.
            Clerk.refreshClient()

            if (Clerk.session != null) {
                return endedAs(oldSessionId)
            }
        }

        val began = SystemClock.elapsedRealtime()
        var attempt = 0

        while (true) {
            val result = askingAgainWhenDropped { Clerk.auth.signInWithTicket(ticket) }
            val signedIn = result.successOrNull()

            if (signedIn?.status == SignIn.Status.COMPLETE) {
                return started(held, signedIn.createdSessionId)
            }

            val failure = result as? ClerkResult.Failure<*>
            val wait =
                ticketRetryDelay(
                    attempt = attempt++,
                    elapsedMillis = SystemClock.elapsedRealtime() - began,
                    // A sign-in that answered and is not complete wants more than the ticket.
                    connectionFailure = signedIn == null && failure?.throwable?.isConnectionFailure() == true,
                    status = failure?.code,
                ) ?: break

            delay(wait)
        }

        // The sign-in may have been made though its answer did not come back (another try then
        // finds the ticket used): Clerk's servers know.
        Clerk.refreshClient()

        return if (Clerk.session != null && Clerk.user?.id == held.userId) started(held, Clerk.session?.id) else SessionSwap.SIGNED_OUT
    }

    /** Waits for Clerk to report the session the ticket started, as signed in for [held]'s account. */
    private suspend fun started(held: AuthState.SignedIn, sessionId: String?): SessionSwap {
        if (Clerk.session == null && sessionId != null) {
            Clerk.auth.setActive(sessionId)
        }

        val reported = withTimeoutOrNull(SESSION_WAIT_MILLIS) {
            combine(Clerk.isAuthFlowCompleteFlow, Clerk.userFlow) { complete, user -> complete && user?.id == held.userId }.first { it }
        }

        return if (reported == true || Clerk.session != null) SessionSwap.SWAPPED else SessionSwap.SIGNED_OUT
    }

    /** What a swap that could not finish left: the old session, a new one, or none. */
    private fun endedAs(oldSessionId: String): SessionSwap =
        when (Clerk.session?.id) {
            null -> SessionSwap.SIGNED_OUT
            oldSessionId -> SessionSwap.KEPT
            else -> SessionSwap.SWAPPED
        }

    /**
     * Clerk takes the client from every answer it gets, also from a late one to its own refresh at
     * the return to the app, which went out before the swap and still has the old session. Its next
     * token for that session would find it removed and sign the Stylist out. So for as long as that
     * refresh can take, the old session coming back is put right with the client as Clerk's servers
     * have it, while the app holds on to the sign-in as during the swap.
     */
    private fun watchForOldSession(held: AuthState.SignedIn, oldSessionId: String) {
        scope.launch {
            withTimeoutOrNull(OLD_SESSION_WATCH_MILLIS) {
                Clerk.sessionFlow.collect { session ->
                    if (session?.id == oldSessionId && sessionChange.tryLock()) {
                        try {
                            swapping.value = held
                            Clerk.refreshClient()
                        } finally {
                            swapping.value = null
                            sessionChange.unlock()
                        }
                    }
                }
            }
        }
    }

    private suspend fun untilSwapped() {
        swapping.first { it == null }
    }

    @Composable
    override fun SignInContent(modifier: Modifier) {
        SignInScreen(signIn, modifier)
    }

    private companion object {
        // The longest a swap holds the app's requests. Under a minute on a connection that is down,
        // within the ticket's 5 minutes, after which the requests go on as they would have.
        const val SWAP_LIMIT_MILLIS = 60_000L

        // How long Clerk takes to report the new session, at most, before the swap counts it as started anyway.
        const val SESSION_WAIT_MILLIS = 10_000L

        // Clerk's refresh at a return gives up after 30 s.
        const val OLD_SESSION_WATCH_MILLIS = 35_000L
    }
}
