package com.northphoenix.hairdresserclientmanager

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import com.northphoenix.hairdresserclientmanager.data.Appointment
import com.northphoenix.hairdresserclientmanager.data.AppointmentParticipant
import com.northphoenix.hairdresserclientmanager.data.AppointmentService
import com.northphoenix.hairdresserclientmanager.data.AppointmentStatus
import com.northphoenix.hairdresserclientmanager.data.LocationType
import com.northphoenix.hairdresserclientmanager.ui.components.ChipGrid
import com.northphoenix.hairdresserclientmanager.ui.components.ChoiceChip
import com.northphoenix.hairdresserclientmanager.ui.components.ScreenPadding
import com.northphoenix.hairdresserclientmanager.ui.screens.TotalsCard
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
import kotlin.math.abs

/**
 * The Tip's chips on the Appointment screen's «Цена и чаевые»: «Нет», the four amounts and
 * «Другая…», in even lines of equal chips, three and three on a phone, each text whole on one
 * line. In Russian, as the Stylist uses the app.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// The Stylist's phone: 360 dp wide (a screen of 1080 px at 480 dpi, display size one step up).
@Config(qualifiers = "ru-w360dp-h772dp-480dpi")
class TipChipsUiTest {
    @get:Rule
    val compose = createComposeRule()

    /** The Tips the card was asked to save, in order. */
    private val saved = mutableListOf<Long?>()

    /** Each time the card asked to open (true) or close (false) the field for a Tip of her own. */
    private val fieldOpened = mutableListOf<Boolean>()

    private val completed = Appointment(
        id = "a1",
        primaryClientId = "c1",
        primaryClientName = "Анна Петрова",
        participants = listOf(AppointmentParticipant(clientId = "c1", name = "Анна Петрова", isPrimary = true)),
        services = listOf(AppointmentService(id = "s1", clientId = "c1", name = "Стрижка", priceCents = 8500)),
        startsAt = "2026-12-31T15:30:00Z",
        status = AppointmentStatus.COMPLETED,
        locationType = LocationType.IN_SALON,
    )

    private fun string(id: Int): String = RuntimeEnvironment.getApplication().getString(id)

    private val none get() = string(R.string.appointment_tip_none)
    private val other get() = string(R.string.appointment_tip_other)

    /**
     * The card as the Appointment screen shows it, inside its padding, with "Bold text" on or off.
     * A Tip it saves is the Appointment's at once, as the screen has it once the save is back.
     */
    private fun show(appointment: Appointment = completed, bold: Boolean = true, fontScale: Float? = null) {
        val shown = mutableStateOf(appointment)
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale ?: density.fontScale)) {
                HcmTheme {
                    Box(Modifier.padding(horizontal = ScreenPadding)) {
                        BoldTextWhen(bold) {
                            TotalsCard(
                                appointment = shown.value,
                                overrideText = "",
                                onOverrideText = {},
                                onSaveOverride = {},
                                tipText = "",
                                onTipText = {},
                                tipFieldOpen = false,
                                onTipFieldOpen = { fieldOpened += it },
                                onSaveTip = {
                                    saved += it
                                    shown.value = shown.value.copy(tipCents = it)
                                },
                                tipSuggestionCents = null,
                                onTakeTipSuggestion = {},
                                onRefuseTipSuggestion = {},
                            )
                        }
                    }
                }
            }
        }
    }

    /**
     * [content]'s text as a phone with Android's "Bold text" on draws it (Android 12 and later):
     * Compose reads `Configuration.fontWeightAdjustment` (300) where it makes its font resolver.
     */
    @Composable
    private fun BoldTextWhen(bold: Boolean, content: @Composable () -> Unit) {
        if (!bold) return content()
        val context = LocalContext.current
        val configuration = LocalConfiguration.current
        val resolver = remember(context, configuration) {
            createFontFamilyResolver(context.createConfigurationContext(Configuration(configuration).apply { fontWeightAdjustment = 300 }))
        }

        CompositionLocalProvider(LocalFontFamilyResolver provides resolver, content = content)
    }

    /** Where the chip with [text] is: the whole chip, not only its text. */
    private fun chip(text: String): DpRect = compose.onNodeWithText(text).getUnclippedBoundsInRoot()

    private fun assertWhole(texts: List<String>) = texts.forEach { compose.onNodeWithText(it, useUnmergedTree = true).assert(isWholeOnOneLine) }

    /** The chips' lines from the top, each the texts on it from the left. */
    private fun lines(texts: List<String>): List<List<String>> =
        texts.groupBy { chip(it).top.value.toInt() }.toSortedMap().values.map { line -> line.sortedBy { chip(it).left.value } }

    private fun assertEqualWidths(texts: List<String>) {
        val widths = texts.map { chip(it).let { bounds -> bounds.right.value - bounds.left.value } }
        assertTrue("chip widths $widths", widths.all { abs(it - widths.first()) < 0.5f })
    }

    private val ru get() = listOf(none, "$5", "$10", "$15", "$20", other)

    @Test
    fun onTheStylistsPhoneTheSixChipsGoThreeAndThreeInEqualColumns() {
        show()

        assertEquals(listOf(listOf(none, "$5", "$10"), listOf("$15", "$20", other)), lines(ru))
        assertEqualWidths(ru)
        assertWhole(ru)
        // The columns line up: each chip of the second line is under one of the first.
        assertEquals(chip(none).left.value, chip("$15").left.value, 0.5f)
        assertEquals(chip("$10").right.value, chip(other).right.value, 0.5f)
    }

    @Test
    @Config(qualifiers = "ru-w411dp-h914dp-420dpi")
    fun onAWiderPhoneWithoutBoldTextToo() {
        // Today's flow left «Другая…» alone on a second line there.
        show(bold = false)

        assertEquals(listOf(listOf(none, "$5", "$10"), listOf("$15", "$20", other)), lines(ru))
        assertEqualWidths(ru)
        assertWhole(ru)
    }

    @Test
    @Config(qualifiers = "en-w360dp-h772dp-480dpi")
    fun inEnglish() {
        show()
        val en = listOf(none, "$5", "$10", "$15", "$20", other)

        assertEquals("None", none)
        assertEquals(listOf(listOf(none, "$5", "$10"), listOf("$15", "$20", other)), lines(en))
        assertWhole(en)
    }

    @Test
    fun atTwiceTheTextSizeTheyGoTwoAndTwoAndTwoWhole() {
        show(fontScale = 2f)

        assertEquals(listOf(listOf(none, "$5"), listOf("$10", "$15"), listOf("$20", other)), lines(ru))
        assertEqualWidths(ru)
        assertWhole(ru)
    }

    @Test
    fun aTipOfHerOwnShowsOnTheLastChipWhichIsPicked() {
        show(completed.copy(tipCents = 5500))

        assertEquals(listOf(listOf(none, "$5", "$10"), listOf("$15", "$20", "$55")), lines(listOf(none, "$5", "$10", "$15", "$20", "$55")))
        compose.onNodeWithText("$55").assertIsSelected()
        assertWhole(listOf("$55"))
        // The room kept for «Другая…» is not read out: the chip is «$55» only.
        compose.onAllNodesWithText(other).assertCountEquals(0)
        compose.onAllNodesWithText(other, useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    @Config(qualifiers = "ru-w411dp-h914dp-420dpi")
    fun aTipOfHerOwnMovesNoChipOnAWiderPhone() {
        // Every amount chip asks only for the 48 dp of a control: without room kept for «Другая…»,
        // all six would fit on one line of this card once «$25» took its place, and every chip would move.
        show(completed.copy(tipCents = 2500), bold = false)
        val own = listOf(none, "$5", "$10", "$15", "$20", "$25")

        assertEquals(listOf(listOf(none, "$5", "$10"), listOf("$15", "$20", "$25")), lines(own))
        assertEqualWidths(own)
    }

    @Test
    @Config(qualifiers = "ru-w411dp-h914dp-420dpi")
    fun pickingAnAmountInPlaceOfHerOwnMovesNoChip() {
        show(completed.copy(tipCents = 2500), bold = false)
        val before = listOf(none, "$5", "$10", "$15", "$20").associateWith { chip(it) } + (other to chip("$25"))

        compose.onNodeWithText("$10").performClick()
        compose.waitForIdle()

        assertEquals(listOf(1000L), saved)
        compose.onNodeWithText("$10").assertIsSelected()
        before.forEach { (text, bounds) -> assertEquals(text, bounds, chip(text)) }
    }

    @Test
    fun aTipOfHerOwnKeepsTwoColumnsWhereOtherNeedsThem() {
        // At 1.3 times the text size «Другая…» needs more than a third of the card, so two columns, also with «$25» on it.
        show(completed.copy(tipCents = 2500), fontScale = 1.3f)

        assertEquals(listOf(listOf(none, "$5"), listOf("$10", "$15"), listOf("$20", "$25")), lines(listOf(none, "$5", "$10", "$15", "$20", "$25")))
    }

    @Test
    fun aChipSavesItsAmountAsBefore() {
        show()

        compose.onNodeWithText("$10").performClick()
        compose.onNodeWithText(none).performClick()
        compose.onNodeWithText(other).performClick()

        assertEquals(listOf(1000L, null), saved)
        // «Другая…» opens the field for an amount of her own, and each amount chip closed it.
        assertEquals(listOf(false, false, true), fieldOpened)
    }

    @Test
    fun aGridSizedByItsIntrinsicHeightIsAsTallAsItsLines() {
        // A row as tall as its tallest child asks the grid's intrinsic height at its width: two lines, not six.
        compose.setContent {
            HcmTheme {
                Box(Modifier.padding(horizontal = ScreenPadding)) {
                    Row(Modifier.height(IntrinsicSize.Min).testTag("row")) {
                        ChipGrid(Modifier.weight(1f)) {
                            ru.forEach { ChoiceChip(it, selected = false, onClick = {}, inGrid = true) }
                        }
                    }
                }
            }
        }

        assertEquals(listOf(listOf(none, "$5", "$10"), listOf("$15", "$20", other)), lines(ru))
        val row = compose.onNodeWithTag("row").getUnclippedBoundsInRoot()
        val bottom = chip(other).bottom.value
        // The chips' own bounds leave out the room Material keeps around a control to be 48 dp tall.
        assertEquals(bottom, row.bottom.value, 4.5f)
    }
}
