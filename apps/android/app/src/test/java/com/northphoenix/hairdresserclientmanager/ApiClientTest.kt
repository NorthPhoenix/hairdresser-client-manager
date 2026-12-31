package com.northphoenix.hairdresserclientmanager

import com.northphoenix.hairdresserclientmanager.data.ApiException
import com.northphoenix.hairdresserclientmanager.data.AppointmentService
import com.northphoenix.hairdresserclientmanager.data.HcmApi
import com.northphoenix.hairdresserclientmanager.data.AppointmentStatus
import com.northphoenix.hairdresserclientmanager.data.ClientProfile
import com.northphoenix.hairdresserclientmanager.data.AppointmentCreateSource
import com.northphoenix.hairdresserclientmanager.data.ClientSaveSource
import com.northphoenix.hairdresserclientmanager.data.DeviceFacts
import com.northphoenix.hairdresserclientmanager.data.Language
import com.northphoenix.hairdresserclientmanager.data.LocationType
import com.northphoenix.hairdresserclientmanager.data.PhotoCategory
import com.northphoenix.hairdresserclientmanager.data.SignInTokens
import com.northphoenix.hairdresserclientmanager.data.StoredFile
import com.northphoenix.hairdresserclientmanager.data.TravelFeeChange
import com.northphoenix.hairdresserclientmanager.data.TrpcClient
import com.northphoenix.hairdresserclientmanager.data.UploadThingClient
import com.northphoenix.hairdresserclientmanager.domain.ContactField
import com.northphoenix.hairdresserclientmanager.domain.MenuItemValues
import com.northphoenix.hairdresserclientmanager.i18n.messageRes
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.util.concurrent.TimeUnit

class ApiClientTest {
    private val server = MockWebServer()
    private val http = OkHttpClient()
    private lateinit var api: HcmApi

    @Before
    fun setUp() {
        server.start()
        // Without the phone's facts, which only stylist.bootstrap sends (see the test of them below).
        api = HcmApi(TrpcClient(server.url("/api/trpc").toString(), http) { "token-1" }, deviceFacts = { null })
    }

    @After
    fun tearDown() {
        server.close()
    }

    private companion object {
        /** The key of one form or sheet, as `rememberRequestKey` makes it. */
        const val KEY = "3f0c1b6e-0000-4000-8000-000000000001"

        /** The API's answer to a request without a valid sign-in token. */
        const val REFUSED_SIGN_IN = """{"error":{"message":"Authentication required.","code":-32001,"data":{"code":"UNAUTHORIZED","httpStatus":401}}}"""
    }

    private fun enqueue(body: String, code: Int = 200) {
        server.enqueue(MockResponse.Builder().code(code).body(body).build())
    }

    @Test
    fun `queries send input in the url with the bearer token`() = runTest {
        enqueue("""{"result":{"data":{"id":"s1","language":"en","timezone":"UTC","salonAddress":"","onboardingCompletedAt":null}}}""")

        val stylist = api.bootstrap(Language.EN, "America/Chicago")
        val request = server.takeRequest()

        assertEquals("GET", request.method)
        assertEquals("/api/trpc/stylist.bootstrap", request.url.encodedPath)
        assertEquals("""{"deviceLanguage":"en","deviceTimezone":"America/Chicago"}""", request.url.queryParameter("input"))
        assertEquals("Bearer token-1", request.headers["Authorization"])
        assertFalse(stylist.onboardingComplete)
    }

    @Test
    fun `every request names the app's version, and the releases are read with no input but an empty one`() = runTest {
        val versioned = HcmApi(TrpcClient(server.url("/api/trpc").toString(), http, TrpcClient.versionHeaders(6, "1.4.0")) { "token-1" })

        enqueue("""{"result":{"data":{"latest":{"versionCode":7,"versionName":"1.5.0","date":"2026-11-02"},"downloadUrl":"https://example.com/a.apk","releases":[{"versionCode":7,"versionName":"1.5.0","date":"2026-11-02","notes":{"ru":["Новое"],"en":["New"]}}]}}}""")

        val releases = versioned.appReleases()
        val request = server.takeRequest()

        assertEquals("/api/trpc/app.releases", request.url.encodedPath)
        assertEquals("{}", request.url.queryParameter("input"))
        assertEquals("6", request.headers["X-App-Version-Code"])
        assertEquals("1.4.0", request.headers["X-App-Version-Name"])
        assertEquals("Bearer token-1", request.headers["Authorization"])
        assertEquals(7, releases.latest.versionCode)
        assertEquals("https://example.com/a.apk", releases.downloadUrl)
        assertEquals(listOf("Новое"), releases.releases.single().notes.ru)

        // A change names it too.
        enqueue("""{"result":{"data":{"id":"s1","language":"en","timezone":"UTC","salonAddress":""}}}""")
        versioned.saveSettings(Language.EN, "UTC", "", loadedUpdatedAt = null)
        assertEquals("6", server.takeRequest().headers["X-App-Version-Code"])
    }

    @Test
    fun `the server says whether it has photo storage, and one that does not say has it`() = runTest {
        fun settings(more: String) = """{"result":{"data":{"id":"s1","language":"en","timezone":"UTC","salonAddress":""$more}}}"""

        // A11: a server without its storage token says so, in the Stylist's settings and in the reply to a save of them.
        enqueue(settings(""","photoStorageConfigured":false"""))
        assertFalse(api.bootstrap(Language.EN, "UTC").photoStorageConfigured)
        enqueue(settings(""","photoStorageConfigured":false"""))
        assertFalse(api.saveSettings(Language.EN, "UTC", "", loadedUpdatedAt = null).photoStorageConfigured)

        enqueue(settings(""","photoStorageConfigured":true"""))
        assertTrue(api.bootstrap(Language.EN, "UTC").photoStorageConfigured)
        // An older server: photos are offered as before.
        enqueue(settings(""))
        assertTrue(api.bootstrap(Language.EN, "UTC").photoStorageConfigured)
    }

    @Test
    fun `a new account on a device whose timezone the server does not know is created without it`() = runTest {
        // L83, L65: the server creates no Stylist with a timezone it does not know, and answers every first call like this.
        val refused = """{"error":{"message":"[{\"code\":\"custom\",\"path\":[\"deviceTimezone\"],\"message\":\"Timezone is not valid.\"}]","code":-32600,"data":{"code":"BAD_REQUEST","httpStatus":400,"path":"stylist.bootstrap"}}}"""

        enqueue(refused, code = 400)
        enqueue("""{"result":{"data":{"id":"s1","language":"ru","timezone":"UTC","salonAddress":"","onboardingCompletedAt":null}}}""")

        val stylist = api.bootstrap(Language.RU, "GMT+03:00")

        // In UTC, to be confirmed in onboarding like every new Stylist's timezone.
        assertEquals("UTC", stylist.timezone)
        assertFalse(stylist.onboardingComplete)
        assertEquals("""{"deviceLanguage":"ru","deviceTimezone":"GMT+03:00"}""", server.takeRequest().url.queryParameter("input"))
        assertEquals("""{"deviceLanguage":"ru"}""", server.takeRequest().url.queryParameter("input"))

        // Refused without the timezone as well: that is the answer, and nothing is asked a third time.
        enqueue(refused, code = 400)
        enqueue(refused, code = 400)
        try {
            api.bootstrap(Language.RU, "Mars/Phobos")
            fail("expected ApiException")
        } catch (error: ApiException) {
            assertEquals("Timezone is not valid.", error.message)
            assertEquals(R.string.error_timezone_invalid, error.messageRes())
        }
        assertEquals(4, server.requestCount)

        // Any other failure is not about the timezone and is not asked again. (A refused sign-in is
        // sent again only with a newer token, which this provider never has.)
        enqueue(REFUSED_SIGN_IN, code = 401)
        try {
            api.bootstrap(Language.RU, "Europe/Moscow")
            fail("expected ApiException")
        } catch (error: ApiException) {
            assertTrue(error.isUnauthorized)
        }
        assertEquals(5, server.requestCount)
    }

    @Test
    fun `while a start carries the device's defaults, every query carries them with its own input`() = runTest {
        // ADR 0011: whichever call reaches the server first creates a Stylist it does not have, from the defaults that call carries.
        api.carryDeviceDefaults(Language.EN, "America/Chicago")

        enqueue("""{"result":{"data":[]}}""")
        api.homeAppointments(Instant.parse("2026-11-20T06:00:00Z"), Instant.parse("2026-11-21T06:00:00Z"))
        assertEquals(
            """{"deviceLanguage":"en","deviceTimezone":"America/Chicago","start":"2026-11-20T06:00:00Z","end":"2026-11-21T06:00:00Z"}""",
            server.takeRequest().url.queryParameter("input"),
        )
        // A query without an input of its own sends them alone.
        enqueue("""{"result":{"data":[]}}""")
        api.clientVisitDates()
        assertEquals("""{"deviceLanguage":"en","deviceTimezone":"America/Chicago"}""", server.takeRequest().url.queryParameter("input"))

        // stylist.bootstrap names its own, also when it asks again without a timezone the server refused: none are added.
        val refused = """{"error":{"message":"[{\"code\":\"custom\",\"path\":[\"deviceTimezone\"],\"message\":\"Timezone is not valid.\"}]","code":-32600,"data":{"code":"BAD_REQUEST","httpStatus":400,"path":"stylist.bootstrap"}}}"""
        enqueue(refused, code = 400)
        enqueue("""{"result":{"data":{"id":"s1","language":"ru","timezone":"UTC","salonAddress":""}}}""")
        api.bootstrap(Language.RU, "GMT+03:00")
        assertEquals("""{"deviceLanguage":"ru","deviceTimezone":"GMT+03:00"}""", server.takeRequest().url.queryParameter("input"))
        assertEquals("""{"deviceLanguage":"ru"}""", server.takeRequest().url.queryParameter("input"))

        // A change carries none.
        enqueue("""{"result":{"data":{"id":"s1","language":"en","timezone":"UTC","salonAddress":""}}}""")
        api.saveSettings(Language.EN, "UTC", "", loadedUpdatedAt = null)
        assertEquals("""{"language":"en","timezone":"UTC","salonAddress":""}""", server.takeRequest().body?.utf8())

        api.stopCarryingDeviceDefaults()
        enqueue("""{"result":{"data":[]}}""")
        api.clientVisitDates()
        assertNull(server.takeRequest().url.queryParameter("input"))
    }

