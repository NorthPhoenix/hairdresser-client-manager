package com.northphoenix.hairdresserclientmanager.data

import android.os.SystemClock
import java.util.concurrent.atomic.AtomicLong

/**
 * Tells which request to the API is the first after a quiet spell, for [TrpcClient] to wake the
 * server with `app.wake` beside it.
 *
 * After a pause the server has stopped its instances and the database has gone to sleep (Neon
 * suspends it after 5 minutes unused), so each request of a return starts a new instance that
 * waits about a second for the database to wake. Before that, the request waits on the phone for
 * its sign-in token: the one Clerk keeps lasts a minute, so after a pause Clerk fetches a new one,
 * which takes some 0.4-1 s (`auth.app_sign_in.kept` `late` in the server log). The two waits came
 * one after the other. `app.wake` needs no token, so it goes out at once, and the instance it
 * starts wakes the database while the phone still waits for the token.
 *
 * Quiet is counted from the start of the last request on a clock that goes on while the phone
 * sleeps, so a phone left on the table counts as quiet too. A start of the app counts as after a
 * quiet spell, and so does the request after a wake that got no answer ([missed]).
 */
class ServerWake(
    /** How long without a request counts as a quiet spell, in milliseconds. */
    private val quietMs: Long = QUIET_MS,
    /** Milliseconds on a clock that only goes forward, also while the phone sleeps. */
    private val now: () -> Long = SystemClock::elapsedRealtime,
) {
    private val lastAsked = AtomicLong(NEVER)

    /**
     * Called as a request starts. Null when the request is not the first after a quiet spell; else
     * how long it was quiet, in whole minutes, or [Quiet.sinceStart] when this is the first request
     * since the app started. Of requests that start at the same moment, one is the first.
     */
    fun quietBefore(): Quiet? {
        val at = now()
        val last = lastAsked.getAndSet(at)

        return when {
            last == NEVER -> Quiet.sinceStart
            at - last >= quietMs -> Quiet(minutes = (at - last) / 60_000)
            else -> null
        }
    }

    /**
     * The wake got no answer (as when the phone has no network yet on a return): the next request
     * wakes the server again, as the first since the app started would.
     */
    fun missed() {
        lastAsked.set(NEVER)
    }

    /** How long the server was asked nothing: [minutes], or null when nothing was asked since the app started, or the last wake got no answer. */
    data class Quiet(val minutes: Long?) {
        companion object {
            val sinceStart = Quiet(minutes = null)
        }
    }

    companion object {
        /**
         * Five minutes: Neon suspends the database after five minutes unused. In the server log
         * (30 days to 2026-12-21) every return after a shorter pause found a running instance and
         * the database awake; after 10 minutes nearly all found neither.
         */
        const val QUIET_MS = 5 * 60_000L

        private const val NEVER = Long.MIN_VALUE
    }
}
