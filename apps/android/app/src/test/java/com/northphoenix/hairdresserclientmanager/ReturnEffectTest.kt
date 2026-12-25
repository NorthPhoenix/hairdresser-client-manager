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
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.northphoenix.hairdresserclientmanager.ui.components.ReturnEffect
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * When the app counts as back in view, so that the lists are loaded again (MainNavigation's
 * `refreshOnReturn`): after it was out of view, also when Android built the screen again meanwhile
 * for a settings change (the dark theme at sunset, the font size), but not at the first start, not
 * when the screen is built again while in view, and not after Android ended the app meanwhile.
 *
 * The app's lifecycle is played by [screen]; Android building the activity again is played by
 * [StateRestorationTester], which keeps the screen's saved state and composes it anew from it.
 */
@RunWith(RobolectricTestRunner::class)
class ReturnEffectTest {
    @get:Rule
    val compose = createComposeRule()

    private val restoration = StateRestorationTester(compose)
    private val screen = TestLifecycle()
    private var returns = 0
    private var process by mutableStateOf("first")
    private var shown by mutableStateOf(true)
    private var rebuildingInView = false
    private val activity = object : Activity() {
        override fun isChangingConfigurations(): Boolean = rebuildingInView
    }

    private fun show() {
        screen.registry.currentState = Lifecycle.State.RESUMED
        restoration.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides screen, LocalActivity provides activity) {
                if (shown) {
                    ReturnEffect(process) { returns++ }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun goAway() = moveTo(Lifecycle.State.CREATED)

    private fun comeBack() = moveTo(Lifecycle.State.RESUMED)

    private fun moveTo(state: Lifecycle.State) {
        compose.runOnIdle { screen.registry.currentState = state }
        compose.waitForIdle()
    }

    /** Android ending the activity and building it again from its saved state. */
    private fun buildAgain() {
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
        // The dark theme comes on at sunset while the app is in the background.
        buildAgain()
        comeBack()

        assertEquals(1, returns)
    }

    @Test
    fun screenBuiltAgainInViewIsNotAReturn() {
        show()
        // The dark theme turned on from the quick settings over the app: Android stops it only to build it again.
        rebuildingInView = true
        goAway()
        buildAgain()
        rebuildingInView = false
        comeBack()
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
        // Android ends the app in the background; the next start is another process, which loads everything itself.
        process = "second"
        buildAgain()
        comeBack()
        assertEquals(0, returns)

        goAway()
        comeBack()
        assertEquals(1, returns)
    }

    @Test
    fun screenShownAgainAfterSigningInIsNotAReturn() {
        show()
        goAway()
        // The session ends while the app is away: the main screen gives way to signing in.
        compose.runOnIdle { shown = false }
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
