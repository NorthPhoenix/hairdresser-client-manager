package com.northphoenix.hairdresserclientmanager

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.DpRect
import com.northphoenix.hairdresserclientmanager.data.AppointmentStatus
import com.northphoenix.hairdresserclientmanager.ui.screens.AppointmentStatusCard
import com.northphoenix.hairdresserclientmanager.ui.components.ScreenPadding
import com.northphoenix.hairdresserclientmanager.ui.theme.HcmTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The «Статус» card of the Appointment screen, rendered: the outcomes it offers a Scheduled
 * Appointment, the menu of another status, what TalkBack hears, and how it lays out at the largest
 * font size. In Russian, as the Stylist uses the app.
 */
@RunWith(RobolectricTestRunner::class)
// Real text measuring, so that the layout tests see how wide a label is.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// A phone 411 dp wide (Robolectric's own screen is 320 dp), in Russian.
@Config(qualifiers = "ru-w411dp-h914dp-xxhdpi")
class AppointmentStatusCardTest {
    @get:Rule
    val compose = createComposeRule()

    /** What the card was asked for, in order. The card only asks; the screen saves and gives it the new status. */
    private val picks = mutableListOf<AppointmentStatus>()
    private var status by mutableStateOf(AppointmentStatus.SCHEDULED)
    private var fontScale by mutableFloatStateOf(1f)

    private fun showCard(shown: AppointmentStatus) {
        status = shown
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(fontScale)) {
                HcmTheme {
                    // As on the Appointment screen, inside its padding.
                    Box(Modifier.padding(horizontal = ScreenPadding)) {
                        AppointmentStatusCard(status) { picks += it }
                    }
                }
            }
        }
    }

    private fun boundsOfText(text: String): DpRect = compose.onNodeWithText(text, useUnmergedTree = true).getUnclippedBoundsInRoot()

    private fun boundsOfChange(): DpRect = compose.onNodeWithContentDescription("Изменить статус").getUnclippedBoundsInRoot()

    @Test
    fun aScheduledAppointmentOffersTheThreeOutcomes() {
        showCard(AppointmentStatus.SCHEDULED)

        compose.onNodeWithContentDescription("Статус: Запланирована").assertIsDisplayed()
        compose.onNodeWithText("Завершена").performClick()
        compose.onNodeWithText("Отменена").performClick()
        compose.onNodeWithText("Неявка").performClick()

        assertEquals(listOf(AppointmentStatus.COMPLETED, AppointmentStatus.CANCELED, AppointmentStatus.NO_SHOW), picks)
        // Nothing to change while it has none of them.
        compose.onNodeWithContentDescription("Изменить статус").assertDoesNotExist()
    }

    @Test
    fun anotherStatusIsChangedThroughAMenuOfTheOtherThree() {
        showCard(AppointmentStatus.COMPLETED)

        compose.onNodeWithContentDescription("Статус: Завершена").assertIsDisplayed()
        // No outcome buttons once it has one.
        compose.onNodeWithText("Отменена").assertDoesNotExist()

        compose.onNodeWithContentDescription("Изменить статус").performClick()
        compose.onNodeWithText("Запланирована").assertIsDisplayed()
        compose.onNodeWithText("Отменена").assertIsDisplayed()
        compose.onNodeWithText("Неявка").assertIsDisplayed()
        // The menu leaves out the status it has, which the card shows only to the eye (TalkBack hears its description).
        compose.onAllNodesWithText("Завершена").assertCountEquals(0)

        compose.onNodeWithText("Запланирована").performClick()

        assertEquals(listOf(AppointmentStatus.SCHEDULED), picks)
        // The pick closes the menu.
        compose.onNodeWithText("Отменена").assertDoesNotExist()
    }

    @Test
    fun talkBackHearsTheNewStatusFromTheNodeItWasOn() {
        showCard(AppointmentStatus.SCHEDULED)
        val before = compose.onNodeWithContentDescription("Статус: Запланирована").fetchSemanticsNode().id

        compose.onNodeWithText("Завершена").performClick()
        status = picks.single()
        compose.waitForIdle()

        // The button TalkBack was on is gone; the card's own node stays, a live region that now says the new status.
        val card = compose.onNodeWithContentDescription("Статус: Завершена")
        card.assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        card.assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        assertEquals(before, card.fetchSemanticsNode().id)
        compose.onNodeWithText("Отменена").assertDoesNotExist()
        compose.onNodeWithContentDescription("Изменить статус").assertIsDisplayed()
    }

    @Test
    fun cancelAndNoShowAreSideBySideAndOneUnderTheOtherAtTheLargestFont() {
        showCard(AppointmentStatus.SCHEDULED)
        var canceled = boundsOfText("Отменена")
        var noShow = boundsOfText("Неявка")

        assertEquals("side by side: on one line", canceled.top.value, noShow.top.value, 0.5f)
        assertTrue("side by side: «Неявка» after «Отменена»", noShow.left > canceled.right)

        fontScale = LargestFontScale
        compose.waitForIdle()
        canceled = boundsOfText("Отменена")
        noShow = boundsOfText("Неявка")

        assertTrue("stacked: «Неявка» under «Отменена»", noShow.top > canceled.bottom)
        compose.onNodeWithText("Завершена", useUnmergedTree = true).assert(isWholeOnOneLine)
    }

    @Test
    fun changeIsBesideTheStatusAndUnderItAtTheLargestFont() {
        showCard(AppointmentStatus.NO_SHOW)
        var shown = boundsOfText("Неявка")
        var change = boundsOfChange()

        assertTrue("beside: «Изменить» after the status", change.left > shown.right)
        assertTrue("beside: on the status's line", change.top < shown.bottom && shown.top < change.bottom)

        fontScale = LargestFontScale
        compose.waitForIdle()
        shown = boundsOfText("Неявка")
        change = boundsOfChange()

        assertTrue("under: «Изменить» below the status", change.top > shown.bottom)
        // A status too wide for the card at this size is set smaller rather than cut.
        compose.onNodeWithText("Неявка", useUnmergedTree = true).assert(isWholeOnOneLine)
    }

    private companion object {
        /** Android's largest font size (Settings → Display → Font size), 200 %. */
        const val LargestFontScale = 2f

        /** A text laid out on one line, with nothing of it cut off with «…». */
        val isWholeOnOneLine = SemanticsMatcher("whole on one line") { node ->
            val layouts = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
            // Not `hasVisualOverflow`: a text that does not wrap is laid out as wide as its place and reports overflow.
            layouts.single().let { it.lineCount == 1 && !it.isLineEllipsized(0) }
        }
    }
}
