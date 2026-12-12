package com.northphoenix.hairdresserclientmanager

import com.northphoenix.hairdresserclientmanager.data.ApiException
import com.northphoenix.hairdresserclientmanager.data.Appointment
import com.northphoenix.hairdresserclientmanager.data.AppointmentParticipant
import com.northphoenix.hairdresserclientmanager.data.AppointmentService
import com.northphoenix.hairdresserclientmanager.data.AppointmentStatus
import com.northphoenix.hairdresserclientmanager.data.LocationType
import com.northphoenix.hairdresserclientmanager.state.ActionRunner
import com.northphoenix.hairdresserclientmanager.state.ServiceReplacement
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ServiceReplacementTest {
    private val steps = mutableListOf<String>()

    private suspend fun replace(add: () -> Unit = {}, delete: () -> Unit = {}) =
        ServiceReplacement.replace(
            add = {
                steps += "add"
                add()
            },
            onAdded = { steps += "added" },
            delete = {
                steps += "delete"
                delete()
            },
        )

    private fun gone() = ApiException(ServiceReplacement.SERVICE_NOT_FOUND, code = "NOT_FOUND")

    @Test
    fun `adds the picks first and deletes the Service once they are in`() = runTest {
        assertEquals(ServiceReplacement.Result.Replaced, replace())
        assertEquals(listOf("add", "added", "delete"), steps)
    }

    @Test
    fun `a failed add deletes nothing`() = runTest {
        val refused = ApiException("Service Menu Item not found.", code = "NOT_FOUND")

        try {
            replace(add = { throw refused })
            fail("The add's failure is the replacement's")
        } catch (error: ApiException) {
            assertSame(refused, error)
        }
        assertEquals(listOf("add"), steps)
    }

    @Test
    fun `a delete that fails after the add leaves the Service, with the add saved`() = runTest {
        val refused = ApiException("Internal server error.", code = "INTERNAL_SERVER_ERROR")

        assertEquals(ServiceReplacement.Result.Kept(refused), replace(delete = { throw refused }))
        assertEquals(listOf("add", "added", "delete"), steps)
    }

    @Test
    fun `a delete whose reply never came is sent once more`() = runTest {
        val noReply = ApiException("No reply from the server.", code = ApiException.NO_REPLY)
        var deletes = 0

        // The first one was saved: the second finds the Service gone.
        assertEquals(ServiceReplacement.Result.Replaced, replace(delete = { if (deletes++ == 0) throw noReply else throw gone() }))
        assertEquals(listOf("add", "added", "delete", "delete"), steps)
    }

    @Test
    fun `a delete with no reply and then a refusal leaves the Service, for the refusal's reason`() = runTest {
        val noReply = ApiException("No reply from the server.", code = ApiException.NO_REPLY)
        val refused = ApiException("Internal server error.", code = "INTERNAL_SERVER_ERROR")
        var deletes = 0

        assertEquals(ServiceReplacement.Result.Kept(refused), replace(delete = { throw if (deletes++ == 0) noReply else refused }))
    }

    @Test
    fun `a second delete that the first overtakes counts as deleted`() = runTest {
        val noReply = ApiException("No reply from the server.", code = ApiException.NO_REPLY)
        var deletes = 0

        val result = replace(delete = { if (deletes++ == 0) throw noReply else throw ApiException(ServiceReplacement.RECORD_GONE, code = "NOT_FOUND") })

        assertEquals(ServiceReplacement.Result.Replaced, result)
    }

    @Test
    fun `a delete that was never sent is not sent again`() = runTest {
        val offline = ApiException("No connection.", code = "NETWORK", isNetwork = true)

        assertEquals(ServiceReplacement.Result.Kept(offline), replace(delete = { throw offline }))
        assertEquals(listOf("add", "added", "delete"), steps)
    }

    @Test
    fun `a delete with no reply twice leaves the Service as far as the app knows`() = runTest {
        val noReply = ApiException("No reply from the server.", code = ApiException.NO_REPLY)

        assertEquals(ServiceReplacement.Result.Kept(noReply), replace(delete = { throw noReply }))
        assertEquals(listOf("add", "added", "delete", "delete"), steps)
    }

    @Test
    fun `a Service that is gone already counts as deleted`() = runTest {
        // A Service deleted elsewhere meanwhile, or by a try whose reply never came.
        assertEquals(ServiceReplacement.Result.Replaced, replace(delete = { throw gone() }))
    }

    @Test
    fun `only the server's own no such Service counts as gone`() = runTest {
        assertTrue(ServiceReplacement.isGone(gone()))
        // Deleted between the delete's lookup and the delete itself, such as by a try still running.
        assertTrue(ServiceReplacement.isGone(ApiException(ServiceReplacement.RECORD_GONE, code = "NOT_FOUND")))
        assertFalse(ServiceReplacement.isGone(ApiException("Appointment not found.", code = "NOT_FOUND")))
        assertFalse(ServiceReplacement.isGone(ApiException(ServiceReplacement.SERVICE_NOT_FOUND, code = "BAD_REQUEST")))

        val notFound = ApiException("Not found.", code = "NOT_FOUND")
        assertEquals(ServiceReplacement.Result.Kept(notFound), replace(delete = { throw notFound }))
    }

    @Test
    fun `a delete that fails after the add is a saved change, so the sheet closes and the screen is read again`() = runTest {
        val failures = mutableListOf<ApiException>()
        val runner = ActionRunner(backgroundScope, { failures += it }, reloadRetryDelaysMillis = emptyList())
        var reloads = 0
        var result: ServiceReplacement.Result? = null

        runner.run(
            key = "addService:appointment-1",
            change = {
                ServiceReplacement.replace(
                    add = {},
                    onAdded = {},
                    delete = { throw ApiException("Internal server error.", code = "INTERNAL_SERVER_ERROR") },
                )
            },
            reload = { reloads++ },
            onSaved = { result = it },
        )
        runCurrent()

        assertTrue("The Stylist is told by the replacement's own notice, not a failure's", failures.isEmpty())
        assertTrue(result is ServiceReplacement.Result.Kept)
        assertEquals("The Appointment is read again and shows the added Services beside the old one", 1, reloads)
    }

    private fun appointment(vararg clientIds: String) = Appointment(
        id = "appointment-1",
        primaryClientId = clientIds.firstOrNull() ?: "client-gone",
        primaryClientName = "Anna",
        participants = clientIds.mapIndexed { index, id -> AppointmentParticipant(clientId = id, name = id, isPrimary = index == 0) },
        startsAt = "2026-12-03T15:00:00Z",
        status = AppointmentStatus.SCHEDULED,
        locationType = LocationType.IN_SALON,
    )

    private fun service(clientId: String) = AppointmentService(id = "service-1", clientId = clientId, name = "Cut", priceCents = 4_000)

    @Test
    fun `replacing is offered for a Service of one of the Appointment's Clients, once the menu has items`() {
        assertTrue(ServiceReplacement.offered(appointment("client-1", "client-2"), service("client-2"), menuHasItems = true))
        assertFalse(ServiceReplacement.offered(appointment("client-1"), service("client-1"), menuHasItems = false))
    }

    @Test
    fun `a Service left from a Client who is no longer in the Appointment is only deleted`() {
        // Its picks would go to someone else.
        assertFalse(ServiceReplacement.offered(appointment("client-2"), service("client-1"), menuHasItems = true))
    }
}
