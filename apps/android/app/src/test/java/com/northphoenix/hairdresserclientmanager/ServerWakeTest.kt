package com.northphoenix.hairdresserclientmanager

import com.northphoenix.hairdresserclientmanager.data.HcmApi
import com.northphoenix.hairdresserclientmanager.data.ServerWake
import com.northphoenix.hairdresserclientmanager.data.SignInTokens
import com.northphoenix.hairdresserclientmanager.data.TrpcClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class ServerWakeTest {
    private val minute = 60_000L
    private var clock = 1_000_000L
    private val wake = ServerWake(now = { clock })

    @Test
    fun `the first request since the app started is after a quiet spell`() {
        assertEquals(ServerWake.Quiet.sinceStart, wake.quietBefore())
        assertNull(wake.quietBefore())
    }

    @Test
    fun `a request five minutes or more after the last one is after a quiet spell, and says how long in whole minutes`() {
        wake.quietBefore()

        clock += 5 * minute - 1
        assertNull(wake.quietBefore())

        // Counted from the last request, not from the first of the spell.
        clock += 5 * minute - 1
        assertNull(wake.quietBefore())

        clock += 5 * minute
        assertEquals(ServerWake.Quiet(minutes = 5), wake.quietBefore())

        clock += 10 * minute - 1
        assertEquals(ServerWake.Quiet(minutes = 9), wake.quietBefore())

        clock += 3 * 60 * minute
        assertEquals(ServerWake.Quiet(minutes = 180), wake.quietBefore())
        assertNull(wake.quietBefore())
    }

    @Test
    fun `after a wake that got no answer, the next request wakes the server again`() {
        wake.quietBefore()
        clock += 20 * minute
        assertEquals(ServerWake.Quiet(minutes = 20), wake.quietBefore())

        wake.missed()
        clock += 30_000
        assertEquals(ServerWake.Quiet.sinceStart, wake.quietBefore())
        assertNull(wake.quietBefore())
    }

    @Test
    fun `of the requests of one return, one is the first`() = runTest {
        wake.quietBefore()
        clock += 30 * minute

        val quiet = List(20) { async(Dispatchers.Default) { wake.quietBefore() } }.awaitAll()

        assertEquals(listOf(ServerWake.Quiet(minutes = 30)), quiet.filterNotNull())
    }
}

class ServerWakeRequestTest {
    private val server = MockWebServer()
    private var clock = 1_000_000L
    private val wakes = mutableListOf<RecordedRequest>()

