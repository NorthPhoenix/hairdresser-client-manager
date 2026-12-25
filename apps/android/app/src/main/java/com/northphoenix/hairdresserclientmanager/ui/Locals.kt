package com.northphoenix.hairdresserclientmanager.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxDefaults
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.northphoenix.hairdresserclientmanager.R
import com.northphoenix.hairdresserclientmanager.data.Appointment
import com.northphoenix.hairdresserclientmanager.domain.TimeFormat
import com.northphoenix.hairdresserclientmanager.state.Read
import com.northphoenix.hairdresserclientmanager.ui.theme.HcmColors
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

val LocalTimeFormat = staticCompositionLocalOf { TimeFormat(Locale.getDefault(), ZoneId.systemDefault()) }

val LocalSnackbarHostState = staticCompositionLocalOf { SnackbarHostState() }

/**
 * The Appointments of a month: the Calendar View and the date picker mark the days that have an
 * Appointment, and the form that books or moves one lists what the chosen day already has. The app
 * reads a whole month at a time
 * ([com.northphoenix.hairdresserclientmanager.state.AppViewModel.monthAppointments]); outside it nothing is booked.
 */
interface AppointmentMonths {
    /** The Appointments that start in [month], for as long as this is collected. */
    fun month(month: YearMonth): Flow<Read<List<Appointment>>>

    /** What there is of [month] already, without asking: for the first frame. */
    fun monthNow(month: YearMonth): Read<List<Appointment>>

    object None : AppointmentMonths {
        override fun month(month: YearMonth): Flow<Read<List<Appointment>>> = flowOf(Read())

        override fun monthNow(month: YearMonth): Read<List<Appointment>> = Read()
    }
}

val LocalAppointmentMonths = staticCompositionLocalOf<AppointmentMonths> { AppointmentMonths.None }

/**
 * [message] is the text when the notice appeared. On screen it is [messageRes] filled with [args], so a notice follows a change of the app language.
 * With [quantity], [messageRes] is a `plurals` resource. [actionRes] names the notice's button, if it has one; [actionLabel] is its text when the notice appeared.
 */
class NoticeVisuals(
    override val message: String,
    @StringRes @PluralsRes val messageRes: Int,
    val isError: Boolean,
    val args: List<Any> = emptyList(),
    val quantity: Int? = null,
    @StringRes val actionRes: Int? = null,
    override val actionLabel: String? = null,
) : SnackbarVisuals {
    // Every notice can be closed before its time is up: it may cover what the Stylist wants to read or tap.
    override val withDismissAction: Boolean = true

    // A notice with a button stays longer, so there is time to reach it.
    override val duration = if (isError || actionLabel != null) SnackbarDuration.Long else SnackbarDuration.Short
}

/** A notice's text. With [quantity], [message] is a `plurals` resource, which is always formatted; any other text only when it was given arguments, else it is shown exactly as it is written. */
fun Context.noticeText(@StringRes @PluralsRes message: Int, args: List<Any>, quantity: Int? = null): String =
    when {
        quantity != null -> resources.getQuantityString(message, quantity, *args.toTypedArray())
        args.isEmpty() -> getString(message)
        else -> getString(message, *args.toTypedArray())
    }

/**
 * Every screen's Scaffold uses this so notices sit above that screen's own bottom bar.
 * A notice can be closed before its time is up, as it may cover text or buttons: by its X, or by swiping it
 * off to either side. Closing a notice never does what its button offers (undo, «Записать»).
 */
@Composable
fun HcmSnackbarHost(modifier: Modifier = Modifier) {
    SnackbarHost(LocalSnackbarHostState.current, modifier) { data ->
        val notice = data.visuals as? NoticeVisuals
        val isError = notice?.isError == true
        val action = notice?.actionRes
        val swipeThreshold = SwipeToDismissBoxDefaults.positionalThreshold
        // Its own for each notice, so the one that comes after a notice swiped away starts in place.
        val swipe = remember(data) { SwipeToDismissBoxState(SwipeToDismissBoxValue.Settled, swipeThreshold) }

        SwipeToDismissBox(
            state = swipe,
            // Nothing behind a notice being swiped: the screen shows through.
            backgroundContent = {},
            // The margin is outside what a swipe starts on, so a tap beside the notice still reaches the screen under it.
            // A swipe that starts on the notice near the screen's edge is the notice's, not the system's Back.
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).systemGestureExclusion(),
            onDismiss = { data.dismiss() },
        ) {
            Snackbar(
                // Swiped off, a notice moves by its own width, which leaves its far end in the margin at the screen's edge
                // while it fades: hidden at once instead.
                modifier = Modifier.graphicsLayer { alpha = if (swipe.settledValue == SwipeToDismissBoxValue.Settled) 1f else 0f },
                shape = MaterialTheme.shapes.medium,
                containerColor = if (isError) HcmColors.Danger else HcmColors.Ink,
                contentColor = HcmColors.Surface,
                dismissActionContentColor = HcmColors.Surface,
                action = action?.let {
                    {
                        TextButton(onClick = data::performAction, colors = ButtonDefaults.textButtonColors(contentColor = HcmColors.Surface)) {
                            Text(stringResource(it), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                },
                dismissAction = {
                    IconButton(onClick = data::dismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.notice_close), modifier = Modifier.size(20.dp))
                    }
                },
            ) {
                val text = when {
                    notice == null -> data.visuals.message
                    notice.quantity != null -> pluralStringResource(notice.messageRes, notice.quantity, *notice.args.toTypedArray())
                    notice.args.isEmpty() -> stringResource(notice.messageRes)
                    else -> stringResource(notice.messageRes, *notice.args.toTypedArray())
                }

                Text(text, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** Opens a link in whatever app handles it. Returns false when nothing can. */
fun Context.openUri(uri: Uri): Boolean =
    try {
        startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
