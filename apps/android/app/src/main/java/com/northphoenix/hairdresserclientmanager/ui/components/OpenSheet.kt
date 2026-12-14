package com.northphoenix.hairdresserclientmanager.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import kotlin.reflect.KProperty

/**
 * The sheet open over a screen, if any: `var sheet by rememberOpenSheet(…)`. Every sheet put
 * here is a new opening, also the same sheet opened again after it was closed.
 *
 * A save made in a sheet closes it once the server has answered, which can take a while on a slow
 * connection. Meanwhile the Stylist can swipe the sheet away and open another (its Save waits for
 * the first save), and that one keeps what is typed into it: [closerAfterSave] closes the opening
 * the save was made in, never another sheet.
 */
@Stable
class OpenSheet<T : Any>(private val shown: MutableState<T?>) {
    // Not state: nothing on screen reads it, only the closers.
    private var openings = 0

    var value: T?
        get() = shown.value
        set(value) {
            if (value != null) openings++
            shown.value = value
        }

    operator fun getValue(thisRef: Any?, property: KProperty<*>): T? = value

    operator fun setValue(thisRef: Any?, property: KProperty<*>, value: T?) {
        this.value = value
    }

    /**
     * Closes the sheet open now, once a save made in it is answered: taken when the save is sent.
     * Nothing happens when the sheet has been closed by then, or another opened. With
     * [sameAgainToo] the same sheet opened again since closes as well: an editor that was filled
     * in from what the save changes before it was answered, so it shows what was there before.
     * A sheet that starts empty, such as one that adds, is left open with what is typed into it.
     */
    fun closerAfterSave(sameAgainToo: Boolean): () -> Unit {
        val savedFrom = value
        val opening = openings

        return {
            val now = shown.value

            if (now != null && (openings == opening || sameAgainToo && now == savedFrom)) {
                shown.value = null
            }
        }
    }
}

/** An [OpenSheet] that survives Android recreating the screen, saved with [saver]; it starts with [initial]. */
@Composable
fun <T : Any> rememberOpenSheet(saver: Saver<T?, out Any>, initial: () -> T? = { null }): OpenSheet<T> {
    val shown = rememberSaveable(stateSaver = saver) { mutableStateOf(initial()) }

    return remember(shown) { OpenSheet(shown) }
}
