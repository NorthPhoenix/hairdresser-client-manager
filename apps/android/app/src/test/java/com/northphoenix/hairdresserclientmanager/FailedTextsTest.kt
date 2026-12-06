package com.northphoenix.hairdresserclientmanager

import androidx.lifecycle.SavedStateHandle
import com.northphoenix.hairdresserclientmanager.data.ApiException
import com.northphoenix.hairdresserclientmanager.state.FailedTexts
import com.northphoenix.hairdresserclientmanager.state.FailedTexts.Field
import com.northphoenix.hairdresserclientmanager.state.LatestWins
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A note or custom total typed on the Appointment screen and saved, whose save fails while no screen of the Appointment is in front. */
@OptIn(ExperimentalCoroutinesApi::class)
class FailedTextsTest {
    private val noConnection = ApiException("Нет связи с сервером. Проверьте подключение.", isNetwork = true)
    private val nothing = FailedTexts.Kept(note = null, finalTotal = null)

    /** What Android hands back after it has killed the app: a new handle with what the old one held. */
    private fun SavedStateHandle.afterAppWasKilled() = SavedStateHandle(keys().associateWith { get<Any?>(it) })

    @Test
    fun `a text whose save failed after the screen was left is handed to the next screen of that Appointment, once`() {
        val texts = FailedTexts(SavedStateHandle())

        texts.cameToFront("a1")
        // Back: from here on the screen is not in front, though it is still drawn while it slides away.
        texts.leftFront("a1")
        texts.failed("a1", Field.NOTE, "Насадка 3 мм")
        texts.failed("a1", Field.FINAL_TOTAL, "45.00")

        assertEquals(FailedTexts.Kept(note = "Насадка 3 мм", finalTotal = "45.00"), texts.take("a1"))
        // Handed over: the field has it now, and a later screen starts from what the Appointment shows.
        assertEquals(nothing, texts.take("a1"))
    }

    @Test
    fun `a save that fails while a screen of the Appointment is in front leaves its text in that screen's field`() {
        val texts = FailedTexts(SavedStateHandle())

        texts.cameToFront("a1")
        texts.failed("a1", Field.NOTE, "Насадка 3 мм")
        texts.leftFront("a1")

        // Kept by nobody: what the field held was the Stylist's to save again or to leave without.
        assertEquals(nothing, texts.take("a1"))
    }

    @Test
    fun `a screen back in front with its fields still there drops what failed while it was behind the camera`() {
        val texts = FailedTexts(SavedStateHandle())

        texts.cameToFront("a1")
        texts.leftFront("a1")
        texts.failed("a1", Field.NOTE, "Насадка 3 мм")
        texts.cameToFront("a1")

        assertEquals(nothing, texts.take("a1"))
    }

    @Test
    fun `while two screens of one Appointment are in front, one leaving leaves the failure to the other`() {
        val texts = FailedTexts(SavedStateHandle())

        texts.cameToFront("a1")
        texts.cameToFront("a1")
        texts.leftFront("a1")
        texts.failed("a1", Field.NOTE, "on screen")
        assertNull(texts.take("a1").note)

        texts.leftFront("a1")
        texts.failed("a1", Field.NOTE, "after the last one left")
        assertEquals("after the last one left", texts.take("a1").note)
    }

    @Test
    fun `a screen of another Appointment in front does not hold the text`() {
        val texts = FailedTexts(SavedStateHandle())

        texts.cameToFront("a2")
        texts.failed("a1", Field.NOTE, "Насадка 3 мм")

        assertEquals("Насадка 3 мм", texts.take("a1").note)
    }

    @Test
    fun `a screen that was never shown gives back what it was handed`() {
        val texts = FailedTexts(SavedStateHandle())
        texts.failed("a1", Field.NOTE, "Насадка 3 мм")
        texts.failed("a1", Field.FINAL_TOTAL, "45.00")

        texts.giveBack("a1", texts.take("a1"))

        assertEquals(FailedTexts.Kept(note = "Насадка 3 мм", finalTotal = "45.00"), texts.take("a1"))
    }

