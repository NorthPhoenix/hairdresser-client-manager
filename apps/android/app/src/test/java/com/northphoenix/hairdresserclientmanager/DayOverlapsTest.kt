package com.northphoenix.hairdresserclientmanager

import com.northphoenix.hairdresserclientmanager.data.Appointment
import com.northphoenix.hairdresserclientmanager.data.AppointmentStatus
import com.northphoenix.hairdresserclientmanager.data.LocationType
import com.northphoenix.hairdresserclientmanager.domain.DayOverlaps
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

/** The Scheduled Appointments of a day that overlap one another, as the cards of the Home View and the Calendar View name them. */
class DayOverlapsTest {
    private fun appointment(id: String, startsAt: String, endsAt: String? = null, status: AppointmentStatus = AppointmentStatus.SCHEDULED) =
        Appointment(id = id, primaryClientId = "c-$id", primaryClientName = id, startsAt = startsAt, endsAt = endsAt, status = status, locationType = LocationType.IN_SALON)

    private fun ids(overlaps: Map<String, List<Appointment>>) = overlaps.mapValues { (_, others) -> others.map { it.id } }

    @Test
    fun `each of two Appointments at the same time names the other`() {
        val overlaps = DayOverlaps.of(
            listOf(
                appointment("a", "2026-12-15T16:00:00Z", "2026-12-15T17:30:00Z"),
                appointment("b", "2026-12-15T17:00:00Z", "2026-12-15T18:00:00Z"),
                appointment("c", "2026-12-15T19:00:00Z"),
            ),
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
        )

        assertEquals(mapOf("long" to listOf("first", "second"), "first" to listOf("long"), "second" to listOf("long")), ids(overlaps))
    }

    @Test
    fun `a day before today is left alone`() {
        val list = listOf(appointment("a", "2026-12-15T16:00:00Z"), appointment("b", "2026-12-15T16:00:00Z"))
        val day = LocalDate.of(2026, 12, 15)

        assertEquals(emptyMap<String, List<Appointment>>(), DayOverlaps.onDay(list, day, today = day.plusDays(1)))
        assertEquals(setOf("a", "b"), DayOverlaps.onDay(list, day, today = day).keys)
        assertEquals(setOf("a", "b"), DayOverlaps.onDay(list, day, today = day.minusDays(1)).keys)
    }
}
