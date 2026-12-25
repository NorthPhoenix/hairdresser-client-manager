package com.northphoenix.hairdresserclientmanager.ui.components

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import java.util.UUID

/** This run of the app's process. Android ending the app in the background starts another one. */
private val thisProcess: String = UUID.randomUUID().toString()

/**
 * Runs [onReturn] each time the app comes back into view after it was out of view: not when the
 * screen first shows, and not when Android builds the screen again while it is in view.
 *
 * Android builds the activity, and this screen in it, again for a change of the phone's settings
 * that the app does not take in by itself: the dark theme (on a schedule, in Bedtime mode, with
 * Battery Saver), the font or display size, bold text, the wallpaper's colours, a keyboard. Made
 * while the app is out of view, the new screen is built at the return, so the mark that the app was
 * away is kept in the screen's saved state, which outlives that. It names the process it was set in:
 * when Android has ended the app meanwhile, the app starts over and loads everything itself, so the
 * mark of the ended process is not a return.
 *
 * [process] stands for the app's process; only tests give another one.
 */
@Composable
fun ReturnEffect(process: String = thisProcess, onReturn: () -> Unit) {
    val activity = LocalActivity.current
    val currentProcess by rememberUpdatedState(process)
    val currentOnReturn by rememberUpdatedState(onReturn)
    // The process the app went out of view in, or null while it is in view.
    var awayIn by rememberSaveable { mutableStateOf<String?>(null) }

    // Also when the screen comes into a composition that is already in view (after signing in): it was not away then.
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        val returning = awayIn == currentProcess
        awayIn = null
        if (returning) {
            currentOnReturn()
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        // Stopped only to be built again in view, as for a dark theme turned on from the quick settings: not away.
        if (activity?.isChangingConfigurations != true) {
            awayIn = currentProcess
        }
    }
}
