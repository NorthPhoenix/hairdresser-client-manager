package com.northphoenix.hairdresserclientmanager.state

import com.northphoenix.hairdresserclientmanager.data.Appointment
import com.northphoenix.hairdresserclientmanager.data.AppointmentStatus
import com.northphoenix.hairdresserclientmanager.data.ClientProfile
import com.northphoenix.hairdresserclientmanager.domain.HomeOutcomes
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/** A day of the Stylist: [day] in [zone], the timezone its start and its end are worked out in. Another timezone is another key. */
internal data class DayKey(val day: LocalDate, val zone: ZoneId)

/** A month in [zone], from its 1st to its last day: a month of the Calendar View and of the date picker, which mark its days that have Appointments. */
internal data class MonthKey(val month: YearMonth, val zone: ZoneId)

/** One Appointment, by its id. */
internal data class AppointmentKey(val id: String)

/**
 * The Appointment that Services are copied into. What can be copied depends on who its Clients
 * are, because a copy takes only the Services of Clients attached to both: with other Clients it
 * is another key, so a list is never shown for Clients the Appointment no longer has.
 */
internal data class CopyTargetKey(val appointmentId: String, val clientIds: Set<String>)

/**
 * Every read of Appointments, each through a [ReadCache]: [today] (`appointment.home`), a
 * Calendar day ([days], `appointment.list`), a month of the Calendar View's weeks and months and of
 * the date picker ([months], `appointment.list` for the month), one Appointment by its id ([one], `appointment.get`)
 * and what Appointment Copying can copy from ([sources], `appointment.completedSources`).
 *
 * A change is told here, and reaches the reads in two ways. What is on screen gets what the
 * server has confirmed at once ([update], [clientSaved], [forget]), so it is right also when the
 * reload after the change fails. And the change is marked in [changes], so that no cached answer
 * that holds the changed Appointment or Client is served again: a day that is not on screen is
 * loaded anew the next time it is shown, and never shows, say, a Client's old phone number.
 * An Appointment that is new, or at another time, is in no answer of its day yet: the day is
 * marked by its name ([startChanged]), and every other cached day is still shown at once.
 *
 * A change the Stylist does not wait for is shown before the server has answered it ([ahead]):
 * every copy of the Appointment on screen has it at once, and a refresh that arrives while it is
 * on its way does not bring the old value back.
 *
 * Not thread-safe: use it from the thread of the scope.
 */
