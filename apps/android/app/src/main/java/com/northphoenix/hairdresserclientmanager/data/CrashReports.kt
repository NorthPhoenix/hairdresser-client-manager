package com.northphoenix.hairdresserclientmanager.data

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Looper
import android.os.Process
import androidx.annotation.RequiresApi
import androidx.core.content.edit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.io.IOException
import java.util.Collections
import java.util.IdentityHashMap

/** What a [CrashReport] is of: the API's `app.crash.kind`. */
@Serializable
enum class CrashKind {
    /** An exception that nothing caught, which ends the app. */
    @SerialName("crash")
    CRASH,

    /** A freeze that Android ended ("App isn't responding"): the main thread did not answer for seconds. */
    @SerialName("anr")
    ANR,

    /** A crash below the app's own code (a library's native code, or the runtime itself). */
    @SerialName("native_crash")
    NATIVE_CRASH,
}

/**
 * A crash or a freeze of the app on this phone, kept on the phone until the API has it
 * (`app.reportCrash`, whose wide event is the record: `app.crash.*` in docs/observability.md).
 * It holds class names and code locations only, never an exception's message, which can hold what
 * was typed. A release build's names are obfuscated; the R8 mapping kept for each published release
 * turns them back (docs/releasing.md).
 */
@Serializable
data class CrashReport(
    val kind: CrashKind,
    /** When it happened, by this phone's clock. */
    val happenedAt: Long,
    /** The app's version that crashed. Android does not say it for a freeze or a native crash. */
    val versionCode: Int? = null,
    /** Its name: a test build has the version code of the release it was made from, and a name of its own. */
    val versionName: String? = null,
    /** The exception's class and its causes', outermost first. */
    val exceptions: List<String> = emptyList(),
    /** The top of the stack where it broke: the innermost cause's that has a stack, or the main thread's in a freeze. */
    val frames: List<String> = emptyList(),
    /** `main` or `background`: the thread the exception ended. */
    val thread: String? = null,
    /** Whether the app was in front of the Stylist then. */
    val inForeground: Boolean? = null,
    /** The process that crashed, which tells Android's record of the same crash ([ProcessExit.pid]). Kept on the phone, not sent. */
    val pid: Int? = null,
)

/** A process of this app that ended, as Android remembers it ([ApplicationExitInfo]; [pid] 0 when unknown). [mainThreadFrames] reads its trace, only when asked. */
class ProcessExit(val reason: Int, val timestamp: Long, val importance: Int, val pid: Int = 0, val mainThreadFrames: () -> List<String>)

/** Turns what Android says about a crash or a freeze into a [CrashReport]. */
object CrashFormat {
    const val MAX_EXCEPTIONS = 5
    const val MAX_FRAMES = 20

    /**
     * A frame longer than this is cut: the API takes no longer line. The server's log cuts every
     * value to 200 characters after checking its shape; a release build's frames are far shorter.
     */
    private const val MAX_FRAME_LENGTH = 1000

    /** An ANR trace is read up to this many lines: the main thread comes first in it. */
    private const val MAX_TRACE_LINES = 20_000

    /**
     * How far from Android's record of a crash the app's own report of it can be: Android notes the
     * exit once the process has ended, which waits while the "app has stopped" dialog is open. By
     * the process, a day; without it (a report from before reports named it), a minute.
     */
    private const val OWN_REPORT_EARLY_MS = 5_000L
    private const val SAME_PROCESS_LATE_MS = 24 * 60 * 60_000L
    private const val OWN_REPORT_LATE_MS = 60_000L

