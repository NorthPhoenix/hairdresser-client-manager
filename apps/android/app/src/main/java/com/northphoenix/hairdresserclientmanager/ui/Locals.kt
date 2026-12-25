package com.northphoenix.hairdresserclientmanager.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.northphoenix.hairdresserclientmanager.R
import com.northphoenix.hairdresserclientmanager.data.Appointment
import com.northphoenix.hairdresserclientmanager.domain.TimeFormat
import com.northphoenix.hairdresserclientmanager.state.Read
import com.northphoenix.hairdresserclientmanager.ui.theme.HcmColors
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale
import kotlin.math.max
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
        val actionLabel = notice?.actionRes?.let { stringResource(it) }
        val text = when {
            notice == null -> data.visuals.message
            notice.quantity != null -> pluralStringResource(notice.messageRes, notice.quantity, *notice.args.toTypedArray())
            notice.args.isEmpty() -> stringResource(notice.messageRes)
            else -> stringResource(notice.messageRes, *notice.args.toTypedArray())
        }
        val swipeThreshold = SwipeToDismissBoxDefaults.positionalThreshold
        // Its own for each notice, so the one that comes after a notice swiped away starts in place.
        val swipe = remember(data) { SwipeToDismissBoxState(SwipeToDismissBoxValue.Settled, swipeThreshold) }

        BoxWithConstraints {
            val buttonUnderText = actionLabel != null && !wordsFitBeside(text, actionLabel, maxWidth - NoticeMargin * 2)

            SwipeToDismissBox(
                state = swipe,
                // Nothing behind a notice being swiped: the screen shows through.
                backgroundContent = {},
                // The margin is outside what a swipe starts on, so a tap beside the notice still reaches the screen under it.
                // A swipe that starts on the notice near the screen's edge is the notice's, not the system's Back.
                modifier = Modifier.padding(horizontal = NoticeMargin, vertical = 8.dp).systemGestureExclusion(),
                onDismiss = { data.dismiss() },
            ) {
                Snackbar(
                    // Swiped off, a notice moves by its own width, which on a phone leaves its far end in the margin at the
                    // screen's edge while it fades: hidden at once instead.
                    modifier = Modifier.graphicsLayer { alpha = if (swipe.settledValue == SwipeToDismissBoxValue.Settled) 1f else 0f },
                    actionOnNewLine = buttonUnderText,
                    shape = MaterialTheme.shapes.medium,
                    containerColor = if (isError) HcmColors.Danger else HcmColors.Ink,
                    contentColor = HcmColors.Surface,
                    dismissActionContentColor = HcmColors.Surface,
                    action = actionLabel?.let {
                        {
                            TextButton(onClick = data::performAction, colors = ButtonDefaults.textButtonColors(contentColor = HcmColors.Surface)) {
                                Text(it, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    },
                    dismissAction = {
                        IconButton(onClick = data::dismiss) {
                            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.notice_close), modifier = Modifier.size(20.dp))
                        }
                    },
                ) {
                    Text(text, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

/** Between a notice and the screen's sides. */
private val NoticeMargin = 16.dp

/**
 * Where a line of text can break: at a space, or after a hyphen (which stays on the line before) unless a digit
 * follows it, as Android keeps a number such as «345-67-89» whole.
 */
private val LineBreaks = Regex("""[ \t\n]+|(?<=-)(?!\d)""")

/**
 * Whether each word of [text] fits on a line beside the notice's button ([actionLabel]) and its X, in a notice
 * [width] wide. At the largest text sizes on a narrow phone it does not, and a word would be broken in the middle,
 * so the button and the X go under the text instead.
 */
@Composable
private fun wordsFitBeside(text: String, actionLabel: String, width: Dp): Boolean {
    // Measured once per notice (the result is remembered), so the measurer keeps no layouts of its own.
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val textStyle = MaterialTheme.typography.bodyMedium
    val labelStyle = MaterialTheme.typography.labelLarge
    val density = LocalDensity.current

    return remember(measurer, text, actionLabel, width, textStyle, labelStyle, density) {
        with(density) {
            // The pieces a line can break between.
            val widestWord = text.split(LineBreaks).maxOf { measurer.measure(it, textStyle).size.width }
            // Material's text button: its label with 12 dp on each side, at least 58 dp wide.
            val button = max(measurer.measure(actionLabel, labelStyle).size.width + 12.dp.roundToPx() * 2, 58.dp.roundToPx())
            // Material's notice on one row: 16 dp, then at most 600 dp for the text, the button and the X (48 dp).
            val textWidth = min(width - 16.dp, 600.dp).roundToPx() - button - 48.dp.roundToPx()

            widestWord <= textWidth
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