    @Test
    fun `a blank device timezone is carried as none`() = runTest {
        api.carryDeviceDefaults(Language.RU, "")

        enqueue("""{"result":{"data":[]}}""")
        api.listClients()
        assertEquals("""{"deviceLanguage":"ru"}""", server.takeRequest().url.queryParameter("input"))
    }

    @Test
    fun `the settings say how the phone shows the app, and no other query carries it`() = runTest {
        val phone = DeviceFacts(
            screenWidthDp = 384,
            screenHeightDp = 832,
            fontScale = 1.15f,
            densityDpi = 450,
            stableDensityDpi = 420,
            fontWeightAdjustment = 0,
            androidSdk = 35,
        )
        val device = """"device":{"screenWidthDp":384,"screenHeightDp":832,"fontScale":1.15,"densityDpi":450,"stableDensityDpi":420,"fontWeightAdjustment":0,"androidSdk":35}"""
        val withPhone = HcmApi(TrpcClient(server.url("/api/trpc").toString(), http) { "token-1" }, deviceFacts = { phone })
        val settings = """{"result":{"data":{"id":"s1","language":"ru","timezone":"America/Chicago","salonAddress":""}}}"""

        enqueue(settings)
        withPhone.bootstrap(Language.RU, "America/Chicago")
        assertEquals("""{"deviceLanguage":"ru","deviceTimezone":"America/Chicago",$device}""", server.takeRequest().url.queryParameter("input"))

        // Asked again without a timezone the server refused: still with them.
        enqueue("""{"error":{"message":"[{\"code\":\"custom\",\"path\":[\"deviceTimezone\"],\"message\":\"Timezone is not valid.\"}]","code":-32600,"data":{"code":"BAD_REQUEST","httpStatus":400,"path":"stylist.bootstrap"}}}""", code = 400)
        enqueue(settings)
        withPhone.bootstrap(Language.RU, "GMT+03:00")
        assertEquals("""{"deviceLanguage":"ru","deviceTimezone":"GMT+03:00",$device}""", server.takeRequest().url.queryParameter("input"))
        assertEquals("""{"deviceLanguage":"ru",$device}""", server.takeRequest().url.queryParameter("input"))

        // The other queries of a start carry the device's language and timezone, not these.
        withPhone.carryDeviceDefaults(Language.RU, "America/Chicago")
        enqueue("""{"result":{"data":[]}}""")
        withPhone.listClients()
        assertEquals("""{"deviceLanguage":"ru","deviceTimezone":"America/Chicago"}""", server.takeRequest().url.queryParameter("input"))
        withPhone.stopCarryingDeviceDefaults()

        // What Android does not say is left out.
        val sparse = HcmApi(TrpcClient(server.url("/api/trpc").toString(), http) { "token-1" }) {
            DeviceFacts(screenWidthDp = null, screenHeightDp = null, fontScale = null, densityDpi = null, stableDensityDpi = null, fontWeightAdjustment = null, androidSdk = 26)
        }
        enqueue(settings)
        sparse.bootstrap(Language.RU, "America/Chicago")
        assertEquals("""{"deviceLanguage":"ru","deviceTimezone":"America/Chicago","device":{"androidSdk":26}}""", server.takeRequest().url.queryParameter("input"))

        // Facts that cannot be read cost the settings nothing: they are asked for without them.
        val broken = HcmApi(TrpcClient(server.url("/api/trpc").toString(), http) { "token-1" }) { throw LinkageError("no configuration") }
        enqueue(settings)
        assertEquals("s1", broken.bootstrap(Language.RU, "America/Chicago").id)
        assertEquals("""{"deviceLanguage":"ru","deviceTimezone":"America/Chicago"}""", server.takeRequest().url.queryParameter("input"))
    }

    /** A sign-in provider that gives [kept] as the token it keeps and [issued] when asked for a new one, and says which it was asked for. */
    private class Tokens(private val kept: String?, private val issued: () -> String?) {
        val asked = mutableListOf<String>()

        suspend fun token(fresh: Boolean): String? {
            asked += if (fresh) "fresh" else "kept"
            return if (fresh) issued() else kept
        }
    }

    private fun apiWith(tokens: Tokens) = HcmApi(TrpcClient(server.url("/api/trpc").toString(), http, tokenProvider = tokens::token))

    @Test
    fun `a signed-in request that gets no kept token goes out with a new one`() = runTest {
        // As when the app opens after a long pause: the provider fails to give the token it keeps.
        val tokens = Tokens(kept = null) { "token-2" }
        val api = HcmApi(TrpcClient(server.url("/api/trpc").toString(), http, emptyMap(), SignInTokens(account = { "user-a" }, provider = tokens::token), wake = null))

        enqueue("""{"result":{"data":[]}}""")

        assertTrue(api.listClients().isEmpty())
        assertEquals("Bearer token-2", server.takeRequest().headers["Authorization"])
        assertEquals(listOf("kept", "fresh"), tokens.asked)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `a request tells the server how it came by its token, and one with the kept token tells nothing`() = runTest {
        val noted = Regex("""kept=none;kept_ms=\d+;fresh=ok;fresh_ms=\d+""")
        val tokens = Tokens(kept = null) { "token-2" }
        val signedIn = HcmApi(TrpcClient(server.url("/api/trpc").toString(), http, emptyMap(), SignInTokens(account = { "user-a" }, provider = tokens::token), wake = null))

        enqueue("""{"result":{"data":[]}}""")
        signedIn.listClients()
        assertTrue(server.takeRequest().headers["X-App-Sign-In"].orEmpty().matches(noted))

        // A refusal: the request sent again says how long it waited for the new token.
        enqueue(REFUSED_SIGN_IN, code = 401)
        enqueue("""{"result":{"data":[]}}""")
        apiWith(Tokens(kept = "token-1") { "token-3" }).listClients()
        assertNull(server.takeRequest().headers["X-App-Sign-In"])
        assertTrue(server.takeRequest().headers["X-App-Sign-In"].orEmpty().matches(Regex("""retry_ms=\d+""")))

        enqueue("""{"result":{"data":[]}}""")
        api.listClients()
        assertNull(server.takeRequest().headers["X-App-Sign-In"])
    }

    @Test
    fun `a request refused for its sign-in is sent once more with a token the provider has just issued`() = runTest {
        // No token: these tokens know of nobody signed in (this constructor), so the request goes
        // out without one.
        val tokens = Tokens(kept = null) { "token-2" }

        enqueue(REFUSED_SIGN_IN, code = 401)
        enqueue("""{"result":{"data":{"id":"s1","language":"ru","timezone":"America/Chicago","salonAddress":"","onboardingCompletedAt":"2026-10-01T12:00:00.000Z"}}}""")

        val stylist = apiWith(tokens).bootstrap(Language.RU, "America/Chicago")
        val refused = server.takeRequest()
        val again = server.takeRequest()

        assertEquals("s1", stylist.id)
        assertTrue(stylist.onboardingComplete)
        assertNull(refused.headers["Authorization"])
        assertEquals("Bearer token-2", again.headers["Authorization"])
        assertEquals(refused.url, again.url)
        assertEquals(listOf("kept", "fresh"), tokens.asked)
        assertEquals(2, server.requestCount)

        // A token that has run out is refused like none at all.
        val expired = Tokens(kept = "token-1") { "token-3" }

        enqueue(REFUSED_SIGN_IN, code = 401)
        enqueue("""{"result":{"data":[]}}""")

        assertTrue(apiWith(expired).listClients().isEmpty())
        assertEquals("Bearer token-1", server.takeRequest().headers["Authorization"])
        assertEquals("Bearer token-3", server.takeRequest().headers["Authorization"])
    }

    @Test
    fun `a change refused for its sign-in is sent once more as it was, since the API made none of it`() = runTest {
        val tokens = Tokens(kept = null) { "token-2" }

        enqueue(REFUSED_SIGN_IN, code = 401)
        enqueue("""{"result":{"data":{}}}""")

        apiWith(tokens).deleteAppointment("a1")
        val refused = server.takeRequest()
        val again = server.takeRequest()

        assertEquals("POST", again.method)
        assertEquals("/api/trpc/appointment.delete", again.url.encodedPath)
        assertEquals(refused.body?.utf8(), again.body?.utf8())
        assertEquals("""{"id":"a1"}""", again.body?.utf8())
        assertEquals("Bearer token-2", again.headers["Authorization"])
    }

    @Test
    fun `a second refusal, or no new token, is the refusal the caller reports`() = runTest {
        suspend fun refusal(tokens: Tokens): ApiException =
            try {
                apiWith(tokens).deleteAppointment("a1")
                throw AssertionError("expected an ApiException")
            } catch (error: ApiException) {
                error
            }

        // Refused with the new token too: the session has ended, or the API cannot check it.
        enqueue(REFUSED_SIGN_IN, code = 401)
        enqueue(REFUSED_SIGN_IN, code = 401)
        assertTrue(refusal(Tokens(kept = "token-1") { "token-2" }).isUnauthorized)
        assertEquals(2, server.requestCount)

        // The provider issues none (signed out, or its servers did not answer), or fails to: nothing is sent again.
        val none = Tokens(kept = "token-1") { null }
        val failing = Tokens(kept = "token-1") { throw ApiException("The sign-in provider dropped the token request.", code = "TOKEN_REQUEST_DROPPED") }

        listOf(none, failing).forEach { tokens ->
            enqueue(REFUSED_SIGN_IN, code = 401)
            assertTrue(refusal(tokens).isUnauthorized)
            assertEquals(listOf("kept", "fresh"), tokens.asked)
        }
        assertEquals(4, server.requestCount)
    }

    @Test
    fun `only a refused sign-in is sent again`() = runTest {
        val tokens = Tokens(kept = "token-1") { "token-2" }

        enqueue("""{"error":{"message":"Appointment not found.","code":-32004,"data":{"code":"NOT_FOUND","httpStatus":404}}}""", code = 404)
        try {
            apiWith(tokens).deleteAppointment("a1")
            fail("expected ApiException")
        } catch (error: ApiException) {
            assertTrue(error.isNotFound)
        }

        assertEquals(1, server.requestCount)
        assertEquals(listOf("kept"), tokens.asked)
    }

    @Test
    fun `requests refused at the same moment share one new token`() = runTest {
        // As when the app comes back to the front and reloads its lists at once, with no token at first.
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.headers["Authorization"] == null) {
                    MockResponse.Builder().code(401).body(REFUSED_SIGN_IN).build()
                } else {
                    MockResponse.Builder().body("""{"result":{"data":[]}}""").build()
                }
        }
        val allRefused = CompletableDeferred<Unit>()
        var issued = 0
        val client = HcmApi(
            TrpcClient(server.url("/api/trpc").toString(), http) { fresh ->
                if (fresh) {
                    // Issued once every request has reached the server, so that all of them wait for it.
                    allRefused.await()
                    issued++
                    "token-$issued"
                } else {
                    null
                }
            },
        )

