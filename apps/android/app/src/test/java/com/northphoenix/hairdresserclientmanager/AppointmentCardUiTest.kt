package com.northphoenix.hairdresserclientmanager

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.ZoneId
import java.util.Locale

/**
 * An Appointment card as Home shows it, rendered: the outcome chips of a visit that has started,
 * which give it an outcome without opening it, and the reminder button of one that has not, with
 * the question that comes before a reminder at night. In Russian, as the Stylist uses the app.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// A phone 411 dp wide (Robolectric's own screen is 320 dp), in Russian.
@Config(qualifiers = "ru-w411dp-h914dp-xxhdpi")
class AppointmentCardUiTest {
    @get:Rule
    val compose = createComposeRule()

    /** What the card was asked to do, in order: "open", an outcome's name, "remind", or a question's answer. */
    private val taps = mutableListOf<String>()

    private val appointment = Appointment(
        id = "a1",
        primaryClientId = "c1",
        primaryClientName = "Наташа Орлова",
        participants = listOf(AppointmentParticipant(clientId = "c1", name = "Наташа Орлова", isPrimary = true)),
        services = listOf(AppointmentService(id = "s1", clientId = "c1", name = "Стрижка", priceCents = 4000)),
        // 12:30 in Chicago.
        startsAt = "2026-12-23T18:30:00Z",
        status = AppointmentStatus.SCHEDULED,
        locationType = LocationType.IN_SALON,
    )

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

    @Test
    fun anOutcomeChipGivesTheOutcomeWithoutOpeningTheAppointment() {
        showCard {
            AppointmentCard(appointment, onClick = { taps += "open" }, onOutcome = { taps += it.name })
        }

        // Each chip is read out with the Client, as the chips of several cards sound alike.
        compose.onNodeWithContentDescription("Завершена, Наташа Орлова").performClick()
        compose.onNodeWithContentDescription("Отменена, Наташа Орлова").performClick()
        compose.onNodeWithContentDescription("Неявка, Наташа Орлова").performClick()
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
        val completed = compose.onNodeWithContentDescription("Завершена, Наташа Орлова").getUnclippedBoundsInRoot()
        val noShow = compose.onNodeWithContentDescription("Неявка, Наташа Орлова").getUnclippedBoundsInRoot()

        assertEquals(completed.top.value, noShow.top.value, 0.5f)
    }

    @Test
    fun theReminderButtonSaysWhenTheLastOneWent() {
        showCard {
            AppointmentCard(appointment, onClick = { taps += "open" }, onRemind = { taps += "remind" }, reminded = "Напомнили в 09:15")
        }

        compose.onNodeWithText("Напомнили в 09:15").assertIsDisplayed()
        compose.onNodeWithContentDescription("Напомнить снова, Наташа Орлова").performClick()
        assertEquals(listOf("remind"), taps)
        // No outcome chips on a card that offers the reminder.
        compose.onNodeWithContentDescription("Завершена, Наташа Орлова").assertDoesNotExist()
    }

    @Test
    fun theQuestionBeforeAReminderAtNightComesOverTheButtonWithBothAnswers() {
        showCard {
            AppointmentCard(
                appointment,
                onClick = { taps += "open" },
                onRemind = { taps += "remind" },
                question = CardQuestion(
                    text = "Начало в 23:00. Может быть, 11:00?",
                    action = "Изменить на 11:00",
                    onAction = { taps += "change" },
                    secondAction = "Время верное",
                    onSecondAction = { taps += "keep" },
                ),
            )
        }
        // The text's own node: the card merges what it holds into the node a tap opens it from.
        val question = compose.onNodeWithText("Начало в 23:00. Может быть, 11:00?", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val remind = compose.onNodeWithContentDescription("Напомнить, Наташа Орлова").getUnclippedBoundsInRoot()

        assertTrue("the question over the button", question.bottom <= remind.top)

        compose.onNodeWithText("Время верное").performClick()
        compose.onNodeWithText("Изменить на 11:00").performClick()
        // Neither answer sends the reminder nor opens the Appointment.
        assertEquals(listOf("keep", "change"), taps)
    }
}
