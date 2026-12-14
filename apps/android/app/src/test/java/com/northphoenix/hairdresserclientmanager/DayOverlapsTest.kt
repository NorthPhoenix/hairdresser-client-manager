package com.northphoenix.hairdresserclientmanager

import com.northphoenix.hairdresserclientmanager.data.Appointment
import com.northphoenix.hairdresserclientmanager.data.AppointmentStatus
import com.northphoenix.hairdresserclientmanager.data.LocationType
import com.northphoenix.hairdresserclientmanager.domain.DayOverlaps
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The Scheduled Appointments of a day that overlap one another, by the server's rule, joined into
 * one block of cards on the Home View and the Calendar View until the time they share is over.
 */
class DayOverlapsTest {
    private fun appointment(id: String, startsAt: String, endsAt: String? = null, status: AppointmentStatus = AppointmentStatus.SCHEDULED) =
        Appointment(id = id, primaryClientId = "c-$id", primaryClientName = id, startsAt = startsAt, endsAt = endsAt, status = status, locationType = LocationType.IN_SALON)

    // Before every Appointment of these tests.
    private val morning = Instant.parse("2026-12-15T12:00:00Z")

    /** A card on its own as its id, a block as its ids and the time shared in it. */
    private fun shape(appointments: List<Appointment>, now: Instant = morning): List<Any> = DayOverlaps.segments(appointments, now).map { segment ->
        when (segment) {
            is DayOverlaps.Segment.One -> segment.appointment.id
            is DayOverlaps.Segment.Overlapping -> Triple(segment.appointments.map { it.id }, segment.from.toString(), segment.until.toString())
        }
    }

    @Test
    fun `the cards of two that overlap are one block, with the time they share`() {
        val list = listOf(
            appointment("done", "2026-12-15T15:30:00Z", "2026-12-15T16:30:00Z", AppointmentStatus.COMPLETED),
            appointment("long", "2026-12-15T19:00:00Z", "2026-12-15T21:30:00Z"),
            appointment("short", "2026-12-15T20:00:00Z", "2026-12-15T21:00:00Z"),
            appointment("evening", "2026-12-15T23:00:00Z"),
        )

        assertEquals(listOf("done", Triple(listOf("long", "short"), "2026-12-15T20:00:00Z", "2026-12-15T21:00:00Z"), "evening"), shape(list))
        assertEquals(listOf("done", "overlap-long", "evening"), DayOverlaps.segments(list, morning).map { it.key })
    }

    @Test
    fun `one without an end time counts as 30 minutes, and one that ends as another starts does not overlap it`() {
        val list = listOf(
            // 10:00 without an end: until 10:30, so not into 10:30, but into 10:29.
            appointment("a", "2026-12-15T16:00:00Z"),
            appointment("b", "2026-12-15T16:30:00Z", "2026-12-15T17:00:00Z"),
            appointment("c", "2026-12-15T17:00:00Z", "2026-12-15T18:00:00Z"),
            appointment("d", "2026-12-15T18:00:00Z"),
            appointment("e", "2026-12-15T18:29:00Z", "2026-12-15T19:00:00Z"),
        )

        assertEquals(listOf("a", "b", "c", Triple(listOf("d", "e"), "2026-12-15T18:29:00Z", "2026-12-15T18:30:00Z")), shape(list))
    }

    @Test
    fun `only Scheduled Appointments overlap`() {
        val list = listOf(
            appointment("a", "2026-12-15T16:00:00Z", "2026-12-15T17:00:00Z"),
            appointment("canceled", "2026-12-15T16:00:00Z", status = AppointmentStatus.CANCELED),
            appointment("completed", "2026-12-15T16:15:00Z", status = AppointmentStatus.COMPLETED),
            appointment("no-show", "2026-12-15T16:30:00Z", status = AppointmentStatus.NO_SHOW),
        )

        assertEquals(listOf("a", "canceled", "completed", "no-show"), shape(list))
    }

    @Test
    fun `those that overlap through another are one block, from the first time two are booked at once to the last`() {
        val list = listOf(
            appointment("long", "2026-12-15T16:00:00Z", "2026-12-15T20:00:00Z"),
            appointment("first", "2026-12-15T16:30:00Z"),
            // "first" and "second" do not overlap each other, only "long", and from 11:00 to 13:00 nothing does.
            appointment("second", "2026-12-15T19:00:00Z"),
        )

        assertEquals(listOf(Triple(listOf("long", "first", "second"), "2026-12-15T16:30:00Z", "2026-12-15T19:30:00Z")), shape(list))
    }

    @Test
    fun `a block runs from the first that overlaps to the last, with a canceled one between them`() {
        val list = listOf(
            appointment("x", "2026-12-15T16:00:00Z", "2026-12-15T18:00:00Z"),
            appointment("canceled", "2026-12-15T16:30:00Z", status = AppointmentStatus.CANCELED),
            // 11:30 without an end: until 12:00, inside x.
            appointment("z", "2026-12-15T17:30:00Z"),
            appointment("w", "2026-12-15T17:45:00Z", "2026-12-15T19:00:00Z"),
        )

        assertEquals(listOf(Triple(listOf("x", "canceled", "z", "w"), "2026-12-15T17:30:00Z", "2026-12-15T18:00:00Z")), shape(list))
    }

    @Test
    fun `two overlaps apart from each other are two blocks`() {
        val list = listOf(
            appointment("a", "2026-12-15T16:00:00Z", "2026-12-15T17:00:00Z"),
            appointment("b", "2026-12-15T16:30:00Z", "2026-12-15T17:30:00Z"),
            appointment("c", "2026-12-15T18:00:00Z", "2026-12-15T19:00:00Z"),
            appointment("d", "2026-12-15T18:30:00Z"),
        )

        assertEquals(
            listOf(
                Triple(listOf("a", "b"), "2026-12-15T16:30:00Z", "2026-12-15T17:00:00Z"),
                Triple(listOf("c", "d"), "2026-12-15T18:30:00Z", "2026-12-15T19:00:00Z"),
            ),
            shape(list),
        )
    }

    @Test
    fun `a block holds until the time they share is over`() {
        // 10:00–12:00 over 10:30–11:00 and over 11:30 (no end: until 12:00).
        val list = listOf(
            appointment("long", "2026-12-15T16:00:00Z", "2026-12-15T18:00:00Z"),
            appointment("short", "2026-12-15T16:30:00Z", "2026-12-15T17:00:00Z"),
            appointment("late", "2026-12-15T17:30:00Z"),
        )

        assertEquals(
            listOf(Triple(listOf("long", "short", "late"), "2026-12-15T16:30:00Z", "2026-12-15T18:00:00Z")),
            shape(list, Instant.parse("2026-12-15T16:45:00Z")),
        )
        // At 11:00 the time "short" shares is over, but it is between the two that still overlap.
        assertEquals(
            listOf(Triple(listOf("long", "short", "late"), "2026-12-15T17:30:00Z", "2026-12-15T18:00:00Z")),
            shape(list, Instant.parse("2026-12-15T17:00:00Z")),
        )
        // At noon all of it is over, as on a day that is past.
        assertEquals(listOf("long", "short", "late"), shape(list, Instant.parse("2026-12-15T18:00:00Z")))
        assertEquals(listOf("long", "short", "late"), shape(list, Instant.parse("2026-12-16T12:00:00Z")))
    }
}
