package com.northphoenix.hairdresserclientmanager.domain

import com.northphoenix.hairdresserclientmanager.data.Appointment
import com.northphoenix.hairdresserclientmanager.data.AppointmentStatus
import java.time.Duration
import java.time.Instant

/**
 * Which Scheduled Appointments of a day's list overlap one another, by the rule of the server's
 * overlap warning: an Appointment without an end time counts as 30 minutes long, and one that ends
 * when another starts does not overlap it. Worked out from the list itself, so it holds whoever
 * booked or moved them and whenever, unlike the warning, which is the answer to one change. The
 * cards of the Home View's today and tomorrow and of the Calendar View's days name what each
 * overlaps, until that overlap is over: then it can no longer be put right, and two visits of the
 * morning that still wait for their outcome are not called out for it all afternoon.
 */
object DayOverlaps {
    /** How long an Appointment without an end time counts as, as on the server. */
    private val withoutEnd: Duration = Duration.ofMinutes(30)

    /**
     * For each Scheduled Appointment of [appointments] that overlaps others of them in a time that
     * has not ended by [now], those others, in the order of the list. One that overlaps nothing
     * still to come, or is not Scheduled, has no entry.
     */
    fun of(appointments: List<Appointment>, now: Instant): Map<String, List<Appointment>> {
        val scheduled = appointments.filter { it.status == AppointmentStatus.SCHEDULED }.map { it to window(it) }

        return scheduled
            .associate { (appointment, window) ->
                appointment.id to scheduled.filter { (other, otherWindow) -> other.id != appointment.id && window.overlapsAfter(otherWindow, now) }.map { it.first }
            }
            .filterValues { it.isNotEmpty() }
    }

    private class Window(val start: Instant, val end: Instant) {
        /** Whether the two overlap, and the time they share ends after [now]. */
        fun overlapsAfter(other: Window, now: Instant) = other.start < end && start < other.end && minOf(end, other.end) > now
    }

    private fun window(appointment: Appointment): Window {
        val start = Instant.parse(appointment.startsAt)

        return Window(start, appointment.endsAt?.let(Instant::parse) ?: start.plus(withoutEnd))
    }
}
