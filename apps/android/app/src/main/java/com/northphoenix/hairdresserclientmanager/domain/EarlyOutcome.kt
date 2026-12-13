package com.northphoenix.hairdresserclientmanager.domain

import com.northphoenix.hairdresserclientmanager.data.Appointment
import com.northphoenix.hairdresserclientmanager.data.AppointmentStatus
import java.time.Instant

/**
 * An outcome given on an Appointment's screen before its start time. Completed and No-show can be
 * true only once the start time has come, so one tapped before it is most likely a tap on the wrong
 * Appointment: the next visit just booked from the one going on opens with the same Client and
 * place, and its screen looks like the one it was booked from. The screen asks first, saying when
 * the Appointment starts. Canceled is often known ahead and Scheduled is what an Appointment ahead
 * is, so neither asks. The Home View offers outcomes only once the start time has come (see
 * [HomeOutcomes.needsOutcome]). Tested in `EarlyOutcomeTest`.
 */
object EarlyOutcome {
    private val asked = setOf(AppointmentStatus.COMPLETED, AppointmentStatus.NO_SHOW)

    /**
     * Whether setting [appointment] to [status] at [now] asks first. Tapping the status it already has
     * changes nothing and asks nothing. A question that no longer asks by this rule (the status was set
     * elsewhere, or the start time has come) is over.
     */
    fun asks(appointment: Appointment, status: AppointmentStatus, now: Instant): Boolean =
        status in asked && status != appointment.status && Instant.parse(appointment.startsAt).isAfter(now)
}
