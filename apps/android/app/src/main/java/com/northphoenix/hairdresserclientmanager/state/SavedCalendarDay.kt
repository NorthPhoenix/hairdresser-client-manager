package com.northphoenix.hairdresserclientmanager.state

import androidx.lifecycle.SavedStateHandle
import java.time.LocalDate

/**
 * The day the Stylist has selected in the Calendar, kept in saved state: after Android has killed
 * the app in the background the Calendar comes back on it, as the selected tab does, and so it
 * does when the session ended on its own and the same Stylist signs in again (see [OpenScreens]).
 *
 * Today is never kept. A Calendar that was left on today comes back on whatever day is today by then.
 * The day is kept together with its owner, the Stylist who selected it and how many sign-outs had
 * been asked for then ([OpenScreens.key]): another Stylist, and anyone signing in after a sign-out
 * the Stylist asked for, starts on today.
 */
internal class SavedCalendarDay(private val state: SavedStateHandle) {
    /**
     * The day [owner] had selected when the app was last saved, or null when the Calendar is to start on today.
     * A selected day that has become [today] is today: it is not kept any longer, so the Calendar moves on with the days after it.
     */
    fun take(owner: String, today: LocalDate): LocalDate? {
        val day = state.get<String>(DAY)
            ?.takeIf { state.get<String>(STYLIST) == owner }
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?.takeIf { it != today }

        if (day == null) {
            keep(owner, null)
        }

        return day
    }

    /** [day] is the day now selected by [owner], or null when it is today. */
    fun keep(owner: String, day: LocalDate?) {
        if (day == null) {
            state.remove<String>(DAY)
            state.remove<String>(STYLIST)
        } else {
            state[DAY] = day.toString()
            state[STYLIST] = owner
        }
    }

    private companion object {
        const val DAY = "calendarDay"
        const val STYLIST = "calendarDayStylist"
    }
}
