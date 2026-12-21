package com.northphoenix.hairdresserclientmanager

import android.app.Application
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.svg.SvgDecoder
import com.northphoenix.hairdresserclientmanager.auth.AuthState
import com.northphoenix.hairdresserclientmanager.core.AppContainer
import com.northphoenix.hairdresserclientmanager.data.AndroidCrashes
import com.northphoenix.hairdresserclientmanager.data.CrashReports
import com.northphoenix.hairdresserclientmanager.data.SharedPreferencesCrashStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class HcmApplication : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        val crashes = CrashReports(SharedPreferencesCrashStore(this))
        AndroidCrashes.catchUncaught(crashes, BuildConfig.VERSION_CODE)
        container = AppContainer(this)
        reportCrashes(crashes)
    }

    /**
     * Sends the crashes and freezes found on this phone to the server's log (`app.reportCrash`) as
     * soon as someone is signed in, beside the app's first reads (a crash that comes early in every
     * start would otherwise never be sent). What cannot be sent now waits for the next start.
     * Nothing in it may end the app.
     */
    private fun reportCrashes(crashes: CrashReports) {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                AndroidCrashes.lookAtExits(this@HcmApplication, crashes)

                if (!crashes.hasPending()) return@launch

                container.auth?.state?.first { it is AuthState.SignedIn } ?: return@launch
                crashes.sendPending { report, droppedCount -> container.api.reportCrash(report, droppedCount) }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
            }
        }
    }

    // Share Images arrive as SVG markup.
    override fun newImageLoader(context: coil3.PlatformContext): ImageLoader =
        ImageLoader.Builder(context).components { add(SvgDecoder.Factory()) }.build()
}
