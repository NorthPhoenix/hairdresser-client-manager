package com.northphoenix.hairdresserclientmanager

import com.northphoenix.hairdresserclientmanager.data.Appointment
import com.northphoenix.hairdresserclientmanager.data.AppointmentStatus
import com.northphoenix.hairdresserclientmanager.data.LocationType
import com.northphoenix.hairdresserclientmanager.domain.DayOverlaps
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

/** The Scheduled Appointments of a day that overlap one another, as the cards of the Home View and the Calendar View name them. */
class DayOverlapsTest {
    private fun appointment(id: String, startsAt: String, endsAt: String? = null, status: AppointmentStatus = AppointmentStatus.SCHEDULED) =
        Appointment(id = id, primaryClientId = "c-$id", primaryClientName = id, startsAt = startsAt, endsAt = endsAt, status = status, locationType = LocationType.IN_SALON)

    // Before every Appointment of these tests.
    private val morning = Instant.parse("2026-12-15T12:00:00Z")

    private fun ids(overlaps: Map<String, List<Appointment>>) = overlaps.mapValues { (_, others) -> others.map { it.id } }

    @Test
    fun `each of two Appointments at the same time names the other`() {
        val overlaps = DayOverlaps.of(
            listOf(
                appointment("a", "2026-12-15T16:00:00Z", "2026-12-15T17:30:00Z"),
                appointment("b", "2026-12-15T17:00:00Z", "2026-12-15T18:00:00Z"),
                appointment("c", "2026-12-15T19:00:00Z"),
            ),
            morning,
        )

        assertEquals(mapOf("a" to listOf("b"), "b" to listOf("a")), ids(overlaps))
    }

    @Test
    fun `one without an end time counts as 30 minutes, and one that ends as another starts does not overlap it`() {
        val overlaps = DayOverlaps.of(
            listOf(
                // 10:00 without an end: until 10:30, so not into 10:30, but into 10:29.
                appointment("a", "2026-12-15T16:00:00Z"),
                appointment("b", "2026-12-15T16:30:00Z", "2026-12-15T17:00:00Z"),
                appointment("c", "2026-12-15T17:00:00Z", "2026-12-15T18:00:00Z"),
                appointment("d", "2026-12-15T18:00:00Z"),
                appointment("e", "2026-12-15T18:29:00Z", "2026-12-15T19:00:00Z"),
            ),
            morning,
        )

        assertEquals(mapOf("d" to listOf("e"), "e" to listOf("d")), ids(overlaps))
    }

    @Test
    fun `only Scheduled Appointments overlap`() {
        val overlaps = DayOverlaps.of(
            listOf(
                appointment("a", "2026-12-15T16:00:00Z", "2026-12-15T17:00:00Z"),
                appointment("canceled", "2026-12-15T16:00:00Z", status = AppointmentStatus.CANCELED),
                appointment("completed", "2026-12-15T16:15:00Z", status = AppointmentStatus.COMPLETED),
                appointment("no-show", "2026-12-15T16:30:00Z", status = AppointmentStatus.NO_SHOW),
            ),
            morning,
        )

        assertEquals(emptyMap<String, List<String>>(), ids(overlaps))
    }

    @Test
    fun `an Appointment over two others names both, in the order of the list`() {
        val overlaps = DayOverlaps.of(
            listOf(
                appointment("long", "2026-12-15T16:00:00Z", "2026-12-15T19:00:00Z"),
                appointment("first", "2026-12-15T16:30:00Z"),
                appointment("second", "2026-12-15T18:00:00Z"),
            ),
            morning,
        )

        assertEquals(mapOf("long" to listOf("first", "second"), "first" to listOf("long"), "second" to listOf("long")), ids(overlaps))
    }

