package com.northphoenix.hairdresserclientmanager.state

/**
 * Where the Stylist was when the sign-in session ended on its own, kept for the next sign-in.
 * Clerk ends a session after its lifetime (a week) whatever the app is showing; when the same
 * account signs in again, the app opens where it was: the screen on top, those under it, the tab,
 * the Calendar's day, and what was typed and not yet saved, as after Android restarts the app in
 * the background. Their data is read again, as it is after any sign-in.
 *
 * What is kept is kept under a [key] of its account and of how many sign-outs the Stylist has
 * asked for on this device (`AppViewModel.signOuts`, kept on the device). So another account never
 * gets it, and a sign-out the Stylist asks for leaves nothing of it for the next sign-in, which
 * starts on Home as before, also when Android ends the app in between.
 */
internal object OpenScreens {
    /** The key of what is kept for [owner] (an account, or a Stylist) while [signOuts] sign-outs have been asked for on this device. */
    fun key(owner: String, signOuts: Int): String = "$signOuts:$owner"

    /** What is kept from now on, and the key of what to drop (null for nothing). */
    data class Next(val kept: String?, val drop: String?)

    /**
     * With what is kept under [kept] (null for nothing), [account] signed in (null for nobody) and
     * [signOuts] sign-outs asked for: an account signed in keeps its own key and drops any other,
     * another account's or one from before a sign-out it asked for. While nobody is signed in,
     * what was kept stays for the next sign-in, unless a sign-out was asked for since.
     */
    fun next(kept: String?, account: String?, signOuts: Int): Next {
        val current = account?.let { key(it, signOuts) }

        return when {
            current != null -> Next(current, kept.takeUnless { it == current })
            kept != null && !kept.startsWith("$signOuts:") -> Next(null, kept)
            else -> Next(kept, null)
        }
    }
}
