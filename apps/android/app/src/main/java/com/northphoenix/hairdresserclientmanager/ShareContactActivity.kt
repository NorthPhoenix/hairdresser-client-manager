package com.northphoenix.hairdresserclientmanager

import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.northphoenix.hairdresserclientmanager.data.SharedContacts
import kotlinx.coroutines.launch

/**
 * Where a contact shared from another app arrives, such as a contact card from WhatsApp: "New Client" in
 * Android's share menu. It shows nothing. It reads the contact, leaves it for the app
 * ([com.northphoenix.hairdresserclientmanager.core.AppContainer.sharedContact]) and brings the app to
 * the front, as its icon does, where it opens as a new Client, over the screen the Stylist left, once the
 * Stylist is signed in.
 */
class ShareContactActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        lifecycleScope.launch {
            val contact = SharedContacts.read(this@ShareContactActivity, intent)

            (application as HcmApplication).container.sharedContact.value = contact
            // The app's own task, not the one of the app that shared: what the Stylist had open there stays.
            // Brought forward exactly as the app's icon does, with the icon's intent: Android shows a task as
            // it is only for the intent its first screen was started with, and adds a second copy of that
            // screen, starting from nothing, for any other. A share that starts the app gives its task the
            // icon's intent, so the icon then brings back the same app. Whatever is on top of the task when
            // the share arrives stays, as after a tap on the icon, and the form opens over the app's own
            // screen as soon as that screen is started again: at once behind a see-through screen such as a
            // permission question, once the Stylist leaves another app's full screen such as the camera.
            startActivity(
                Intent.makeMainActivity(ComponentName(this@ShareContactActivity, MainActivity::class.java))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED),
            )
            finish()
        }
    }
}