internal class AppointmentReads(
    scope: CoroutineScope,
    private val changes: Changes,
    fetchToday: suspend (DayKey) -> List<Appointment>,
    fetchDay: suspend (DayKey) -> List<Appointment>,
    /** Null when the server has no such Appointment. */
    find: suspend (id: String) -> Appointment?,
    fetchSources: suspend (CopyTargetKey) -> List<Appointment>,
    fetchMonth: suspend (MonthKey) -> List<Appointment>,
    // Now: an overdue Scheduled Appointment is on Today's list, whatever day it starts on.
    private val clock: () -> Instant = Instant::now,
) {
    /**
     * Today's list holds every Scheduled Appointment that is overdue as well, of whatever day. So
     * an Appointment that is in no answer yet can join it with another status ([statusChanged])
     * and with another time, or as a new one ([startChanged]): each is a change to the list.
     */
    val today = ReadCache(scope, changes, TODAY_LIMITS, about = { _, list -> list.flatMap { idsIn(it) } + TODAYS_LIST }, fetch = fetchToday)

    // The timezones a day was read in. One moment is on another day in another timezone, and each of them is another key.
    private val zones = mutableSetOf<ZoneId>()

    /**
     * A day's list is of the Appointments that start on that day (`appointment.list` selects by
     * the start alone). One that is new, or at another time, joins the list of the day it starts
     * on, which does not hold it yet: an answer is about its day as well ([startsOn]).
     */
    val days = ReadCache<DayKey, List<Appointment>>(scope, changes, DAY_LIMITS, about = { key, list -> list.flatMap { idsIn(it) } + startsOn(key) }) { key ->
        zones += key.zone
        fetchDay(key)
    }

    /**
     * The Appointments that start in a month: the Calendar View and the date picker mark the days
     * that have any, and the form that books or moves an Appointment lists those of its day. Such a list is about
     * each day of the month as a day's list is ([startsOn]).
     */
    val months = ReadCache<MonthKey, List<Appointment>>(
        scope,
        changes,
        MONTH_LIMITS,
        about = { key, list -> list.flatMap { idsIn(it) } + monthDays(key).map(::startsOn) },
    ) { key ->
        zones += key.zone
        fetchMonth(key)
    }

    /** The answer is null for an Appointment the server no longer has. */
    val one = ReadCache<AppointmentKey, Appointment?>(
        scope,
        changes,
        ONE_LIMITS,
        about = { key, appointment -> listOf(key.id) + appointment?.let { idsIn(it) }.orEmpty() },
    ) { find(it.id) }

    /**
     * The Completed Appointments that have something to copy into the key's Appointment, newest
     * first: the first is the source a copy takes when it names none. Each is stated for that
     * Appointment alone (which of its Services can be copied), so these are never taken for the
     * Appointments themselves ([get], [all]).
     *
     * Which Appointments are sources, and what of them, follows from the statuses, Services and
     * Clients of any of the Stylist's Appointments, also of one that is no source yet. So any
     * change at all puts a cached list out of date: it is loaded anew rather than copied from.
     */
    val sources = ReadCache(scope, changes, SOURCES_LIMITS, about = { _, _ -> listOf(Changes.ANY_CHANGE) }, fetch = fetchSources)

    // The reply that created an Appointment: its screen opens before any read of it has answered.
    private val newest = MutableStateFlow<Answer<Appointment>?>(null)

    // The changes to Appointments that are shown ahead of the server's answer (see [ahead]), by what names each: the Appointment and the edit.
    private val expected = MutableStateFlow<Map<String, Pair<String, (Appointment) -> Appointment>>>(emptyMap())

    /** Changes whenever an Appointment on screen does. */
    val shown: Flow<Unit> = combine(today.shown, days.shown, one.shown, newest, expected) { _, _, _, _, _ -> }

    /**
     * The Appointment as it is on screen now: as its own read has it, and until that has answered
     * as a list on screen has it. Null when it is on no screen, or gone.
     */
    operator fun get(id: String): Appointment? = shownNow(id).data

    /** Every Appointment on screen now. */
    fun all(): Collection<Appointment> =
        (one.shown.value.values.mapNotNull { it.read.data } + listed()).distinctBy(Appointment::id)

    /** Whether a list on screen has a card for this Appointment: Today's, a day's, or an open copy sheet's. */
    fun isListed(id: String): Boolean = (listed() + sources.shown.value.values.flatMap { it.read.data.orEmpty() }).any { it.id == id }

    /**
     * What the screen of one Appointment shows, for as long as it is collected (see
     * [ReadCache.watch]). An Appointment that a list on screen has is shown from there until its
     * own read has answered, so its screen opens without a loading state.
     * [LoadState.Missing] when the server no longer has it.
     */
    fun watch(id: String): Flow<Read<Appointment?>> =
        combine(one.watch(AppointmentKey(id)), shown) { _, _ -> shownNow(id) }.distinctUntilChanged()

    /**
     * As [get], with how the read stands for an Appointment that is not there, and with what the
     * server has of it ([Read.saved]) where a change is shown ahead of its answer.
     */
    fun shownNow(id: String): Read<Appointment?> {
        val own = one.shown(AppointmentKey(id))

        return when {
            own?.state == LoadState.Loaded -> if (own.data == null) Read(LoadState.Missing) else own
            else -> inLists(id) ?: justCreated(id)?.let { Read(LoadState.Loaded, it.asShown(), it) } ?: own ?: Read()
        }
    }

    /** The server has just created this Appointment: its screen shows the reply until its own read answers, or a change overtakes it. */
    fun created(appointment: Appointment) {
        newest.value = Answer(appointment, changes.count, idsIn(appointment))
    }

    /**
     * Applies a change the server has just accepted to the copies of an Appointment on screen.
     *
     * A change that puts it at another time puts it where the server's lists have it now: on the
     * list of the day, the month and Today ([isOnTodaysList]) it is on at its new start, by its start
     * time, and on no other. So an Appointment moved off tomorrow is not under the Home View's
     * 'Tomorrow' with its new time, and the day it moved to has it, also when the reload after the move fails.
     * Any other change leaves it where it is on each list.
     */
    fun update(id: String, change: (Appointment) -> Appointment) {
        // What joins a list on screen that does not have it yet: the server's copy, changed, when the change moved it.
        val joining = savedCopy(id)?.let { before -> change(before).takeIf { after -> isMoved(before, after) } }
        val now = clock()

        today.update { key, list -> list.relisted(id, change, joining) { isOnTodaysList(it, key, now) } }
        days.update { key, list -> list.relisted(id, change, joining) { isOnDay(it, key) } }
        months.update { key, list -> list.relisted(id, change, joining) { isInMonth(it, key) } }
        one.update { key, appointment -> if (key.id == id && appointment != null) change(appointment) else appointment }
        changes.changed(id)
    }

    /**
     * A change to this Appointment that the Stylist does not wait for (see [Ahead]): [edit] is
     * on every copy of the Appointment on screen from [Ahead.show] on, whatever is loaded
     * meanwhile, and is what the server has once it has accepted the change ([update]).
     * [change] names it, as the key of its action does: showing it again replaces its edit.
     */
    fun ahead(change: String, id: String, edit: (Appointment) -> Appointment) = Ahead(
        show = {
            today.expect(change) { _, list -> list.map { if (it.id == id) edit(it) else it } }
            days.expect(change) { _, list -> list.map { if (it.id == id) edit(it) else it } }
            months.expect(change) { _, list -> list.map { if (it.id == id) edit(it) else it } }
            one.expect(change) { key, appointment -> if (key.id == id && appointment != null) edit(appointment) else appointment }
            expected.value += change to (id to edit)
        },
        saved = { update(id, edit) },
        settle = {
            today.settled(change)
            days.settled(change)
            months.settled(change)
            one.settled(change)
            expected.value -= change
        },
    )

    /**
     * An Appointment that left Today's list with an outcome and is being set back to Scheduled
     * ('Undo' on the Home View): [card] is how the list showed it. It is on the list again at once,
     * and once the server has it Scheduled it is what the list has of the server until the reload,
     * which answers the same: an overdue Scheduled Appointment is always on Today's list.
     * [change] names it apart from the status change itself.
     */
    fun backOnToday(change: String, card: Appointment) = Ahead(
        show = { today.expect(change) { _, list -> HomeOutcomes.withCardBack(list, card) } },
        saved = { today.update { _, list -> HomeOutcomes.withCardBack(list, card) } },
        settle = { today.settled(change) },
    )

    /**
     * The server has just saved this Client. Appointments repeat the Client's name, phone number,
     * language and address: every copy on screen gets them now, and no cached answer from before
     * the save is served again, on whatever day it is. So no reminder goes to the old number.
     */
    fun clientSaved(saved: ClientProfile) {
        today.update { _, list -> list.map { it.withClient(saved) } }
        days.update { _, list -> list.map { it.withClient(saved) } }
        months.update { _, list -> list.map { it.withClient(saved) } }
        one.update { _, appointment -> appointment?.withClient(saved) }
        sources.update { _, list -> list.map { it.withClient(saved) } }
        changes.changed(saved.id)
    }

    /**
     * Marks that the server has accepted another status for this Appointment, or may have. Put the
     * status into the copies on screen with [update].
     */
    fun statusChanged(id: String) = changes.changed(id, TODAYS_LIST)

    /**
     * Marks that the server has put an Appointment at [startsAt], or may have: a new one ([id]
     * null), or one it had, at another time. What that can make wrong is the day it starts on
     * now, Today's list, and for an Appointment the server had, its own read and the day it has
     * left, which are about it by its id. Every other cached day is served as it was.
     *
     * The day is marked in every timezone a day was read in, so that no cached answer is missed
     * after the Stylist's timezone has changed.
     */
    fun startChanged(id: String?, startsAt: Instant) {
        val itsDays = zones.map { startsOn(DayKey(startsAt.atZone(it).toLocalDate(), it)) }

        changes.changed(*(listOfNotNull(id, TODAYS_LIST) + itsDays).toTypedArray())
    }

    /** The server has just deleted this Appointment: it leaves the lists on screen, an open copy sheet's too, and its own screen says that it is gone. */
    fun forget(id: String) {
        today.update { _, list -> list.filterNot { it.id == id } }
        days.update { _, list -> list.filterNot { it.id == id } }
        months.update { _, list -> list.filterNot { it.id == id } }
        sources.update { _, list -> list.filterNot { it.id == id } }
        one.answer(AppointmentKey(id), null)
        changes.changed(id)
    }

    /** Empties the caches, for a Stylist who has signed out. Call [Changes.startOver] first. */
    suspend fun clear() {
        newest.value = null
        expected.value = emptyMap()
        zones.clear()
        today.clear()
        days.clear()
        months.clear()
        one.clear()
        sources.clear()
    }

    private fun listed(): List<Appointment> =
        (today.shown.value.values + days.shown.value.values).flatMap { it.read.data.orEmpty() }

    /** The Appointment as a list on screen has it: as it is shown, and as the server has it. */
    private fun inLists(id: String): Read<Appointment?>? =
        (today.shown.value.values + days.shown.value.values).firstNotNullOfOrNull { list ->
            list.read.data?.firstOrNull { it.id == id }?.let { shown ->
                Read(LoadState.Loaded, shown, list.read.saved?.firstOrNull { it.id == id } ?: shown)
            }
        }

    private fun justCreated(id: String): Appointment? = newest.value?.takeIf { it.value.id == id && changes.isCurrent(it) }?.value

    /** The Appointment as the server last answered it on screen: its own read's, else a list's, else the reply that created it. */
    private fun savedCopy(id: String): Appointment? =
        one.shown(AppointmentKey(id))?.takeIf { it.state == LoadState.Loaded }?.saved
            ?: (today.shown.value.values + days.shown.value.values + months.shown.value.values).firstNotNullOfOrNull { list ->
                list.read.takeIf { it.state == LoadState.Loaded }?.saved?.firstOrNull { it.id == id }
            }
            ?: justCreated(id)

    /** With the changes to it that are shown ahead of their answer. The reads lay them over their own answers themselves. */
    private fun Appointment.asShown(): Appointment =
        expected.value.values.fold(this) { shown, (id, edit) -> if (shown.id == id) edit(shown) else shown }

    private companion object {
        /** Today, and the day before it around midnight or after a timezone change. */
        val TODAY_LIMITS = CacheLimits(answers = 4)

        /** Two months of days to go back and forth between. */
        val DAY_LIMITS = CacheLimits(answers = 62)

        /**
         * The months the Calendar View and the date picker have shown of late. The Calendar reads the
         * month of its selected day and the month on each side of it.
         */
        val MONTH_LIMITS = CacheLimits(answers = 12)

        val ONE_LIMITS = CacheLimits(answers = 100)

        /** The copy sheets opened of late. A list is kept only until the next change (see [sources]). */
        val SOURCES_LIMITS = CacheLimits(answers = 20)

        /** Names Today's list as a whole, in what an answer is about: for an Appointment that is in no answer yet and can join the list. */
        const val TODAYS_LIST = "todays-list"

        /** Names the list of a day, in what an answer is about: for an Appointment that is in no answer yet and starts on that day. */
        fun startsOn(key: DayKey): String = "starts-on:${key.day}@${key.zone.id}"

        fun monthDays(key: MonthKey): List<DayKey> = (1..key.month.lengthOfMonth()).map { DayKey(key.month.atDay(it), key.zone) }

        /** What an Appointment repeats of others: a change to one of these is a change to it. */
        fun idsIn(appointment: Appointment): List<String> =
            listOf(appointment.id, appointment.primaryClientId) + appointment.participants.map { it.clientId }

        private fun startOf(appointment: Appointment): Instant? = runCatching { Instant.parse(appointment.startsAt) }.getOrNull()

        /** Whether [after] starts at another moment than [before]. A start that cannot be read moves nothing. */
        fun isMoved(before: Appointment, after: Appointment): Boolean {
            val from = startOf(before) ?: return false
            val to = startOf(after) ?: return false

            return from != to
        }

        /** Whether the Appointment is on the list of [key]'s day: it starts on that day in that timezone (`appointment.list`). */
        fun isOnDay(appointment: Appointment, key: DayKey): Boolean = startOf(appointment)?.atZone(key.zone)?.toLocalDate() == key.day

        /** Whether the Appointment is on the list of [key]'s month: it starts in that month in that timezone. */
        fun isInMonth(appointment: Appointment, key: MonthKey): Boolean =
            startOf(appointment)?.let { YearMonth.from(it.atZone(key.zone)) } == key.month

        /**
         * Whether the Appointment is on Today's list of [key]'s day at [now] (`appointment.home`): it
         * starts on that day, or it is Scheduled and its start has passed, whatever day it was on.
         */
        fun isOnTodaysList(appointment: Appointment, key: DayKey, now: Instant): Boolean =
            isOnDay(appointment, key) || (appointment.status == AppointmentStatus.SCHEDULED && startOf(appointment)?.isBefore(now) == true)

        /**
         * The list with [change] made to the Appointment [id]. Where the change keeps its start, it
         * stays where it is. Where it moves it, it goes where the list has it by its start time while
         * it [belongs] on the list, and leaves the list once it does not. [joining] is added to a list
         * that does not have it yet, when it belongs there.
         */
        fun List<Appointment>.relisted(
            id: String,
            change: (Appointment) -> Appointment,
            joining: Appointment?,
            belongs: (Appointment) -> Boolean,
        ): List<Appointment> {
            val before = firstOrNull { it.id == id }
                ?: return if (joining != null && belongs(joining)) placed(joining) else this
            val after = change(before)

            return when {
                !isMoved(before, after) -> map { if (it.id == id) change(it) else it }
                belongs(after) -> filterNot { it.id == id }.placed(after)
                else -> filterNot { it.id == id }
            }
        }

        /**
         * The list with [appointment] after those that start before it or at the same time. The server
         * orders a list by start time too; among equal starts it goes by when each was booked, which the
         * reload brings.
         */
        private fun List<Appointment>.placed(appointment: Appointment): List<Appointment> {
            val start = startOf(appointment) ?: return this + appointment
            val at = indexOfFirst { other -> startOf(other)?.isAfter(start) == true }.let { if (it < 0) size else it }

            return take(at) + appointment + drop(at)
        }
    }
}
