package com.northphoenix.hairdresserclientmanager

import android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED
import android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
import android.app.ApplicationExitInfo
import com.northphoenix.hairdresserclientmanager.data.AndroidCrashes
import com.northphoenix.hairdresserclientmanager.data.ApiException
import com.northphoenix.hairdresserclientmanager.data.CrashFormat
import com.northphoenix.hairdresserclientmanager.data.CrashKind
import com.northphoenix.hairdresserclientmanager.data.CrashReport
import com.northphoenix.hairdresserclientmanager.data.CrashReports
import com.northphoenix.hairdresserclientmanager.data.CrashStore
import com.northphoenix.hairdresserclientmanager.data.HcmApi
import com.northphoenix.hairdresserclientmanager.data.ProcessExit
import com.northphoenix.hairdresserclientmanager.data.TrpcClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashReportsTest {
    private class MemoryStore : CrashStore {
        var value: String? = null

        override fun read(): String? = value

        override fun write(value: String) {
            this.value = value
        }
    }

    private fun report(at: Long, kind: CrashKind = CrashKind.CRASH) = CrashReport(kind = kind, happenedAt = at)

    /** The app's own reports of crashes, at these times, from before reports named their process. */
    private fun owns(vararg at: Long) = at.map { CrashReport(CrashKind.CRASH, happenedAt = it, exceptions = listOf("java.lang.IllegalStateException")) }

    private fun frames(count: Int, prefix: String) = Array(count) { StackTraceElement("com.example.$prefix", "step$it", "$prefix.kt", it + 1) }

    @Test
    fun anExceptionIsReportedByItsClassesAndWhereItsInnermostCauseBroke() {
        val root = NumberFormatException("Anna Petrova +1 312 555 0100").apply { stackTrace = frames(25, "Parser") }
        val middle = IllegalArgumentException("for input", root).apply { stackTrace = frames(3, "Form") }
        val outer = RuntimeException("Unable to save", middle).apply { stackTrace = frames(3, "Screen") }

        val report = CrashFormat.ofException(outer, happenedAt = 1_000L, versionCode = 46, versionName = "1.44.0", onMainThread = true, inForeground = true)

        assertEquals(CrashKind.CRASH, report.kind)
        assertEquals(1_000L, report.happenedAt)
        assertEquals(46, report.versionCode)
        assertEquals("1.44.0", report.versionName)
        assertEquals(listOf("java.lang.RuntimeException", "java.lang.IllegalArgumentException", "java.lang.NumberFormatException"), report.exceptions)
        assertEquals(CrashFormat.MAX_FRAMES, report.frames.size)
        assertEquals("com.example.Parser.step0(Parser.kt:1)", report.frames.first())
        assertEquals("main", report.thread)
        assertEquals(true, report.inForeground)
        // What an exception says can hold what was typed: never in a report.
        assertFalse(Json.encodeToString(CrashReport.serializer(), report).contains("Anna"))
    }

    @Test
    fun aCauseThatComesBackEndsTheChain() {
        val first = IllegalStateException("first")
        val second = IllegalArgumentException("second", first)
        first.initCause(second)

        assertEquals(listOf(first, second), CrashFormat.causes(first))

        val report = CrashFormat.ofException(first, 0L, 1, "1.0", onMainThread = false, inForeground = null)
        assertEquals("background", report.thread)
        assertEquals(2, report.exceptions.size)
    }

    @Test
    fun aLongChainNamesItsOutermostExceptionsAndTheOneWhoseFramesItHas() {
        var error: Throwable = NumberFormatException("root").apply { stackTrace = frames(2, "Root") }
        repeat(7) { error = RuntimeException("wrap $it", error) }

        val report = CrashFormat.ofException(error, 0L, 1, "1.0", onMainThread = true, inForeground = false)
        assertEquals(List(CrashFormat.MAX_EXCEPTIONS - 1) { "java.lang.RuntimeException" } + "java.lang.NumberFormatException", report.exceptions)
        assertEquals("com.example.Root.step0(Root.kt:1)", report.frames.first())
    }

    @Test
    fun framesAreWrittenAsAndroidPrintsThem() {
        assertEquals("a.B.c(B.kt:12)", CrashFormat.frame(StackTraceElement("a.B", "c", "B.kt", 12)))
        assertEquals("a.B.c(Native Method)", CrashFormat.frame(StackTraceElement("a.B", "c", "B.kt", -2)))
        assertEquals("a.B.c(Unknown Source:5)", CrashFormat.frame(StackTraceElement("a.B", "c", null, 5)))
        assertEquals("a.B.c(Unknown Source)", CrashFormat.frame(StackTraceElement("a.B", "c", null, -1)))
        assertEquals("a.B.c(SourceFile)", CrashFormat.frame(StackTraceElement("a.B", "c", "SourceFile", -1)))
        assertEquals(1000, CrashFormat.frame(StackTraceElement("a." + "B".repeat(1200), "c", "B.kt", 1)).length)
    }

    @Test
    fun aFreezeIsReportedByTheTopOfTheMainThread() {
        val trace = """
            ----- pid 4242 at 2026-12-21 06:30:00 -----
            Cmd line: com.northphoenix.hairdresserclientmanager

            "Signal Catcher" daemon prio=10 tid=2 Runnable
              | group="system" sCount=0 ucsCount=0 flags=0 obj=0x12c80148
              at dalvik.system.VMStack.getThreadStackTrace(Native method)

            "main" prio=5 tid=1 Sleeping
              | group="main" sCount=1 ucsCount=0 flags=1 obj=0x72b7e3d8
              | state=S schedstat=( 1 2 3 ) utm=1 stm=2 core=0 HZ=100
              native: #00 pc 000000000009c0a8  /apex/com.android.runtime/lib64/bionic/libc.so (nanosleep+8)
              at java.lang.Thread.sleep(Native method)
              - sleeping on <0x0b1b5e2c> (a java.lang.Object)
              at s4.d.b(SourceFile:43)
              at android.os.Handler.handleCallback(Handler.java:959)

            "OkHttp ConnectionPool" daemon prio=5 tid=12 TimedWaiting
              at java.lang.Object.wait(Native method)
        """.trimIndent()

        assertEquals(
            listOf("java.lang.Thread.sleep(Native method)", "s4.d.b(SourceFile:43)", "android.os.Handler.handleCallback(Handler.java:959)"),
            CrashFormat.mainThreadFrames(trace.lineSequence()),
        )
        assertEquals(emptyList<String>(), CrashFormat.mainThreadFrames(sequenceOf("\"Signal Catcher\" daemon", "  at a.b(c)")))

        val deep = sequenceOf("\"main\" prio=5 tid=1 Runnable") + (1..30).map { "  at a.B.c$it(B.kt:$it)" }
        assertEquals(CrashFormat.MAX_FRAMES, CrashFormat.mainThreadFrames(deep).size)
    }

    @Test
    fun exitsAreTakenOnceAndACrashOfTheAppsCodeOnlyWhenTheAppHasNoReportOfIt() {
        var traceReads = 0
        fun exit(reason: Int, at: Long, importance: Int = IMPORTANCE_FOREGROUND) =
            ProcessExit(reason, at, importance) {
                traceReads++
                listOf("s4.d.b(SourceFile:43)")
            }

        val exits = listOf(
            exit(ApplicationExitInfo.REASON_ANR, 500L),
            exit(ApplicationExitInfo.REASON_LOW_MEMORY, 400L, IMPORTANCE_CACHED),
            exit(ApplicationExitInfo.REASON_CRASH_NATIVE, 300L, IMPORTANCE_CACHED),
            exit(ApplicationExitInfo.REASON_CRASH, 200L),
            exit(ApplicationExitInfo.REASON_USER_REQUESTED, 100L),
        )

        val first = CrashFormat.ofExits(exits, checkedUntil = null)
        assertEquals(listOf(CrashKind.ANR, CrashKind.NATIVE_CRASH, CrashKind.CRASH), first.map { it.kind })
        assertEquals(listOf("s4.d.b(SourceFile:43)"), first[0].frames)
        assertEquals(listOf(true, false, true), first.map { it.inForeground })
        assertEquals(emptyList<String>(), first[1].frames)
        assertEquals(1, traceReads)

        // Later looks take only what came since.
        assertEquals(listOf(CrashKind.ANR, CrashKind.NATIVE_CRASH, CrashKind.CRASH), CrashFormat.ofExits(exits, checkedUntil = 150L).map { it.kind })
        assertEquals(listOf(CrashKind.ANR), CrashFormat.ofExits(exits, checkedUntil = 300L).map { it.kind })
        assertEquals(emptyList<CrashKind>(), CrashFormat.ofExits(exits, checkedUntil = 500L).map { it.kind })

        // A crash the app kept its own report of, a moment before Android noted the exit, is left to that report.
        assertEquals(listOf(CrashKind.ANR, CrashKind.NATIVE_CRASH), CrashFormat.ofExits(exits, checkedUntil = 150L, ownCrashes = owns(150L)).map { it.kind })
        assertEquals(listOf(CrashKind.ANR, CrashKind.NATIVE_CRASH), CrashFormat.ofExits(exits, checkedUntil = null, ownCrashes = owns(150L)).map { it.kind })
    }

    @Test
    fun eachOwnReportStandsForOneOfAndroidsCrashes() {
        val second = 1_000L
        val crashes = listOf(130L, 70L, 10L).map { ProcessExit(ApplicationExitInfo.REASON_CRASH, it * second, IMPORTANCE_FOREGROUND) { emptyList() } }

        // A crash loop: the app kept two of three, and the one before them is far from any.
        val taken = CrashFormat.ofExits(crashes, checkedUntil = 0L, ownCrashes = owns(69L * second, 129L * second))
        assertEquals(listOf(10L * second), taken.map { it.happenedAt })

        // A report more than a minute before Android's record is of another crash.
        assertEquals(1, CrashFormat.ofExits(crashes.take(1), checkedUntil = 0L, ownCrashes = owns(60L * second)).size)

        // A loop faster than that: each of Android's records takes the report of its own crash.
        val loop = listOf(16_100L, 8_100L, 100L).map { ProcessExit(ApplicationExitInfo.REASON_CRASH, it, IMPORTANCE_FOREGROUND) { emptyList() } }
        assertEquals(emptyList<CrashReport>(), CrashFormat.ofExits(loop, checkedUntil = 0L, ownCrashes = owns(0L, 8_000L, 16_000L)))
        assertEquals(listOf(100L), CrashFormat.ofExits(loop, checkedUntil = 0L, ownCrashes = owns(8_000L, 16_000L)).map { it.happenedAt })
    }

    @Test
    fun aLookAtTheExitsRemembersHowFarItLooked() {
        val reports = CrashReports(MemoryStore())
        val anr = ProcessExit(ApplicationExitInfo.REASON_ANR, 500L, IMPORTANCE_FOREGROUND) { emptyList() }

        reports.recordExits(listOf(anr))
        reports.recordExits(listOf(anr))

        val sent = mutableListOf<CrashReport>()
        runTest { reports.sendPending { report, _ -> sent += report } }
        assertEquals(listOf(500L), sent.map { it.happenedAt })

        // By Android's own times, not the phone's clock: an exit noted after a look, but older than it, is still taken.
        val late = ProcessExit(ApplicationExitInfo.REASON_CRASH_NATIVE, 600L, IMPORTANCE_FOREGROUND) { emptyList() }
        reports.recordExits(listOf(late, anr))
        sent.clear()
        runTest { reports.sendPending { report, _ -> sent += report } }
        assertEquals(listOf(600L), sent.map { it.happenedAt })
    }

    @Test
    fun aCrashTheAppKeptIsReportedOnceAndOneItMissedFromAndroid() = runTest {
        val reports = CrashReports(MemoryStore())
        reports.recordExits(emptyList())

        val own = CrashFormat.ofException(IllegalStateException("x"), 100_000L, 46, "1.44.0", onMainThread = true, inForeground = true)
        reports.record(own)
        reports.recordExits(
            listOf(
                ProcessExit(ApplicationExitInfo.REASON_CRASH, 300_000L, IMPORTANCE_FOREGROUND) { emptyList() },
                ProcessExit(ApplicationExitInfo.REASON_CRASH, 101_000L, IMPORTANCE_FOREGROUND) { emptyList() },
            ),
        )

        val sent = mutableListOf<CrashReport>()
        reports.sendPending { report, _ -> sent += report }
        assertEquals(listOf(own, CrashReport(CrashKind.CRASH, happenedAt = 300_000L, inForeground = true)), sent)
    }

    @Test
    fun androidsRecordOfACrashIsMatchedByItsProcessEvenMuchLater() {
        val minute = 60_000L
        val own = CrashReport(CrashKind.CRASH, happenedAt = 10 * minute, exceptions = listOf("java.lang.IllegalStateException"), pid = 4242)
        // The "app has stopped" dialog stayed open for 20 minutes: the process ended, and Android noted it, then.
        val exit = ProcessExit(ApplicationExitInfo.REASON_CRASH, 30 * minute, IMPORTANCE_FOREGROUND, pid = 4242) { emptyList() }

        assertEquals(emptyList<CrashReport>(), CrashFormat.ofExits(listOf(exit), checkedUntil = 0L, ownCrashes = listOf(own)))

        // Another process, however close in time, is another crash.
        val other = ProcessExit(ApplicationExitInfo.REASON_CRASH, 10 * minute + 500, IMPORTANCE_FOREGROUND, pid = 5151) { emptyList() }
        assertEquals(1, CrashFormat.ofExits(listOf(other), checkedUntil = 0L, ownCrashes = listOf(own)).size)
    }

    @Test
    fun theProcessIsKeptOnThePhoneAndNotSent() = runTest {
        val report = CrashFormat.ofException(IllegalStateException("x"), 1L, 46, "1.44.0", onMainThread = true, inForeground = true, pid = 4242)
        assertEquals(4242, report.pid)

        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse.Builder().body("""{"result":{"data":{"recorded":true}}}""").build())
            HcmApi(TrpcClient(server.url("/api/trpc").toString(), OkHttpClient()) { "token-1" }).reportCrash(report, droppedCount = 0)

            val input = Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
            assertFalse(input.containsKey("pid"))
        }
    }

    @Test
    fun framesComeFromTheInnermostCauseThatHasAny() {
        val bare = IllegalStateException("cancelled").apply { stackTrace = emptyArray() }
        val outer = RuntimeException("wrap", bare).apply { stackTrace = frames(3, "Caller") }

        val report = CrashFormat.ofException(outer, 0L, 1, "1.0", onMainThread = true, inForeground = null)
        assertEquals(listOf("java.lang.RuntimeException", "java.lang.IllegalStateException"), report.exceptions)
        assertEquals("com.example.Caller.step0(Caller.kt:1)", report.frames.first())
    }

    @Test
    fun aSecondThreadCrashingMeanwhileWaitsForTheFirstReport() {
        val before = Thread.getDefaultUncaughtExceptionHandler()
        val ended = java.util.Collections.synchronizedList(mutableListOf<Throwable>())
        Thread.setDefaultUncaughtExceptionHandler { _, error -> ended += error }

        try {
            val writing = java.util.concurrent.CountDownLatch(1)
            val release = java.util.concurrent.CountDownLatch(1)
            val slow = object : CrashStore {
                @Volatile var value: String? = null

                override fun read(): String? = value

                override fun write(value: String) {
                    writing.countDown()
                    release.await()
                    this.value = value
                }
            }
            AndroidCrashes.catchUncaught(CrashReports(slow), 46, "1.44.0", isMainThread = { false }, inForeground = { true }, now = { 5L }, pid = { 4242 })
            val handler = Thread.getDefaultUncaughtExceptionHandler()!!

            val first = Thread { handler.uncaughtException(Thread.currentThread(), IllegalStateException("first")) }.apply { start() }
            writing.await()
            val second = Thread { handler.uncaughtException(Thread.currentThread(), IllegalArgumentException("second")) }.apply { start() }
            second.join(300)

            // The second has not ended the app while the first one's report is being kept.
            assertTrue(ended.isEmpty())

            release.countDown()
            first.join(2_000)
            second.join(2_000)
            assertEquals(2, ended.size)
            assertTrue(slow.value!!.contains("java.lang.IllegalStateException"))
            assertTrue(slow.value!!.contains("4242"))
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(before)
        }
    }

    @Test
    fun aThreadAndroidCannotNameIsLeftOut() {
        assertEquals(null, CrashFormat.ofException(IllegalStateException("x"), 0L, 1, "1.0", onMainThread = null, inForeground = null).thread)
    }

    @Test
    fun theNewestAreKeptAndTheOthersCountedThenSentOldestFirst() = runTest {
        val reports = CrashReports(MemoryStore())
        (1..7).forEach { reports.record(report(it * 100L)) }
        assertTrue(reports.hasPending())

        val sent = mutableListOf<Pair<Long, Int>>()
        reports.sendPending { report, dropped -> sent += report.happenedAt to dropped }

        // The 2 oldest were not kept: their count goes with the first one sent.
        assertEquals(listOf(300L to 2, 400L to 0, 500L to 0, 600L to 0, 700L to 0), sent)
        assertFalse(reports.hasPending())
    }

    @Test
    fun aReportWaitsWhileTheApiCannotBeReachedAndGoesWhenItIsRefused() = runTest {
        val store = MemoryStore()
        val reports = CrashReports(store)
        reports.record(report(100L))
        reports.record(report(200L))
        reports.record(report(300L))

        val tried = mutableListOf<Long>()
        reports.sendPending { report, _ ->
            tried += report.happenedAt
            when (report.happenedAt) {
                100L -> throw ApiException("refused", code = "BAD_REQUEST")
                200L -> throw ApiException("offline", code = "NETWORK", isNetwork = true)
            }
        }

        // The refused one is gone (it would be refused again); the rest wait from the first failure on.
        assertEquals(listOf(100L, 200L), tried)


        val left = mutableListOf<Long>()
        CrashReports(store).sendPending { report, _ -> left += report.happenedAt }
        assertEquals(listOf(200L, 300L), left)
    }

    @Test
    fun theDroppedCountWaitsWithTheReportsWhenTheFirstSendFails() = runTest {
        val reports = CrashReports(MemoryStore())
        (1..6).forEach { reports.record(report(it * 100L)) }

        reports.sendPending { _, _ -> throw ApiException("signed out", code = "UNAUTHORIZED") }

        val sent = mutableListOf<Int>()
        reports.sendPending { _, dropped -> sent += dropped }
        assertEquals(listOf(1, 0, 0, 0, 0), sent)
    }

    @Test
    fun aRefusedReportLeavesTheDroppedCountToTheNextOne() = runTest {
        val reports = CrashReports(MemoryStore())
        (1..7).forEach { reports.record(report(it * 100L)) }

        val sent = mutableListOf<Pair<Long, Int>>()
        reports.sendPending { report, dropped ->
            if (report.happenedAt == 300L) throw ApiException("refused", code = "BAD_REQUEST")
            sent += report.happenedAt to dropped
        }

        assertEquals(listOf(400L to 2, 500L to 0, 600L to 0, 700L to 0), sent)
    }

    @Test
    fun reportsWaitForSomeoneToSignIn() = runTest {
        val reports = CrashReports(MemoryStore())
        val signedIn = MutableStateFlow(false)
        val sent = mutableListOf<Long>()

        // Nothing pending: nothing waits.
        reports.sendWhenSignedIn(signedIn) { report, _ -> sent += report.happenedAt }

        reports.record(report(100L))
        val sending = launch { reports.sendWhenSignedIn(signedIn) { report, _ -> sent += report.happenedAt } }
        runCurrent()
        assertEquals(emptyList<Long>(), sent)

        signedIn.value = true
        sending.join()
        assertEquals(listOf(100L), sent)

        // An app without a sign-in sends nothing.
        reports.record(report(200L))
        reports.sendWhenSignedIn(null) { report, _ -> sent += report.happenedAt }
        assertEquals(listOf(100L), sent)
    }

    @Test
    fun anUncaughtExceptionIsKeptOnceAndTheAppEndsAsItWouldHave() {
        val before = Thread.getDefaultUncaughtExceptionHandler()
        val ended = mutableListOf<Throwable>()
        Thread.setDefaultUncaughtExceptionHandler { _, error -> ended += error }

        try {
            val store = MemoryStore()
            val reports = CrashReports(store)
            AndroidCrashes.catchUncaught(reports, versionCode = 46, versionName = "1.44.0", isMainThread = { true }, inForeground = { false }, now = { 700L })

            val first = IllegalStateException("first")
            val second = IllegalArgumentException("second")
            Thread.getDefaultUncaughtExceptionHandler()!!.uncaughtException(Thread.currentThread(), first)
            Thread.getDefaultUncaughtExceptionHandler()!!.uncaughtException(Thread.currentThread(), second)

            assertEquals(listOf<Throwable>(first, second), ended)

            val kept = mutableListOf<CrashReport>()
            runTest { reports.sendPending { report, _ -> kept += report } }
            assertEquals(1, kept.size)
            assertEquals(listOf("java.lang.IllegalStateException"), kept[0].exceptions)
            assertEquals(700L, kept[0].happenedAt)
            assertEquals("main", kept[0].thread)
            assertEquals(false, kept[0].inForeground)
            assertEquals("1.44.0", kept[0].versionName)
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(before)
        }
    }

    @Test
    fun aFailureToKeepTheCrashStillEndsTheApp() {
        val before = Thread.getDefaultUncaughtExceptionHandler()
        val ended = mutableListOf<Throwable>()
        Thread.setDefaultUncaughtExceptionHandler { _, error -> ended += error }

        try {
            val broken = object : CrashStore {
                override fun read(): String? = null

                override fun write(value: String) = throw IllegalStateException("disk full")
            }
            AndroidCrashes.catchUncaught(CrashReports(broken), 46, "1.44.0", isMainThread = { throw IllegalStateException("no looper") })

            val crash = IllegalStateException("crash")
            Thread.getDefaultUncaughtExceptionHandler()!!.uncaughtException(Thread.currentThread(), crash)

            assertEquals(listOf<Throwable>(crash), ended)
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(before)
        }
    }

    @Test
    fun aReportFoundWhileOthersAreSentIsKept() = runTest {
        val reports = CrashReports(MemoryStore())
        reports.record(report(100L))

        reports.sendPending { _, _ -> reports.record(report(900L, CrashKind.ANR)) }

        val left = mutableListOf<CrashKind>()
        reports.sendPending { report, _ -> left += report.kind }
        assertEquals(listOf(CrashKind.ANR), left)
    }

    @Test
    fun aBookThisVersionCannotReadStartsAgain() = runTest {
        val store = MemoryStore().apply { value = "{not json" }
        val reports = CrashReports(store)

        assertFalse(reports.hasPending())
        reports.record(report(100L))
        assertTrue(reports.hasPending())
    }

    @Test
    fun theApiGetsTheReportWithoutWhatItDoesNotHave() = runTest {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse.Builder().body("""{"result":{"data":{"recorded":true}}}""").build())
            val api = HcmApi(TrpcClient(server.url("/api/trpc").toString(), OkHttpClient()) { "token-1" })

            api.reportCrash(
                CrashReport(CrashKind.ANR, happenedAt = 1_766_300_000_000L, frames = listOf("s4.d.b(SourceFile:43)"), inForeground = true),
                droppedCount = 3,
            )

            val request = server.takeRequest()
            assertEquals("/api/trpc/app.reportCrash", request.url.encodedPath)
            val input = Json.parseToJsonElement(request.body!!.utf8()).jsonObject
            assertEquals("anr", input.getValue("kind").jsonPrimitive.content)
            assertEquals(1_766_300_000_000L, input.getValue("happenedAt").jsonPrimitive.content.toLong())
            assertEquals(1, input.getValue("frames").jsonArray.size)
            assertEquals(3, input.getValue("droppedCount").jsonPrimitive.int)
            assertEquals(setOf("kind", "happenedAt", "frames", "inForeground", "droppedCount"), input.keys)
        }
    }

    @Test
    fun noDroppedCountIsSentWhenNoneWasDropped() = runTest {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse.Builder().body("""{"result":{"data":{"recorded":true}}}""").build())
            val api = HcmApi(TrpcClient(server.url("/api/trpc").toString(), OkHttpClient()) { "token-1" })

            api.reportCrash(CrashReport(CrashKind.CRASH, happenedAt = 1L, versionCode = 46, exceptions = listOf("java.lang.IllegalStateException"), thread = "main"), droppedCount = 0)

            val input: JsonObject = Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
            assertEquals(setOf("kind", "happenedAt", "versionCode", "exceptions", "thread"), input.keys)
        }
    }
}