    @Test
    fun `the text survives Android killing the app in the background`() {
        val state = SavedStateHandle()
        FailedTexts(state).failed("a1", Field.NOTE, "Насадка 3 мм")

        assertEquals("Насадка 3 мм", FailedTexts(state.afterAppWasKilled()).take("a1").note)
    }

    @Test
    fun `a gone Appointment, a Tip that took the custom total's place and a sign-out forget what was kept`() {
        val state = SavedStateHandle()
        val texts = FailedTexts(state)
        texts.failed("a1", Field.NOTE, "one")
        texts.failed("a2", Field.NOTE, "two")
        texts.failed("a2", Field.FINAL_TOTAL, "45.00")
        state["calendarDay"] = "2026-12-06"

        texts.forget("a1")
        assertEquals(nothing, texts.take("a1"))

        texts.forget("a2", Field.FINAL_TOTAL)
        texts.failed("a3", Field.NOTE, "three")
        texts.giveBack("a2", texts.take("a2"))
        assertEquals(FailedTexts.Kept(note = "two", finalTotal = null), texts.take("a2"))

        texts.clear()
        assertEquals(nothing, texts.take("a3"))
        // Only its own keys.
        assertEquals("2026-12-06", state.get<String>("calendarDay"))
    }

    @Test
    fun `the text kept is the one offered last, which the failed send never got to`() = runTest {
        val texts = FailedTexts(SavedStateHandle())
        val changes = LatestWins<String, String>()
        val reply = CompletableDeferred<Unit>()
        val sent = mutableListOf<String>()
        var failure: Exception? = null

        changes.offer("note:a1", "first")
        launch {
            try {
                changes.send("note:a1") { next ->
                    texts.keptWhenFailed(texts.session, changes, "note:a1", "a1", Field.NOTE, next, text = { it }) {
                        sent += next
                        reply.await()
                    }
                }
            } catch (error: ApiException) {
                failure = error
            }
        }
        runCurrent()
        // Typed on while the first was on its way, saved again, and the screen left.
        changes.offer("note:a1", "first, then more")
        reply.completeExceptionally(noConnection)
        runCurrent()

        assertEquals(listOf("first"), sent)
        assertTrue((failure as ApiException).isNetwork)
        assertEquals("first, then more", texts.take("a1").note)
    }

    @Test
    fun `a save made before a sign-out keeps nothing when it fails after it, also a value sent only then`() = runTest {
        val texts = FailedTexts(SavedStateHandle())
        val changes = LatestWins<String, String>()
        val first = CompletableDeferred<Unit>()
        val sent = mutableListOf<String>()
        // As the ViewModel does: taken when the Stylist saves, not when a request goes out.
        val session = texts.session

        changes.offer("note:a1", "Насадка")
        launch {
            runCatching {
                changes.send("note:a1") { next ->
                    texts.keptWhenFailed(session, changes, "note:a1", "a1", Field.NOTE, next, text = { it }) {
                        sent += next
                        if (sent.size == 1) first.await() else throw noConnection
                    }
                }
            }
        }
        runCurrent()
        changes.offer("note:a1", "Насадка 3 мм")
        texts.clear()
        // The first is saved; the second goes out after the sign-out and fails.
        first.complete(Unit)
        runCurrent()

        assertEquals(listOf("Насадка", "Насадка 3 мм"), sent)
        assertNull(texts.take("a1").note)
    }

    @Test
    fun `a custom total cleared last leaves nothing to keep, and a saved one nothing either`() = runTest {
        val texts = FailedTexts(SavedStateHandle())
        val changes = LatestWins<String, Long?>()
        val text = { cents: Long? -> cents?.toString() }

        changes.offer("finalTotal:a1", null)
        runCatching {
            changes.send("finalTotal:a1") { next ->
                texts.keptWhenFailed(texts.session, changes, "finalTotal:a1", "a1", Field.FINAL_TOTAL, next, text) { throw noConnection }
            }
        }
        assertNull(texts.take("a1").finalTotal)

        changes.offer("finalTotal:a1", 4500L)
        changes.send("finalTotal:a1") { next ->
            texts.keptWhenFailed(texts.session, changes, "finalTotal:a1", "a1", Field.FINAL_TOTAL, next, text) { }
        }
        assertNull(texts.take("a1").finalTotal)
    }
}