        val lists = List(5) { async(Dispatchers.IO) { client.listClients() } }
        repeat(5) { assertNull(server.takeRequest(5, TimeUnit.SECONDS)!!.headers["Authorization"]) }
        allRefused.complete(Unit)

        assertTrue(lists.awaitAll().all { it.isEmpty() })
        assertEquals(1, issued)
        repeat(5) { assertEquals("Bearer token-1", server.takeRequest(5, TimeUnit.SECONDS)!!.headers["Authorization"]) }
        assertEquals(10, server.requestCount)
    }

    @Test
    fun `a call that is cancelled while it waits for a new token ends there`() = runTest {
        val asked = CompletableDeferred<Unit>()
        val client = HcmApi(
            TrpcClient(server.url("/api/trpc").toString(), http) { fresh ->
                if (fresh) {
                    asked.complete(Unit)
                    awaitCancellation()
                }
                null
            },
        )

        enqueue(REFUSED_SIGN_IN, code = 401)
        val call = launch(Dispatchers.IO) { client.deleteAppointment("a1") }
        asked.await()
        call.cancelAndJoin()

        assertTrue(call.isCancelled)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `a change sent again whose reply is lost has an unknown outcome`() = runTest {
        enqueue(REFUSED_SIGN_IN, code = 401)
        enqueueNoReply()

        try {
            HcmApi(TrpcClient(server.url("/api/trpc").toString(), http.newBuilder().readTimeout(300, TimeUnit.MILLISECONDS).build()) { fresh -> if (fresh) "token-2" else null })
                .deleteAppointment("a1")
            fail("expected an ApiException")
        } catch (error: ApiException) {
            assertTrue(error.outcomeUnknown)
        }
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `an upload refused for its sign-in is asked for once more with a new token`() = runTest {
        val tokens = Tokens(kept = null) { "token-2" }
        val uploads = UploadThingClient(server.url("/api/uploadthing").toString(), http, tokens::token)

        enqueue("""{"message":"Authentication required."}""", code = 403)
        enqueue("""[{"url":"${server.url("/ingest/key-1")}","key":"key-1"}]""")
        server.enqueue(MockResponse.Builder().code(200).build())
        enqueue("""{"ufsUrl":"https://ufs/key-1","serverData":null}""")

        val uploaded = uploads.upload("appointmentPhoto", buildJsonObject {}, "photo.jpg", "image/jpeg", ByteArray(1))
        val refused = server.takeRequest()
        val again = server.takeRequest()

        assertEquals("key-1", uploaded.key)
        assertNull(refused.headers["Authorization"])
        assertEquals("POST", again.method)
        assertEquals("Bearer token-2", again.headers["Authorization"])
        assertEquals(refused.body?.utf8(), again.body?.utf8())
        assertEquals(listOf("kept", "fresh"), tokens.asked)
        // Only the start goes to our server with the token; the file goes to the address it handed out.
        assertEquals("HEAD", server.takeRequest().method)
        assertNull(server.takeRequest().headers["Authorization"])
    }

    @Test
    fun `an upload start is asked for again only after a refused sign-in, and only once`() = runTest {
        val uploads = UploadThingClient(server.url("/api/uploadthing").toString(), http) { fresh -> if (fresh) "token-2" else "token-1" }

        suspend fun refusal(): ApiException =
            try {
                uploads.upload("appointmentPhoto", buildJsonObject {}, "photo.jpg", "image/jpeg", ByteArray(1))
                throw AssertionError("expected an ApiException")
            } catch (error: ApiException) {
                error
            }

        // The Appointment was deleted: a new token would change nothing.
        enqueue("""{"message":"Appointment not found."}""", code = 404)
        assertTrue(refusal().isNotFound)
        assertEquals(1, server.requestCount)

        // The session has ended: refused with the new token too, and that refusal stands.
        enqueue("""{"message":"Authentication required."}""", code = 403)
        enqueue("""{"message":"Authentication required."}""", code = 403)
        assertTrue(refusal().isUnauthorized)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `mutations post the input and omit optional fields`() = runTest {
        enqueue("""{"result":{"data":{}}}""")

        api.addService("a1", "c1", menuItemId = "m1", name = null, priceCents = null, note = " ", requestKey = KEY)
        val request = server.takeRequest()

        assertEquals("POST", request.method)
        assertEquals("/api/trpc/appointment.addService", request.url.encodedPath)
        assertEquals("""{"appointmentId":"a1","clientId":"c1","menuItemId":"m1","requestKey":"$KEY"}""", request.body?.utf8())
    }

    @Test
    fun `whatever creates something names its key, so that a second try creates nothing more`() = runTest {
        // A4: a try whose reply never came is sent again under the same key, and the server answers with what the first one created.
        val client = """{"result":{"data":{"id":"c1","name":"Lost Carl","language":"en","phone":"5550123","updatedAt":"2026-10-10T18:31:00.000Z"}}}"""
        val appointment = """{"id":"a1","primaryClientId":"c1","primaryClientName":"Lost Carl","startsAt":"2026-10-10T18:31:00.000Z","status":"scheduled","locationType":"inSalon"}"""
        val startsAt = Instant.parse("2026-10-10T18:31:00Z")

        suspend fun sent(reply: String, request: suspend () -> Unit): String {
            enqueue(reply)
            request()
            return server.takeRequest().body?.utf8().orEmpty()
        }

        // Twice, as after a lost reply: both name the same creation.
        repeat(2) {
            assertEquals(
                """{"name":"Lost Carl","language":"en","phone":"5550123","email":"","address":"","note":"","referredById":null,"requestKey":"$KEY","source":"contact_list_import"}""",
                sent(client) { api.saveClient(null, "Lost Carl", Language.EN, "5550123", "", "", "", loadedUpdatedAt = null, requestKey = KEY, source = ClientSaveSource.CONTACT_LIST_IMPORT) },
            )
        }
        assertEquals(
            """{"name":"Lost Svc","defaultPriceCents":1200,"group":"","travelFee":false,"requestKey":"$KEY"}""",
            sent("""{"result":{"data":{"id":"m1","name":"Lost Svc","defaultPriceCents":1200}}}""") { api.saveServiceMenuItem(null, MenuItemValues("Lost Svc", 1200, ""), KEY) },
        )
        assertEquals(
            """{"additionalClientIds":[],"inlineClientName":"Lost Dana","startsAt":"2026-10-10T18:31:00Z","locationType":"inSalon","requestKey":"$KEY"}""",
            sent("""{"result":{"data":{"appointment":$appointment,"conflicts":[]}}}""") {
                api.createAppointment(null, emptyList(), "Lost Dana", startsAt, null, LocationType.IN_SALON, null, KEY)
            },
        )
        assertEquals(
            """{"appointmentId":"a1","clientId":"c1","name":"Lost Svc","priceCents":1200,"requestKey":"$KEY"}""",
            sent("""{"result":{"data":{}}}""") { api.addService("a1", "c1", null, "Lost Svc", 1200, null, KEY) },
        )
        // Several picks from the menu are one creation, in the order they were picked.
        assertEquals(
            """{"appointmentId":"a1","clientId":"c1","menuItemIds":["m2","m1","m2"],"requestKey":"$KEY"}""",
            sent("""{"result":{"data":{}}}""") { api.addMenuServices("a1", "c1", listOf("m2", "m1", "m2"), KEY) },
        )
        // Picks for several Clients are one creation too, Client after Client; picks for one go in the shape the API always took.
        assertEquals(
            """{"appointmentId":"a1","clients":[{"clientId":"c2","menuItemIds":["m1"]},{"clientId":"c1","menuItemIds":["m2","m1"]}],"requestKey":"$KEY"}""",
            sent("""{"result":{"data":{}}}""") { api.addMenuServices("a1", listOf("c2" to listOf("m1"), "c1" to listOf("m2", "m1")), KEY) },
        )
        assertEquals(
            """{"appointmentId":"a1","clientId":"c2","menuItemIds":["m1"],"requestKey":"$KEY"}""",
            sent("""{"result":{"data":{}}}""") { api.addMenuServices("a1", listOf("c2" to listOf("m1")), KEY) },
        )
        assertEquals(
            """{"appointmentServiceId":"sv1","formula":"7N lost","requestKey":"$KEY"}""",
            sent("""{"result":{"data":{}}}""") { api.addColorFormula("sv1", "7N lost", "", KEY) },
        )

        // An edit creates nothing: the key of the form it is sent from is not a part of it.
        assertEquals(
            """{"id":"m1","name":"Cut","defaultPriceCents":1200,"group":"Cuts","travelFee":false}""",
            sent("""{"result":{"data":{"id":"m1","name":"Cut","defaultPriceCents":1200}}}""") { api.saveServiceMenuItem("m1", MenuItemValues("Cut", 1200, "Cuts"), KEY) },
        )
    }

    @Test
    fun `a stored photo is recorded with its size when the app knows it, and without one otherwise`() = runTest {
        suspend fun sent(stored: StoredFile): String {
            enqueue("""{"result":{"data":{}}}""")
            api.addStoredPhoto("a1", "c1", PhotoCategory.AFTER, stored, requestKey = KEY)
            return server.takeRequest().body?.utf8().orEmpty()
        }
        val file = StoredFile("key-1", "https://files.example/1", "https://files.example/1")

        assertEquals(
            """{"appointmentId":"a1","clientId":"c1","category":"after","status":"stored","fileKey":"key-1","url":"https://files.example/1",""" +
                """"thumbnailUrl":"https://files.example/1","width":1536,"height":2048,"requestKey":"$KEY"}""",
            sent(file.copy(width = 1536, height = 2048)),
        )
        // A photo whose upload was recorded on the device before the app read sizes: as before.
        assertEquals(
            """{"appointmentId":"a1","clientId":"c1","category":"after","status":"stored","fileKey":"key-1","url":"https://files.example/1",""" +
                """"thumbnailUrl":"https://files.example/1","requestKey":"$KEY"}""",
            sent(file),
        )
    }

    @Test
    fun `a save names the version its form was loaded from`() = runTest {
        // A15, L67: the server refuses a save from a form that is older than the record instead of putting old values back.
        val loaded = "2026-10-10T18:31:00.123Z"
        val client = """{"result":{"data":{"id":"c1","name":"Two Tina","language":"en","phone":"5550999","note":"old note app-note","updatedAt":"2026-10-10T18:32:00.456Z"}}}"""
        val stylist = """{"result":{"data":{"id":"s1","language":"ru","timezone":"Asia/Tokyo","salonAddress":"9 Other Road","onboardingCompletedAt":"2026-10-01T00:00:00.000Z","updatedAt":"2026-10-10T18:33:00.789Z"}}}"""
        enqueue(client)
        enqueue(stylist)
        enqueue(stylist)

        val savedClient = api.saveClient("c1", "Two Tina", Language.EN, "5550999", "", "", "old note app-note", loadedUpdatedAt = loaded, requestKey = KEY, referredById = "c9", source = ClientSaveSource.FORM)
        val savedSettings = api.saveSettings(Language.RU, "Asia/Tokyo", "9 Other Road", loadedUpdatedAt = loaded)
        api.saveSettings(Language.RU, "Asia/Tokyo", "9 Other Road", loadedUpdatedAt = null)

        // The version, and not the key: the Client exists.
        assertEquals(
            """{"id":"c1","name":"Two Tina","language":"en","phone":"5550999","email":"","address":"","note":"old note app-note","referredById":"c9","expectedUpdatedAt":"$loaded","source":"form"}""",
            server.takeRequest().body?.utf8(),
        )
        assertEquals(
            """{"language":"ru","timezone":"Asia/Tokyo","salonAddress":"9 Other Road","expectedUpdatedAt":"$loaded"}""",
            server.takeRequest().body?.utf8(),
        )
        // From a server that states no version the last save wins, as before.
        assertEquals("""{"language":"ru","timezone":"Asia/Tokyo","salonAddress":"9 Other Road"}""", server.takeRequest().body?.utf8())
        // The reply states the version the next save from the same screen names.
        assertEquals("2026-10-10T18:32:00.456Z", savedClient.updatedAt)
        assertEquals("2026-10-10T18:33:00.789Z", savedSettings.updatedAt)
    }

    @Test
    fun `a save says where it comes from, and which details hold what a contact put there`() = runTest {
        val client = """{"result":{"data":{"id":"c1","name":"Two Tina","language":"en","phone":"5550999","updatedAt":"2026-10-10T18:32:00.456Z"}}}"""
        enqueue(client)
        enqueue(client)

        api.saveClient(null, "Two Tina", Language.EN, "5550999", "", "1 Main St", "", loadedUpdatedAt = null, requestKey = KEY, source = ClientSaveSource.FORM_PICKED, contactFields = listOf(ContactField.PHONE, ContactField.ADDRESS))
        api.saveClient("c1", "Two Tina", Language.EN, "5550999", "", "", "", loadedUpdatedAt = "2026-10-10T18:32:00.456Z", requestKey = KEY, source = ClientSaveSource.FORM_SHARED, contactFields = emptyList())

        assertEquals(
            """{"name":"Two Tina","language":"en","phone":"5550999","email":"","address":"1 Main St","note":"","referredById":null,"requestKey":"$KEY","source":"form_picked","contactFields":["phone","address"]}""",
            server.takeRequest().body?.utf8(),
        )
        // A shared contact all of whose details were changed afterwards: an empty list, not none.
        assertEquals(
            """{"id":"c1","name":"Two Tina","language":"en","phone":"5550999","email":"","address":"","note":"","referredById":null,"expectedUpdatedAt":"2026-10-10T18:32:00.456Z","source":"form_shared","contactFields":[]}""",
            server.takeRequest().body?.utf8(),
        )
    }

    @Test
    fun `the conflicts the api answers with are told apart by their words`() = runTest {
        fun conflict(message: String) = """{"error":{"message":"$message","code":-32009,"data":{"code":"CONFLICT","httpStatus":409}}}"""

        suspend fun refused(message: String): ApiException {
            enqueue(conflict(message), code = 409)

            return try {
                api.saveClient(null, "Lost Carl", Language.EN, "5550123", "", "", "", loadedUpdatedAt = null, requestKey = KEY, source = ClientSaveSource.FORM)
                throw AssertionError("expected a refused save")
            } catch (error: ApiException) {
                error
            }
        }

        // A15, L67: saved elsewhere since the form was filled. The record is loaded again for the form to take in.
        val changed = refused("This record was changed since it was loaded.")
        assertTrue(changed.isChangedElsewhere)
        assertFalse(changed.isMadeWithOtherValues)
        assertTrue(changed.screenOutOfDate)
        assertEquals(R.string.error_changed_elsewhere, changed.messageRes())

        // A4: the first try was saved, and the form was changed before the second. What was saved is loaded.
        val made = refused("This request was already carried out with other values.")
        assertTrue(made.isMadeWithOtherValues)
        assertFalse(made.isChangedElsewhere)
        assertTrue(made.screenOutOfDate)
        assertEquals(R.string.error_already_saved_as_before, made.messageRes())

        // A uniqueness rule of the database is neither, and nothing on the screen is out of date.
        val exists = refused("This record already exists.")
        assertFalse(exists.isChangedElsewhere || exists.isMadeWithOtherValues || exists.screenOutOfDate)
    }

    @Test
    fun `an Appointment whose totals are more than an Int holds is still read`() = runTest {
        // H7: two Services at the largest price the old app could save. Read as Int, this reply failed to decode and no list loaded.
        enqueue(
            """{"result":{"data":[{"id":"a1","primaryClientId":"c1","primaryClientName":"Typo Client","participants":[{"clientId":"c1","name":"Typo Client","isPrimary":true,"subtotalCents":4294967294}],"services":[{"id":"s1","clientId":"c1","name":"Max One","priceCents":2147483647},{"id":"s2","clientId":"c1","name":"Max Two","priceCents":2147483647}],"serviceTotalCents":4294967294,"finalTotalCents":4294967294,"finalTotalCentsOverride":null,"startsAt":"2026-10-09T15:00:00.000Z","status":"scheduled","locationType":"inSalon"}]}}""",
        )

        val appointment = api.homeAppointments(Instant.parse("2026-10-09T05:00:00Z"), Instant.parse("2026-10-10T05:00:00Z")).single()

        assertEquals(4294967294, appointment.serviceTotalCents)
        assertEquals(4294967294, appointment.finalTotalCents)
        assertEquals(4294967294, appointment.participants.single().subtotalCents)
        assertEquals(listOf(2147483647L, 2147483647L), appointment.services.map { it.priceCents })
    }

    @Test
    fun `an amount is sent as whole cents`() = runTest {
        enqueue("""{"result":{"data":{}}}""")

        api.updateAppointmentFinalTotal("a1", overrideCents = 999999999)

        assertEquals("""{"id":"a1","finalTotalCentsOverride":999999999}""", server.takeRequest().body?.utf8())
    }

    @Test
    fun `clearing the final total override sends an explicit null`() = runTest {
        enqueue("""{"result":{"data":{}}}""")

        api.updateAppointmentFinalTotal("a1", overrideCents = null)

        assertEquals("""{"id":"a1","finalTotalCentsOverride":null}""", server.takeRequest().body?.utf8())
    }

    @Test
    fun `a tip is sent alone, and no tip as an explicit null`() = runTest {
        enqueue("""{"result":{"data":{}}}""")
        enqueue("""{"result":{"data":{}}}""")

        api.updateAppointmentTip("a1", tipCents = 1500)
        api.updateAppointmentTip("a1", tipCents = null)

        assertEquals("""{"id":"a1","tipCents":1500}""", server.takeRequest().body?.utf8())
        assertEquals("""{"id":"a1","tipCents":null}""", server.takeRequest().body?.utf8())
    }

    @Test
    fun `a custom total moved into the tip is one save of both`() = runTest {
        enqueue("""{"result":{"data":{}}}""")

        api.updateAppointmentTotalAndTip("a1", overrideCents = null, tipCents = 1500)

        assertEquals("""{"id":"a1","finalTotalCentsOverride":null,"tipCents":1500}""", server.takeRequest().body?.utf8())
    }

    @Test
    fun `the tip is read, and is none from a server that does not know tips`() = runTest {
        val appointment = """{"id":"a1","primaryClientId":"c1","primaryClientName":"Света","serviceTotalCents":8500,"finalTotalCents":8500,"startsAt":"2026-10-16T23:00:00.000Z","status":"completed","locationType":"inSalon""""
        enqueue("""{"result":{"data":[$appointment,"tipCents":1500},$appointment,"tipCents":null},$appointment}]}}""")

        val tips = api.homeAppointments(Instant.parse("2026-10-16T05:00:00Z"), Instant.parse("2026-10-17T05:00:00Z")).map { it.tipCents }

        assertEquals(listOf(1500L, null, null), tips)
    }

    @Test
    fun `a history entry reads its custom total, also 0, and none from a server that does not send it`() = runTest {
        val entry = """{"id":"a1","primaryClientName":"Света","startsAt":"2026-10-16T23:00:00.000Z","status":"completed""""
        enqueue("""{"result":{"data":[$entry,"finalTotalCentsOverride":19000},$entry,"finalTotalCentsOverride":0},$entry,"finalTotalCentsOverride":null},$entry}]}}""")

        val totals = api.clientAppointmentHistory("c1").map { it.finalTotalCentsOverride }

        assertEquals(listOf(19000L, 0L, null, null), totals)
    }

    // --- Edit Appointment and the overlap warning ---

    private val updated =
        """{"id":"a1","primaryClientId":"c1","primaryClientName":"Alice Home","participants":[],"services":[],"photos":[],"startsAt":"2026-10-21T20:00:00.000Z","endsAt":null,"status":"scheduled","locationType":"atHome","locationAddress":"9 Lamar Blvd, Austin","customLocationAddress":"","mapUrl":"https://www.google.com/maps/search/?api=1&query=9%20Lamar%20Blvd%2C%20Austin","conflicts":[{"id":"a2","primaryClientId":"c2","primaryClientName":"Bob Noaddress","participants":[{"clientId":"c2","name":"Bob Noaddress","isPrimary":true}],"startsAt":"2026-10-21T20:00:00.000Z","endsAt":null,"status":"scheduled","locationType":"inSalon"}]}"""

    @Test
    fun `an edit sends the new start with the end, an end that was cleared as null, and the place`() = runTest {
        enqueue("""{"result":{"data":$updated}}""")
        enqueue("""{"result":{"data":$updated}}""")

        api.updateAppointmentTimeAndPlace(
            "a1",
            startsAt = Instant.parse("2026-10-21T20:00:00Z"),
            endsAt = Instant.parse("2026-10-21T21:30:00Z"),
            locationType = LocationType.AT_HOME,
            customLocationAddress = "1 Lost Lane",
        )
        api.updateAppointmentTimeAndPlace("a1", startsAt = Instant.parse("2026-10-21T20:00:00Z"), endsAt = null, locationType = LocationType.IN_SALON, customLocationAddress = "")

        assertEquals(
            """{"id":"a1","startsAt":"2026-10-21T20:00:00Z","endsAt":"2026-10-21T21:30:00Z","locationType":"atHome","customLocationAddress":"1 Lost Lane"}""",
            server.takeRequest().body?.utf8(),
        )
        // In the salon there is no address to send: the server takes the salon's.
        assertEquals("""{"id":"a1","startsAt":"2026-10-21T20:00:00Z","endsAt":null,"locationType":"inSalon"}""", server.takeRequest().body?.utf8())
    }

    @Test
    fun `an address typed at home goes to the primary Client only when the Stylist asks, and only with the address`() = runTest {
        repeat(3) { enqueue("""{"result":{"data":$updated}}""") }
        enqueue("""{"result":{"data":{"appointment":$updated,"conflicts":[]}}}""")

        api.updateAppointmentTimeAndPlace("a1", null, null, LocationType.AT_HOME, "1 Lost Lane", saveAddressToClient = true)
        api.updateAppointmentTimeAndPlace("a1", null, null, LocationType.AT_HOME, "", saveAddressToClient = true)
        api.updateAppointmentTimeAndPlace("a1", null, null, LocationType.AT_HOME, "1 Lost Lane")
        api.createAppointment("c1", emptyList(), null, Instant.parse("2026-10-21T20:00:00Z"), null, LocationType.AT_HOME, "1 Lost Lane", "k1", saveAddressToClient = true)

        assertEquals("""{"id":"a1","locationType":"atHome","customLocationAddress":"1 Lost Lane","saveAddressToClient":true}""", server.takeRequest().body?.utf8())
        // At the primary Client's address there is nothing to save, and the server, older or not, is told nothing new.
        assertEquals("""{"id":"a1","locationType":"atHome","customLocationAddress":""}""", server.takeRequest().body?.utf8())
        assertEquals("""{"id":"a1","locationType":"atHome","customLocationAddress":"1 Lost Lane"}""", server.takeRequest().body?.utf8())
        assertEquals(
            """{"primaryClientId":"c1","additionalClientIds":[],"startsAt":"2026-10-21T20:00:00Z","locationType":"atHome","customLocationAddress":"1 Lost Lane","saveAddressToClient":true,"requestKey":"k1"}""",
            server.takeRequest().body?.utf8(),
        )
    }

    @Test
    fun `a creation's answer brings the Client it made as the list states them, and an older server's none`() = runTest {
        val appointment = """{"id":"a1","primaryClientId":"c9","primaryClientName":"Walk-in","startsAt":"2026-10-10T18:31:00.000Z","status":"scheduled","locationType":"inSalon"}"""
        val made =
            """{"id":"c9","stylistId":"s1","name":"Walk-in","language":"en","phone":"","email":"","address":"","note":"","referredById":null,"referredByName":null,""" +
                """"familyId":null,"familyRole":"","createdAt":"2026-10-10T18:31:00.000Z","updatedAt":"2026-10-10T18:31:00.000Z","activeProfileShare":null,"distinctFromIds":[]}"""
        val startsAt = Instant.parse("2026-10-10T18:31:00Z")

        enqueue("""{"result":{"data":{"appointment":$appointment,"conflicts":[],"travelFee":{"added":[],"removed":[]},"client":$made}}}""")
        enqueue("""{"result":{"data":{"appointment":$appointment,"conflicts":[],"travelFee":{"added":[],"removed":[]},"client":null}}}""")
        enqueue("""{"result":{"data":{"appointment":$appointment,"conflicts":[]}}}""")

        val inline = api.createAppointment(null, emptyList(), "Walk-in", startsAt, null, LocationType.IN_SALON, null, "k1").client
        val picked = api.createAppointment("c1", emptyList(), null, startsAt, null, LocationType.IN_SALON, null, "k2").client
        val older = api.createAppointment(null, emptyList(), "Walk-in", startsAt, null, LocationType.IN_SALON, null, "k3").client

        assertEquals(ClientProfile(id = "c9", name = "Walk-in", language = Language.EN, updatedAt = "2026-10-10T18:31:00.000Z", distinctFromIds = emptyList()), inline)
        assertNull(picked)
        assertNull(older)
    }

    @Test
    fun `a new Appointment says where its form was opened from, and one without it says nothing`() = runTest {
        val appointment = """{"id":"a1","primaryClientId":"c1","primaryClientName":"Anna","startsAt":"2026-10-10T18:31:00.000Z","status":"scheduled","locationType":"inSalon"}"""
        val startsAt = Instant.parse("2026-10-10T18:31:00Z")
        repeat(2) { enqueue("""{"result":{"data":{"appointment":$appointment,"conflicts":[]}}}""") }

        api.createAppointment("c1", emptyList(), null, startsAt, null, LocationType.IN_SALON, null, "k1", source = AppointmentCreateSource.CLIENT_PROFILE_AGAIN)
        api.createAppointment("c1", emptyList(), null, startsAt, null, LocationType.IN_SALON, null, "k2")

        assertEquals(
            """{"primaryClientId":"c1","additionalClientIds":[],"startsAt":"2026-10-10T18:31:00Z","locationType":"inSalon","requestKey":"k1","source":"client_profile_again"}""",
            server.takeRequest().body?.utf8(),
        )
        assertEquals(
            """{"primaryClientId":"c1","additionalClientIds":[],"startsAt":"2026-10-10T18:31:00Z","locationType":"inSalon","requestKey":"k2"}""",
            server.takeRequest().body?.utf8(),
        )
    }

    @Test
    fun `an edit's answer brings the Client it gave the address to as the list states them, and an older server's none`() = runTest {
        val given =
            """{"id":"c1","stylistId":"s1","name":"Anna","language":"en","phone":"","email":"","address":"1 Lost Lane","note":"","referredById":null,"referredByName":null,""" +
                """"familyId":null,"familyRole":"","createdAt":"2026-10-10T18:31:00.000Z","updatedAt":"2026-10-21T20:00:00.000Z","activeProfileShare":null,"distinctFromIds":[]}"""
        enqueue("""{"result":{"data":${updated.dropLast(1)},"savedClient":$given}}}""")
        enqueue("""{"result":{"data":${updated.dropLast(1)},"savedClient":null}}}""")
        enqueue("""{"result":{"data":$updated}}""")

        val saved = api.updateAppointmentTimeAndPlace("a1", null, null, LocationType.AT_HOME, "1 Lost Lane", saveAddressToClient = true).savedClient
        val kept = api.updateAppointmentTimeAndPlace("a1", null, null, LocationType.AT_HOME, "1 Lost Lane", saveAddressToClient = true).savedClient
        val older = api.updateAppointmentTimeAndPlace("a1", null, null, LocationType.AT_HOME, "1 Lost Lane", saveAddressToClient = true).savedClient

        assertEquals(
            ClientProfile(id = "c1", name = "Anna", language = Language.EN, address = "1 Lost Lane", updatedAt = "2026-10-21T20:00:00.000Z", distinctFromIds = emptyList()),
            saved,
        )
        assertNull(kept)
        assertNull(older)
    }

    @Test
    fun `an edit of the place alone sends no times, and at home an empty address for the primary Client's`() = runTest {
        enqueue("""{"result":{"data":$updated}}""")

        val saved = api.updateAppointmentTimeAndPlace("a1", startsAt = null, endsAt = null, locationType = LocationType.AT_HOME, customLocationAddress = "")

        assertEquals("""{"id":"a1","locationType":"atHome","customLocationAddress":""}""", server.takeRequest().body?.utf8())
        // The reply states where the Appointment is now: at the address of its primary Client.
        assertEquals("2026-10-21T20:00:00.000Z", saved.startsAt)
        assertNull(saved.endsAt)
        assertEquals(LocationType.AT_HOME, saved.locationType)
        assertEquals("9 Lamar Blvd, Austin", saved.locationAddress)
        assertEquals("", saved.customLocationAddress)
        assertEquals("https://www.google.com/maps/search/?api=1&query=9%20Lamar%20Blvd%2C%20Austin", saved.mapUrl)
    }

    @Test
    fun `the reply to a change of place says what the Travel Fee added or removed, and an older server says nothing`() = runTest {
        val fee = """{"id":"sv9","appointmentId":"a1","clientId":"c1","menuItemId":"m9","name":"Выезд на дом","priceCents":2000,"note":"","createdAt":"2026-10-21T20:00:00.000Z"}"""
        enqueue("""{"result":{"data":${updated.dropLast(1)},"travelFee":{"added":[$fee],"removed":[]}}}}""")
        enqueue("""{"result":{"data":${updated.dropLast(1)},"travelFee":{"added":[],"removed":[$fee]}}}}""")
        enqueue("""{"result":{"data":$updated}}""")

        val added = api.updateAppointmentTimeAndPlace("a1", startsAt = null, endsAt = null, locationType = LocationType.AT_HOME, customLocationAddress = "").travelFee
        val removed = api.updateAppointmentTimeAndPlace("a1", startsAt = null, endsAt = null, locationType = LocationType.IN_SALON, customLocationAddress = "").travelFee
        val older = api.updateAppointmentTimeAndPlace("a1", startsAt = null, endsAt = null, locationType = LocationType.AT_HOME, customLocationAddress = "").travelFee

        val service = AppointmentService(id = "sv9", clientId = "c1", menuItemId = "m9", name = "Выезд на дом", priceCents = 2000)
        assertEquals(TravelFeeChange(added = listOf(service)), added)
        assertEquals(TravelFeeChange(removed = listOf(service)), removed)
        assertEquals(TravelFeeChange(), older)
    }

    @Test
    fun `an edit of the times alone sends no place, so the Appointment keeps the address it has`() = runTest {
        enqueue("""{"result":{"data":$updated}}""")
        enqueue("""{"result":{"data":$updated}}""")

        // An at-home Appointment with an outcome whose time is corrected: an empty address would be answered with the address its Client has today.
        api.updateAppointmentTimeAndPlace("a1", startsAt = Instant.parse("2026-10-21T20:00:00Z"), endsAt = null, locationType = null, customLocationAddress = "")
        // Nothing was changed at all.
        api.updateAppointmentTimeAndPlace("a1", startsAt = null, endsAt = null, locationType = null, customLocationAddress = "1 Lost Lane")

        assertEquals("""{"id":"a1","startsAt":"2026-10-21T20:00:00Z","endsAt":null}""", server.takeRequest().body?.utf8())
        assertEquals("""{"id":"a1"}""", server.takeRequest().body?.utf8())
    }

    @Test
    fun `the reply to a status change names the Appointments the time is taken by`() = runTest {
        enqueue("""{"result":{"data":$updated}}""")
        // A server from before the overlap warning of updates: no warning, and no failed save.
        enqueue("""{"result":{"data":{"id":"a1","startsAt":"2026-10-21T20:00:00.000Z","status":"canceled","locationType":"inSalon"}}}""")

        val scheduled = api.updateAppointmentStatus("a1", AppointmentStatus.SCHEDULED)
        val canceled = api.updateAppointmentStatus("a1", AppointmentStatus.CANCELED)

        assertEquals("""{"id":"a1","status":"scheduled"}""", server.takeRequest().body?.utf8())
        assertEquals(listOf("a2"), scheduled.conflicts.map { it.id })
        assertEquals("Bob Noaddress", scheduled.conflicts.single().participants.single().name)
        assertEquals("2026-10-21T20:00:00.000Z", scheduled.conflicts.single().startsAt)
        assertTrue(canceled.conflicts.isEmpty())
    }

    @Test
    fun `one Appointment is asked for by its id alone, so it is found wherever it was moved to`() = runTest {
        enqueue("""{"result":{"data":$updated}}""")

        val found = api.findAppointment("a1")
        val request = server.takeRequest()

        assertEquals("/api/trpc/appointment.get", request.url.encodedPath)
        assertEquals("""{"id":"a1"}""", request.url.queryParameter("input"))
        assertEquals("2026-10-21T20:00:00.000Z", found?.startsAt)
        assertEquals("9 Lamar Blvd, Austin", found?.locationAddress)
    }

    @Test
    fun `an Appointment is gone only when the api says so`() = runTest {
        enqueue("""{"error":{"message":"Appointment not found.","code":-32004,"data":{"code":"NOT_FOUND","httpStatus":404}}}""", code = 404)
        // A server from before the procedure existed. Taken for "gone", every Appointment would show as not found.
        enqueue("""{"error":{"message":"No procedure found on path \"appointment.get\"","code":-32004,"data":{"code":"NOT_FOUND","httpStatus":404}}}""", code = 404)

        assertNull(api.findAppointment("a1"))
        try {
            api.findAppointment("a1")
            fail("expected a failed request")
        } catch (error: ApiException) {
            assertTrue(error.isNotFound)
        }
    }

    @Test
    fun `Appointments and their Clients are in the order the server lists them`() = runTest {
        // C15, C1: the server keeps one order for Appointments that start together and lists the primary Client
        // first, then the others as they were added. The app shows that order as it is.
        fun appointment(id: String, vararg clients: String) =
            """{"id":"$id","primaryClientId":"${clients.first()}","primaryClientName":"${clients.first()}","participants":[""" +
                clients.mapIndexed { index, client -> """{"clientId":"$client","name":"$client","isPrimary":${index == 0}}""" }.joinToString(",") +
                """],"startsAt":"2026-10-09T23:33:00.000Z","status":"scheduled","locationType":"inSalon"}"""
        enqueue("""{"result":{"data":[${appointment("tia", "Tia")},${appointment("tom", "Dana", "Cara", "Bob", "Anna")},${appointment("ada", "Ada")}]}}""")

        val day = api.listAppointments(Instant.parse("2026-10-09T05:00:00Z"), Instant.parse("2026-10-10T05:00:00Z"))

        assertEquals(listOf("tia", "tom", "ada"), day.map { it.id })
        assertEquals(listOf("Dana", "Cara", "Bob", "Anna"), day[1].participants.map { it.name })
        assertTrue(day[1].participants.first().isPrimary)
    }

    @Test
    fun `Services and their Color Formulas are in the order the server lists them`() = runTest {
        // L21: the server keeps the order they were added in, also for copies and after an edit. The app shows it as it is.
        enqueue(
            """{"result":{"data":{"id":"a1","primaryClientId":"c1","primaryClientName":"Anna Avery","services":[""" +
                """{"id":"s2","clientId":"c1","name":"Gloss","priceCents":6499,"colorFormulas":[{"id":"f9","formula":"6N + 7N 1:1 EDIT","placement":"Roots"},{"id":"f1","formula":"Toner 9V","placement":""}]},""" +
                """{"id":"s1","clientId":"c1","name":"Cut","priceCents":4000}""" +
                """],"startsAt":"2026-10-10T10:57:00.000Z","status":"scheduled","locationType":"inSalon"}}}""",
        )

        val appointment = api.findAppointment("a1")!!

        assertEquals(listOf("Gloss", "Cut"), appointment.services.map { it.name })
        assertEquals(listOf("6N + 7N 1:1 EDIT", "Toner 9V"), appointment.services.first().colorFormulas.map { it.formula })
    }

    @Test
    fun `an edit of a Service sends its name, price and note together, and an emptied note as empty`() = runTest {
        // M22. Left out, the note would be cleared as well, but all three are what the form shows.
        enqueue("""{"result":{"data":{}}}""")
        enqueue("""{"result":{"data":{}}}""")

        api.updateService("s1", name = "Fix Me Again", priceCents = 1_250, note = "new note")
        api.updateService("s1", name = "Fix Me Again", priceCents = 0, note = "")
        val edited = server.takeRequest()
        val cleared = server.takeRequest()

        assertEquals("POST", edited.method)
        assertEquals("/api/trpc/appointment.updateService", edited.url.encodedPath)
        assertEquals("""{"id":"s1","name":"Fix Me Again","priceCents":1250,"note":"new note"}""", edited.body?.utf8())
        assertEquals("""{"id":"s1","name":"Fix Me Again","priceCents":0,"note":""}""", cleared.body?.utf8())
    }

    @Test
    fun `an edit that switches a Service to another variant sends the item with the form`() = runTest {
        enqueue("""{"result":{"data":{}}}""")

        api.updateService("s1", name = "Color long", priceCents = 7_000, note = "", menuItemId = "item_long")

        assertEquals(
            """{"id":"s1","name":"Color long","priceCents":7000,"note":"","menuItemId":"item_long"}""",
            server.takeRequest().body?.utf8(),
        )
    }

    @Test
    fun `the copy sheet asks for what can be copied into its Appointment and reads what each source copies`() = runTest {
        // L25: only sources with something to copy, each with how many Services and whose.
        enqueue(
            """{"result":{"data":[{"id":"src","primaryClientId":"bob","primaryClientName":"Bob Baker","participants":[""" +
                """{"clientId":"bob","name":"Bob Baker","isPrimary":true},{"clientId":"anna","name":"Anna Avery"}],"services":[""" +
                """{"id":"s1","clientId":"anna","name":"Anna Color","priceCents":12050},{"id":"s2","clientId":"bob","name":"Bob Fade","priceCents":4000}],""" +
                """"startsAt":"2026-10-10T15:19:00.000Z","status":"completed","locationType":"inSalon","copyableServiceCount":1,"copyableClientIds":["anna"],""" +
                """"copyableServiceIds":["s1"]}]}}""",
        )

        val sources = api.completedSources("target-1")
        val request = server.takeRequest()

        assertEquals("/api/trpc/appointment.completedSources", request.url.encodedPath)
        assertEquals("""{"targetAppointmentId":"target-1"}""", request.url.queryParameter("input"))
        assertEquals(1, sources.single().copyableServiceCount)
        assertEquals(listOf("anna"), sources.single().copyableClientIds)
        assertEquals(listOf("s1"), sources.single().copyableServiceIds)
    }

    @Test
    fun `nothing can be copied into an Appointment that is gone, and any other failure of the list is a failure`() = runTest {
        enqueue("""{"error":{"message":"Target Appointment not found.","code":-32004,"data":{"code":"NOT_FOUND","httpStatus":404}}}""", code = 404)
        assertTrue(api.completedSources("gone").isEmpty())

        enqueue("""{"error":{"message":"Stylist not found.","code":-32004,"data":{"code":"NOT_FOUND","httpStatus":404}}}""", code = 404)
        try {
            api.completedSources("a1")
            fail("expected ApiException")
        } catch (error: ApiException) {
            assertTrue(error.isNotFound)
        }
    }

    @Test
    fun `a copy is sent with its key and answers how many Services it added`() = runTest {
        // M8: the key makes a copy that is sent twice one copy. M7, L25: the reply says how many were copied.
        val reply = """{"result":{"data":{"id":"a1","primaryClientId":"c1","primaryClientName":"Anna Avery","startsAt":"2026-10-10T18:31:00.000Z","status":"scheduled","locationType":"inSalon","copiedServiceCount":2}}}"""
        enqueue(reply)
        enqueue(reply)
        enqueue("""{"result":{"data":{"id":"a1"}}}""")

        assertEquals(2, api.copyServices("a1", "src", requestKey = "3f0c1b6e-0000-4000-8000-000000000001"))
        assertEquals(2, api.copyServices("a1", sourceAppointmentId = null, requestKey = "3f0c1b6e-0000-4000-8000-000000000001"))
        // A reply that does not say how many is still a copy that was made.
        assertNull(api.copyServices("a1", "src", requestKey = "3f0c1b6e-0000-4000-8000-000000000002"))

        assertEquals(
            """{"targetAppointmentId":"a1","sourceAppointmentId":"src","requestKey":"3f0c1b6e-0000-4000-8000-000000000001"}""",
            server.takeRequest().body?.utf8(),
        )
        // The latest Completed Appointment with something to copy: no source is named.
        assertEquals("""{"targetAppointmentId":"a1","requestKey":"3f0c1b6e-0000-4000-8000-000000000001"}""", server.takeRequest().body?.utf8())
    }

    @Test
    fun `a copy refused because its source has nothing to copy means the sheet's list is out of date`() = runTest {
        // L25: the sheet lists only sources that have something to copy, so the list is loaded again after this refusal.
        enqueue("""{"error":{"message":"Source Appointment has no Services to copy.","code":-32600,"data":{"code":"BAD_REQUEST","httpStatus":400}}}""", code = 400)
        enqueue("""{"error":{"message":"Appointment total is too large.","code":-32600,"data":{"code":"BAD_REQUEST","httpStatus":400}}}""", code = 400)

        suspend fun refused(): ApiException =
            try {
                api.copyServices("a1", "src", requestKey = "3f0c1b6e-0000-4000-8000-000000000001")
                throw AssertionError("expected a refused copy")
            } catch (error: ApiException) {
                error
            }

        assertTrue(refused().screenOutOfDate)
        assertFalse(refused().screenOutOfDate)
    }

    @Test
    fun `a Client's history keeps each Service's price, note and Color Formulas, the Client's photos and the Appointment note`() = runTest {
        // L22, L49: all of this was in the reply and dropped by the model.
        enqueue(
            """{"result":{"data":[{"id":"a1","primaryClientId":"c1","primaryClientName":"Anna Avery","startsAt":"2026-10-10T12:17:00.000Z","status":"completed","participantClientIds":["c1","c2"],"note":"Guard 2 on the sides",""" +
                """"services":[{"id":"s1","clientId":"c1","menuItemId":null,"name":"Old Trim","priceCents":3000,"note":"dry cut","colorFormulas":[{"id":"f1","formula":"5N + 20 vol","placement":"Ends"},{"id":"f2","formula":"Toner 9V","placement":""}]}],""" +
                """"photos":[{"id":"p1","clientId":"c1","category":"before","url":"https://app.ufs.sh/f/k1","thumbnailUrl":"","width":null,"height":null,"createdAt":"2026-10-10T12:20:00.000Z"},""" +
                """{"id":"p2","clientId":"c1","category":"after","url":"https://app.ufs.sh/f/k2","thumbnailUrl":"https://app.ufs.sh/f/k2","width":1200,"height":1600,"createdAt":"2026-10-10T13:20:00.000Z"}]},""" +
                """{"id":"a0","primaryClientId":"c2","primaryClientName":"Bob Baker","startsAt":"2026-10-01T12:00:00.000Z","status":"canceled","participantClientIds":["c2","c1"],"services":[],"photos":[]}]}}""",
        )

        val history = api.clientAppointmentHistory("c1")
        val service = history.first().services.single()

        assertEquals("""{"id":"c1"}""", server.takeRequest().url.queryParameter("input"))
        assertEquals(listOf("a1", "a0"), history.map { it.id })
        assertEquals("Old Trim", service.name)
        assertEquals(3_000L, service.priceCents)
        assertEquals("dry cut", service.note)
        assertEquals(listOf("Ends" to "5N + 20 vol", "" to "Toner 9V"), service.colorFormulas.map { it.placement to it.formula })
        assertEquals(listOf(PhotoCategory.BEFORE, PhotoCategory.AFTER), history.first().photos.map { it.category })
        assertEquals("https://app.ufs.sh/f/k1", history.first().photos.first().url)
        // An Appointment in which the Client has no Services and no photos is a row of the history all the same.
        assertTrue(history.last().services.isEmpty() && history.last().photos.isEmpty())
        // The note of the whole visit; a server that does not send it (an older one) leaves none.
        assertEquals(listOf("Guard 2 on the sides", ""), history.map { it.note })
    }

    @Test
    fun `a change the api refuses because of the Clients an Appointment has now is told from any other refusal`() = runTest {
        fun refusal(message: String) = enqueue("""{"error":{"message":"$message","code":-32600,"data":{"code":"BAD_REQUEST","httpStatus":400}}}""", code = 400)
        suspend fun refused(change: suspend () -> Unit): ApiException =
            try {
                change()
                throw AssertionError("expected a refused change")
            } catch (error: ApiException) {
                error
            }

        // L29: the Client was removed from the Appointment on another device.
        refusal("Client must be attached to the Appointment.")
        refusal("Primary Client must be attached to the Appointment.")
        refusal("Service Client must be attached to the Appointment.")
        val gone = listOf(
            refused { api.removeParticipant("a1", "c2") },
            refused { api.updateAppointmentPrimary("a1", "c2") },
            refused { api.addService("a1", "c2", menuItemId = "m1", name = null, priceCents = null, note = null, requestKey = KEY) },
        )

        assertTrue(gone.all { it.isClientNotAttached && it.screenOutOfDate })

        // H1, A1: the Client has photos or Services there, or is the last one left.
        refusal("Client has Appointment Photos attached to this Appointment.")
        refusal("Client has Services attached to this Appointment.")
        refusal("Appointment must keep at least one Client.")
        val kept = List(3) { refused { api.removeParticipant("a1", "c2") } }

        assertTrue(kept.all { it.screenOutOfDate && !it.isClientNotAttached })

        // Input the api does not take is no sign that the screen is out of date.
        refusal("End time must be after start time.")
        val invalid = refused { api.removeParticipant("a1", "c2") }

        assertFalse(invalid.screenOutOfDate || invalid.isClientNotAttached)
    }

    @Test
    fun `server errors carry the tRPC code and message`() = runTest {
        enqueue("""{"error":{"message":"Client not found.","code":-32004,"data":{"code":"NOT_FOUND","httpStatus":404}}}""", code = 404)

        try {
            api.deleteClient("missing")
            fail("expected an ApiException")
        } catch (error: ApiException) {
            assertEquals("NOT_FOUND", error.code)
            assertEquals("Client not found.", error.message)
            assertFalse(error.isNetwork)
        }
    }

    @Test
    fun `validation errors show the first issue instead of raw json`() = runTest {
        val issues = """[{\"code\":\"too_small\",\"path\":[\"name\"],\"message\":\"Too small: expected string to have >=1 characters\"}]"""
        enqueue("""{"error":{"message":"$issues","code":-32600,"data":{"code":"BAD_REQUEST","httpStatus":400}}}""", code = 400)

        try {
            api.saveServiceMenuItem(null, MenuItemValues("", 0, ""), KEY)
            fail("expected an ApiException")
        } catch (error: ApiException) {
            assertEquals("Too small: expected string to have >=1 characters", error.message)
        }
    }

    @Test
    fun `an unreachable server is reported as a network failure`() = runTest {
        server.close()

        try {
            api.listServiceMenu()
            fail("expected an ApiException")
        } catch (error: ApiException) {
            assertTrue(error.isNetwork)
        }
    }

    @Test
    fun `a change that could not be sent is a network failure, not an unknown outcome`() = runTest {
        server.close()

        try {
            api.deleteClient("c1")
            fail("expected an ApiException")
        } catch (error: ApiException) {
            assertTrue(error.isNetwork)
            assertFalse(error.outcomeUnknown)
        }
    }

    /** Reads the request, then never answers. */
    private fun enqueueNoReply() {
        server.enqueue(MockResponse.Builder().onResponseStart(SocketEffect.Stall).build())
    }

    private fun impatientApi() =
        HcmApi(TrpcClient(server.url("/api/trpc").toString(), http.newBuilder().readTimeout(300, TimeUnit.MILLISECONDS).build()) { "token-1" })

    @Test
    fun `a change that was sent but never answered has an unknown outcome`() = runTest {
        enqueueNoReply()

        try {
            impatientApi().saveClient(null, "Lost Carl", Language.EN, "5550123", "", "", "", loadedUpdatedAt = null, requestKey = KEY, source = ClientSaveSource.FORM)
            fail("expected an ApiException")
        } catch (error: ApiException) {
            assertTrue(error.outcomeUnknown)
            assertFalse(error.isNetwork)
        }
        // The server did receive it, so it may well have been saved.
        assertEquals("/api/trpc/clientProfile.save", server.takeRequest().url.encodedPath)
    }

    @Test
    fun `a query that was never answered is a plain network failure`() = runTest {
        enqueueNoReply()

        try {
            impatientApi().listClients()
            fail("expected an ApiException")
        } catch (error: ApiException) {
            assertTrue(error.isNetwork)
            assertFalse(error.outcomeUnknown)
        }
    }

    @Test
    fun `a change answered by a server-side failure that is not the api's has an unknown outcome`() = runTest {
        // A gateway that gave up waiting, the hosting platform's own error, the dev backend's
        // catch-all: the API may have saved the change before any of them answered in its place.
        val replies = listOf(
            504 to "<html><body><h1>504 Gateway Time-out</h1></body></html>",
            502 to """{"error":{"code":"502","message":"An error occurred with your deployment"}}""",
            503 to "",
            500 to """{"error":"Internal dev backend error"}""",
        )

        for ((status, reply) in replies) {
            enqueue(reply, code = status)
            try {
                api.saveClient(null, "Lost Carl", Language.EN, "5550123", "", "", "", loadedUpdatedAt = null, requestKey = KEY, source = ClientSaveSource.FORM)
                fail("expected an ApiException for the $status reply")
            } catch (error: ApiException) {
                assertTrue("$status", error.outcomeUnknown)
                assertFalse("$status", error.isNetwork)
            }
        }
    }

    @Test
    fun `a refusal by the api, a reply from in front of it and a failed query are plain failures`() = runTest {
        // The API's own failure says that the change was not made.
        enqueue("""{"error":{"message":"Internal server error.","code":-32603,"data":{"code":"INTERNAL_SERVER_ERROR","httpStatus":500}}}""", code = 500)
        try {
            api.deleteClient("c1")
            fail("expected an ApiException")
        } catch (error: ApiException) {
            assertEquals("INTERNAL_SERVER_ERROR", error.code)
            assertFalse(error.outcomeUnknown)
        }

        // A rate limiter turned the change away before it reached the API.
        enqueue("<html><body>Too many requests</body></html>", code = 429)
        try {
            api.deleteClient("c1")
            fail("expected an ApiException")
        } catch (error: ApiException) {
            assertEquals("BAD_RESPONSE", error.code)
            assertFalse(error.outcomeUnknown)
        }

        // A query changes nothing, so there is no outcome to be unsure of.
        enqueue("<html><body><h1>504 Gateway Time-out</h1></body></html>", code = 504)
        try {
            api.listClients()
            fail("expected an ApiException")
        } catch (error: ApiException) {
            assertEquals("BAD_RESPONSE", error.code)
            assertFalse(error.outcomeUnknown)
        }
    }

    @Test
    fun `a json reply that is not a tRPC envelope is a failure, not a crash`() = runTest {
        val replies = listOf(
            """{"error":"Too many requests"}""",
            """{"error":["Too many requests"]}""",
            """{"result":null}""",
            """{"result":"ok"}""",
            """{"result":{}}""",
            """{"result":{"data":"ok"}}""",
            """[]""",
            """null""",
            """"Internal dev backend error"""",
        )

        for (reply in replies) {
            enqueue(reply)
            try {
                api.listClients()
                fail("expected an ApiException for the query reply $reply")
            } catch (error: ApiException) {
                assertEquals(reply, "BAD_RESPONSE", error.code)
            }

            enqueue(reply)
            try {
                api.updateAppointmentNote("a1", "gate note x")
                fail("expected an ApiException for the mutation reply $reply")
            } catch (error: ApiException) {
                assertEquals(reply, "BAD_RESPONSE", error.code)
            }
        }
    }

    @Test
    fun `an error envelope with unexpected parts is still an api failure`() = runTest {
        enqueue("""{"error":{"message":{"text":"Too many requests"},"data":"none"}}""", code = 429)

        try {
            api.listClients()
            fail("expected an ApiException")
        } catch (error: ApiException) {
            assertEquals("UNKNOWN", error.code)
            assertEquals("Request failed.", error.message)
        }
    }

    @Test
    fun `a null error beside a result is not an error`() = runTest {
        enqueue("""{"error":null,"result":{"data":[]}}""")

        assertTrue(api.listClients().isEmpty())
    }

    @Test
    fun `upload requests a presigned url then puts the file to it`() = runTest {
        val uploads = UploadThingClient(server.url("/api/uploadthing").toString(), http) { "token-1" }
        val presignedUrl = server.url("/ingest/key-1?signature=abc")
        enqueue("""[{"url":"$presignedUrl","key":"key-1","name":"photo.jpg","customId":null}]""")
        server.enqueue(MockResponse.Builder().code(200).addHeader("x-ut-range-start", "0").build())
        enqueue("""{"url":"https://ufs/key-1","appUrl":"https://ufs/key-1","ufsUrl":"https://ufs/key-1","fileHash":"h","serverData":{"appointmentId":"a1","clientId":"c1","category":"before","fileKey":"key-1","url":"https://ufs/key-1","thumbnailUrl":"https://ufs/key-1"}}""")

        val input = buildJsonObject {
            put("appointmentId", "a1")
            put("clientId", "c1")
            put("category", "before")
        }
        val uploaded = uploads.upload(UploadThingClient.APPOINTMENT_PHOTO_SLUG, input, "photo.jpg", "image/jpeg", ByteArray(64) { 7 })

        val start = server.takeRequest()
        assertEquals("POST", start.method)
        assertEquals("upload", start.url.queryParameter("actionType"))
        assertEquals("appointmentPhoto", start.url.queryParameter("slug"))
        assertEquals("Bearer token-1", start.headers["Authorization"])
        assertEquals(UploadThingClient.CLIENT_VERSION, start.headers["x-uploadthing-version"])
        val startBody = start.body?.utf8().orEmpty()
        assertTrue(startBody.contains(""""input":{"appointmentId":"a1","clientId":"c1","category":"before"}"""))
        assertTrue(startBody.contains(""""name":"photo.jpg","size":64,"type":"image/jpeg""""))

        assertEquals("HEAD", server.takeRequest().method)

        val put = server.takeRequest()
        assertEquals("PUT", put.method)
        assertEquals("/ingest/key-1", put.url.encodedPath)
        assertEquals("bytes=0-", put.headers["Range"])
        // The storage service authenticates by the signed url, so our session token must not be sent to it.
        assertNull(put.headers["Authorization"])
        assertTrue(put.headers["Content-Type"].orEmpty().startsWith("multipart/form-data"))

        assertEquals("key-1", uploaded.key)
        val photo = UploadThingClient.decodeUploadedPhoto(uploaded.serverData)
        assertEquals(PhotoCategory.BEFORE, photo?.category)
        assertEquals("https://ufs/key-1", photo?.url)
    }

    @Test
    fun `an upload reply with an error of an unexpected shape is a failed upload, not a crash`() = runTest {
        val uploads = UploadThingClient(server.url("/api/uploadthing").toString(), http) { "token-1" }
        enqueue("""[{"url":"${server.url("/ingest/key-1")}","key":"key-1"}]""")
        server.enqueue(MockResponse.Builder().code(200).build())
        enqueue("""{"error":{"code":"TooLarge"}}""")

        try {
            uploads.upload("appointmentPhoto", buildJsonObject {}, "photo.jpg", "image/jpeg", ByteArray(1))
            fail("expected an ApiException")
        } catch (error: ApiException) {
            assertEquals("UPLOAD_FAILED", error.code)
        }
    }

    @Test
    fun `a rejected upload surfaces the route's message`() = runTest {
        val uploads = UploadThingClient(server.url("/api/uploadthing").toString(), http) { null }
        enqueue("""{"message":"Appointment not found."}""", code = 500)

        try {
            uploads.upload("appointmentPhoto", buildJsonObject {}, "photo.jpg", "image/jpeg", ByteArray(1))
            fail("expected an ApiException")
        } catch (error: ApiException) {
            assertEquals("Appointment not found.", error.message)
        }
    }

    @Test
    fun `the route's refusal of a Client who is no longer in the Appointment is the API's own, and no other refusal is`() = runTest {
        val uploads = UploadThingClient(server.url("/api/uploadthing").toString(), http) { "token-1" }

        suspend fun refusal(message: String, status: Int): ApiException {
            enqueue("""{"message":"$message"}""", code = status)

            return try {
                uploads.upload("appointmentPhoto", buildJsonObject {}, "photo.jpg", "image/jpeg", ByteArray(1))
                throw AssertionError("expected an ApiException")
            } catch (error: ApiException) {
                error
            }
        }

        // L29: the Client was removed on another device. The route answers before any picture is stored.
        val removed = refusal("Photo Client must be attached to the Appointment.", status = 400)

        assertTrue(removed.isClientNotAttached)
        assertTrue(removed.screenOutOfDate)
        assertEquals(R.string.error_client_not_in_appointment, removed.messageRes())

        // Told by the status together with the words: neither alone makes it that refusal.
        listOf(
            refusal("Invalid config: InvalidFileType", status = 400),
            refusal("Photo Client must be attached to the Appointment.", status = 500),
        ).forEach { other ->
            assertEquals("UPLOAD_REJECTED", other.code)
            assertFalse(other.screenOutOfDate)
            assertEquals(R.string.appointment_photo_upload_failed, other.messageRes())
        }
    }

    @Test
    fun `the route's refusals of a sign-in and of a deleted Appointment are the API's own`() = runTest {
        val uploads = UploadThingClient(server.url("/api/uploadthing").toString(), http) { "token-1" }

        suspend fun refusal(message: String?, status: Int): ApiException {
            enqueue(message?.let { """{"message":"$it"}""" } ?: "<html>refused</html>", code = status)

            return try {
                uploads.upload("appointmentPhoto", buildJsonObject {}, "photo.jpg", "image/jpeg", ByteArray(1))
                throw AssertionError("expected an ApiException")
            } catch (error: ApiException) {
                error
            }
        }

        // L89: the session has ended. The route answers 403 for it; a 401 can only come from something in between.
        listOf(refusal("Authentication required.", status = 403), refusal(null, status = 401)).forEach { ended ->
            assertTrue(ended.isUnauthorized)
            assertEquals(R.string.error_sign_in_rejected, ended.messageRes())
        }

        // L46: the Appointment was deleted on another device. Nothing invites another try.
        val deleted = refusal("Appointment not found.", status = 404)

        assertTrue(deleted.isNotFound)
        assertEquals(R.string.error_not_found, deleted.messageRes())

        // Told by the status together with the words. The picture of a deleted Appointment is taken off the device,
        // so nothing else may pass for that refusal: not a route that is not there, not a server that failed.
        listOf(
            refusal(null, status = 404),
            refusal("Not found.", status = 404),
            refusal("Appointment not found.", status = 500),
            refusal("Forbidden.", status = 403),
            refusal("Authentication required.", status = 500),
            // A11: a server without photo storage answers so. Its settings say that it has none (photoStorageConfigured).
            refusal("Missing token. Please set the `UPLOADTHING_TOKEN` environment variable.", status = 500),
        ).forEach { other ->
            assertEquals("UPLOAD_REJECTED", other.code)
            assertEquals(R.string.appointment_photo_upload_failed, other.messageRes())
        }
    }

    @Test
    fun `Family calls send what they state, and leave out a role that is not given`() = runTest {
        val change = """{"result":{"data":{"familyId":"f1","clients":[{"id":"c2","name":"Антони","language":"ru","familyId":"f1","familyRole":"сын"}]}}}"""

        enqueue(change)
        val added = api.addFamilyMember("c1", "c2", "сын")
        assertEquals("""{"clientId":"c1","memberId":"c2","role":"сын"}""", server.takeRequest().body?.utf8())
        assertEquals("f1", added.familyId)
        assertEquals("сын", added.clients.single().familyRole)

        enqueue(change)
        api.addFamilyMember("c1", "c2", null)
        assertEquals("""{"clientId":"c1","memberId":"c2"}""", server.takeRequest().body?.utf8())

        enqueue(change)
        api.setFamilyRole("c2", "")
        assertEquals("""{"clientId":"c2","role":""}""", server.takeRequest().body?.utf8())

        enqueue("""{"result":{"data":{"familyId":null,"clients":[{"id":"c2","name":"Антони","language":"ru","familyId":null,"familyRole":""}]}}}""")
        assertEquals(null, api.leaveFamily("c2").clients.single().familyId)
        assertEquals("/api/trpc/clientProfile.leaveFamily", server.takeRequest().url.encodedPath)

        enqueue("""{"result":{"data":{"familyId":"f1","members":[{"id":"c1","name":"Оксана","role":"","visits":3}]}}}""")
        assertEquals(3, api.clientFamily("c1").members.single().visits)
        assertEquals("""{"clientId":"c1"}""", server.takeRequest().url.queryParameter("input"))
    }

    @Test
    fun `a Client from a server without Families is in none`() = runTest {
        enqueue("""{"result":{"data":[{"id":"c1","name":"Оксана","language":"ru"}]}}""")

        val client = api.listClients().single()

        assertEquals(null, client.familyId)
        assertEquals("", client.familyRole)
    }

    @Test
    fun `a renewal names this device's client and reads the ticket, or none`() = runTest {
        enqueue("""{"result":{"data":{"ticket":"sit_1"}}}""")
        assertEquals("sit_1", api.renewSession("client_1"))

        val request = server.takeRequest()

        assertEquals("POST", request.method)
        assertEquals("/api/trpc/app.renewSession", request.url.encodedPath)
        assertEquals("""{"clientId":"client_1"}""", request.body?.utf8())

        // Refused, and an answer that says nothing of a ticket.
        enqueue("""{"result":{"data":{"ticket":null}}}""")
        assertEquals(null, api.renewSession("client_1"))
        enqueue("""{"result":{"data":{}}}""")
        assertEquals(null, api.renewSession("client_1"))
    }
}
