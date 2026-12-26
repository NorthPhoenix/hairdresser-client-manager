package com.northphoenix.hairdresserclientmanager

import com.northphoenix.hairdresserclientmanager.data.ApiException
import com.northphoenix.hairdresserclientmanager.data.Appointment
import com.northphoenix.hairdresserclientmanager.data.AppointmentParticipant
import com.northphoenix.hairdresserclientmanager.data.AppointmentStatus
import com.northphoenix.hairdresserclientmanager.data.ClientProfile
import com.northphoenix.hairdresserclientmanager.data.Language
import com.northphoenix.hairdresserclientmanager.data.LocationType
import com.northphoenix.hairdresserclientmanager.domain.CalendarWeek
import com.northphoenix.hairdresserclientmanager.state.Answer
import com.northphoenix.hairdresserclientmanager.state.AppointmentKey
import com.northphoenix.hairdresserclientmanager.state.AppointmentReads
import com.northphoenix.hairdresserclientmanager.state.CacheLimits
import com.northphoenix.hairdresserclientmanager.state.Changes
import com.northphoenix.hairdresserclientmanager.state.DayKey
import com.northphoenix.hairdresserclientmanager.state.MonthKey
import com.northphoenix.hairdresserclientmanager.state.keptWhileLoading
import com.northphoenix.hairdresserclientmanager.state.LoadState
import com.northphoenix.hairdresserclientmanager.state.Read
import com.northphoenix.hairdresserclientmanager.state.ReadCache
import com.northphoenix.hairdresserclientmanager.state.after
import com.northphoenix.hairdresserclientmanager.state.showLatest
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.milliseconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mobilenativefoundation.store.store5.StoreReadResponse
import org.mobilenativefoundation.store.store5.StoreReadResponseOrigin

