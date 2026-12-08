package com.northphoenix.hairdresserclientmanager.state

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.CancellationException

/**
 * What the Stylist typed into a field of the Appointment screen, the Appointment note or the custom
 * total, when its save failed while that screen was not in front.
 *
 * Both are saved without the Stylist waiting (see [saveLatest]): the Appointment has the new text
 * at once, so Back does not ask about it, and when the save fails the Appointment goes back to
 * what the server has. A screen in front still has the text in its field, for another try. A
 * screen that was closed before the answer came (by Back, while it slides away too, or under
 * another screen opened over it) may have no field any more, and the text would be gone: it is
 * kept here instead, and the field starts from it the next time a screen of that Appointment
 * opens ([take]), as input that is not saved yet. Nothing tells the Stylist more than the
 * failure's notice already does.
 *
 * Kept in saved state: once Android has saved the app's state after the failure, the text also
 * survives Android ending the app in the background. A sign-out the Stylist asked for forgets all
 * of it ([clear]), and an Appointment that is gone its own ([forget]).
 * Used from the main thread only.
 */
internal class FailedTexts(private val state: SavedStateHandle) {
    enum class Field(val key: String) {
        NOTE("note"),
        FINAL_TOTAL("finalTotal"),
    }

    /** What is kept for the fields of an Appointment whose screen opens. Null where nothing is. */
    data class Kept(val note: String?, val finalTotal: String?)

    // The screens of each Appointment that are in front now. A save that fails meanwhile leaves its text in their field.
    private val inFront = mutableMapOf<String, Int>()

    // Counts the sign-outs: a save made before one keeps nothing when it fails after it.
    private var signOuts = 0

    /** Taken when the Stylist saves, for [keptWhenFailed]: a sign-out after it means nothing of that save is kept. */
    val session: Int get() = signOuts

    /** A save of [field] has failed, and [text] is what the field held for it. Kept unless a screen of [appointmentId] is in front. */
    fun failed(appointmentId: String, field: Field, text: String) {
        if (appointmentId !in inFront) {
            state[key(appointmentId, field)] = text
        }
    }

    /** What is kept for [appointmentId], handed over once, to the fields of a screen of it that opens. */
    fun take(appointmentId: String): Kept = Kept(note = take(appointmentId, Field.NOTE), finalTotal = take(appointmentId, Field.FINAL_TOTAL))

    /** What [take] handed to a screen that was never shown: kept again, unless a newer text is by now. */
    fun giveBack(appointmentId: String, kept: Kept) {
        kept.note?.let { keepUnlessNewer(appointmentId, Field.NOTE, it) }
        kept.finalTotal?.let { keepUnlessNewer(appointmentId, Field.FINAL_TOTAL, it) }
    }

    /**
     * A screen of [appointmentId] is in front, until [leftFront]. Its fields have been there all
     * along, so they hold the text of a save that failed while it was not in front (behind a
     * dialog, the camera or a back swipe it was not closed by): nothing is kept for it any longer.
     */
    fun cameToFront(appointmentId: String) {
        inFront[appointmentId] = (inFront[appointmentId] ?: 0) + 1
        forget(appointmentId)
    }

    /** The screen of [cameToFront] is not in front any more: closed, about to be, or under something else. */
    fun leftFront(appointmentId: String) {
        val left = (inFront[appointmentId] ?: return) - 1

        if (left > 0) inFront[appointmentId] = left else inFront -= appointmentId
    }

    /** The Appointment is gone: nothing is kept for it any longer. */
    fun forget(appointmentId: String) = Field.entries.forEach { forget(appointmentId, it) }

    /** A later change has made what [field] held moot, such as a custom total that a Tip took the place of. */
    fun forget(appointmentId: String, field: Field) {
        take(appointmentId, field)
    }

    /** Everything kept, as on a sign-out; also what a request already on its way would keep. */
    fun clear() {
        signOuts += 1
        state.keys().filter { it.startsWith(PREFIX) }.forEach { state.remove<String>(it) }
    }

    /**
     * [save] sends [next], one value of [field] in the order of [changes] (see [LatestWins.send]).
     * When it fails, the text of the value offered last for [target] is kept ([failed]): that is
     * what the field held when the Stylist left, and the send ends there without saving it.
     * [text] is null for a value that leaves nothing in the field, such as a custom total cleared.
     * [session] is what it was when the Stylist saved: after a sign-out since, nothing is kept.
     */
    suspend fun <V> keptWhenFailed(
        session: Int,
        changes: LatestWins<String, V>,
        target: String,
        appointmentId: String,
        field: Field,
        next: V,
        text: (V) -> String?,
        save: suspend () -> Unit,
    ) {
        try {
            save()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (signOuts == session) {
                text(changes.latest(target, otherwise = next))?.let { failed(appointmentId, field, it) }
            }
            throw error
        }
    }

    private fun take(appointmentId: String, field: Field): String? = state.remove<String>(key(appointmentId, field))

    private fun keepUnlessNewer(appointmentId: String, field: Field, text: String) {
        if (!state.contains(key(appointmentId, field))) state[key(appointmentId, field)] = text
    }

    private fun key(appointmentId: String, field: Field) = "$PREFIX${field.key}:$appointmentId"

    private companion object {
        const val PREFIX = "failedText:"
    }
}
