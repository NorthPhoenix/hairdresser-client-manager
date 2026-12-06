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

/** A note or custom total typed on the Appointment screen and saved, whose save fails after the screen was closed. */
@OptIn(ExperimentalCoroutinesApi::class)
class FailedTextsTest {
    private val noConnection = ApiException("Нет связи с сервером. Проверьте подключение.", isNetwork = true)

    /** What Android hands back after it has killed the app: a new handle with what the old one held. */
    private fun SavedStateHandle.afterAppWasKilled() = SavedStateHandle(keys().associateWith { get<Any?>(it) })

    @Test
    fun `a text whose save failed after the screen closed is handed to the next screen of that Appointment, once`() {
        val texts = FailedTexts(SavedStateHandle())

        texts.opened("a1")
        texts.closed("a1")
        texts.failed("a1", Field.NOTE, "Насадка 3 мм")
        texts.failed("a1", Field.FINAL_TOTAL, "45.00")

        assertEquals(FailedTexts.Kept(note = "Насадка 3 мм", finalTotal = "45.00"), texts.opened("a1"))
        texts.closed("a1")
        // Handed over: from then on the field has it, and a later screen starts from what the Appointment shows.
        assertEquals(FailedTexts.Kept(note = null, finalTotal = null), texts.opened("a1"))
    }

    @Test
    fun `a save that fails while a screen of the Appointment is open leaves its text in that screen's field`() {
        val texts = FailedTexts(SavedStateHandle())

        texts.opened("a1")
        texts.failed("a1", Field.NOTE, "Насадка 3 мм")
        texts.closed("a1")

        // Kept by nobody: what the field held was the Stylist's to save again or to leave without.
        assertNull(texts.opened("a1").note)
    }

    @Test
    fun `while two screens of one Appointment are open, closing one leaves the failure to the other`() {
        val texts = FailedTexts(SavedStateHandle())

        texts.opened("a1")
        texts.opened("a1")
        texts.closed("a1")
        texts.failed("a1", Field.NOTE, "on screen")
        texts.closed("a1")
        texts.failed("a1", Field.NOTE, "after the last one closed")

        assertEquals("after the last one closed", texts.opened("a1").note)
    }

    @Test
    fun `an open screen of another Appointment does not hold the text`() {
        val texts = FailedTexts(SavedStateHandle())

        texts.opened("a2")
        texts.failed("a1", Field.NOTE, "Насадка 3 мм")

        assertEquals("Насадка 3 мм", texts.opened("a1").note)
        assertNull(texts.opened("a2").note)
    }

    @Test
    fun `a screen that was never shown gives back what it was handed`() {
        val texts = FailedTexts(SavedStateHandle())
        texts.failed("a1", Field.NOTE, "Насадка 3 мм")
        texts.failed("a1", Field.FINAL_TOTAL, "45.00")

        val handed = texts.opened("a1")
        texts.closed("a1", unused = handed)

        assertEquals(FailedTexts.Kept(note = "Насадка 3 мм", finalTotal = "45.00"), texts.opened("a1"))
        texts.closed("a1")
        // Closed after being shown: nothing comes back.
        assertEquals(FailedTexts.Kept(null, null), texts.opened("a1"))
    }

    @Test
    fun `the text survives Android killing the app in the background`() {
        val state = SavedStateHandle()
        FailedTexts(state).failed("a1", Field.NOTE, "Насадка 3 мм")

        assertEquals("Насадка 3 мм", FailedTexts(state.afterAppWasKilled()).opened("a1").note)
    }

    @Test
    fun `a deleted Appointment and a sign-out forget what was kept`() {
        val state = SavedStateHandle()
        val texts = FailedTexts(state)
        texts.failed("a1", Field.NOTE, "one")
        texts.failed("a2", Field.FINAL_TOTAL, "45.00")
        state["calendarDay"] = "2026-12-06"

        texts.forget("a1")
        assertNull(texts.opened("a1").note)

        texts.failed("a3", Field.NOTE, "three")
        texts.clear()
        assertEquals(FailedTexts.Kept(null, null), texts.opened("a2"))
        assertNull(texts.opened("a3").note)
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
                    texts.keptWhenFailed(changes, "note:a1", "a1", Field.NOTE, next, text = { it }) {
                        sent += next
                        reply.await()
                    }
                }
            } catch (error: ApiException) {
                failure = error
            }
        }
        runCurrent()
        // Typed on while the first was on its way, saved again, and the screen closed.
        changes.offer("note:a1", "first, then more")
        reply.completeExceptionally(noConnection)
        runCurrent()

        assertEquals(listOf("first"), sent)
        assertTrue((failure as ApiException).isNetwork)
        assertEquals("first, then more", texts.opened("a1").note)
    }

    @Test
    fun `a custom total cleared last leaves nothing to keep, and a saved one nothing either`() = runTest {
        val texts = FailedTexts(SavedStateHandle())
        val changes = LatestWins<String, Long?>()
        val text = { cents: Long? -> cents?.toString() }

        changes.offer("finalTotal:a1", null)
        runCatching {
            changes.send("finalTotal:a1") { next ->
                texts.keptWhenFailed(changes, "finalTotal:a1", "a1", Field.FINAL_TOTAL, next, text) { throw noConnection }
            }
        }
        assertNull(texts.opened("a1").finalTotal)
        texts.closed("a1")

        changes.offer("finalTotal:a1", 4500L)
        changes.send("finalTotal:a1") { next ->
            texts.keptWhenFailed(changes, "finalTotal:a1", "a1", Field.FINAL_TOTAL, next, text) { }
        }
        assertNull(texts.opened("a1").finalTotal)
    }
}