    fun ofException(error: Throwable, happenedAt: Long, versionCode: Int, versionName: String, onMainThread: Boolean?, inForeground: Boolean?, pid: Int? = null): CrashReport {
        val chain = causes(error)
        // A long chain keeps its outermost exceptions and the innermost one, whose frames these are.
        val named = if (chain.size <= MAX_EXCEPTIONS) chain else chain.take(MAX_EXCEPTIONS - 1) + chain.last()

        return CrashReport(
            kind = CrashKind.CRASH,
            happenedAt = happenedAt,
            versionCode = versionCode,
            versionName = versionName,
            exceptions = named.map { it.javaClass.name },
            // The innermost cause is where it broke; the exceptions around it only carried it out. One
            // without a stack (as some are made, to be cheap) leaves it to the innermost that has one.
            frames = (chain.lastOrNull { it.stackTrace.isNotEmpty() } ?: chain.last()).stackTrace.take(MAX_FRAMES).map(::frame),
            thread = onMainThread?.let { if (it) "main" else "background" },
            inForeground = inForeground,
            pid = pid,
        )
    }

    /** The exception and its causes, outermost first, each once (a cause can name an exception before it). */
    fun causes(error: Throwable): List<Throwable> {
        val seen = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
        val chain = mutableListOf<Throwable>()
        var current: Throwable? = error

        while (current != null && seen.add(current)) {
            chain += current
            current = current.cause
        }

        return chain
    }

    /**
     * As Android prints a frame, `class.method(File.kt:12)`, the same on the JVM of the tests. A
     * release build keeps no file names, and its "line" is a position in the code that the R8
     * mapping turns into the line: `s4.d.b(Unknown Source:43)`.
     */
    fun frame(element: StackTraceElement): String {
        val file = element.fileName ?: "Unknown Source"
        val where = when {
            element.isNativeMethod -> "Native Method"
            element.lineNumber >= 0 -> "$file:${element.lineNumber}"
            else -> file
        }

        return "${element.className}.${element.methodName}($where)".take(MAX_FRAME_LENGTH)
    }

    /**
     * The exits since [checkedUntil] that were a crash or a freeze, newest first as Android lists
     * them. A crash of the app's code is reported by the app itself as it happens, with its
     * exception ([ofException]); Android's record of it is taken only when no such report waits for
     * it ([ownCrashes]): a crash before the app could keep it, while keeping it failed, or from
     * before the app kept its own.
     */
    fun ofExits(exits: List<ProcessExit>, checkedUntil: Long?, ownCrashes: List<CrashReport> = emptyList()): List<CrashReport> {
        val unmatched = ownCrashes.toMutableList()

        return exits.filter { checkedUntil == null || it.timestamp > checkedUntil }.mapNotNull { exit ->
            val kind = when (exit.reason) {
                ApplicationExitInfo.REASON_ANR -> CrashKind.ANR
                ApplicationExitInfo.REASON_CRASH_NATIVE -> CrashKind.NATIVE_CRASH
                ApplicationExitInfo.REASON_CRASH -> {
                    // The exits come newest first, so each takes the newest report of it: in a crash loop, its own.
                    val own = unmatched.filter { isOwnReportOf(it, exit) }.maxByOrNull { it.happenedAt }
                    if (own == null) {
                        CrashKind.CRASH
                    } else {
                        unmatched.remove(own)
                        null
                    }
                }
                else -> null
            } ?: return@mapNotNull null

            CrashReport(
                kind = kind,
                happenedAt = exit.timestamp,
                frames = if (kind == CrashKind.ANR) exit.mainThreadFrames() else emptyList(),
                inForeground = exit.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND,
            )
        }
    }

    private fun isOwnReportOf(own: CrashReport, exit: ProcessExit): Boolean {
        val after = exit.timestamp - own.happenedAt

        return if (own.pid != null && exit.pid > 0) {
            own.pid == exit.pid && after in -OWN_REPORT_EARLY_MS..SAME_PROCESS_LATE_MS
        } else {
            after in -OWN_REPORT_EARLY_MS..OWN_REPORT_LATE_MS
        }
    }

