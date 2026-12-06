package com.northphoenix.hairdresserclientmanager.state

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.CancellationException

/**
 * What the Stylist typed into a field of the Appointment screen, the Appointment note or the custom
 * total, when its save failed after that screen was closed.
 *
 * Both are saved without the Stylist waiting (see [saveLatest]): the Appointment has the new text
 * at once, so Back does not ask about it, and when the save fails the Appointment goes back to
 * what the server has. While the screen is open its field still holds what was typed, for another
 * try. A screen that was closed before the answer came, by Back or by another screen opened over
 * it, has no field any more, and the text would be gone: it is kept here instead, and the field
 * starts from it the next time a screen of that Appointment opens ([opened]), as input that is not
 * saved yet. Nothing tells the Stylist more than the failure itself already does.
 *
 * Kept in saved state, so it survives Android ending the app in the background. A sign-out the
 * Stylist asked for forgets all of it ([clear]), and a deleted Appointment its own ([forget]).
 * Used from the main thread only.
 */
internal class FailedTexts(private val state: SavedStateHandle) {
    enum class Field(val key: String) {
        NOTE("note"),
        FINAL_TOTAL("finalTotal"),
    }

    /** What is kept for the fields of an Appointment whose screen has just opened. Null where nothing is. */
    data class Kept(val note: String?, val finalTotal: String?)

    // The screens of each Appointment that are open now. A save that fails meanwhile leaves its text in their field.
    private val open = mutableMapOf<String, Int>()

    /** A save of [field] has failed, and [text] is what the field held for it. Kept when no screen of [appointmentId] is open. */
    fun failed(appointmentId: String, field: Field, text: String) {
        if (appointmentId !in open) {
            state[key(appointmentId, field)] = text
        }
    }

    /**
     * A screen of [appointmentId] has opened: what is kept for it is handed over, once, and a save
     * that fails from now until [closed] leaves its text in that screen's field.
     */
    fun opened(appointmentId: String): Kept {
        open[appointmentId] = (open[appointmentId] ?: 0) + 1

        return Kept(note = take(appointmentId, Field.NOTE), finalTotal = take(appointmentId, Field.FINAL_TOTAL))
    }

    /**
     * The screen of [opened] has gone: by Back, or under another screen opened over it. [unused] is
     * what [opened] handed it when that screen was never shown: kept again, unless a newer text is.
     */
    fun closed(appointmentId: String, unused: Kept? = null) {
        val left = (open[appointmentId] ?: return) - 1

        if (left > 0) open[appointmentId] = left else open -= appointmentId
        unused?.note?.let { keepUnlessNewer(appointmentId, Field.NOTE, it) }
        unused?.finalTotal?.let { keepUnlessNewer(appointmentId, Field.FINAL_TOTAL, it) }
    }

    /** The Appointment is gone: nothing is kept for it any longer. */
    fun forget(appointmentId: String) = Field.entries.forEach { take(appointmentId, it) }

    /** Everything kept, as on a sign-out. */
    fun clear() = state.keys().filter { it.startsWith(PREFIX) }.forEach { state.remove<String>(it) }

    /**
     * [save] sends [next], one value of [field] in the order of [changes] (see [LatestWins.send]).
     * When it fails, the text of the value offered last for [target] is kept ([failed]): that is
     * what the field held when the Stylist left, and the send ends there without saving it.
     * [text] is null for a value that leaves nothing in the field, such as a custom total cleared.
     */
    suspend fun <V> keptWhenFailed(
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
            text(changes.latest(target, otherwise = next))?.let { failed(appointmentId, field, it) }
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
