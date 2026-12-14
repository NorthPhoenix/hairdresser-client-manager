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
 * Home View's today and tomorrow and the Calendar View's days join the cards of the Appointments
 * that overlap into one block ([segments]), until the time they share is over: then it can no
 * longer be put right, and two visits of the morning that still wait for their outcome are not
 * called out for it all afternoon.
 */
object DayOverlaps {
    /** How long an Appointment without an end time counts as, as on the server. */
    private val withoutEnd: Duration = Duration.ofMinutes(30)

    /** A part of a day's list: one card on its own, or the cards of Appointments that overlap, joined. */
    sealed interface Segment {
        /** Tells the parts of a list apart: a card on its own by its Appointment, a block by its first. */
        val key: String

        data class One(val appointment: Appointment) : Segment {
            override val key: String get() = appointment.id
        }

        /**
         * [appointments] in the order of the list, from the first that overlaps to the last; one
         * between them that is in none of the overlaps (canceled, say) is in the block too, so that
         * the block is all of a piece. From [from] to [until] at least two of them are booked at once.
         */
        data class Overlapping(val appointments: List<Appointment>, val from: Instant, val until: Instant) : Segment {
            override val key: String get() = "overlap-" + appointments.first().id
        }
    }

    /**
     * For each Scheduled Appointment of [appointments] that overlaps others of them in a time that
     * has not ended by [now], those others, in the order of the list. One that overlaps nothing
     * still to come, or is not Scheduled, has no entry.
     */
    fun of(appointments: List<Appointment>, now: Instant): Map<String, List<Appointment>> {
        val windows = scheduledWindows(appointments)

        return windows
            .associate { (appointment, window) ->
                appointment.id to windows.filter { (other, otherWindow) -> other.id != appointment.id && window.sharedAfter(otherWindow, now) != null }.map { it.first }
            }
            .filterValues { it.isNotEmpty() }
    }

    /**
     * [appointments], in their order, cut into the cards that stand alone and the blocks of those
     * that overlap ([of]): the Appointments that overlap one another, directly or through others,
     * make one block from the first of them to the last.
     */
    fun segments(appointments: List<Appointment>, now: Instant): List<Segment> {
        val windows = scheduledWindows(appointments)
        val index = appointments.withIndex().associate { (at, appointment) -> appointment.id to at }
        // Each block as the indexes of the list it runs over, and the time shared in it.
        val blocks = mutableListOf<Block>()

        windows.forEachIndexed { i, (appointment, window) ->
            windows.drop(i + 1).forEach { (other, otherWindow) ->
                val shared = window.sharedAfter(otherWindow, now) ?: return@forEach
                val pair = Block(minOf(index.getValue(appointment.id), index.getValue(other.id)), maxOf(index.getValue(appointment.id), index.getValue(other.id)), shared.start, shared.end)
                // A pair that reaches into blocks found before joins them into one.
                val joined = blocks.filter { it.first <= pair.last && pair.first <= it.last }

                blocks.removeAll(joined)
                blocks += joined.fold(pair) { block, other -> block.with(other) }
            }
        }

        val byFirst = blocks.associateBy { it.first }
        val segments = mutableListOf<Segment>()
        var at = 0

        while (at < appointments.size) {
            val block = byFirst[at]

            if (block == null) {
                segments += Segment.One(appointments[at])
                at++
            } else {
                segments += Segment.Overlapping(appointments.subList(block.first, block.last + 1).toList(), block.from, block.until)
                at = block.last + 1
            }
        }
        return segments
    }

    private class Block(val first: Int, val last: Int, val from: Instant, val until: Instant) {
        fun with(other: Block) = Block(minOf(first, other.first), maxOf(last, other.last), minOf(from, other.from), maxOf(until, other.until))
    }

    private class Window(val start: Instant, val end: Instant) {
        /** The time the two share, when they overlap and it ends after [now]; else null. */
        fun sharedAfter(other: Window, now: Instant): Window? {
            val shared = Window(maxOf(start, other.start), minOf(end, other.end))

            return shared.takeIf { it.start < it.end && it.end > now }
        }
    }

    private fun scheduledWindows(appointments: List<Appointment>): List<Pair<Appointment, Window>> =
        appointments.filter { it.status == AppointmentStatus.SCHEDULED }.map { it to window(it) }

    private fun window(appointment: Appointment): Window {
        val start = Instant.parse(appointment.startsAt)

        return Window(start, appointment.endsAt?.let(Instant::parse) ?: start.plus(withoutEnd))
    }
}