    /**
     * The top of the main thread's stack in an ANR trace (Android's dump of every thread), as
     * `class.method(File.kt:12)`. Its native frames and the locks it holds are left out.
     */
    fun mainThreadFrames(lines: Sequence<String>): List<String> {
        val frames = mutableListOf<String>()
        var inMain = false

        for (line in lines.take(MAX_TRACE_LINES)) {
            if (!inMain) {
                inMain = line.startsWith("\"main\"")
                continue
            }

            if (line.isBlank()) break

            val trimmed = line.trim()

            if (trimmed.startsWith("at ")) {
                frames += trimmed.removePrefix("at ").take(MAX_FRAME_LENGTH)

                if (frames.size == MAX_FRAMES) break
            }
        }

        return frames
    }
}

/** Where [CrashReports] keeps its book: one value, written at once, as the app is about to end. */
interface CrashStore {
    fun read(): String?

    fun write(value: String)
}

/** [CrashStore] in this app's own preferences. Kept through a sign-out: a report says nothing about anyone. */
class SharedPreferencesCrashStore(context: Context) : CrashStore {
    private val preferences = context.applicationContext.getSharedPreferences("crash_reports", Context.MODE_PRIVATE)

    override fun read(): String? = preferences.getString(BOOK, null)

    // commit, not apply: a crash ends the app right after this.
    override fun write(value: String) {
        preferences.edit(commit = true) { putString(BOOK, value) }
    }

    private companion object {
        const val BOOK = "book"
    }
}

/**
 * The crashes and freezes found on this phone that the API does not have yet. At most
 * [MAX_PENDING], the newest; the others are counted and the count goes with the next report. A
 * report waits through failures to send it, and goes when one is sent or the API refuses it (it
 * would refuse it again).
 */
class CrashReports(private val store: CrashStore) {
    @Serializable
    private data class Book(
        val pending: List<CrashReport> = emptyList(),
        val dropped: Int = 0,
        /** The time of the newest of Android's exits looked at (0 when there was none); null before the first look. */
        val exitsCheckedUntil: Long? = null,
    )

    private val lock = Any()

    /** Something was found when it happened: kept at once, before the app ends. */
    fun record(report: CrashReport) {
        change { it.withAll(listOf(report)) }
    }

    /**
     * The exits Android remembers ([ActivityManager.getHistoricalProcessExitReasons]). The next look
     * takes those newer than the newest of them, by Android's own times, so that an exit Android
     * notes after a look is not missed (a clock set back hides the exits until it passes that time
     * again). Once per start of the app: their traces are read outside the lock, which a crash may
     * need meanwhile.
     */
    fun recordExits(exits: List<ProcessExit>) {
        val (checkedUntil, ownCrashes) = synchronized(lock) {
            read().let { book -> book.exitsCheckedUntil to book.pending.filter { it.kind == CrashKind.CRASH && it.exceptions.isNotEmpty() } }
        }
        val found = CrashFormat.ofExits(exits, checkedUntil, ownCrashes)
        val newest = maxOf(checkedUntil ?: 0L, exits.maxOfOrNull { it.timestamp } ?: 0L)

        change { book -> book.withAll(found).copy(exitsCheckedUntil = maxOf(book.exitsCheckedUntil ?: 0L, newest)) }
    }

    fun hasPending(): Boolean = synchronized(lock) { read().pending.isNotEmpty() }

    /**
     * Sends what waits, oldest first, with [send] (the count of dropped reports goes with the first
     * one sent). Stops at the first failure to reach the API, so the rest wait for the next start.
     */
    suspend fun sendPending(send: suspend (report: CrashReport, droppedCount: Int) -> Unit) {
        val (pending, dropped) = synchronized(lock) { read().let { it.pending to it.dropped } }
        var droppedLeft = dropped

        for (report in pending.sortedBy { it.happenedAt }) {
            val sentDropped = try {
                send(report, droppedLeft)
                droppedLeft
            } catch (error: CancellationException) {
                throw error
            } catch (error: ApiException) {
                // Refused: gone, and the count goes with the next one.
                if (!error.isRefusedInput) return
                0
            } catch (_: IOException) {
                return
            }

            droppedLeft -= sentDropped
            change { it.copy(pending = it.pending - report, dropped = (it.dropped - sentDropped).coerceAtLeast(0)) }
        }
    }

