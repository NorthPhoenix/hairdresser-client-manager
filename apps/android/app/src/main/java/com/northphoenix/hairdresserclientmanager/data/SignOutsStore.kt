package com.northphoenix.hairdresserclientmanager.data

import android.content.Context
import androidx.core.content.edit

/**
 * How many sign-outs the Stylist has asked for on this device, in this app's own preferences.
 * Where the Stylist was is kept across a sign-in under it (see `OpenScreens`), so it has to
 * outlive the app: Android can end the app between a sign-out and the next sign-in.
 */
class SharedPreferencesSignOuts(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("sign_outs", Context.MODE_PRIVATE)

    val count: Int get() = preferences.getInt(COUNT, 0)

    /**
     * Counts one more sign-out the Stylist asked for, and gives the new count. Written before it
     * returns: the app may be in the background already, where Android can end it at any time.
     */
    fun add(): Int = (count + 1).also { preferences.edit(commit = true) { putInt(COUNT, it) } }

    private companion object {
        const val COUNT = "count"
    }
}