    @Test
    fun `an overlap is named until the time the two share is over`() {
        // 10:00–12:00 over 10:30–11:00 and over 11:30 (no end: until 12:00).
        val list = listOf(
            appointment("long", "2026-12-15T16:00:00Z", "2026-12-15T18:00:00Z"),
            appointment("short", "2026-12-15T16:30:00Z", "2026-12-15T17:00:00Z"),
            appointment("late", "2026-12-15T17:30:00Z"),
        )

        // While both go on, and after the first is over: only "short" has ended its overlap.
        assertEquals(mapOf("long" to listOf("short", "late"), "short" to listOf("long"), "late" to listOf("long")), ids(DayOverlaps.of(list, Instant.parse("2026-12-15T16:45:00Z"))))
        assertEquals(mapOf("long" to listOf("late"), "late" to listOf("long")), ids(DayOverlaps.of(list, Instant.parse("2026-12-15T17:00:00Z"))))
        // At noon both are over, as is a whole day that is past.
        assertEquals(emptyMap<String, List<String>>(), ids(DayOverlaps.of(list, Instant.parse("2026-12-15T18:00:00Z"))))
        assertEquals(emptyMap<String, List<String>>(), ids(DayOverlaps.of(list, Instant.parse("2026-12-16T12:00:00Z"))))
    }

    private fun shape(segments: List<DayOverlaps.Segment>): List<Any> = segments.map { segment ->
        when (segment) {
            is DayOverlaps.Segment.One -> segment.appointment.id
            is DayOverlaps.Segment.Overlapping -> Triple(segment.appointments.map { it.id }, segment.from.toString(), segment.until.toString())
        }
    }

    @Test
    fun `the cards of two that overlap are one block, with the time they share`() {
        val segments = DayOverlaps.segments(
            listOf(
                appointment("done", "2026-12-15T15:30:00Z", "2026-12-15T16:30:00Z", AppointmentStatus.COMPLETED),
                appointment("long", "2026-12-15T19:00:00Z", "2026-12-15T21:30:00Z"),
                appointment("short", "2026-12-15T20:00:00Z", "2026-12-15T21:00:00Z"),
                appointment("evening", "2026-12-15T23:00:00Z"),
            ),
            morning,
        )

        assertEquals(listOf("done", Triple(listOf("long", "short"), "2026-12-15T20:00:00Z", "2026-12-15T21:00:00Z"), "evening"), shape(segments))
        assertEquals(listOf("done", "overlap-long", "evening"), segments.map { it.key })
    }

    @Test
    fun `a block runs from the first that overlaps to the last, with a canceled one between them, and the time any two share`() {
        val segments = DayOverlaps.segments(
            listOf(
                appointment("x", "2026-12-15T16:00:00Z", "2026-12-15T18:00:00Z"),
                appointment("canceled", "2026-12-15T16:30:00Z", status = AppointmentStatus.CANCELED),
                // 11:30 without an end: until 12:00, inside x.
                appointment("z", "2026-12-15T17:30:00Z"),
                appointment("w", "2026-12-15T17:45:00Z", "2026-12-15T19:00:00Z"),
            ),
            morning,
        )

        assertEquals(listOf(Triple(listOf("x", "canceled", "z", "w"), "2026-12-15T17:30:00Z", "2026-12-15T18:00:00Z")), shape(segments))
    }

    @Test
    fun `two overlaps apart from each other are two blocks`() {
        val segments = DayOverlaps.segments(
            listOf(
                appointment("a", "2026-12-15T16:00:00Z", "2026-12-15T17:00:00Z"),
                appointment("b", "2026-12-15T16:30:00Z", "2026-12-15T17:30:00Z"),
                appointment("c", "2026-12-15T18:00:00Z", "2026-12-15T19:00:00Z"),
                appointment("d", "2026-12-15T18:30:00Z"),
            ),
            morning,
        )

        assertEquals(
            listOf(
                Triple(listOf("a", "b"), "2026-12-15T16:30:00Z", "2026-12-15T17:00:00Z"),
                Triple(listOf("c", "d"), "2026-12-15T18:30:00Z", "2026-12-15T19:00:00Z"),
            ),
            shape(segments),
        )
    }

    @Test
    fun `once the time they share is over, the cards stand alone again`() {
        val list = listOf(
            appointment("a", "2026-12-15T16:00:00Z", "2026-12-15T17:00:00Z"),
            appointment("b", "2026-12-15T16:30:00Z", "2026-12-15T17:30:00Z"),
        )

        assertEquals(1, DayOverlaps.segments(list, Instant.parse("2026-12-15T16:59:00Z")).size)
        assertEquals(listOf<Any>("a", "b"), shape(DayOverlaps.segments(list, Instant.parse("2026-12-15T17:00:00Z"))))
    }
}
