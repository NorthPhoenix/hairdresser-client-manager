package com.northphoenix.hairdresserclientmanager

import com.northphoenix.hairdresserclientmanager.data.ApiException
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
        replace()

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
    fun `a delete that fails after the add says so, with the add saved`() = runTest {
        val noReply = ApiException("No reply from the server.", code = ApiException.NO_REPLY)

        try {
            replace(delete = { throw noReply })
            fail("The delete's failure is the replacement's")
        } catch (error: ApiException) {
            assertSame(noReply, error)
        }
        assertEquals(listOf("add", "added", "delete"), steps)
    }

    @Test
    fun `a Service that is gone already counts as deleted`() = runTest {
        // A second try after a delete whose reply never came, or a Service deleted elsewhere meanwhile.
        replace(delete = { throw gone() })

        assertEquals(listOf("add", "added", "delete"), steps)
    }

    @Test
    fun `only the server's own no such Service counts as gone`() {
        assertTrue(ServiceReplacement.isGone(gone()))
        assertFalse(ServiceReplacement.isGone(ApiException("Appointment not found.", code = "NOT_FOUND")))
        assertFalse(ServiceReplacement.isGone(ApiException(ServiceReplacement.SERVICE_NOT_FOUND, code = "BAD_REQUEST")))
    }

    @Test
    fun `another not found of the delete is a failure`() = runTest {
        val notFound = ApiException("Not found.", code = "NOT_FOUND")

        try {
            replace(delete = { throw notFound })
            fail("Only a gone Service counts as deleted")
        } catch (error: ApiException) {
            assertSame(notFound, error)
        }
    }

    @Test
    fun `a delete that fails after the add is a change saved in part, so the screen is read again`() = runTest {
        val failures = mutableListOf<ApiException>()
        val runner = ActionRunner(backgroundScope, { failures += it }, reloadRetryDelaysMillis = emptyList())
        var added = false
        var reloads = 0
        var saved = false

        runner.run(
            key = "addService:appointment-1",
            change = {
                ServiceReplacement.replace(
                    add = {},
                    onAdded = { added = true },
                    delete = { throw ApiException("Internal server error.", code = "INTERNAL_SERVER_ERROR") },
                )
            },
            reload = { reloads++ },
            savedInPart = { added },
            onSaved = { saved = true },
        )
        runCurrent()

        assertEquals(1, failures.size)
        assertFalse("The sheet stays open, with its picks, for another try", saved)
        assertEquals("The Appointment is read again and shows the added Services beside the old one", 1, reloads)
    }
}