/**
 * Reads go through the read cache (docs/adr/0016): what was read before is shown at once and
 * refreshed behind it, a loading state is only for what was never read, and nothing that a change
 * may have made wrong is shown or served again.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ReadCacheTest {
    private val zone = ZoneId.of("America/Chicago")
    private val monday = DayKey(LocalDate.of(2026, 10, 12), zone)
    private val tuesday = DayKey(LocalDate.of(2026, 10, 13), zone)
    private val wednesday = DayKey(LocalDate.of(2026, 10, 14), zone)

    private val failedOffline = LoadState.Failed(R.string.network_error)

    private fun appointment(id: String, phone: String = "5550001", status: AppointmentStatus = AppointmentStatus.SCHEDULED, clientId: String = "c1") =
        Appointment(
            id = id,
            primaryClientId = clientId,
            primaryClientName = "Phone Test",
            participants = listOf(AppointmentParticipant(clientId = clientId, name = "Phone Test", phone = phone, isPrimary = true)),
            startsAt = "2026-10-12T15:00:00.000Z",
            status = status,
            locationType = LocationType.IN_SALON,
        )

    /** Answers as a server does: with what it had when the request arrived, also when the answer is held back. */
    private class Server {
        val days = mutableMapOf<LocalDate, List<Appointment>>()
        var todays = emptyList<Appointment>()
        var online = true
        val requests = mutableListOf<String>()

        /** How many requests were given up before their answer. */
        var abandoned = 0
        private var held: CompletableDeferred<Unit>? = null

        /** Requests from now on get no answer until [release]. */
        fun hold() {
            held = CompletableDeferred()
        }

        fun release() {
            held?.complete(Unit)
            held = null
        }

        suspend fun day(key: DayKey): List<Appointment> = answer("day ${key.day}") { days[key.day].orEmpty() }

        suspend fun today(key: DayKey): List<Appointment> = answer("today ${key.day}") { todays }

        suspend fun month(key: MonthKey): List<Appointment> =
            answer("month ${key.month}") { days.filterKeys { YearMonth.from(it) == key.month }.values.flatten() }

        suspend fun find(id: String): Appointment? = answer("get $id") { (days.values.flatten() + todays).firstOrNull { it.id == id } }

        private suspend fun <T> answer(request: String, read: () -> T): T {
            val gate = held
            val reachable = online
            val answer = read()

            requests += request
            try {
                gate?.await()
            } catch (error: CancellationException) {
                abandoned++
                throw error
            }
            if (!reachable) {
                throw ApiException("Network request failed.", code = "NETWORK", isNetwork = true)
            }

            return answer
        }
    }

    private fun TestScope.reads(server: Server, changes: Changes = Changes(), clock: () -> Instant = Instant::now) =
        AppointmentReads(backgroundScope, changes, server::today, server::day, server::find, fetchSources = { emptyList() }, fetchMonth = server::month, clock = clock)

    /** What a screen that reads [flow] is shown, value by value. It starts reading at once, as a screen does. */
    private fun <T> TestScope.shownBy(flow: Flow<T>): Pair<List<T>, Job> {
        val shown = mutableListOf<T>()

        return shown to backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { flow.collect { shown += it } }
    }

    private suspend fun failureOf(read: suspend () -> Unit): Exception? =
        try {
            read()
            null
        } catch (error: Exception) {
            error
        }

    // --- a Calendar day ---

    @Test
    fun `a day that is shown for the first time is loading until the server answers`() = runTest {
        val server = Server().apply { days[monday.day] = listOf(appointment("a1")) }
        val reads = reads(server)

        server.hold()
        val (shown) = shownBy(reads.days.watch(monday))
        runCurrent()
        assertEquals(listOf(Read<List<Appointment>>(LoadState.Loading)), shown)

        server.release()
        runCurrent()
        assertEquals(Read(LoadState.Loaded, listOf(appointment("a1"))), shown.last())
        assertEquals(2, shown.size)
    }

    @Test
    fun `a day seen before is shown at once, with no loading state, and refreshed behind it`() = runTest {
        val server = Server().apply {
            days[monday.day] = listOf(appointment("a1"))
            days[tuesday.day] = listOf(appointment("a2"))
        }
        val reads = reads(server)

        // Monday, then on to Tuesday.
        val (_, onMonday) = shownBy(reads.days.watch(monday))
        runCurrent()
        onMonday.cancel()
        val (_, onTuesday) = shownBy(reads.days.watch(tuesday))
        runCurrent()
        onTuesday.cancel()
        runCurrent()

        // Back to Monday, which another device has changed meanwhile. The server is slow to answer.
        server.days[monday.day] = listOf(appointment("a1", status = AppointmentStatus.COMPLETED))
        server.hold()
        val (shown) = shownBy(reads.days.watch(monday))

        // The day is there as soon as it is asked for: nothing had to run first.
        assertEquals(listOf(Read(LoadState.Loaded, listOf(appointment("a1")))), shown)

        // It is asked again behind what is shown, and that shows nothing either.
        runCurrent()
        assertEquals(listOf("day 2026-10-12", "day 2026-10-13", "day 2026-10-12"), server.requests)
        assertEquals(1, shown.size)

        server.release()
        runCurrent()
        assertEquals(
            listOf(Read(LoadState.Loaded, listOf(appointment("a1"))), Read(LoadState.Loaded, listOf(appointment("a1", status = AppointmentStatus.COMPLETED)))),
            shown,
        )
    }

    @Test
    fun `a failed background refresh keeps the cached day, and a pull to refresh still reports its failure`() = runTest {
        val server = Server().apply { days[monday.day] = listOf(appointment("a1")) }
        val reads = reads(server)
        val (_, first) = shownBy(reads.days.watch(monday))
        runCurrent()
        first.cancel()
        runCurrent()

        server.online = false
        val (shown) = shownBy(reads.days.watch(monday))
        runCurrent()

        // Never loading, never failed: the day as it was last loaded.
        assertEquals(listOf(Read(LoadState.Loaded, listOf(appointment("a1")))), shown)

        // Pull to refresh: the failure is the caller's to report, and the day stays.
        val failure = failureOf { reads.days.refresh(monday) }
        runCurrent()
        assertTrue((failure as ApiException).isNetwork)
        assertEquals(listOf(Read(LoadState.Loaded, listOf(appointment("a1")))), shown)
    }

    @Test
    fun `a failed first load is a failure, and trying again shows the spinner and then the day`() = runTest {
        val server = Server().apply {
            days[monday.day] = listOf(appointment("a1"))
            online = false
        }
        val reads = reads(server)
        val (shown) = shownBy(reads.days.watch(monday))
        runCurrent()

        assertEquals(listOf(Read<List<Appointment>>(LoadState.Loading), Read(failedOffline)), shown)

        // 'Try again', still offline: loading while it is tried, failed again, and the failure is thrown for the notice.
        val failure = failureOf { reads.days.refresh(monday) }
        runCurrent()
        assertTrue((failure as ApiException).isNetwork)
        assertEquals(listOf(Read<List<Appointment>>(LoadState.Loading), Read(failedOffline), Read(LoadState.Loading), Read(failedOffline)), shown)

        server.online = true
        server.hold()
        val retry = launch { reads.days.refresh(monday) }
        runCurrent()
        assertEquals(Read<List<Appointment>>(LoadState.Loading), shown.last())

        server.release()
        runCurrent()
        assertTrue(retry.isCompleted)
        assertEquals(Read(LoadState.Loaded, listOf(appointment("a1"))), shown.last())
    }

    @Test
    fun `a day that failed is not cached, and a day the Stylist has left is asked for no longer`() = runTest {
        val server = Server().apply { online = false }
        val reads = reads(server)
        val (_, failed) = shownBy(reads.days.watch(monday))
        runCurrent()
        failed.cancel()
        runCurrent()

        // Back online, the day is a first load again: loading, not the failure from before.
        server.online = true
        server.hold()
        val (shown, leaving) = shownBy(reads.days.watch(monday))
        runCurrent()
        assertEquals(listOf(Read<List<Appointment>>(LoadState.Loading)), shown)

        // The Stylist moves on before the answer: the request is given up, and nothing of it is shown.
        leaving.cancel()
        runCurrent()
        assertEquals(1, server.abandoned)
        server.release()
        runCurrent()
        assertEquals(1, shown.size)
        assertTrue(reads.days.shown.value.isEmpty())
    }

    @Test
    fun `everyone who asks for a day while it is on its way shares one request`() = runTest {
        val server = Server().apply { days[monday.day] = listOf(appointment("a1")) }
        val reads = reads(server)

        server.hold()
        val (shown) = shownBy(reads.days.watch(monday))
        val reload = launch { reads.days.refresh(monday) }
        runCurrent()
        assertEquals(listOf("day 2026-10-12"), server.requests)

        server.release()
        runCurrent()
        assertTrue(reload.isCompleted)
        assertEquals(Read(LoadState.Loaded, listOf(appointment("a1"))), shown.last())
        assertEquals(listOf("day 2026-10-12"), server.requests)
    }

    @Test
    fun `how a response of the Store becomes a load state`() {
        val fetcher = StoreReadResponseOrigin.Fetcher()
        val cached = StoreReadResponse.Data(Answer("cached", asked = 0), StoreReadResponseOrigin.Cache)
        val fresh = StoreReadResponse.Data(Answer("fresh", asked = 0), fetcher)
        val failed = StoreReadResponse.Error.Exception(ApiException("Network request failed.", code = "NETWORK", isNetwork = true), fetcher)
        val nothing = Read<String>()

        // Nothing cached: loading, then the answer or the failure.
        assertEquals(Read<String>(LoadState.Loading), nothing.after(StoreReadResponse.Loading(fetcher)))
        assertEquals(Read(LoadState.Loaded, "fresh"), nothing.after(fresh))
        assertEquals(Read<String>(failedOffline), nothing.after(failed))
        assertEquals(Read<String>(LoadState.Loading), Read<String>(failedOffline).after(StoreReadResponse.Loading(fetcher)))

        // Something cached: it stays through the refresh and through its failure, and gives way only to an answer.
        val shown = nothing.after(cached)
        assertEquals(Read(LoadState.Loaded, "cached"), shown)
        assertEquals(shown, shown.after(StoreReadResponse.Loading(fetcher)))
        assertEquals(shown, shown.after(failed))
        assertEquals(shown, shown.after(StoreReadResponse.NoNewData(fetcher)))
        assertEquals(Read(LoadState.Loaded, "fresh"), shown.after(fresh))

        // A failure that is not the API's own is a failure all the same, never a spinner.
        val surprise = StoreReadResponse.Error.Exception(IllegalStateException("boom"), fetcher)
        assertEquals(Read<String>(LoadState.Failed(R.string.error_generic)), nothing.after(surprise))
        assertEquals(Read<String>(LoadState.Failed(R.string.error_generic)), nothing.after(StoreReadResponse.Error.Message("boom", fetcher)))
    }

    @Test
    fun `the Calendar is on the day that was chosen at once, also while the day before is still winding up`() = runTest {
        val server = Server().apply {
            days[monday.day] = listOf(appointment("a1"))
            days[tuesday.day] = listOf(appointment("a2"))
        }
        val reads = reads(server)
        val (_, seen) = shownBy(reads.days.watch(tuesday))
        runCurrent()
        seen.cancel()
        runCurrent()

        val chosen = MutableStateFlow(monday)
        val calendar = mutableListOf<Pair<LocalDate, Read<List<Appointment>>>>()
        val windingUp = CompletableDeferred<Unit>()
        val watch = { key: DayKey ->
            // Giving up Monday's request takes a while, as it does when the request is on another thread.
            if (key == monday) reads.days.watch(key).onCompletion { withContext(NonCancellable) { windingUp.await() } } else reads.days.watch(key)
        }
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { showLatest(chosen, watch) { key, read -> calendar += key.day to read } }
        server.hold()
        runCurrent()
        assertEquals(listOf(monday.day to Read<List<Appointment>>(LoadState.Loading)), calendar)

        // Tuesday, which was shown before: there with the tap, and never under Monday's date or as loading.
        chosen.value = tuesday
        runCurrent()
        assertEquals(tuesday.day to Read(LoadState.Loaded, listOf(appointment("a2"))), calendar.last())
        assertEquals(2, calendar.size)

        // Whatever still comes of Monday is not shown.
        server.release()
        windingUp.complete(Unit)
        runCurrent()
        assertTrue(calendar.drop(1).all { (day) -> day == tuesday.day })
    }

    @Test
    fun `a day seen before is on screen by the time the tap on it returns`() = runTest {
        // As the view model's scope on the main thread: whoever waits for a state runs before the change of it returns.
        val immediate = CoroutineScope(Dispatchers.Unconfined + Job())

        try {
            val server = Server().apply {
                days[monday.day] = listOf(appointment("a1"))
                days[tuesday.day] = listOf(appointment("a2"))
            }
            val reads = AppointmentReads(immediate, Changes(), server::today, server::day, server::find, fetchSources = { emptyList() }, fetchMonth = { emptyList() })
            val timezone = MutableStateFlow<ZoneId?>(null)
            val chosen = MutableStateFlow(monday.day)
            val calendar = mutableListOf<Pair<LocalDate, Read<List<Appointment>>>>()

            // The view model's chain from the selected day to what the Calendar shows.
            immediate.launch {
                showLatest(
                    keys = combine(timezone, chosen) { zone, day -> day to zone }.distinctUntilChanged(),
                    watch = { (day, zone) -> zone?.let { reads.days.watch(DayKey(day, it)) } ?: flowOf(Read()) },
                ) { (day, _), read -> calendar += day to read }
            }
            timezone.value = zone
            chosen.value = tuesday.day
            assertEquals(tuesday.day to Read(LoadState.Loaded, listOf(appointment("a2"))), calendar.last())
            val firstLoads = calendar.size

            // Back and forth between the two days while the server takes its time over every refresh.
            server.hold()
            chosen.value = monday.day
            assertEquals(monday.day to Read(LoadState.Loaded, listOf(appointment("a1"))), calendar.last())
            chosen.value = tuesday.day
            assertEquals(tuesday.day to Read(LoadState.Loaded, listOf(appointment("a2"))), calendar.last())

            // One value per tap: the day from the cache. No loading state and no empty list in between.
            assertEquals(firstLoads + 2, calendar.size)
        } finally {
            immediate.cancel()
        }
    }

    // --- a change ---

    @Test
    fun `after a change the affected day and Today show the new data`() = runTest {
        val scheduled = appointment("a1")
        val server = Server().apply {
            days[monday.day] = listOf(scheduled, appointment("a2", clientId = "c2"))
            todays = listOf(scheduled)
        }
        val reads = reads(server)
        val (today) = shownBy(reads.today.watch(monday))
        val (day) = shownBy(reads.days.watch(monday))
        runCurrent()

        // The status is saved. What the server confirmed is on both screens before anything is loaded again...
        val completed = scheduled.copy(status = AppointmentStatus.COMPLETED)
        server.days[monday.day] = listOf(completed.copy(note = "paid"), appointment("a2", clientId = "c2"))
        server.todays = listOf(completed.copy(note = "paid"))
        reads.update("a1") { it.copy(status = AppointmentStatus.COMPLETED) }
        reads.statusChanged("a1")
        assertEquals(Read(LoadState.Loaded, listOf(completed)), reads.today.shown(monday))
        assertEquals(listOf(completed, appointment("a2", clientId = "c2")), reads.days.shown(monday)?.data)

        // ...and the reload brings the rest of what the server has.
        reads.today.refresh(monday)
        reads.days.refresh(monday)
        runCurrent()
        assertEquals(Read(LoadState.Loaded, listOf(completed.copy(note = "paid"))), today.last())
        assertEquals("paid", day.last().data?.first()?.note)
        // Loading only before the first answer: the change and the reload showed no loading state.
        assertEquals(listOf(LoadState.Loading, LoadState.Loaded, LoadState.Loaded, LoadState.Loaded), today.map { it.state })

        // The result is what the cache has now: shown at once the next time.
        val (again) = shownBy(reads.days.watch(monday))
        assertEquals("paid", again.single().data?.first()?.note)
    }

    @Test
    fun `a change is on screen also when the reload after it fails`() = runTest {
        val server = Server().apply { days[monday.day] = listOf(appointment("a1")) }
        val reads = reads(server)
        val (day) = shownBy(reads.days.watch(monday))
        runCurrent()

        server.online = false
        reads.update("a1") { it.copy(note = "Bring swatches") }
        val failure = failureOf { reads.days.refresh(monday) }
        runCurrent()

        assertTrue(failure is ApiException)
        assertEquals(Read(LoadState.Loaded, listOf(appointment("a1").copy(note = "Bring swatches"))), day.last())

        // A second screen on the same day shows what the first one does, not a load that fails.
        val (second) = shownBy(reads.days.watch(monday))
        runCurrent()
        assertEquals(listOf(Read(LoadState.Loaded, listOf(appointment("a1").copy(note = "Bring swatches")))), second)
    }

    @Test
    fun `a cached day that holds a changed Appointment is not served again, and a day that does not is`() = runTest {
        val server = Server().apply {
            days[monday.day] = listOf(appointment("a1"))
            days[tuesday.day] = listOf(appointment("a2", clientId = "c2"))
        }
        val reads = reads(server)

        // Both days were shown, and neither is on screen: the Appointment was opened from a Client's history.
        for (key in listOf(monday, tuesday)) {
            val (_, seen) = shownBy(reads.days.watch(key))
            runCurrent()
            seen.cancel()
            runCurrent()
        }

        server.days[monday.day] = listOf(appointment("a1", status = AppointmentStatus.CANCELED))
        reads.update("a1") { it.copy(status = AppointmentStatus.CANCELED) }
        server.hold()

        // Monday as it was cached shows a status that is no longer true: it is loaded anew instead.
        val (onMonday) = shownBy(reads.days.watch(monday))
        assertEquals(listOf(Read<List<Appointment>>(LoadState.Loading)), onMonday)

        // Tuesday has nothing to do with the change and is there at once.
        val (onTuesday) = shownBy(reads.days.watch(tuesday))
        assertEquals(listOf(Read(LoadState.Loaded, listOf(appointment("a2", clientId = "c2")))), onTuesday)

        server.release()
        runCurrent()
        assertEquals(AppointmentStatus.CANCELED, onMonday.last().data?.single()?.status)
    }

    @Test
    fun `another status can put an Appointment into Today's list, so that list is not served as it was`() = runTest {
        val server = Server().apply { todays = listOf(appointment("a1")) }
        val reads = reads(server)
        val (_, seen) = shownBy(reads.today.watch(monday))
        runCurrent()
        seen.cancel()
        runCurrent()

        // Last week's Appointment is Scheduled again: it is overdue now, and Today's list has it.
        server.todays = listOf(appointment("a0", clientId = "c2"), appointment("a1"))
        reads.statusChanged("a0")
        server.hold()
        val (today) = shownBy(reads.today.watch(monday))
        assertEquals(listOf(Read<List<Appointment>>(LoadState.Loading)), today)

        server.release()
        runCurrent()
        assertEquals(listOf("a0", "a1"), today.last().data?.map { it.id })
    }

    /** Shows each of [keys] once and leaves it: the day is cached, and not on screen. */
    private fun TestScope.seen(reads: AppointmentReads, vararg keys: DayKey) {
        for (key in keys) {
            val (_, seen) = shownBy(reads.days.watch(key))
            runCurrent()
            seen.cancel()
            runCurrent()
        }
    }

    @Test
    fun `a new Appointment is in the list of the day it starts on, so that cached day is not served as it was, and every other day is`() = runTest {
        val server = Server().apply {
            days[monday.day] = listOf(appointment("a1"))
            days[tuesday.day] = listOf(appointment("a2"))
            days[wednesday.day] = emptyList()
            todays = listOf(appointment("a1"))
        }
        val reads = reads(server)
        seen(reads, monday, tuesday, wednesday)
        val (_, todaySeen) = shownBy(reads.today.watch(monday))
        runCurrent()
        todaySeen.cancel()
        runCurrent()

        // Created for Tuesday at 10:00 from another screen. Its own screen opens with the reply, before any read of it has answered.
        val created = appointment("a3", clientId = "c3").copy(startsAt = "2026-10-13T15:00:00.000Z")
        server.days[tuesday.day] = listOf(appointment("a2"), created)
        reads.startChanged(null, Instant.parse(created.startsAt))
        reads.created(created)
        server.hold()
        val (onItsScreen) = shownBy(reads.watch("a3"))
        runCurrent()
        assertEquals(listOf(Read<Appointment?>(LoadState.Loaded, created)), onItsScreen)

        // Tuesday as it was cached does not have it: the day is loaded anew.
        val (onTuesday) = shownBy(reads.days.watch(tuesday))
        assertEquals(listOf(Read<List<Appointment>>(LoadState.Loading)), onTuesday)

        // The days it is not on are there at once, as they were: also a day that was empty.
        val (onMonday) = shownBy(reads.days.watch(monday))
        val (onWednesday) = shownBy(reads.days.watch(wednesday))
        assertEquals(listOf(Read(LoadState.Loaded, listOf(appointment("a1")))), onMonday)
        assertEquals(listOf(Read(LoadState.Loaded, emptyList<Appointment>())), onWednesday)

        // Today's list has every overdue Appointment, of whatever day: it is not served as it was.
        val (today) = shownBy(reads.today.watch(monday))
        assertEquals(listOf(Read<List<Appointment>>(LoadState.Loading)), today)

        server.release()
        runCurrent()
        assertEquals(listOf("a2", "a3"), onTuesday.last().data?.map { it.id })
        assertEquals(1, onMonday.size)
        assertEquals(1, onWednesday.size)
    }

    @Test
    fun `an Appointment at another time leaves the cached day it was on and joins the one it starts on now, and no other day is loaded anew`() = runTest {
        val moved = appointment("a1")
        val server = Server().apply {
            days[monday.day] = listOf(moved, appointment("a2", clientId = "c2"))
            days[tuesday.day] = listOf(appointment("a3", clientId = "c3"))
            days[wednesday.day] = listOf(appointment("a4", clientId = "c4"))
        }
        val reads = reads(server)
        seen(reads, monday, tuesday, wednesday)
        // Its own screen was open too, and is not now.
        val (_, itsScreen) = shownBy(reads.watch("a1"))
        runCurrent()
        itsScreen.cancel()
        runCurrent()

        // Edit Appointment moves it from Monday to Wednesday at 9:00.
        val later = moved.copy(startsAt = "2026-10-14T14:00:00.000Z")
        server.days[monday.day] = listOf(appointment("a2", clientId = "c2"))
        server.days[wednesday.day] = listOf(later, appointment("a4", clientId = "c4"))
        reads.startChanged("a1", Instant.parse(later.startsAt))
        server.hold()

        // Monday as it was cached still has it, and Wednesday does not have it yet: both are loaded anew.
        val (onMonday) = shownBy(reads.days.watch(monday))
        val (onWednesday) = shownBy(reads.days.watch(wednesday))
        assertEquals(listOf(Read<List<Appointment>>(LoadState.Loading)), onMonday)
        assertEquals(listOf(Read<List<Appointment>>(LoadState.Loading)), onWednesday)

        // Tuesday has nothing to do with it and is there at once.
        val (onTuesday) = shownBy(reads.days.watch(tuesday))
        assertEquals(listOf(Read(LoadState.Loaded, listOf(appointment("a3", clientId = "c3")))), onTuesday)

        // The Appointment itself is loaded anew as well: what the cache has of it shows the time from before.
        val (again) = shownBy(reads.watch("a1"))
        runCurrent()
        assertEquals(listOf(Read<Appointment?>(LoadState.Loading)), again)

        server.release()
        runCurrent()
        assertEquals(listOf("a2"), onMonday.last().data?.map { it.id })
        assertEquals(listOf("a1", "a4"), onWednesday.last().data?.map { it.id })
        assertEquals(later.startsAt, again.last().data?.startsAt)
        assertEquals(1, onTuesday.size)
    }

    @Test
    fun `the day an Appointment starts on is the day in the timezone of the list`() = runTest {
        val server = Server()
        val reads = reads(server)
        val honolulu = ZoneId.of("Pacific/Honolulu")
        seen(reads, monday, tuesday, DayKey(monday.day, honolulu), DayKey(tuesday.day, honolulu))

        // 2:00 on Tuesday in Chicago is 21:00 on Monday in Honolulu. Both timezones were read: the Stylist's was changed on another device.
        reads.startChanged(null, Instant.parse("2026-10-13T07:00:00.000Z"))
        server.hold()

        val loading = listOf(Read<List<Appointment>>(LoadState.Loading))
        val asItWas = listOf(Read(LoadState.Loaded, emptyList<Appointment>()))

        assertEquals(asItWas, shownBy(reads.days.watch(monday)).first)
        assertEquals(loading, shownBy(reads.days.watch(tuesday)).first)
        assertEquals(loading, shownBy(reads.days.watch(DayKey(monday.day, honolulu))).first)
        assertEquals(asItWas, shownBy(reads.days.watch(DayKey(tuesday.day, honolulu))).first)
    }

    @Test
    fun `a day that is on its way when an Appointment is created on it is asked for again`() = runTest {
        val server = Server().apply { days[tuesday.day] = listOf(appointment("a2")) }
        val reads = reads(server)

        // Tuesday is being loaded for the first time...
        server.hold()
        val (onTuesday) = shownBy(reads.days.watch(tuesday))
        runCurrent()

        // ...when an Appointment is created on it: the answer on its way was written before.
        val created = appointment("a3", clientId = "c3").copy(startsAt = "2026-10-13T15:00:00.000Z")
        server.days[tuesday.day] = listOf(appointment("a2"), created)
        reads.startChanged(null, Instant.parse(created.startsAt))
        server.release()
        runCurrent()

        assertEquals(listOf("day 2026-10-13", "day 2026-10-13"), server.requests)
        assertEquals(listOf("a2", "a3"), onTuesday.last().data?.map { it.id })
        assertTrue(onTuesday.none { it.data?.map(Appointment::id) == listOf("a2") })
    }

    @Test
    fun `an answer asked for before a confirmed change is not shown, and the read is asked again`() = runTest {
        val server = Server().apply { days[monday.day] = listOf(appointment("a1")) }
        val reads = reads(server)
        val (day) = shownBy(reads.days.watch(monday))
        runCurrent()

        // A reload is on its way, with a note from another device in its answer...
        server.days[monday.day] = listOf(appointment("a1").copy(note = "from before"))
        server.hold()
        val reload = launch { reads.days.refresh(monday) }
        runCurrent()

        // ...when a Service is added: nothing to put on screen here, but the answer on its way does not have it.
        server.days[monday.day] = listOf(appointment("a1").copy(note = "from before", serviceTotalCents = 4500))
        reads.update("a1") { it }
        server.release()
        runCurrent()

        // The old answer went nowhere, and the reload ended with one from after the change.
        assertTrue(reload.isCompleted)
        assertEquals(listOf("day 2026-10-12", "day 2026-10-12", "day 2026-10-12"), server.requests)
        assertEquals(4500L, day.last().data?.single()?.serviceTotalCents)
        assertTrue(day.none { read -> read.data.orEmpty().any { it.note == "from before" && it.serviceTotalCents == 0L } })
    }

    // --- an Appointment at another time ---

    /** [appointment] at [startsAt], as the answer to Edit Appointment puts it on each copy. */
    private fun at(appointment: Appointment, startsAt: String) = appointment.copy(startsAt = startsAt)

    @Test
    fun `an Appointment moved to another day leaves the day on screen and joins the one it starts on now, also when the reload fails`() = runTest {
        // Monday 10:00 and 11:00; Wednesday 10:00. Times in Chicago, five hours behind UTC in October.
        val moved = appointment("a1")
        val stays = at(appointment("a2", clientId = "c2"), "2026-10-12T16:00:00.000Z")
        val wednesdays = at(appointment("a4", clientId = "c4"), "2026-10-14T15:00:00.000Z")
        val server = Server().apply {
            days[monday.day] = listOf(moved, stays)
            days[wednesday.day] = listOf(wednesdays)
        }
        val reads = reads(server)
        // Monday is the Home View's 'Tomorrow', Wednesday the Calendar's day; the Appointment's screen is open.
        val (onMonday) = shownBy(reads.days.watch(monday))
        val (onWednesday) = shownBy(reads.days.watch(wednesday))
        val (itsScreen) = shownBy(reads.watch("a1"))
        runCurrent()

        // Edit Appointment moves it to Wednesday 9:00, and the reloads after it fail.
        val later = at(moved, "2026-10-14T14:00:00.000Z")
        server.online = false
        reads.update("a1") { at(it, later.startsAt) }
        reads.startChanged("a1", Instant.parse(later.startsAt))
        assertTrue(failureOf { reads.days.refresh(monday) } is ApiException)
        assertTrue(failureOf { reads.days.refresh(wednesday) } is ApiException)
        runCurrent()

        assertEquals(Read(LoadState.Loaded, listOf(stays)), onMonday.last())
        assertEquals(Read(LoadState.Loaded, listOf(later, wednesdays)), onWednesday.last())
        assertEquals(later.startsAt, itsScreen.last().data?.startsAt)

        // Once the server can be reached, the days answer the same.
        server.online = true
        server.days[monday.day] = listOf(stays)
        server.days[wednesday.day] = listOf(later, wednesdays)
        reads.days.refresh(monday)
        reads.days.refresh(wednesday)
        runCurrent()
        assertEquals(listOf("a2"), onMonday.last().data?.map { it.id })
        assertEquals(listOf("a1", "a4"), onWednesday.last().data?.map { it.id })
    }

    @Test
    fun `an Appointment moved to another day joins it from the list it was on, when its own screen is not open`() = runTest {
        val server = Server().apply {
            days[monday.day] = listOf(appointment("a1"))
            days[tuesday.day] = listOf(at(appointment("a3", clientId = "c3"), "2026-10-13T20:00:00.000Z"))
        }
        val reads = reads(server)
        val (onMonday) = shownBy(reads.days.watch(monday))
        val (onTuesday) = shownBy(reads.days.watch(tuesday))
        runCurrent()

        // Moved from Home's card to Tuesday 8:00, before the 15:00 there.
        server.online = false
        reads.update("a1") { at(it, "2026-10-13T13:00:00.000Z") }
        runCurrent()

        assertEquals(Read(LoadState.Loaded, emptyList<Appointment>()), onMonday.last())
        assertEquals(listOf("a1", "a3"), onTuesday.last().data?.map { it.id })
    }

    @Test
    fun `an Appointment moved within its day goes where the day has it by its new start`() = runTest {
        val first = appointment("a1")
        val second = at(appointment("a2", clientId = "c2"), "2026-10-12T17:00:00.000Z")
        val third = at(appointment("a3", clientId = "c3"), "2026-10-12T19:00:00.000Z")
        val server = Server().apply { days[monday.day] = listOf(first, second, third) }
        val reads = reads(server)
        val (onMonday) = shownBy(reads.days.watch(monday))
        runCurrent()

        // 10:00 moved to 13:00, after 12:00 and before 14:00; then to 12:00 itself, after the one already there.
        server.online = false
        reads.update("a1") { at(it, "2026-10-12T18:00:00.000Z") }
        runCurrent()
        assertEquals(listOf("a2", "a1", "a3"), onMonday.last().data?.map { it.id })

        reads.update("a1") { at(it, second.startsAt) }
        runCurrent()
        assertEquals(listOf("a2", "a1", "a3"), onMonday.last().data?.map { it.id })
    }

    @Test
    fun `a change that keeps the start leaves the Appointment where it is on each list`() = runTest {
        val first = appointment("a1")
        val second = at(appointment("a2", clientId = "c2"), "2026-10-12T14:00:00.000Z")
        val server = Server().apply { days[monday.day] = listOf(first, second) }
        val reads = reads(server)
        val (onMonday) = shownBy(reads.days.watch(monday))
        runCurrent()

        // The list is in the server's order. A status saved with the time and place the server answers, the same
        // moment written another way, is not a move: the Appointment is not put in order by its start.
        reads.update("a1") { at(it.copy(status = AppointmentStatus.COMPLETED), "2026-10-12T15:00:00Z") }
        runCurrent()

        assertEquals(listOf("a1", "a2"), onMonday.last().data?.map { it.id })
        assertEquals(AppointmentStatus.COMPLETED, onMonday.last().data?.first()?.status)
    }

    @Test
    fun `Today's list keeps a moved Appointment that is still of today or overdue, and takes one moved into today`() = runTest {
        // It is Monday 13:00. On Today's list: Sunday's overdue Appointment, Monday 10:00 completed, and Monday 16:00.
        val now = Instant.parse("2026-10-12T18:00:00.000Z")
        val overdue = at(appointment("a0", clientId = "c0"), "2026-10-11T15:00:00.000Z")
        val done = appointment("a1", status = AppointmentStatus.COMPLETED)
        val later = at(appointment("a2", clientId = "c2"), "2026-10-12T21:00:00.000Z")
        val tuesdays = at(appointment("a3", clientId = "c3"), "2026-10-13T15:00:00.000Z")
        val server = Server().apply {
            todays = listOf(overdue, done, later)
            days[tuesday.day] = listOf(tuesdays)
        }
        val reads = reads(server, clock = { now })
        val (today) = shownBy(reads.today.watch(monday))
        val (onTuesday) = shownBy(reads.days.watch(tuesday))
        runCurrent()
        server.online = false

        // The overdue Appointment moved to Saturday still waits for its outcome; 16:00 moved to 11:00 is still today's.
        reads.update("a0") { at(it, "2026-10-10T15:00:00.000Z") }
        reads.update("a2") { at(it, "2026-10-12T16:00:00.000Z") }
        runCurrent()
        assertEquals(listOf("a0", "a1", "a2"), today.last().data?.map { it.id })

        // The completed Appointment moved to Sunday, and 11:00 moved to Tuesday: neither is on Today's list now.
        reads.update("a1") { at(it, "2026-10-11T15:00:00.000Z") }
        reads.update("a2") { at(it, "2026-10-13T16:00:00.000Z") }
        runCurrent()
        assertEquals(listOf("a0"), today.last().data?.map { it.id })
        assertEquals(listOf("a3", "a2"), onTuesday.last().data?.map { it.id })

        // Tuesday 10:00 moved to Monday 9:00, a time that has passed: on Today's list, by its start.
        reads.update("a3") { at(it, "2026-10-12T14:00:00.000Z") }
        runCurrent()
        assertEquals(listOf("a0", "a3"), today.last().data?.map { it.id })
        assertEquals(listOf("a2"), onTuesday.last().data?.map { it.id })
    }

    @Test
    fun `an overdue Appointment given an outcome stays on Today's list until the list is read again`() = runTest {
        val now = Instant.parse("2026-10-12T18:00:00.000Z")
        val overdue = at(appointment("a0", clientId = "c0"), "2026-10-11T15:00:00.000Z")
        val server = Server().apply { todays = listOf(overdue, appointment("a1")) }
        val reads = reads(server, clock = { now })
        val (today) = shownBy(reads.today.watch(monday))
        runCurrent()

        // «Завершена» on its card: the answer has the same start, so it is not put where a completed one of Sunday would be.
        server.online = false
        reads.update("a0") { at(it.copy(status = AppointmentStatus.COMPLETED), "2026-10-11T15:00:00Z") }
        runCurrent()

        assertEquals(listOf("a0", "a1"), today.last().data?.map { it.id })
        assertEquals(AppointmentStatus.COMPLETED, today.last().data?.first()?.status)
    }

    @Test
    fun `a moved Appointment takes a change still on its way to the day it joins, and only as shown`() = runTest {
        val wednesdays = at(appointment("a4", clientId = "c4"), "2026-10-14T15:00:00.000Z")
        val server = Server().apply {
            days[monday.day] = listOf(appointment("a1"))
            days[wednesday.day] = listOf(wednesdays)
        }
        val reads = reads(server)
        val (onWednesday) = shownBy(reads.days.watch(wednesday))
        val (_) = shownBy(reads.days.watch(monday))
        runCurrent()

        // A note typed on its screen is on its way when the move to Wednesday 9:00 is answered.
        val note = reads.ahead("note:a1", "a1") { it.copy(note = "Bring swatches") }
        note.show()
        server.online = false
        reads.update("a1") { at(it, "2026-10-14T14:00:00.000Z") }
        runCurrent()

        val shown = onWednesday.last()
        assertEquals(listOf("a1", "a4"), shown.data?.map { it.id })
        assertEquals("Bring swatches", shown.data?.first()?.note)
        assertEquals(appointment("a1").note, shown.saved?.first()?.note)

        // The note is not saved: the Appointment stays on Wednesday, without it.
        note.settle()
        runCurrent()
        assertEquals(listOf("a1", "a4"), onWednesday.last().data?.map { it.id })
        assertEquals(appointment("a1").note, onWednesday.last().data?.first()?.note)
    }

    @Test
    fun `an Appointment moved right after it was created joins the day it starts on from the reply that created it`() = runTest {
        val server = Server().apply { days[wednesday.day] = listOf(at(appointment("a4", clientId = "c4"), "2026-10-14T15:00:00.000Z")) }
        val reads = reads(server)
        val (onMonday) = shownBy(reads.days.watch(monday))
        val (onWednesday) = shownBy(reads.days.watch(wednesday))
        runCurrent()

        // Booked for Monday 10:00, and moved to Wednesday 9:00 before any list or its own read has it.
        server.online = false
        reads.created(appointment("a1"))
        reads.update("a1") { at(it, "2026-10-14T14:00:00.000Z") }
        runCurrent()

        assertEquals(Read(LoadState.Loaded, emptyList<Appointment>()), onMonday.last())
        assertEquals(listOf("a1", "a4"), onWednesday.last().data?.map { it.id })
    }

    @Test
    fun `the day and the month a moved Appointment is on are those of the list's timezone, not UTC's`() = runTest {
        val october = MonthKey(YearMonth.of(2026, 10), zone)
        val november = MonthKey(YearMonth.of(2026, 11), zone)
        val server = Server().apply { days[monday.day] = listOf(appointment("a1")) }
        val reads = reads(server)
        val (onMonday) = shownBy(reads.days.watch(monday))
        val (onTuesday) = shownBy(reads.days.watch(tuesday))
        val (octoberShown) = shownBy(reads.months.watch(october))
        val (novemberShown) = shownBy(reads.months.watch(november))
        runCurrent()
        server.online = false

        // Monday 22:00 in Chicago is Tuesday in UTC: still Monday's.
        reads.update("a1") { at(it, "2026-10-13T03:00:00.000Z") }
        runCurrent()
        assertEquals(listOf("a1"), onMonday.last().data?.map { it.id })
        assertEquals(emptyList<String>(), onTuesday.last().data?.map { it.id })

        // 31 October 22:00 in Chicago is November in UTC: still October's.
        reads.update("a1") { at(it, "2026-11-01T03:00:00.000Z") }
        runCurrent()
        assertEquals(emptyList<String>(), onMonday.last().data?.map { it.id })
        assertEquals(listOf("a1"), octoberShown.last().data?.map { it.id })
        assertEquals(emptyList<String>(), novemberShown.last().data?.map { it.id })
    }

    @Test
    fun `a month on screen has a moved Appointment when it starts in that month, and the other month does not`() = runTest {
        val october = MonthKey(YearMonth.of(2026, 10), zone)
        val november = MonthKey(YearMonth.of(2026, 11), zone)
        val server = Server().apply {
            days[monday.day] = listOf(appointment("a1"))
            days[LocalDate.of(2026, 11, 3)] = listOf(at(appointment("a2", clientId = "c2"), "2026-11-03T16:00:00.000Z"))
        }
        val reads = reads(server)
        val (octoberShown) = shownBy(reads.months.watch(october))
        val (novemberShown) = shownBy(reads.months.watch(november))
        runCurrent()

        // To 2 November, 9:00: the first of November's.
        server.online = false
        reads.update("a1") { at(it, "2026-11-02T15:00:00.000Z") }
        runCurrent()

        assertEquals(emptySet<LocalDate>(), CalendarWeek.daysWithAppointments(octoberShown.last().data.orEmpty(), zone))
        assertEquals(listOf("a1", "a2"), novemberShown.last().data?.map { it.id })
    }

    // --- a saved Client ---

    private val newNumber = ClientProfile(id = "c1", name = "Phone Test", language = Language.EN, phone = "5550002")

    @Test
    fun `a saved Client's new phone is on every Appointment on screen, also when the reload fails`() = runTest {
        val server = Server().apply {
            days[monday.day] = listOf(appointment("a1"), appointment("a2", phone = "5550100", clientId = "c2"))
            todays = listOf(appointment("a1"))
        }
        val reads = reads(server)
        val (today) = shownBy(reads.today.watch(monday))
        val (day) = shownBy(reads.days.watch(monday))
        val (own) = shownBy(reads.watch("a1"))
        runCurrent()

        server.online = false
        reads.clientSaved(newNumber)
        failureOf { reads.days.refresh(monday) }
        failureOf { reads.today.refresh(monday) }
        runCurrent()

        assertEquals(listOf("5550002"), today.last().data?.map { it.participants.single().phone })
        assertEquals(listOf("5550002", "5550100"), day.last().data?.map { it.participants.single().phone })
        assertEquals("5550002", own.last().data?.participants?.single()?.phone)
        assertEquals("5550002", reads["a1"]?.participants?.single()?.phone)
    }

    @Test
    fun `a Client save cannot leave the old phone number in a cached Appointment`() = runTest {
        val server = Server().apply {
            days[monday.day] = listOf(appointment("a1"))
            days[tuesday.day] = listOf(appointment("a2", phone = "5550100", clientId = "c2"))
            days[wednesday.day] = listOf(appointment("a3"))
        }
        val reads = reads(server)

        // Monday and the Appointment itself are cached and on no screen. Wednesday is on its way.
        val (_, onMonday) = shownBy(reads.days.watch(monday))
        val (_, onItsScreen) = shownBy(reads.watch("a1"))
        runCurrent()
        onMonday.cancel()
        onItsScreen.cancel()
        runCurrent()
        server.hold()
        val (wednesdays) = shownBy(reads.days.watch(wednesday))
        runCurrent()

        // The Client's phone is saved while the phone is offline for everything after it.
        server.days[monday.day] = listOf(appointment("a1", phone = "5550002"))
        server.days[wednesday.day] = listOf(appointment("a3", phone = "5550002"))
        reads.clientSaved(newNumber)
        server.release()
        server.online = false
        runCurrent()

        // What was on its way was asked before the save: it is not shown.
        assertTrue(wednesdays.none { read -> read.data.orEmpty().any { it.participants.single().phone == "5550001" } })

        // Neither cached copy is served: each is a load that fails, with nothing to send a reminder to.
        val (mondays) = shownBy(reads.days.watch(monday))
        val (appointments) = shownBy(reads.watch("a1"))
        runCurrent()
        assertEquals(listOf(Read<List<Appointment>>(LoadState.Loading), Read(failedOffline)), mondays)
        assertEquals(listOf(Read<Appointment?>(LoadState.Loading), Read(failedOffline)), appointments)

        // Online again: the new number, and only that.
        server.online = true
        reads.days.refresh(monday)
        reads.days.refresh(wednesday)
        runCurrent()
        assertEquals("5550002", mondays.last().data?.single()?.participants?.single()?.phone)
        assertEquals("5550002", wednesdays.last().data?.single()?.participants?.single()?.phone)
    }

    // --- one Appointment ---

    @Test
    fun `an Appointment that no list on screen has is loading until it arrives`() = runTest {
        val server = Server().apply { days[monday.day] = listOf(appointment("a1")) }
        val reads = reads(server)

        server.hold()
        val (shown) = shownBy(reads.watch("a1"))
        runCurrent()
        assertEquals(listOf(Read<Appointment?>(LoadState.Loading)), shown)
        assertNull(reads["a1"])

        server.release()
        runCurrent()
        assertEquals(Read<Appointment?>(LoadState.Loaded, appointment("a1")), shown.last())
        assertEquals("a1", reads["a1"]?.id)
    }

    @Test
    fun `an Appointment opened from a list on screen is shown at once, and then as its own read has it`() = runTest {
        val server = Server().apply { days[monday.day] = listOf(appointment("a1")) }
        val reads = reads(server)
        shownBy(reads.days.watch(monday))
        runCurrent()

        server.days[monday.day] = listOf(appointment("a1").copy(note = "Bring swatches"))
        server.hold()
        val (shown) = shownBy(reads.watch("a1"))
        runCurrent()
        assertEquals(listOf(Read<Appointment?>(LoadState.Loaded, appointment("a1"))), shown)

        server.release()
        runCurrent()
        assertEquals("Bring swatches", shown.last().data?.note)
        assertTrue(shown.all { it.state == LoadState.Loaded })
    }

    @Test
    fun `an Appointment the server no longer has is missing, not loading`() = runTest {
        val server = Server().apply { days[monday.day] = listOf(appointment("a2")) }
        val reads = reads(server)

        // Opened from a history row after it was deleted in another session.
        val (gone) = shownBy(reads.watch("a1"))
        runCurrent()
        assertEquals(Read<Appointment?>(LoadState.Missing), gone.last())

        // On screen from a list, then gone with its only Client: its own read says so, whatever the list still shows.
        shownBy(reads.days.watch(monday))
        val (listed) = shownBy(reads.watch("a2"))
        runCurrent()
        assertEquals("a2", listed.last().data?.id)

        server.days.clear()
        assertNull(reads.one.refresh(AppointmentKey("a2")).data)
        runCurrent()
        assertEquals(Read<Appointment?>(LoadState.Missing), listed.last())
        assertNull(reads["a2"])
        assertTrue(reads.isListed("a2"))
    }

    @Test
    fun `an Appointment that failed to load says why, and trying again loads it`() = runTest {
        val server = Server().apply {
            days[monday.day] = listOf(appointment("a1"))
            online = false
        }
        val reads = reads(server)
        val (shown) = shownBy(reads.watch("a1"))
        runCurrent()
        assertEquals(Read<Appointment?>(failedOffline), shown.last())

        server.online = true
        server.hold()
        val retry = launch { reads.one.refresh(AppointmentKey("a1")) }
        runCurrent()
        assertEquals(Read<Appointment?>(LoadState.Loading), shown.last())

        server.release()
        runCurrent()
        assertTrue(retry.isCompleted)
        assertEquals("a1", shown.last().data?.id)
    }

    @Test
    fun `an Appointment on screen stays there when loading it again fails`() = runTest {
        val server = Server().apply { days[monday.day] = listOf(appointment("a1")) }
        val reads = reads(server)
        val (shown) = shownBy(reads.watch("a1"))
        runCurrent()

        server.online = false
        val failure = failureOf { reads.one.refresh(AppointmentKey("a1")) }
        runCurrent()

        assertTrue(failure is ApiException)
        assertEquals(Read<Appointment?>(LoadState.Loaded, appointment("a1")), shown.last())
    }

    @Test
    fun `an Appointment that no list has stays on its open screen when a change overtakes the cache and the reload fails`() = runTest {
        val server = Server().apply { days[monday.day] = listOf(appointment("a1")) }
        val reads = reads(server)

        // Opened from a Client's history: no list on screen has it. Its screen goes on reading while the Stylist is in the camera.
        val (shown, screen) = shownBy(reads.watch("a1"))
        runCurrent()
        assertEquals(Read<Appointment?>(LoadState.Loaded, appointment("a1")), shown.last())
        val shownBefore = shown.size

        // The photo before finishes uploading meanwhile, and the phone has no connection for the reload after it.
        server.online = false
        reads.update("a1") { it.copy(note = "One photo") }
        // The Appointment is on a screen, so the reload after a photo does not pass it by.
        assertEquals("One photo", reads["a1"]?.note)
        val failure = failureOf { reads.one.refresh(AppointmentKey("a1")) }
        runCurrent()

        // The screen got the change and nothing else: neither a loading state nor the failure.
        assertTrue(failure is ApiException)
        assertEquals(listOf(Read<Appointment?>(LoadState.Loaded, appointment("a1").copy(note = "One photo"))), shown.drop(shownBefore))

        // Why its screen reads for as long as it is open: a read that starts anew has only what the cache has, and that is out of date.
        screen.cancel()
        runCurrent()
        val (anew) = shownBy(reads.watch("a1"))
        runCurrent()
        assertEquals(Read<Appointment?>(failedOffline), anew.last())
        assertTrue(anew.none { it.state == LoadState.Loaded })
    }

    @Test
    fun `what an open screen shows outlives its place in the cache, also when asking again fails`() = runTest {
        var online = true
        val cache = ReadCache<String, String>(backgroundScope, Changes(), CacheLimits(answers = 10, age = 1.milliseconds)) { key ->
            if (online) "history of $key" else throw ApiException("Network request failed.", code = "NETWORK", isNetwork = true)
        }
        val (shown, screen) = shownBy(cache.watch("c1"))
        runCurrent()

        // The phone sleeps for longer than the cache keeps an answer, and wakes up without a connection.
        // The cache goes by the real clock: the answer is kept for a millisecond here.
        Thread.sleep(50)
        online = false
        val failure = failureOf { cache.refresh("c1") }
        runCurrent()

        assertTrue(failure is ApiException)
        assertEquals(listOf(Read<String>(LoadState.Loading), Read(LoadState.Loaded, "history of c1")), shown)
        assertEquals(Read(LoadState.Loaded, "history of c1"), cache.now("c1"))

        // A read that starts anew has nothing to show: the cache no longer has the answer.
        screen.cancel()
        runCurrent()
        assertEquals(Read<String>(LoadState.Loading), cache.now("c1"))
        val (anew) = shownBy(cache.watch("c1"))
        runCurrent()
        assertEquals(listOf(Read<String>(LoadState.Loading), Read<String>(failedOffline)), anew)
    }

    @Test
    fun `the Calendar's marks follow a canceled, a deleted and a new Appointment`() = runTest {
        val month = MonthKey(YearMonth.from(monday.day), zone)
        val server = Server().apply {
            days[monday.day] = listOf(appointment("a1"))
            days[tuesday.day] = listOf(appointment("a2", clientId = "c2").copy(startsAt = "2026-10-13T15:00:00.000Z"))
        }
        val reads = reads(server)
        val (shown, watching) = shownBy(reads.months.watch(month))
        runCurrent()
        fun marks() = CalendarWeek.daysWithAppointments(shown.last().data.orEmpty(), zone)
        assertEquals(setOf(monday.day, tuesday.day), marks())
        assertEquals(listOf("month ${month.month}"), server.requests)

        // Canceled before the server has answered: Monday is no longer marked, and is again when the change fails.
        val cancel = reads.ahead("status-a1", "a1") { it.copy(status = AppointmentStatus.CANCELED) }
        cancel.show()
        runCurrent()
        assertEquals(setOf(tuesday.day), marks())
        cancel.settle()
        runCurrent()
        assertEquals(setOf(monday.day, tuesday.day), marks())

        // Deleted: Tuesday has nothing left.
        server.days[tuesday.day] = emptyList()
        reads.forget("a2")
        runCurrent()
        assertEquals(setOf(monday.day), marks())

        // Created on Wednesday: the month as it was cached does not have it, so it is loaded anew.
        watching.cancel()
        runCurrent()
        val created = appointment("a3", clientId = "c3").copy(startsAt = "2026-10-14T15:00:00.000Z")
        server.days[wednesday.day] = listOf(created)
        reads.startChanged(null, Instant.parse(created.startsAt))
        val (again) = shownBy(reads.months.watch(month))
        runCurrent()
        assertEquals(listOf(LoadState.Loading, LoadState.Loaded), again.map { it.state })
        assertEquals(setOf(monday.day, wednesday.day), CalendarWeek.daysWithAppointments(again.last().data.orEmpty(), zone))
    }

    @Test
    fun `a month the form keeps loaded is there at once for the date picker, and a new Appointment in it is loaded anew`() = runTest {
        val month = MonthKey(YearMonth.of(2026, 10), zone)
        val server = Server().apply {
            days[monday.day] = listOf(appointment("a1"))
            days[LocalDate.of(2026, 11, 2)] = listOf(appointment("a9", clientId = "c9").copy(startsAt = "2026-11-02T15:00:00.000Z"))
        }
        val reads = reads(server)

        // Nothing is known before the form asks: a picker opened now would show no marks until its own read answers.
        assertEquals(LoadState.Loading, reads.months.now(month).state)

        // The form keeps the month loaded: one request for the whole month, and only its days.
        val (formShown, form) = shownBy(reads.months.watch(month))
        runCurrent()
        assertEquals(listOf("month 2026-10"), server.requests)
        assertEquals(listOf("a1"), formShown.last().data.orEmpty().map { it.id })

        // The picker opened on it has its marks from the first frame, before any read of its own.
        val opened = reads.months.now(month)
        assertEquals(LoadState.Loaded, opened.state)
        assertEquals(setOf(monday.day), CalendarWeek.daysWithAppointments(opened.data.orEmpty(), zone))

        // While the form shows it, a cancel on its way leaves Monday's list under the date, and is back when it fails.
        fun mondayList() = CalendarWeek.bookedOn(formShown.last().data.orEmpty(), monday.day, zone).map { it.id }
        val cancel = reads.ahead("status-a1", "a1") { it.copy(status = AppointmentStatus.CANCELED) }
        cancel.show()
        runCurrent()
        assertEquals(emptyList<String>(), mondayList())
        cancel.settle()
        runCurrent()
        assertEquals(listOf("a1"), mondayList())

        // Deleted: it leaves the month at once.
        server.days[monday.day] = emptyList()
        reads.forget("a1")
        runCurrent()
        assertEquals(emptyList<String>(), mondayList())

        // Booked on Wednesday while the form is closed: the cached month does not have it, so it is not served at once but loaded anew.
        form.cancel()
        runCurrent()
        val created = appointment("a3", clientId = "c3").copy(startsAt = "2026-10-14T15:00:00.000Z")
        server.days[wednesday.day] = listOf(created)
        reads.startChanged(null, Instant.parse(created.startsAt))
        assertEquals(LoadState.Loading, reads.months.now(month).state)
        val (again) = shownBy(reads.months.watch(month))
        runCurrent()
        assertEquals(setOf(wednesday.day), CalendarWeek.daysWithAppointments(again.last().data.orEmpty(), zone))
    }

    @Test
    fun `an Appointment moved to another month loads both months anew, and a Client's new name reaches a month on screen`() = runTest {
        val october = MonthKey(YearMonth.of(2026, 10), zone)
        val november = MonthKey(YearMonth.of(2026, 11), zone)
        val server = Server().apply { days[monday.day] = listOf(appointment("a1")) }
        val reads = reads(server)

        // The form keeps both months loaded: its own and the next one.
        val (octoberShown, form) = shownBy(reads.months.watch(october))
        val (_, next) = shownBy(reads.months.watch(november))
        runCurrent()

        // The Client is renamed: the list under the date names them anew at once.
        reads.clientSaved(newNumber.copy(name = "Renamed"))
        runCurrent()
        assertEquals(listOf("Renamed"), octoberShown.last().data.orEmpty().map { it.primaryClientName })

        // Moved to 2 November while the form is closed: neither cached month is served as it was.
        form.cancel()
        next.cancel()
        runCurrent()
        val moved = appointment("a1").copy(startsAt = "2026-11-02T15:00:00.000Z")
        server.days[monday.day] = emptyList()
        server.days[LocalDate.of(2026, 11, 2)] = listOf(moved)
        reads.startChanged("a1", Instant.parse(moved.startsAt))
        assertEquals(LoadState.Loading, reads.months.now(october).state)
        assertEquals(LoadState.Loading, reads.months.now(november).state)

        val (octoberAgain) = shownBy(reads.months.watch(october))
        val (novemberAgain) = shownBy(reads.months.watch(november))
        runCurrent()
        assertEquals(emptySet<LocalDate>(), CalendarWeek.daysWithAppointments(octoberAgain.last().data.orEmpty(), zone))
        assertEquals(setOf(LocalDate.of(2026, 11, 2)), CalendarWeek.daysWithAppointments(novemberAgain.last().data.orEmpty(), zone))
    }

    @Test
    fun `a hint keeps what it showed while its key is read anew, but not a failure or a new answer`() {
        val shown = Read(LoadState.Loaded, listOf("a1"))

        // Read anew after a change or a pause: nothing yet, so what was shown stays.
        assertEquals(shown, shown.keptWhileLoading(Read()))
        // Loading again with an answer on screen, a failure, or the new answer: shown as they come.
        assertEquals(Read(LoadState.Loading, listOf("a2")), shown.keptWhileLoading(Read(LoadState.Loading, listOf("a2"))))
        assertEquals(Read<List<String>>(LoadState.Failed(0)), shown.keptWhileLoading(Read(LoadState.Failed(0))))
        assertEquals(Read(LoadState.Loaded, emptyList<String>()), shown.keptWhileLoading(Read(LoadState.Loaded, emptyList())))
        // Nothing was shown yet: loading is loading.
        assertEquals(Read<List<String>>(), Read<List<String>>().keptWhileLoading(Read()))
    }

    @Test
    fun `a deleted Appointment leaves the lists, and its screen says that it is gone while it is looked up again`() = runTest {
        val server = Server().apply {
            days[monday.day] = listOf(appointment("a1"), appointment("a2", clientId = "c2"))
            todays = listOf(appointment("a1"))
        }
        val reads = reads(server)
        val (today) = shownBy(reads.today.watch(monday))
        val (day) = shownBy(reads.days.watch(monday))
        val (shown) = shownBy(reads.watch("a1"))
        runCurrent()

        server.days[monday.day] = listOf(appointment("a2", clientId = "c2"))
        server.todays = emptyList()
        reads.forget("a1")
        runCurrent()
        assertEquals(Read(LoadState.Loaded, emptyList<Appointment>()), today.last())
        assertEquals(listOf("a2"), day.last().data?.map { it.id })
        assertEquals(Read<Appointment?>(LoadState.Missing), shown.last())
        assertNull(reads["a1"])

        // The reload after the delete, and one that fails: the screen keeps saying that it is gone.
        val states = shown.size
        reads.one.refresh(AppointmentKey("a1"))
        server.online = false
        failureOf { reads.one.refresh(AppointmentKey("a1")) }
        runCurrent()
        assertEquals(states, shown.size)
        assertEquals(Read<Appointment?>(LoadState.Missing), shown.last())
    }

    @Test
    fun `an answer about an Appointment that was asked for before a change to it does not undo the change`() = runTest {
        val server = Server().apply { days[monday.day] = listOf(appointment("a1")) }
        val reads = reads(server)
        val (shown) = shownBy(reads.watch("a1"))
        runCurrent()
        val before = shown.size

        // The screen came into view and asked for the Appointment again...
        server.hold()
        val reload = launch { reads.one.refresh(AppointmentKey("a1")) }
        runCurrent()

        // ...and before the answer the Client's phone was changed and saved.
        server.days[monday.day] = listOf(appointment("a1", phone = "5550002", status = AppointmentStatus.COMPLETED))
        reads.clientSaved(newNumber)
        server.release()
        runCurrent()

        // The old answer is never shown. The Appointment is asked for once more instead.
        assertTrue(reload.isCompleted)
        assertEquals(listOf("get a1", "get a1", "get a1"), server.requests)
        assertTrue(shown.size > before)
        assertTrue(shown.drop(before).all { it.data?.participants?.single()?.phone == "5550002" })
        assertEquals(AppointmentStatus.COMPLETED, shown.last().data?.status)
    }

    // --- sign-out ---

    @Test
    fun `sign-out empties the cache, and what was on its way for the previous Stylist goes nowhere`() = runTest {
        val changes = Changes()
        val server = Server().apply {
            days[monday.day] = listOf(appointment("a1"))
            days[tuesday.day] = listOf(appointment("a2"))
            todays = listOf(appointment("a1"))
        }
        val reads = reads(server, changes)
        val (_, today) = shownBy(reads.today.watch(monday))
        val (_, day) = shownBy(reads.days.watch(monday))
        val (_, own) = shownBy(reads.watch("a1"))
        runCurrent()

        // Two reloads are on their way at sign-out: one that will be answered and one that will fail.
        server.hold()
        var answered: Read<List<Appointment>>? = null
        var thrown: Exception? = null
        launch { answered = reads.days.refresh(tuesday) }
        runCurrent()
        server.online = false
        launch { thrown = failureOf { reads.today.refresh(monday) } }
        runCurrent()

        // Signed out: nothing watches any more, and the caches start over.
        listOf(today, day, own).forEach(Job::cancel)
        changes.startOver()
        reads.clear()
        server.release()
        runCurrent()
        assertEquals(Read<List<Appointment>>(LoadState.Loading), answered)
        assertNull(thrown)
        assertTrue(reads.all().isEmpty())

        // The next Stylist on this device: every key is a first load, answered with what is theirs.
        server.online = true
        server.days[monday.day] = listOf(appointment("b1", clientId = "c9"))
        server.days[tuesday.day] = emptyList()
        server.todays = emptyList()
        server.hold()
        val (todays) = shownBy(reads.today.watch(monday))
        val (mondays) = shownBy(reads.days.watch(monday))
        val (tuesdays) = shownBy(reads.days.watch(tuesday))
        val (appointments) = shownBy(reads.watch("a1"))
        runCurrent()
        listOf(todays, mondays, tuesdays, appointments).forEach { shown -> assertEquals(1, shown.size) }
        assertEquals(Read<List<Appointment>>(LoadState.Loading), todays.single())
        assertEquals(Read<List<Appointment>>(LoadState.Loading), mondays.single())
        assertEquals(Read<List<Appointment>>(LoadState.Loading), tuesdays.single())
        assertEquals(Read<Appointment?>(LoadState.Loading), appointments.single())

        server.release()
        runCurrent()
        assertEquals(listOf("b1"), mondays.last().data?.map { it.id })
        assertEquals(Read(LoadState.Loaded, emptyList<Appointment>()), tuesdays.last())
        assertEquals(Read<Appointment?>(LoadState.Missing), appointments.last())
        assertFalse(reads.all().any { it.id == "a1" || it.id == "a2" })
    }
}
