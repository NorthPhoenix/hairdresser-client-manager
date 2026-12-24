package com.northphoenix.hairdresserclientmanager.data

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.util.DisplayMetrics
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * How the phone shows the app: the size of its screen in dp, the font size and display size it is
 * set to, bold text, and its Android version. Every read of the Stylist's settings sends them
 * ([HcmApi.bootstrap]: each start and return, a full reload, a language switch), for the server log
 * alone (`app.device.*`, docs/observability.md), so that a layout is judged at the size the Stylist
 * sees it, not only on the emulator's. Nothing in them names the Stylist or the phone. Null:
 * Android does not say.
 */
data class DeviceFacts(
    /**
     * The screen Android gives the app, in dp, upright (on a phone the app keeps to portrait). The
     * width is what Compose lays out when the app fills the screen, as it does on the Stylist's
     * phone (in split screen some Android versions give the whole screen here, not the app's half).
     */
    val screenWidthDp: Int?,
    /**
     * Up to Android 14 without the status and navigation bars, from Android 15 with them (for an app
     * that targets 35 and later, as this one does), while the app always draws under them: compare
     * heights only between phones on the same side of that line.
     */
    val screenHeightDp: Int?,
    /** The phone's font size: 1.0 by default, up to 2.0 on Android 14 and later. */
    val fontScale: Float?,
    /**
     * The screen's density now; above [stableDensityDpi] when the phone's display size is set larger,
     * at least on a phone that runs at its full screen resolution: some run lower, a few by default,
     * which lowers this one alone.
     */
    val densityDpi: Int?,
    /** The screen's density at the default display size, as the phone set it when it started. */
    val stableDensityDpi: Int?,
    /** Android 12 and later: 300 with bold text on, 0 without. */
    val fontWeightAdjustment: Int?,
    val androidSdk: Int,
) {
    /** As `stylist.bootstrap` takes them (its `device`), leaving out what Android does not say. */
    fun toJson(): JsonObject =
        buildJsonObject {
            screenWidthDp?.let { put("screenWidthDp", it) }
            screenHeightDp?.let { put("screenHeightDp", it) }
            fontScale?.let { put("fontScale", it) }
            densityDpi?.let { put("densityDpi", it) }
            stableDensityDpi?.let { put("stableDensityDpi", it) }
            fontWeightAdjustment?.let { put("fontWeightAdjustment", it) }
            put("androidSdk", androidSdk)
        }

    companion object {
        /** Read from [configuration], leaving out the values Android marks as not set. */
        fun of(configuration: Configuration, stableDensityDpi: Int = DisplayMetrics.DENSITY_DEVICE_STABLE): DeviceFacts =
            DeviceFacts(
                screenWidthDp = configuration.screenWidthDp.takeIf { it != Configuration.SCREEN_WIDTH_DP_UNDEFINED },
                screenHeightDp = configuration.screenHeightDp.takeIf { it != Configuration.SCREEN_HEIGHT_DP_UNDEFINED },
                // Finite as well: kotlinx would write an infinity as `Infinity`, which is not JSON.
                fontScale = configuration.fontScale.takeIf { it.isFinite() && it > 0f },
                densityDpi = configuration.densityDpi.takeIf { it != Configuration.DENSITY_DPI_UNDEFINED },
                stableDensityDpi = stableDensityDpi.takeIf { it > 0 },
                fontWeightAdjustment =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        configuration.fontWeightAdjustment.takeIf { it != Configuration.FONT_WEIGHT_ADJUSTMENT_UNDEFINED }
                    } else {
                        null
                    },
                androidSdk = Build.VERSION.SDK_INT,
            )

        @Volatile
        private var resources: Resources? = null

        /**
         * Called once as the app starts. From then on [current] reads the app's configuration as it is
         * at that moment: Android updates it when the phone is turned or its font size changes.
         */
        fun watch(context: Context) {
            resources = context.applicationContext.resources
        }

        /** The phone's facts now, or null before [watch] or when they cannot be read: the settings are then asked for without them. */
        fun current(): DeviceFacts? =
            try {
                resources?.let { of(it.configuration) }
            } catch (_: Exception) {
                null
            }
    }
}
