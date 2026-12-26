package com.northphoenix.hairdresserclientmanager

import com.northphoenix.hairdresserclientmanager.state.OpenScreens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class OpenScreensTest {
    private val a = OpenScreens.key("user_a", signOuts = 2)

    @Test
    fun theSameAccountSigningInAgainAfterTheSessionEndedGetsItsScreensBack() {
        // Signed in, then the session ended on its own: nothing is dropped while nobody is signed in.
        assertEquals(OpenScreens.Next(kept = a, drop = null), OpenScreens.next(kept = null, account = "user_a", signOuts = 2))
        assertEquals(OpenScreens.Next(kept = a, drop = null), OpenScreens.next(kept = a, account = null, signOuts = 2))
        // The same account signs in again: the same key, so the same screens.
        assertEquals(OpenScreens.Next(kept = a, drop = null), OpenScreens.next(kept = a, account = "user_a", signOuts = 2))
    }

    @Test
    fun aSignOutTheStylistAskedForDropsTheScreensAtOnce() {
        assertEquals(OpenScreens.Next(kept = null, drop = a), OpenScreens.next(kept = a, account = null, signOuts = 3))
    }

    @Test
    fun aSignOutAskedForBeforeTheAppWasEndedStillDropsTheScreensAtTheNextSignIn() {
        // The count is kept on the device; the screens came back from the saved state under the old one.
        val next = OpenScreens.next(kept = a, account = "user_a", signOuts = 3)

        assertEquals(OpenScreens.Next(kept = OpenScreens.key("user_a", 3), drop = a), next)
        assertNotEquals(a, next.kept)
    }

    @Test
    fun anotherAccountSigningInDropsTheScreensOfTheOneBefore() {
        assertEquals(OpenScreens.Next(kept = OpenScreens.key("user_b", 2), drop = a), OpenScreens.next(kept = a, account = "user_b", signOuts = 2))
    }

    @Test
    fun nothingIsDroppedWhenNothingIsKept() {
        assertEquals(OpenScreens.Next(kept = null, drop = null), OpenScreens.next(kept = null, account = null, signOuts = 0))
    }
}
