package com.northphoenix.hairdresserclientmanager

import android.content.res.Configuration
import android.os.Build
import com.northphoenix.hairdresserclientmanager.data.DeviceFacts
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * What the app says of the phone in `stylist.bootstrap`, read from a real Android configuration:
 * a 360 dp phone at a larger display size, and its font size turned up. (Not [DeviceFacts.watch]:
 * the facts it keeps would be sent by every other test's API client in this test run.)
 */
@RunWith(RobolectricTestRunner::class)
class DeviceFactsTest {
    private val configuration: Configuration
        get() = RuntimeEnvironment.getApplication().resources.configuration

    @Test
    @Config(qualifiers = "w360dp-h740dp-xxhdpi", fontScale = 1.3f)
    fun `reads the screen in dp, the font size and the display size`() {
        val facts = DeviceFacts.of(configuration, stableDensityDpi = 420)

        assertEquals(360, facts.screenWidthDp)
        assertEquals(740, facts.screenHeightDp)
        assertEquals(1.3f, facts.fontScale)
        // xxhdpi (480) on a screen whose default is 420: its display size set larger.
        assertEquals(480, facts.densityDpi)
        assertEquals(420, facts.stableDensityDpi)
        assertEquals(Build.VERSION.SDK_INT, facts.androidSdk)
        // The Float as the phone shows it, not as a double reads it (1.2999999523...).
        assertEquals("1.3", facts.toJson()["fontScale"].toString())
    }

    @Test
    fun `bold text is the font weight Android adds`() {
        val bold = Configuration(configuration).apply { fontWeightAdjustment = 300 }

        assertEquals(300, DeviceFacts.of(bold).fontWeightAdjustment)
    }

    @Test
    fun `what Android leaves unset is left out`() {
        // A configuration with nothing set: every value Android's own "undefined".
        val unset = Configuration().apply { setToDefaults(); fontScale = 0f }
        val facts = DeviceFacts.of(unset, stableDensityDpi = 0)
        val sdk = Build.VERSION.SDK_INT

        assertEquals(DeviceFacts(null, null, null, null, null, null, androidSdk = sdk), facts)
        assertEquals("""{"androidSdk":$sdk}""", facts.toJson().toString())

        // A font size that is no number is left out too, so that the settings' input stays JSON.
        for (odd in listOf(Float.POSITIVE_INFINITY, Float.NaN, -1f)) {
            assertEquals(null, DeviceFacts.of(Configuration(unset).apply { fontScale = odd }).fontScale)
        }
    }
}