    /**
     * [sendPending] once someone is signed in ([signedIn] says whether someone is), which may be
     * never in this run of the app. Nothing waits when nothing is pending or the app has no sign-in.
     */
    suspend fun sendWhenSignedIn(signedIn: Flow<Boolean>?, send: suspend (report: CrashReport, droppedCount: Int) -> Unit) {
        if (signedIn == null || !hasPending()) return

        signedIn.first { it }
        sendPending(send)
    }

    private fun Book.withAll(reports: List<CrashReport>): Book {
        val all = (pending + reports).sortedByDescending { it.happenedAt }

        return copy(pending = all.take(MAX_PENDING), dropped = dropped + (all.size - MAX_PENDING).coerceAtLeast(0))
    }

    private fun change(change: (Book) -> Book) {
        synchronized(lock) { store.write(hcmJson.encodeToString(Book.serializer(), change(read()))) }
    }

    // A book this version cannot read is started again.
    private fun read(): Book = store.read()?.let { runCatching { hcmJson.decodeFromString(Book.serializer(), it) }.getOrNull() } ?: Book()

    companion object {
        const val MAX_PENDING = 5
    }
}

/** Where Android tells the app about its crashes and freezes. */
object AndroidCrashes {
    /**
     * Keeps the first exception that nothing caught in [reports], then lets the app end as it would
     * have ([Thread.getDefaultUncaughtExceptionHandler] before this). First thing as the app starts,
     * so that a crash while it starts is caught too. The other parameters are Android's, but in tests.
     */
    fun catchUncaught(
        reports: CrashReports,
        versionCode: Int,
        versionName: String,
        isMainThread: (Thread) -> Boolean = { it === Looper.getMainLooper().thread },
        inForeground: () -> Boolean? = ::isInForeground,
        now: () -> Long = System::currentTimeMillis,
        pid: () -> Int = Process::myPid,
    ) {
        val ending = Thread.getDefaultUncaughtExceptionHandler()
        val keeping = Any()
        var recorded = false

        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            // Nothing here may stop the app from ending as it would have; a crash inside this is not kept.
            // A second thread crashing meanwhile waits until the first one's report is kept, as ending
            // the app now would lose it.
            synchronized(keeping) {
                if (!recorded) {
                    recorded = true

                    try {
                        // A question Android cannot answer now costs only its answer, not the report.
                        val onMainThread = runCatching { isMainThread(thread) }.getOrNull()
                        val foreground = runCatching { inForeground() }.getOrNull()
                        val process = runCatching { pid() }.getOrNull()?.takeIf { it > 0 }
                        reports.record(CrashFormat.ofException(error, now(), versionCode, versionName, onMainThread, foreground, process))
                    } catch (_: Throwable) {
                    }
                }
            }

            ending?.uncaughtException(thread, error)
        }
    }

    /** Takes the freezes and native crashes Android has noted since the last look (Android 11 and later). */
    fun lookAtExits(context: Context, reports: CrashReports) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            reports.recordExits(exits(context))
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun exits(context: Context): List<ProcessExit> {
        val activities = context.getSystemService(ActivityManager::class.java) ?: return emptyList()

        return activities.getHistoricalProcessExitReasons(context.packageName, 0, 0).map { exit ->
            ProcessExit(exit.reason, exit.timestamp, exit.importance, exit.pid) {
                // Any failure, an Error too, costs the frames, never the look: it would fail again at every start.
                try {
                    exit.traceInputStream?.bufferedReader()?.use { CrashFormat.mainThreadFrames(it.lineSequence()) }.orEmpty()
                } catch (_: Throwable) {
                    emptyList()
                }
            }
        }
    }

    private fun isInForeground(): Boolean {
        val state = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(state)

        return state.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }
}
