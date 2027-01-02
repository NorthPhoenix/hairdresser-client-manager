package com.northphoenix.hairdresserclientmanager

import android.os.Bundle
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.northphoenix.hairdresserclientmanager.data.AppointmentCreateSource
import com.northphoenix.hairdresserclientmanager.data.LocationType
import com.northphoenix.hairdresserclientmanager.ui.screens.Routes
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Appointment Creation is opened by a route that says where it was opened from, and the form reads
 * that back to send it with the new Appointment (`appointment.source` in the server's log).
 */
@RunWith(RobolectricTestRunner::class)
class AppointmentCreateSourceTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var navController: NavHostController
    private var opened: Bundle? = null

    private fun open(route: String): Bundle? {
        opened = null
        compose.runOnIdle { navController.navigate(route) }
        compose.waitForIdle()

        return opened
    }

    private fun setUpNavHost() {
        compose.setContent {
            navController = rememberNavController()

            NavHost(navController, startDestination = "start") {
                composable("start") {}
                composable(Routes.NEW_APPOINTMENT, arguments = Routes.newAppointmentArguments) { entry -> opened = entry.arguments }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun `the route of Appointment Creation keeps where it was opened from, beside what the form opens with`() {
        setUpNavHost()

        for (source in AppointmentCreateSource.entries) {
            val arguments = open(Routes.newAppointment(source, LocalDate.of(2027, 1, 4), "c1", LocationType.AT_HOME, "5 Oak St & 2nd Ave", listOf("c2", "c3")))

            assertEquals(source, Routes.sourceOf(arguments))
            assertEquals("2027-01-04", arguments?.getString("date"))
            assertEquals("c1", arguments?.getString("client"))
            assertEquals("c2,c3", arguments?.getString("others"))
            assertEquals("AT_HOME", arguments?.getString("place"))
            assertEquals("5 Oak St & 2nd Ave", arguments?.getString("address"))
        }

        // The Home View's button opens it with nothing else.
        val home = open(Routes.newAppointment(AppointmentCreateSource.HOME, null))

        assertEquals(AppointmentCreateSource.HOME, Routes.sourceOf(home))
        assertNull(home?.getString("date"))
        assertNull(home?.getString("client"))
    }

    @Test
    fun `a Client Profile's button is told apart by what it said`() {
        assertEquals(AppointmentCreateSource.CLIENT_PROFILE_AGAIN, AppointmentCreateSource.ofProfileButton(again = true))
        assertEquals(AppointmentCreateSource.CLIENT_PROFILE, AppointmentCreateSource.ofProfileButton(again = false))
    }

    @Test
    fun `the values are the ones the server knows`() {
        // appointmentCreateSources in packages/api/src/routers/appointment.ts: a value the server does not know is dropped without a word.
        assertEquals(
            listOf("home", "calendar", "client_profile", "client_profile_again", "appointment_again", "client_saved_notice"),
            AppointmentCreateSource.entries.map { it.wire },
        )
    }

    @Test
    fun `a form opened without a known source books without one`() {
        setUpNavHost()

        // As a version before it built the route, which Android may bring back with the screens it kept.
        assertNull(Routes.sourceOf(open("appointment-new?client=c1")))
        assertNull(Routes.sourceOf(open("appointment-new?client=c1&source=WIDGET")))
        assertNull(Routes.sourceOf(null))
    }
}
