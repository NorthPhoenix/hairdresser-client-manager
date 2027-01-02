package com.northphoenix.hairdresserclientmanager

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertAll
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.northphoenix.hairdresserclientmanager.data.ClientProfile
import com.northphoenix.hairdresserclientmanager.data.Language
import com.northphoenix.hairdresserclientmanager.domain.ClientVisits
import com.northphoenix.hairdresserclientmanager.ui.components.ScreenPadding
import com.northphoenix.hairdresserclientmanager.ui.screens.QuickActions
import com.northphoenix.hairdresserclientmanager.ui.screens.VisitStats
import com.northphoenix.hairdresserclientmanager.ui.theme.HcmTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * The two rows of tiles at the top of a Client Profile: call, text and the map, and the visit
 * figures. Each row keeps its tiles side by side while the longest word of each fits its share of
 * the width, and stacks them otherwise. In Russian, as the Stylist uses the app.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// A 360 dp phone at the usual font size, as a screen of 1080 px at 480 dpi.
@Config(qualifiers = "ru-w360dp-h772dp-480dpi")
class ClientProfileTilesUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val client = ClientProfile(
        id = "c1",
        name = "Анна Петрова",
        language = Language.RU,
        phone = "(512) 555-0100",
        address = "18 Barton Springs Rd, Austin, TX",
    )

    private val today = LocalDate.of(2026, 12, 31)

    /** A Client who comes about once in eleven months, as long a word as the figures have: «месяцев». */
    private val visits = ClientVisits.Summary(
        visits = 12,
        lastVisit = today.minusMonths(11),
        usualInterval = ClientVisits.Span(ClientVisits.SpanUnit.MONTHS, 11),
        next = null,
    )

    private fun show(content: @Composable () -> Unit) {
        compose.setContent {
            HcmTheme {
                // As on the profile, inside the screen's padding.
                Box(Modifier.padding(horizontal = ScreenPadding)) { BoldText(content) }
            }
        }
    }

    private fun top(text: String) = compose.onNodeWithText(text, substring = true, useUnmergedTree = true).getUnclippedBoundsInRoot().top.value

    @Test
    fun boldTextDrawsTheLabelsWider() {
        // Else the tests here would pass without trying bold text at all.
        compose.setContent {
            HcmTheme {
                Column {
                    Text("Позвонить", style = MaterialTheme.typography.labelLarge, modifier = Modifier.testTag("regular"))
                    BoldText { Text("Позвонить", style = MaterialTheme.typography.labelLarge, modifier = Modifier.testTag("bold")) }
                }
            }
        }
        val regular = compose.onNodeWithTag("regular").getUnclippedBoundsInRoot()
        val bold = compose.onNodeWithTag("bold").getUnclippedBoundsInRoot()

        assertTrue("bold wider than regular", bold.right - bold.left > regular.right - regular.left)
    }

    @Test
    fun callTextAndTheMapStaySideBySideOnA360DpPhoneWithBoldText() {
        show { QuickActions(client, onFailed = {}) }

        assertEquals("«SMS» beside «Позвонить»", top("Позвонить"), top("SMS"), 0.5f)
        assertEquals("«Карта» beside «Позвонить»", top("Позвонить"), top("Карта"), 0.5f)
        // One word, so not broken inside means whole on its line (the label is centred, which isWholeOnOneLine cannot read).
        compose.onNodeWithText("Позвонить", useUnmergedTree = true).assert(noWordBrokenInside)
    }

    @Test
    fun theThreeVisitFiguresStaySideBySideOnA360DpPhoneWithBoldText() {
        show { VisitStats(visits, today) }

        assertEquals("«Обычно» beside «Последний визит»", top("Последний визит"), top("Обычно"), 0.5f)
        assertEquals("«Визитов» beside «Последний визит»", top("Последний визит"), top("Визитов"), 0.5f)
        // Words go on to the next line whole, never broken inside.
        // «Последний визит»; «11 месяцев назад» and «раз в 11 месяцев».
        for ((word, count) in listOf("Последний" to 1, "месяцев" to 2)) {
            compose.onAllNodesWithText(word, substring = true, useUnmergedTree = true).assertCountEquals(count).assertAll(noWordBrokenInside)
        }
    }

    @Test
    @Config(fontScale = 2f)
    fun atTheLargestFontSizeTheTilesGoOneUnderTheOther() {
        show {
            Column {
                QuickActions(client, onFailed = {})
                VisitStats(visits, today)
            }
        }

        assertTrue("«SMS» under «Позвонить»", top("SMS") > top("Позвонить"))
        assertTrue("«Визитов» under «Последний визит»", top("Визитов") > top("Последний визит"))
        compose.onNodeWithText("Позвонить", useUnmergedTree = true).assert(noWordBrokenInside)
    }
}
