package com.northphoenix.hairdresserclientmanager.core

import android.content.Context
import com.northphoenix.hairdresserclientmanager.BuildConfig
import com.northphoenix.hairdresserclientmanager.auth.AuthGateway
import com.northphoenix.hairdresserclientmanager.auth.AuthState
import com.northphoenix.hairdresserclientmanager.auth.ClerkAuthGateway
import com.northphoenix.hairdresserclientmanager.auth.SessionRenewal
import com.northphoenix.hairdresserclientmanager.auth.createDevAuthGateway
import com.northphoenix.hairdresserclientmanager.data.AndroidPhoneCalendarStore
import com.northphoenix.hairdresserclientmanager.data.AndroidSmsGateway
import com.northphoenix.hairdresserclientmanager.data.HcmApi
import com.northphoenix.hairdresserclientmanager.data.SharedPreferencesAppUpdateStore
import com.northphoenix.hairdresserclientmanager.data.SharedPreferencesCalendarConnectionStore
import com.northphoenix.hairdresserclientmanager.data.SharedPreferencesKeptStylistStore
import com.northphoenix.hairdresserclientmanager.data.SharedPreferencesReminderStore
import com.northphoenix.hairdresserclientmanager.data.SharedPreferencesSignOuts
import com.northphoenix.hairdresserclientmanager.data.SignInTokens
import com.northphoenix.hairdresserclientmanager.data.TrpcClient
import com.northphoenix.hairdresserclientmanager.data.UploadThingClient
import com.northphoenix.hairdresserclientmanager.data.appHttpClient
import com.northphoenix.hairdresserclientmanager.data.wasUpdatedInPlace
import com.northphoenix.hairdresserclientmanager.domain.ImportedContact
import com.northphoenix.hairdresserclientmanager.i18n.AndroidAppLocales
import com.northphoenix.hairdresserclientmanager.i18n.AppLanguageSetting
import com.northphoenix.hairdresserclientmanager.state.ReminderOutbox
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow

/** Hand-wired dependencies. The app is small enough that a DI framework would only add ceremony. */
class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext
    val config: AppConfig = AppConfig.fromBuildConfig()
    val appLanguage = AppLanguageSetting(AndroidAppLocales(appContext))

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Null when neither Clerk nor the debug-only dev sign-in is configured. */
    val auth: AuthGateway? = when {
        config.hasDevAuth -> createDevAuthGateway(appContext, config)
        config.hasClerk -> ClerkAuthGateway(appContext, config.clerkPublishableKey, scope)
        else -> null
    }

    private val http = appHttpClient()

    // One for both clients, so that requests that get no kept token, or are refused, at the same moment share one new token.
    private val signIn = SignInTokens(account = { (auth?.state?.value as? AuthState.SignedIn)?.userId }) { fresh -> auth?.token(fresh) }

    // Every request names the app's version, so the server can tell which app a Stylist uses.
    val api = HcmApi(TrpcClient(config.trpcUrl, http, TrpcClient.versionHeaders(BuildConfig.VERSION_CODE, BuildConfig.VERSION_NAME), signIn))
    val uploads = UploadThingClient(config.uploadThingUrl, http, signIn)

    /** Trades the sign-in session for a new one once it is a day old, so that a Stylist who uses the app is not asked to sign in (docs/adr/0021). */
    val sessionRenewal: SessionRenewal? = auth?.let { SessionRenewal(it, api::renewSession, scope, BuildConfig.SESSION_RENEW_AFTER_MINUTES * 60_000) }

    /** What this device remembers about app updates: the version whose notes were seen, and the one put off. */
    val appUpdateStore by lazy { SharedPreferencesAppUpdateStore(appContext) }

    /** Whose lists to read, as the server last said for the account signed in on this device, so that a start of the app asks for them at once (see `StartingReads`). */
    val keptStylist by lazy { SharedPreferencesKeptStylistStore(appContext) }

    /** How many sign-outs the Stylist has asked for on this device, which what is kept of where they were goes by (see `OpenScreens`). */
    val signOuts by lazy { SharedPreferencesSignOuts(appContext) }

    /** Whether this install was an update of an earlier version, not a fresh one. */
    fun wasUpdatedInPlace(): Boolean = appContext.wasUpdatedInPlace()

    /**
     * A contact shared to the app from another one (ShareContactActivity), until the app opens it as a new
     * Client. It waits here, in memory only, while the Stylist signs in or finishes onboarding.
     */
    val sharedContact = MutableStateFlow<ImportedContact?>(null)

    /** The phone's calendar, which Calendar Integration writes the Appointments into (ADR 0003). A debug build takes local calendars too, for an emulator without a Google account. */
    val phoneCalendar by lazy { AndroidPhoneCalendarStore(appContext, alsoLocal = BuildConfig.DEBUG) }

    /** Which calendar is connected on this phone, and what was written into it. */
    val calendarConnection by lazy { SharedPreferencesCalendarConnectionStore(appContext) }

    /** Client Reminders sent from this phone, and the device-local log of which Appointments were reminded. */
    val reminders by lazy { ReminderOutbox(AndroidSmsGateway(appContext), SharedPreferencesReminderStore(appContext), scope) }
}
