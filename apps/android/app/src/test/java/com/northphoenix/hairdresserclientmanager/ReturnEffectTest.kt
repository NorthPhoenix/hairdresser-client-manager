package com.northphoenix.hairdresserclientmanager

import android.app.Activity
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.northphoenix.hairdresserclientmanager.ui.components.ReturnEffect
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * When the app counts as back in view, so that MainNavigation has the lists loaded again
 * (`AppViewModel.refreshOnReturn`): after it was out of view, also when Android built the screen
 * again meanwhile for a settings change (the dark theme at sunset, the font size), but not at the
 * first start, not when the screen is built again while in view, and not after Android ended the
 * activity or the app meanwhile.
 *
 * Each activity is played by its own [TestLifecycle] and the view models it keeps by a
 * [ViewModelStore]. As on a phone, a new activity is in view before its screen is composed
 * ([StateRestorationTester] composes it anew); one built again for a settings change keeps the
 * view models, one that Android ended (alone or with the app) does not.
 */
@RunWith(RobolectricTestRunner::class)
class ReturnEffectTest {
    @get:Rule
    val compose = createComposeRule()

    private val restoration = StateRestorationTester(compose)
    // Not Compose state: the screen of the ended activity must not see the next one's; only the screen composed anew reads them.
    private var activityLifecycle = TestLifecycle()
    private var viewModels = ViewModelStore()
    private var returns = 0
    private var shown by mutableStateOf(true)
    private var rebuildingInView = false
    private val activity = object : Activity() {
        override fun isChangingConfigurations(): Boolean = rebuildingInView
    }

    private fun show() {
        activityLifecycle.registry.currentState = Lifecycle.State.RESUMED
        restoration.setContent {
            val store = viewModels
            val viewModelOwner = object : ViewModelStoreOwner {
                override val viewModelStore: ViewModelStore = store
            }

            CompositionLocalProvider(
                LocalLifecycleOwner provides activityLifecycle,
                LocalViewModelStoreOwner provides viewModelOwner,
                LocalActivity provides activity,
            ) {
                if (shown) {
                    ReturnEffect { returns++ }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun goAway() = moveTo(Lifecycle.State.CREATED)

    private fun comeBack() = moveTo(Lifecycle.State.RESUMED)

    private fun moveTo(state: Lifecycle.State) {
        compose.runOnIdle { activityLifecycle.registry.currentState = state }
        compose.waitForIdle()
    }

    /**
     * Android ending the activity and showing a new one in its place: the new one is in view by
     * the time its screen is composed. [keepingViewModels] for a settings change; not when Android
     * ended the activity, or the whole app, in the background.
     */
    private fun newActivityInView(keepingViewModels: Boolean) {
        val next = TestLifecycle().apply { registry.currentState = Lifecycle.State.RESUMED }

        compose.runOnIdle {
            activityLifecycle.registry.currentState = Lifecycle.State.DESTROYED
            activityLifecycle = next
            if (!keepingViewModels) {
                viewModels.clear()
                viewModels = ViewModelStore()
            }
        }
        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
    }

    @Test
    fun firstStartIsNotAReturn() {
        show()

        assertEquals(0, returns)
    }

    @Test
    fun eachReturnAfterBeingAwayCounts() {
        show()
        goAway()
        assertEquals(0, returns)
        comeBack()
        assertEquals(1, returns)
        goAway()
        comeBack()
        assertEquals(2, returns)
    }

    @Test
    fun returnToAScreenBuiltAgainWhileAwayCounts() {
        show()
        goAway()
        // The dark theme came on at sunset while the app was in the background: Android builds the activity again at the return.
        newActivityInView(keepingViewModels = true)

        assertEquals(1, returns)
    }

    @Test
    fun screenBuiltAgainInViewIsNotAReturn() {
        show()
        // The dark theme turned on from the quick settings over the app: Android stops it only to build it again.
        rebuildingInView = true
        goAway()
        newActivityInView(keepingViewModels = true)
        rebuildingInView = false
        assertEquals(0, returns)

        // And the next time the app is left, its return counts.
        goAway()
        comeBack()
        assertEquals(1, returns)
    }

    @Test
    fun startAfterTheAppWasEndedIsNotAReturn() {
        show()
        goAway()
        // Android ended the activity, or the whole app, in the background: the new one loads everything itself.
        newActivityInView(keepingViewModels = false)
        assertEquals(0, returns)

        goAway()
        comeBack()
        assertEquals(1, returns)
    }

    @Test
    fun screenShownAgainAfterSigningInIsNotAReturn() {
        show()
        // Signed out in view: the main screen gives way to signing in, and comes back once signed in.
        compose.runOnIdle { shown = false }
        goAway()
        comeBack()
        compose.runOnIdle { shown = true }
        compose.waitForIdle()

        assertEquals(0, returns)
    }

    private class TestLifecycle : LifecycleOwner {
        val registry = LifecycleRegistry(this)

        override val lifecycle: Lifecycle
            get() = registry
    }
}
