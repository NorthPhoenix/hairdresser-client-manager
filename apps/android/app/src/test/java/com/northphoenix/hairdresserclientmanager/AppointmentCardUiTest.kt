package com.northphoenix.hairdresserclientmanager

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.northphoenix.hairdresserclientmanager.data.Appointment
import com.northphoenix.hairdresserclientmanager.data.AppointmentParticipant
import com.northphoenix.hairdresserclientmanager.data.AppointmentService
import com.northphoenix.hairdresserclientmanager.data.AppointmentStatus
import com.northphoenix.hairdresserclientmanager.data.LocationType
import com.northphoenix.hairdresserclientmanager.domain.TimeFormat
import com.northphoenix.hairdresserclientmanager.ui.LocalTimeFormat
import com.northphoenix.hairdresserclientmanager.ui.components.AppointmentCard
import com.northphoenix.hairdresserclientmanager.ui.components.CardQuestion
import com.northphoenix.hairdresserclientmanager.ui.components.ScreenPadding
import com.northphoenix.hairdresserclientmanager.ui.theme.HcmTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.ZoneId
import java.util.Locale

/**
 * An Appointment card, rendered, with what Home gives it: outcome chips, which give the Appointment
 * an outcome without opening it, or the reminder button with a question over it. Which of them Home
 * gives a card, and when it asks about a start at night, is Home's (HomeOutcomesTest, NightStartTest).
 * In Russian, as the Stylist uses the app.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// The emulator the app is tried on, a Pixel 7 (Robolectric's own screen is 320 dp wide), in Russian.
@Config(qualifiers = "ru-w411dp-h914dp-420dpi")
class AppointmentCardUiTest {
    @get:Rule
    val compose = createComposeRule()

    /** What the card was asked to do, in order: "open", an outcome's name, "remind", or a question's answer. */
    private val taps = mutableListOf<String>()

    private val appointment = Appointment(
        id = "a1",
        primaryClientId = "c1",
        primaryClientName = "Анна Петрова",
        participants = listOf(AppointmentParticipant(clientId = "c1", name = "Анна Петрова", isPrimary = true)),
        services = listOf(AppointmentService(id = "s1", clientId = "c1", name = "Стрижка", priceCents = 4000)),
        // 12:30 in Chicago.
        startsAt = "2026-12-23T18:30:00Z",
        status = AppointmentStatus.SCHEDULED,
        locationType = LocationType.IN_SALON,
    )

    /** The app's own text, in Russian. */
    private fun string(id: Int, vararg args: Any): String = RuntimeEnvironment.getApplication().getString(id, *args)

    private fun showCard(card: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalTimeFormat provides TimeFormat(Locale.forLanguageTag("ru"), ZoneId.of("America/Chicago"), 2026, uses24HourClock = true)) {
                HcmTheme {
                    // As on Home, inside its padding.
                    Box(Modifier.padding(horizontal = ScreenPadding)) { card() }
                }
            }
        }
    }

    /** How far into its chip the label of [outcome] starts: the chip's padding, and after it the icon and its gap when the icon is shown. */
    private fun labelInset(outcome: String): Float {
        val chip = compose.onNodeWithContentDescription("$outcome, Анна Петрова").getUnclippedBoundsInRoot()
        val label = compose.onNodeWithText(outcome, useUnmergedTree = true).getUnclippedBoundsInRoot()

        return (label.left - chip.left).value
    }

    @Test
    fun anOutcomeChipGivesTheOutcomeWithoutOpeningTheAppointment() {
        showCard {
            AppointmentCard(appointment, onClick = { taps += "open" }, onOutcome = { taps += it.name })
        }

        // Each chip is read out with the Client, as the chips of several cards sound alike.
        compose.onNodeWithContentDescription("Завершена, Анна Петрова").performClick()
        compose.onNodeWithContentDescription("Отменена, Анна Петрова").performClick()
        compose.onNodeWithContentDescription("Неявка, Анна Петрова").performClick()
        assertEquals(listOf("COMPLETED", "CANCELED", "NO_SHOW"), taps)

        // A tap anywhere else on the card opens the Appointment.
        compose.onNodeWithText("12:30").performClick()
        assertEquals("open", taps.last())
    }

    @Test
    fun theThreeOutcomeChipsFitOnOneLineAtTheUsualFontSize() {
        showCard {
            AppointmentCard(appointment, onClick = {}, onOutcome = {})
        }
        val completed = compose.onNodeWithContentDescription("Завершена, Анна Петрова").getUnclippedBoundsInRoot()
        val noShow = compose.onNodeWithContentDescription("Неявка, Анна Петрова").getUnclippedBoundsInRoot()

        assertEquals(completed.top.value, noShow.top.value, 0.5f)
        // With the icon before «Завершена»: 12 dp of padding, the 16 dp icon and 6 dp between them.
        assertEquals(34f, labelInset("Завершена"), 0.5f)
    }

    @Test
    // A 360 dp phone at the usual font size, as a screen of 1080 px at 480 dpi, with bold text on.
    @Config(qualifiers = "ru-w360dp-h772dp-480dpi")
    fun theThreeOutcomeChipsFitOnOneLineOfA360DpPhoneWithBoldTextWithoutTheIcon() {
        showCard {
            BoldText { AppointmentCard(appointment, onClick = {}, onOutcome = {}) }
        }
        val completed = compose.onNodeWithContentDescription("Завершена, Анна Петрова").getUnclippedBoundsInRoot()
        val noShow = compose.onNodeWithContentDescription("Неявка, Анна Петрова").getUnclippedBoundsInRoot()

        assertEquals("«Неявка» on the line of «Завершена»", completed.top.value, noShow.top.value, 0.5f)
        // No icon before «Завершена», only the chip's padding: that is what makes the three fit.
        assertEquals(12f, labelInset("Завершена"), 0.5f)
        for (label in listOf("Завершена", "Отменена", "Неявка")) {
            compose.onNodeWithText(label, useUnmergedTree = true).assert(isWholeOnOneLine)
        }
    }

    @Test
    @Config(fontScale = 2f)
    fun theOutcomeChipsGoOnToAnotherLineAtTheLargestFontSize() {
        showCard {
            AppointmentCard(appointment, onClick = {}, onOutcome = {})
        }
        val completed = compose.onNodeWithContentDescription("Завершена, Анна Петрова").getUnclippedBoundsInRoot()
        val noShow = compose.onNodeWithContentDescription("Неявка, Анна Петрова").getUnclippedBoundsInRoot()

        assertTrue("«Неявка» on a line under «Завершена»", noShow.top >= completed.bottom)
        // Leaving the icon out would not make them fit, so it stays.
        assertEquals(34f, labelInset("Завершена"), 0.5f)
        // Each label still whole on its chip (a chip's label is cut, not wrapped, when it is too wide).
        for (label in listOf("Завершена", "Отменена", "Неявка")) {
            compose.onNodeWithText(label, useUnmergedTree = true).assert(isWholeOnOneLine)
        }
    }

    /**
     * The card with outcome chips laid out as usual and in a box as tall as its intrinsic height (IntrinsicSize.Min):
     * both as tall as each other, so the chips' intrinsic height is the height they take, one line or more.
     */
    private fun assertTheIntrinsicHeightIsTheHeight(bold: Boolean = false) {
        val card = @Composable { AppointmentCard(appointment, onClick = {}, onOutcome = {}) }

        showCard {
            Column {
                Box(Modifier.testTag("as usual")) { if (bold) BoldText(card) else card() }
                Box(Modifier.height(IntrinsicSize.Min).testTag("intrinsic")) { if (bold) BoldText(card) else card() }
            }
        }
        val usual = compose.onNodeWithTag("as usual").getUnclippedBoundsInRoot()
        val intrinsic = compose.onNodeWithTag("intrinsic").getUnclippedBoundsInRoot()

        assertEquals((usual.bottom - usual.top).value, (intrinsic.bottom - intrinsic.top).value, 0.5f)
    }

    @Test
    fun aCardSizedByItsIntrinsicHeightIsAsTallAsItsChipsOnOneLine() = assertTheIntrinsicHeightIsTheHeight()

    @Test
    @Config(qualifiers = "ru-w360dp-h772dp-480dpi")
    fun aCardSizedByItsIntrinsicHeightIsAsTallAsItsChipsWithoutTheIcon() = assertTheIntrinsicHeightIsTheHeight(bold = true)

    @Test
    @Config(fontScale = 2f)
    fun aCardSizedByItsIntrinsicHeightIsAsTallAsItsChipsOnTwoLines() = assertTheIntrinsicHeightIsTheHeight()

    @Test
    fun theReminderButtonSaysWhenTheLastOneWent() {
        showCard {
            AppointmentCard(appointment, onClick = { taps += "open" }, onRemind = { taps += "remind" }, reminded = string(R.string.reminded_at, "09:15"))
        }

        // The label's own node: the card merges its text into the node a tap opens it from.
        compose.onNodeWithText("Напомнено 09:15", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Напомнить снова, Анна Петрова").performClick()
        assertEquals(listOf("remind"), taps)
    }

    @Test
    fun theQuestionBeforeAReminderAtNightComesOverTheButtonWithBothAnswers() {
        showCard {
            AppointmentCard(
                // 23:00 in Chicago.
                appointment.copy(startsAt = "2026-12-24T05:00:00Z"),
                onClick = { taps += "open" },
                onRemind = { taps += "remind" },
                // In Home's words, for a start at 23:00.
                question = CardQuestion(
                    text = string(R.string.night_start_question, "23:00", "11:00"),
                    action = string(R.string.night_start_change, "11:00"),
                    onAction = { taps += "change" },
                    secondAction = string(R.string.night_start_keep),
                    onSecondAction = { taps += "keep" },
                ),
            )
        }
        // The text's own node: the card merges what it holds into the node a tap opens it from.
        val question = compose.onNodeWithText("Начало в 23:00. Может быть, в 11:00?", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val remind = compose.onNodeWithContentDescription("Напомнить, Анна Петрова").getUnclippedBoundsInRoot()

        assertTrue("the question over the button", question.bottom <= remind.top)

        compose.onNodeWithText("Время верное").performClick()
        compose.onNodeWithText("Изменить на 11:00").performClick()
        // Neither answer sends the reminder nor opens the Appointment.
        assertEquals(listOf("keep", "change"), taps)
    }
}
