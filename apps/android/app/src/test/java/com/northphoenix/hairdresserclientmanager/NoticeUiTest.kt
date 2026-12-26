package com.northphoenix.hairdresserclientmanager

import android.view.View
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertTouchWidthIsEqualTo
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.northphoenix.hairdresserclientmanager.ui.HcmSnackbarHost
import com.northphoenix.hairdresserclientmanager.ui.LocalSnackbarHostState
import com.northphoenix.hairdresserclientmanager.ui.NoticeVisuals
import com.northphoenix.hairdresserclientmanager.ui.theme.HcmTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A notice, rendered as every screen and sheet shows it: it can be closed before its time is up, by
 * its X or by swiping it off to either side, and closing it never does what its button offers.
 * In Russian, as the Stylist uses the app.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// The emulator the app is tried on, a Pixel 7 (Robolectric's own screen is 320 dp wide), in Russian.
@Config(qualifiers = "ru-w411dp-h914dp-420dpi")
class NoticeUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val hostState = SnackbarHostState()

    private lateinit var scope: CoroutineScope

    private lateinit var view: View

    /** How each notice ended, in order: closed (Dismissed) or its button tapped (ActionPerformed). */
    private val results = mutableListOf<SnackbarResult>()

    /** Taps that reached the screen under the notices. */
    private var screenTaps = 0

    /** The app's own text, in the test's language. */
    private fun string(id: Int, vararg args: Any): String = RuntimeEnvironment.getApplication().getString(id, *args)

    /** A Home outcome's notice, with «Отменить» as the app shows it after a chip. */
    private fun outcomeNotice(name: String = "Ольга Иванова", outcome: Int = R.string.home_outcome_completed) = NoticeVisuals(
        message = string(outcome, name),
        messageRes = outcome,
        isError = false,
        args = listOf(name),
        actionRes = R.string.notice_undo,
        actionLabel = string(R.string.notice_undo),
    )

    private fun errorNotice() = NoticeVisuals(
        message = string(R.string.error_already_saved_as_before),
        messageRes = R.string.error_already_saved_as_before,
        isError = true,
    )

    /** Shows [notice] as HcmApp does: it replaces whatever is showing instead of queueing behind it. */
    private fun show(notice: NoticeVisuals) {
        compose.runOnIdle {
            hostState.currentSnackbarData?.dismiss()
            scope.launch { results += hostState.showSnackbar(notice) }
        }
        compose.waitForIdle()
    }

    private fun setUp() {
        compose.setContent {
            scope = rememberCoroutineScope()
            view = LocalView.current
            CompositionLocalProvider(LocalSnackbarHostState provides hostState) {
                HcmTheme {
                    Box(Modifier.fillMaxSize()) {
                        // A screen that counts the taps it gets, with the notices over it at the bottom, as a Scaffold puts them.
                        Box(Modifier.fillMaxSize().clickable { screenTaps++ })
                        HcmSnackbarHost(Modifier.align(Alignment.BottomCenter))
                    }
                }
            }
        }
    }

    private fun closeLabel() = string(R.string.notice_close)

    @Test
    fun theXClosesANoticeWithoutDoingWhatItsButtonOffers() {
        setUp()
        show(outcomeNotice())
        compose.onNodeWithText("Ольга Иванова — завершена").assertIsDisplayed()

        compose.onNodeWithContentDescription("Закрыть уведомление").performClick()
        compose.waitForIdle()

        assertEquals(listOf(SnackbarResult.Dismissed), results)
        compose.onNodeWithText("Ольга Иванова — завершена").assertDoesNotExist()
    }

    @Test
    fun theButtonStillDoesWhatItOffers() {
        setUp()
        show(outcomeNotice())

        compose.onNodeWithText("Отменить").performClick()
        compose.waitForIdle()

        assertEquals(listOf(SnackbarResult.ActionPerformed), results)
    }

    @Test
    fun aSwipeToEitherSideClosesANoticeWithoutDoingWhatItsButtonOffers() {
        setUp()
        show(outcomeNotice())
        compose.onNodeWithText("Ольга Иванова — завершена").performTouchInput { swipeRight() }
        compose.waitForIdle()
        compose.onNodeWithText("Ольга Иванова — завершена").assertDoesNotExist()

        show(outcomeNotice("Анна Петрова"))
        compose.onNodeWithText("Анна Петрова — завершена").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        compose.onNodeWithText("Анна Петрова — завершена").assertDoesNotExist()

        assertEquals(listOf(SnackbarResult.Dismissed, SnackbarResult.Dismissed), results)
    }

    @Test
    fun aSwipeThatStartsOnTheButtonClosesTheNoticeWithoutDoingWhatTheButtonOffers() {
        setUp()
        show(outcomeNotice())

        compose.onNodeWithText("Отменить").performTouchInput { swipeLeft() }
        compose.waitForIdle()

        assertEquals(listOf(SnackbarResult.Dismissed), results)
    }

    @Test
    fun aTapBesideTheNoticeStillReachesTheScreenUnderIt() {
        setUp()
        show(outcomeNotice())
        val notice = compose.onNodeWithText("Ольга Иванова — завершена").getUnclippedBoundsInRoot()

        // In the 16 dp margin to the left of the notice, at the height of its text.
        compose.onRoot().performTouchInput { click(Offset(8.dp.toPx(), ((notice.top + notice.bottom) / 2).toPx())) }
        compose.waitForIdle()

        assertEquals(1, screenTaps)
        assertTrue("the notice is still up", results.isEmpty())
    }

    @Test
    fun aNoticeThatComesWhileOneIsBeingDraggedAppearsInPlace() {
        setUp()
        show(outcomeNotice())
        val first = compose.onNodeWithText("Ольга Иванова — завершена").getUnclippedBoundsInRoot()
        compose.onNodeWithText("Ольга Иванова — завершена").performTouchInput {
            down(center)
            moveBy(Offset(30.dp.toPx(), 0f))
        }

        show(outcomeNotice("Анна Петрова"))
        compose.onRoot().performTouchInput { up() }
        compose.waitForIdle()

        compose.onNodeWithText("Анна Петрова — завершена").assertIsDisplayed()
        assertEquals(first.left.value, compose.onNodeWithText("Анна Петрова — завершена").getUnclippedBoundsInRoot().left.value, 0.5f)
        assertEquals(listOf(SnackbarResult.Dismissed), results)
    }

    @Test
    fun aSwipeThatStartsOnTheNoticeNearTheScreensEdgeIsNotTakenForBack() {
        setUp()
        show(outcomeNotice())
        val notice = compose.onNodeWithText("Ольга Иванова — завершена").getUnclippedBoundsInRoot()
        val density = view.resources.displayMetrics.density

        // Android leaves the swipes that start in these to the app, also inside its Back strips at the screen's edges.
        val excluded = compose.runOnIdle { view.systemGestureExclusionRects }
        val textMiddle = ((notice.top + notice.bottom) / 2).value * density
        assertTrue(
            "the notice, from margin to margin, kept from Back: $excluded",
            excluded.any { it.left <= 16 * density + 1 && it.right >= view.width - 16 * density - 1 && it.top < textMiddle && it.bottom > textMiddle },
        )
    }

    @Test
    fun aNoticeThatRunsOutOfTimeWhileHeldGoesAndTheNextOneAppearsInPlace() {
        setUp()
        show(outcomeNotice())
        val first = compose.onNodeWithText("Ольга Иванова — завершена").getUnclippedBoundsInRoot()
        compose.onNodeWithText("Ольга Иванова — завершена").performTouchInput {
            down(center)
            moveBy(Offset(30.dp.toPx(), 0f))
        }

        // A notice with a button stays 10 s, also while a finger holds it.
        compose.mainClock.advanceTimeBy(11_000)
        compose.onRoot().performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(listOf(SnackbarResult.Dismissed), results)

        show(outcomeNotice("Анна Петрова"))
        assertEquals(first.left.value, compose.onNodeWithText("Анна Петрова — завершена").getUnclippedBoundsInRoot().left.value, 0.5f)
    }

    @Test
    fun aShortSlowDragLeavesTheNoticeWhereItWas() {
        setUp()
        show(outcomeNotice())
        val before = compose.onNodeWithText("Ольга Иванова — завершена").getUnclippedBoundsInRoot()

        // Less than the 56 dp a slow swipe needs. A quick flick past Android's touch slop closes it, as Android's own notices do.
        compose.onNodeWithText("Ольга Иванова — завершена").performTouchInput {
            swipe(center, center + Offset(30.dp.toPx(), 0f), durationMillis = 1_000)
        }
        compose.waitForIdle()

        assertTrue("the notice is still up", results.isEmpty())
        assertEquals(before.left.value, compose.onNodeWithText("Ольга Иванова — завершена").getUnclippedBoundsInRoot().left.value, 0.5f)
    }

    @Test
    fun aNoticeAfterOneSwipedAwayAppearsInPlace() {
        setUp()
        show(outcomeNotice())
        val first = compose.onNodeWithText("Ольга Иванова — завершена").getUnclippedBoundsInRoot()
        compose.onNodeWithText("Ольга Иванова — завершена").performTouchInput { swipeRight() }
        compose.waitForIdle()

        show(outcomeNotice("Анна Петрова"))

        compose.onNodeWithText("Анна Петрова — завершена").assertIsDisplayed()
        assertEquals(first.left.value, compose.onNodeWithText("Анна Петрова — завершена").getUnclippedBoundsInRoot().left.value, 0.5f)
        assertEquals(listOf(SnackbarResult.Dismissed), results)
    }

    @Test
    fun anErrorNoticeHasTheXToo() {
        setUp()
        show(errorNotice())

        compose.onNodeWithContentDescription(closeLabel()).performClick()
        compose.waitForIdle()

        assertEquals(listOf(SnackbarResult.Dismissed), results)
        compose.onNodeWithText(string(R.string.error_already_saved_as_before)).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "ru-w360dp-h800dp-420dpi")
    fun onANarrowPhoneTheButtonAndTheXStayWholeBesideALongText() {
        setUp()
        show(outcomeNotice("Александра Константинопольская-Преображенская"))
        val notice = compose.onNodeWithText("Александра Константинопольская-Преображенская — завершена").getUnclippedBoundsInRoot()
        val button = compose.onNodeWithText("Отменить").getUnclippedBoundsInRoot()
        val close = compose.onNodeWithContentDescription("Закрыть уведомление").getUnclippedBoundsInRoot()
        val screen = compose.onRoot().getUnclippedBoundsInRoot()

        // The text wraps beside them; the button and the X are side by side, inside the screen.
        assertTrue("text before the button", notice.right <= button.left)
        assertTrue("button before the X", button.right <= close.left)
        assertTrue("the X inside the screen", close.right <= screen.right)
        // Drawn 40 dp wide; a touch reaches it within 48 dp, the size Android asks of a control.
        compose.onNodeWithContentDescription("Закрыть уведомление").assertTouchWidthIsEqualTo(48.dp).assertTouchHeightIsEqualTo(48.dp)
        compose.onNodeWithText("Александра Константинопольская-Преображенская — завершена").assert(wraps).assert(breaksOnlyBetweenWords)
    }

    @Test
    @Config(qualifiers = "ru-w360dp-h800dp-420dpi", fontScale = 2f)
    fun atTheLargestTextOnANarrowPhoneTheButtonGoesUnderTheTextSoNoWordIsBroken() {
        setUp()
        show(outcomeNotice())
        val text = compose.onNodeWithText("Ольга Иванова — завершена").getUnclippedBoundsInRoot()
        val button = compose.onNodeWithText("Отменить").getUnclippedBoundsInRoot()
        val close = compose.onNodeWithContentDescription("Закрыть уведомление").getUnclippedBoundsInRoot()

        assertTrue("the button under the text", button.top >= text.bottom)
        assertTrue("the X beside the button", button.right <= close.left && close.top < button.bottom)
        compose.onNodeWithText("Ольга Иванова — завершена").assert(breaksOnlyBetweenWords)
    }

    @Test
    @Config(qualifiers = "ru-w360dp-h800dp-420dpi", fontScale = 2f)
    fun aClientNamedByTheirPhoneNumberKeepsTheNumberWholeAtTheLargestText() {
        setUp()
        // A contact imported without a name is named by its number.
        show(outcomeNotice("+7 912 345-67-89", R.string.home_outcome_no_show))
        val text = compose.onNodeWithText("+7 912 345-67-89 — неявка").getUnclippedBoundsInRoot()
        val button = compose.onNodeWithText("Отменить").getUnclippedBoundsInRoot()

        // Android does not break a number at its hyphens: «неявка» would fit beside the button, «345-67-89» does not.
        assertTrue("the button under the text", button.top >= text.bottom)
        compose.onNodeWithText("+7 912 345-67-89 — неявка").assert(breaksOnlyBetweenWords)
    }

    @Test
    @Config(qualifiers = "ru-w411dp-h914dp-420dpi", fontScale = 2f)
    fun atTheLargestTextOnAWiderPhoneTheButtonStaysBesideTheText() {
        setUp()
        show(outcomeNotice())
        val text = compose.onNodeWithText("Ольга Иванова — завершена").getUnclippedBoundsInRoot()
        val button = compose.onNodeWithText("Отменить").getUnclippedBoundsInRoot()

        assertTrue("the button beside the text", text.right <= button.left)
        compose.onNodeWithText("Ольга Иванова — завершена").assert(breaksOnlyBetweenWords)
    }

    @Test
    @Config(qualifiers = "en-w411dp-h914dp-420dpi")
    fun theXIsReadOutInEnglishToo() {
        setUp()
        show(errorNotice())

        compose.onNodeWithContentDescription("Close notice").assertIsDisplayed()
    }

    @Test
    fun aNoticeTimesOutAsBeforeWhenNothingIsDone() {
        setUp()
        show(outcomeNotice())
        // A notice with a button stays 10 s.
        compose.mainClock.advanceTimeBy(11_000)
        compose.waitForIdle()

        assertEquals(listOf(SnackbarResult.Dismissed), results)
        assertNull(hostState.currentSnackbarData)
    }

    /**
     * A text whose lines each end between words (at a space, or after a hyphen that no digit follows, as Android
     * keeps «345-67-89» whole), none in the middle of one.
     */
    private val breaksOnlyBetweenWords = SemanticsMatcher("breaks only between words") { node ->
        val layouts = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        val layout = layouts.single()
        val text = layout.layoutInput.text.text
        (0 until layout.lineCount - 1).all { line ->
            val end = layout.getLineEnd(line)
            text[end - 1].isWhitespace() || (text[end - 1] == '-' && text.getOrNull(end)?.isDigit() != true)
        }
    }

    /** A text laid out on more than one line, none of it cut off. */
    private val wraps = SemanticsMatcher("wraps onto lines of its own") { node ->
        val layouts = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        layouts.single().let { it.lineCount > 1 && !it.multiParagraph.didExceedMaxLines && !it.isLineEllipsized(it.lineCount - 1) }
    }
}
