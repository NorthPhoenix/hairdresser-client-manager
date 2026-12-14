package com.northphoenix.hairdresserclientmanager.domain

import com.northphoenix.hairdresserclientmanager.data.Appointment
import com.northphoenix.hairdresserclientmanager.data.AppointmentStatus
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/**
 * Which Scheduled Appointments of a day's list overlap one another, by the rule of the server's
 * overlap warning: an Appointment without an end time counts as 30 minutes long, and one that ends
 * when another starts does not overlap it. Worked out from the list itself, so it holds whoever
 * booked or moved them and whenever, unlike the warning, which is the answer to one change. The
 * cards of the Home View's today and tomorrow, and of the Calendar View's days from today on, name
 * what each overlaps ([onDay]); a past day is left alone, as an overlap there can no longer be put right.
 */
object DayOverlaps {
    /** How long an Appointment without an end time counts as, as on the server. */
    private val withoutEnd: Duration = Duration.ofMinutes(30)

    /**
     * For each Scheduled Appointment of [appointments] that overlaps others of them, those others,
     * in the order of the list. One that overlaps nothing, or is not Scheduled, has no entry.
     */
    fun of(appointments: List<Appointment>): Map<String, List<Appointment>> {
        val scheduled = appointments.filter { it.status == AppointmentStatus.SCHEDULED }.map { it to window(it) }

        return scheduled
            .associate { (appointment, window) ->
                appointment.id to scheduled.filter { (other, otherWindow) -> other.id != appointment.id && window.overlaps(otherWindow) }.map { it.first }
            }
            .filterValues { it.isNotEmpty() }
    }

    /** [of] for the list of [day], and nothing when [day] is before [today]. */
    fun onDay(appointments: List<Appointment>, day: LocalDate, today: LocalDate): Map<String, List<Appointment>> =
        if (day.isBefore(today)) emptyMap() else of(appointments)

    private class Window(val start: Instant, val end: Instant) {
        fun overlaps(other: Window) = other.start < end && start < other.end
    }

    private fun window(appointment: Appointment): Window {
        val start = Instant.parse(appointment.startsAt)

        return Window(start, appointment.endsAt?.let(Instant::parse) ?: start.plus(withoutEnd))
    }
}
