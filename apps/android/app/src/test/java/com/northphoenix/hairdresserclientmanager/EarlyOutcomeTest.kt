package com.northphoenix.hairdresserclientmanager

import com.northphoenix.hairdresserclientmanager.data.Appointment
import com.northphoenix.hairdresserclientmanager.data.AppointmentStatus
import com.northphoenix.hairdresserclientmanager.data.LocationType
import com.northphoenix.hairdresserclientmanager.domain.EarlyOutcome
import com.northphoenix.hairdresserclientmanager.domain.HomeOutcomes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** The question on an Appointment's screen before an outcome is given ahead of its start time. */
class EarlyOutcomeTest {
    private fun appointment(startsAt: String, status: AppointmentStatus = AppointmentStatus.SCHEDULED) = Appointment(
        id = "a",
        primaryClientId = "c",
        primaryClientName = "Client",
        startsAt = startsAt,
        status = status,
        locationType = LocationType.IN_SALON,
    )

    // The next visit, booked a few weeks ahead from the one going on, and a moment while that one is being closed.
    private val nextVisit = appointment("2027-02-09T17:00:00Z")
    private val closingTheVisit = Instant.parse("2027-01-05T18:30:00Z")

    @Test
    fun `Completed or No-show on an Appointment ahead asks first`() {
        assertTrue(EarlyOutcome.asks(nextVisit, AppointmentStatus.COMPLETED, closingTheVisit))
        assertTrue(EarlyOutcome.asks(nextVisit, AppointmentStatus.NO_SHOW, closingTheVisit))
    }

    @Test
    fun `Canceled and Scheduled never ask, a cancellation is often known ahead`() {
        assertFalse(EarlyOutcome.asks(nextVisit, AppointmentStatus.CANCELED, closingTheVisit))
        assertFalse(EarlyOutcome.asks(appointment("2027-02-09T17:00:00Z", AppointmentStatus.CANCELED), AppointmentStatus.SCHEDULED, closingTheVisit))
    }

    @Test
    fun `from the start time on nothing asks, as on the Home View`() {
        val twoPm = appointment("2026-10-20T19:00:00Z")

        for (status in listOf(AppointmentStatus.COMPLETED, AppointmentStatus.NO_SHOW)) {
            assertTrue(status.name, EarlyOutcome.asks(twoPm, status, Instant.parse("2026-10-20T18:59:59Z")))
            assertFalse(status.name, EarlyOutcome.asks(twoPm, status, Instant.parse("2026-10-20T19:00:00Z")))
            assertFalse(status.name, EarlyOutcome.asks(twoPm, status, Instant.parse("2026-10-21T09:00:00Z")))
        }
    }

    @Test
    fun `the screen asks exactly until the Home View would offer the outcome`() {
        val twoPm = appointment("2026-10-20T19:00:00Z")

        for (now in listOf("2026-10-20T18:00:00Z", "2026-10-20T18:59:59.999Z", "2026-10-20T19:00:00Z", "2026-10-20T19:00:00.001Z")) {
            val at = Instant.parse(now)

            assertEquals(now, !HomeOutcomes.needsOutcome(twoPm, at), EarlyOutcome.asks(twoPm, AppointmentStatus.COMPLETED, at))
        }
    }

    @Test
    fun `tapping the status an Appointment ahead already has asks nothing`() {
        assertFalse(EarlyOutcome.asks(appointment("2027-02-09T17:00:00Z", AppointmentStatus.COMPLETED), AppointmentStatus.COMPLETED, closingTheVisit))
        assertFalse(EarlyOutcome.asks(appointment("2027-02-09T17:00:00Z", AppointmentStatus.NO_SHOW), AppointmentStatus.NO_SHOW, closingTheVisit))
    }

    @Test
    fun `a question already open is over once the status is set elsewhere or the start time comes`() {
        // Asked while the visit is ahead.
        assertTrue(EarlyOutcome.asks(nextVisit, AppointmentStatus.COMPLETED, closingTheVisit))
        // Completed on another device meanwhile.
        assertFalse(EarlyOutcome.asks(appointment("2027-02-09T17:00:00Z", AppointmentStatus.COMPLETED), AppointmentStatus.COMPLETED, closingTheVisit))
        // Moved to a time already past, or still open when the start time comes.
        assertFalse(EarlyOutcome.asks(appointment("2027-01-05T16:00:00Z"), AppointmentStatus.COMPLETED, closingTheVisit))
        assertFalse(EarlyOutcome.asks(nextVisit, AppointmentStatus.COMPLETED, Instant.parse("2027-02-09T17:00:00Z")))
    }

    @Test
    fun `one already given an outcome ahead asks again for the other outcome`() {
        val completedAhead = appointment("2027-02-09T17:00:00Z", AppointmentStatus.COMPLETED)

        assertTrue(EarlyOutcome.asks(completedAhead, AppointmentStatus.NO_SHOW, closingTheVisit))
        assertFalse(EarlyOutcome.asks(completedAhead, AppointmentStatus.SCHEDULED, closingTheVisit))
    }
}
