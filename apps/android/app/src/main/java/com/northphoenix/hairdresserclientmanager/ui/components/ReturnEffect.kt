package com.northphoenix.hairdresserclientmanager.ui.components

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel

/**
 * Whether the app went out of view since it was last in view. Kept as the app's own view model is:
 * through Android building the activity again for a settings change, but not past Android ending
 * the activity or the app, after which the app starts over and loads everything itself.
 */
private class AwayMark : ViewModel() {
    var away = false
}

/**
 * Runs [onReturn] each time the app comes back into view after it was out of view: not when the
 * screen first shows, and not when Android builds the screen again while it is in view.
 *
 * Android builds the activity, and this screen in it, again for a change of the phone's settings
 * that the app does not take in by itself: the dark theme (on a schedule, in Bedtime mode, with
 * Battery Saver), the font or display size, bold text, the wallpaper's colours, a keyboard. Made
 * while the app is out of view, the new screen is built at the return, so the mark that the app was
 * away is kept in a view model of the activity, which outlives that, and not in the screen.
 *
 * The mark is the activity's, so use this once in it and outside a NavHost: a destination has a
 * lifecycle and view models of its own, and leaving it for another screen would count as being away.
 */
@Composable
fun ReturnEffect(onReturn: () -> Unit) {
    val activity = LocalActivity.current
    val mark = viewModel { AwayMark() }
    val currentOnReturn by rememberUpdatedState(onReturn)

    // Also when this comes into a composition that is already in view, as it does at a return
    // to a screen Android built again. Signing in finds no mark, except when the session ended
    // while the app was away and Android built the screen again at the return: the screen then
    // shown is the sign-in, and one more reload follows the sign-in's own.
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        if (mark.away) {
            mark.away = false
            currentOnReturn()
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        // Stopped only to be built again in view, as for a dark theme turned on from the quick settings: not away.
        if (activity?.isChangingConfigurations != true) {
            mark.away = true
        }
    }
}