    /** How the server answers `app.wake`; the other requests are answered with an empty list. */
    private var wakeAnswer: () -> MockResponse = { MockResponse.Builder().body("""{"result":{"data":{"awake":true}}}""").build() }

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.url.encodedPath.endsWith("/app.wake")) {
                    synchronized(wakes) { wakes += request }
                    wakeAnswer()
                } else {
                    MockResponse.Builder().body("""{"result":{"data":[]}}""").build()
                }
        }
        server.start()
    }

    @After
    fun tearDown() {
        server.close()
    }

    /** While set, a wake fails before it leaves the phone, as with no network. */
    @Volatile
    private var offline = false
    private val wakesTried = AtomicInteger()

    private val http = OkHttpClient.Builder()
        .addInterceptor { chain ->
            if (chain.request().url.encodedPath.endsWith("/app.wake")) {
                wakesTried.incrementAndGet()
                if (offline) {
                    throw IOException("No network")
                }
            }
            chain.proceed(chain.request())
        }
        .build()

    private fun apiWith(provider: suspend (fresh: Boolean) -> String? = { "token-1" }): HcmApi =
        HcmApi(
            TrpcClient(
                server.url("/api/trpc").toString(),
                http,
                TrpcClient.versionHeaders(46, "1.44.0"),
                SignInTokens(account = { "user-a" }, provider = provider),
                ServerWake(now = { clock }),
            ),
        )

    /** The requests the server got, once the app's client has no call left, a wake included, which nobody waits for. */
    private fun received(count: Int): List<RecordedRequest> {
        assertTrue(waitFor(::clientIdle))
        val requests = List(count) { server.takeRequest(5, TimeUnit.SECONDS)!! }

        assertNull(server.takeRequest(100, TimeUnit.MILLISECONDS))
        return requests
    }

    /** No call of the app's client is waiting or under way: a wake's failure, for one, has been handled. */
    private fun clientIdle() = http.dispatcher.runningCallsCount() == 0 && http.dispatcher.queuedCallsCount() == 0

    private fun RecordedRequest.isWake() = url.encodedPath == "/api/trpc/app.wake"

    /** Whether the server has got [count] wakes or more within a few seconds: nobody waits for a wake. */
    private fun wakesReach(count: Int): Boolean = waitFor { synchronized(wakes) { wakes.size } >= count }

    private fun waitFor(condition: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + 5_000
        while (!condition() && System.currentTimeMillis() < deadline) {
            Thread.sleep(20)
        }
        return condition()
    }

    @Test
    fun `the first request after a start wakes the server without a token, while its own token is still on its way`() = runTest {
        val tokenCame = CompletableDeferred<Unit>()
        // The same token whichever ask comes first: a new one is asked for alongside a kept one that is slow (SignInTokens).
        val api = apiWith {
            tokenCame.await()
            "token-1"
        }

        val list = async(Dispatchers.IO) { api.listClients() }
        val first = server.takeRequest(5, TimeUnit.SECONDS)!!

        assertTrue(first.isWake())
        assertNull(first.headers["Authorization"])
        assertNull(first.headers["X-App-Sign-In"])
        assertEquals("GET", first.method)
        // Nothing is known of a quiet spell before the start: no minutes.
        assertEquals("{}", first.url.queryParameter("input"))
        // As with every request, the server can tell which app sent it.
        assertEquals("46", first.headers["X-App-Version-Code"])
        assertEquals("1.44.0", first.headers["X-App-Version-Name"])

        tokenCame.complete(Unit)

        assertTrue(list.await().isEmpty())
        val own = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("/api/trpc/clientProfile.list", own.url.encodedPath)
        assertEquals("Bearer token-1", own.headers["Authorization"])
    }

    @Test
    fun `requests within five minutes of the last one do not wake it, and the first after a quiet spell does, saying how long`() = runTest {
        val api = apiWith()

        api.listClients()
        clock += 4 * 60_000
        api.listClients()
        clock += 4 * 60_000
        api.listClients()

        assertEquals(1, received(4).count { it.isWake() })

        clock += 12 * 60_000 + 30_000
        api.listClients()
        api.listClients()

        val wakes = received(3).filter { it.isWake() }
        assertEquals(1, wakes.size)
        assertEquals("""{"quietMinutes":12}""", wakes.single().url.queryParameter("input"))
    }

    @Test
    fun `the requests of one return wake it once`() = runTest {
        val api = apiWith()

        api.listClients()
        received(2)
        clock += 30 * 60_000

        List(8) { async(Dispatchers.IO) { api.listClients() } }.awaitAll()

        assertEquals(1, received(9).count { it.isWake() })
    }

    @Test
    fun `a wake that is never answered does not hold up the request beside it`() = runTest {
        wakeAnswer = { MockResponse.Builder().onResponseStart(SocketEffect.Stall).build() }
        val api = apiWith()

        assertTrue(api.listClients().isEmpty())
        clock += 6 * 60_000
        assertTrue(api.listClients().isEmpty())
        assertTrue(wakesReach(2))
    }

    @Test
    fun `a wake that could not leave the phone is sent again with the next request`() = runTest {
        val api = apiWith()

        offline = true
        assertTrue(api.listClients().isEmpty())
        // The wake fails on OkHttp's thread, not waited for: once the client has no call left, its failure has been handled.
        assertTrue(waitFor { wakesTried.get() == 1 && clientIdle() })

        // A minute later, well within the quiet spell, with the network back.
        offline = false
        clock += 60_000
        assertTrue(api.listClients().isEmpty())
        assertTrue(wakesReach(1))
        assertEquals(2, wakesTried.get())

        // Answered this time: the next request within five minutes does not wake it.
        clock += 60_000
        assertTrue(api.listClients().isEmpty())
        assertTrue(waitFor(::clientIdle))
        assertEquals(2, wakesTried.get())
    }

    @Test
    fun `a wake that fails, or that the server does not know, changes nothing for the request beside it`() = runTest {
        val api = apiWith()

        // A server from before app.wake answers as tRPC does for a procedure it has not got.
        wakeAnswer = { MockResponse.Builder().code(404).body("""{"error":{"message":"No procedure found","data":{"code":"NOT_FOUND"}}}""").build() }
        assertTrue(api.listClients().isEmpty())
        received(2)

        // No answer at all: the connection ends.
        clock += 6 * 60_000
        wakeAnswer = { MockResponse.Builder().onResponseStart(SocketEffect.ShutdownConnection).build() }
        assertTrue(api.listClients().isEmpty())

        // The wake was sent all the same (OkHttp may send it once more on another connection).
        assertTrue(wakesReach(2))
    }
}
