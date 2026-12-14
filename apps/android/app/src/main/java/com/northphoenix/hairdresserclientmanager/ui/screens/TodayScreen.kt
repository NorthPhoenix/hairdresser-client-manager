package com.northphoenix.hairdresserclientmanager.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.northphoenix.hairdresserclientmanager.R
import com.northphoenix.hairdresserclientmanager.data.Appointment
import com.northphoenix.hairdresserclientmanager.domain.AppUpdates
import com.northphoenix.hairdresserclientmanager.domain.BatchReminders
import com.northphoenix.hairdresserclientmanager.domain.ClientReminder
import com.northphoenix.hairdresserclientmanager.domain.DayOverlaps
import com.northphoenix.hairdresserclientmanager.domain.HomeOutcomes
import com.northphoenix.hairdresserclientmanager.domain.HomeTomorrow
import com.northphoenix.hairdresserclientmanager.domain.NightStart
import com.northphoenix.hairdresserclientmanager.domain.ReminderLog
import com.northphoenix.hairdresserclientmanager.state.AppViewModel
import com.northphoenix.hairdresserclientmanager.state.LoadState
import com.northphoenix.hairdresserclientmanager.ui.LocalTimeFormat
import com.northphoenix.hairdresserclientmanager.ui.composeClientReminder
import com.northphoenix.hairdresserclientmanager.ui.components.AppointmentCard
import com.northphoenix.hairdresserclientmanager.ui.components.CardQuestion
import com.northphoenix.hairdresserclientmanager.ui.components.DaySegment
import com.northphoenix.hairdresserclientmanager.ui.components.EmptyState
import com.northphoenix.hairdresserclientmanager.ui.components.LoadFailed
import com.northphoenix.hairdresserclientmanager.ui.components.ScreenPadding
import com.northphoenix.hairdresserclientmanager.ui.components.ScreenTitle
import com.northphoenix.hairdresserclientmanager.ui.components.Tag
import com.northphoenix.hairdresserclientmanager.ui.components.TextAction
import com.northphoenix.hairdresserclientmanager.ui.components.rememberNow
import com.northphoenix.hairdresserclientmanager.ui.theme.HcmColors
import java.time.Instant

/**
 * Home View: today's Appointments plus past ones still marked scheduled, which need an outcome.
 * The card of a Scheduled Appointment whose start time has come offers its outcomes, and a day
 * with several unresolved Appointments can complete them all at once. Under them, tomorrow's
 * Scheduled Appointments, each with a one-tap Client Reminder; one that starts at night asks about
 * its time first, as the reminder would send it (see [NightStart]). The cards of today or of tomorrow
 * that overlap are joined into one block until the time they share is over ([DayOverlaps]). Above all
 * of it, when there is one, a card about the app itself: what the last update changed, or a newer version.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodayScreen(viewModel: AppViewModel, onOpenAppointment: (String) -> Unit, onOpenCalendarIntegration: () -> Unit) {
    val format = LocalTimeFormat.current
    val home by viewModel.home.collectAsStateWithLifecycle()
    val appointments = home.data.orEmpty()
    val load = home.state
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()
    // The day the list was loaded for: the view model moves both on together when the day ends.
    val today by viewModel.today.collectAsStateWithLifecycle()
    // A card of today offers its outcomes from its start time on.
    val now by rememberNow()
    // A past card given an outcome leaves at once, as the list read after the change will have it.
    val (unresolved, todays) = remember(appointments, today, format) { HomeOutcomes.sections(appointments, today, format.zone) }
    // Tomorrow's Scheduled Appointments, in the Stylist's timezone. A day that has not loaded, or failed, has no section.
    val tomorrowRead by viewModel.tomorrow.collectAsStateWithLifecycle()
    val tomorrows = remember(tomorrowRead.data) { HomeTomorrow.scheduled(tomorrowRead.data.orEmpty()) }
    // Today's and tomorrow's cards, those that overlap joined into one block until the time they share is over:
    // every booking made, here or elsewhere, not only the last answer.
    val todaySegments = remember(todays, now) { DayOverlaps.segments(todays, now) }
    val tomorrowSegments = remember(tomorrows, now) { DayOverlaps.segments(tomorrows, now) }
    val context = LocalContext.current
    // The Appointments reminded, kept on this device: a card says when, and 'Remind all' starts without them checked.
    val reminded by viewModel.reminders.log.collectAsStateWithLifecycle()
    val remindable = remember(tomorrows, now) { BatchReminders.remindable(tomorrows, now) }
    var remindingAll by rememberSaveable { mutableStateOf(false) }
    // The starts at night the Stylist said are right, on this device: their cards ask no more.
    val keptNightStarts by rememberKeptNightStarts()
    val nightStarts = remember(context) { KeptNightStarts(context) }
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val unresolvedDays = remember(unresolved, format) { HomeOutcomes.byDay(unresolved, format.zone) }
    // A newer version, or "What's new" after an update: one card at the top, never in the way.
    val updateCard by viewModel.appUpdateCard.collectAsStateWithLifecycle()
    // A newer version she put off: a small download button in the corner instead of the card.
    val newerApp by viewModel.newerApp.collectAsStateWithLifecycle()
    val cornerUpdate = AppUpdates.cornerUpdate(newerApp, updateCard)
    // Google Calendar stopped being updated for a reason only she can put right: a card says so, until it is.
    val calendar by viewModel.calendarSync.state.collectAsStateWithLifecycle()

    PullToRefreshBox(isRefreshing = refreshing, onRefresh = viewModel::refresh, modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, top = 28.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                ScreenTitle(
                    title = stringResource(R.string.home_appointments_title),
                    kicker = format.longDay(today),
                    modifier = Modifier.padding(bottom = 10.dp),
                )
            }

            updateCard?.let { card ->
                item(key = "app-update") { AppUpdateHomeCard(card, viewModel, Modifier.animateItem()) }
            }

            if (calendar.connection != null && calendar.problem?.needsStylist == true) {
                item(key = "calendar-problem") { CalendarProblemHomeCard(calendar, onFix = onOpenCalendarIntegration, modifier = Modifier.animateItem()) }
            }

            when (val state = load) {
                is LoadState.Failed -> item { LoadFailed(state.message, onRetry = viewModel::retryLoad) }
                LoadState.Loaded -> if (unresolved.isEmpty() && todays.isEmpty()) {
                    item {
                        EmptyState(Icons.Rounded.EventAvailable, stringResource(R.string.appointments_empty_title), body = stringResource(R.string.home_empty_body))
                    }
                }
                else -> item { LoadingRow() }
            }

            if (unresolved.isNotEmpty()) {
                item(key = "unresolved-section") { ListSectionLabel(stringResource(R.string.home_unresolved_section), unresolved.size, warning = true) }
                unresolvedDays.forEach { day ->
                    if (day.closesAll) {
                        item(key = "close-day-${day.day}") {
                            CloseDayRow(
                                day = format.shortWeekday(day.day) + ", " + format.shortDate(day.day),
                                count = day.appointments.size,
                                onCompleteAll = { viewModel.completeAllFromHome(day.appointments) },
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }
                    items(day.appointments, key = { "unresolved-${it.id}" }) { appointment ->
                        AppointmentCard(
                            appointment,
                            onClick = { onOpenAppointment(appointment.id) },
                            showDate = true,
                            onOutcome = { viewModel.setOutcomeFromHome(appointment, it) },
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
            }

            if (todays.isNotEmpty()) {
                item(key = "today-section") { ListSectionLabel(stringResource(R.string.home_today_section), todays.size) }
                items(todaySegments, key = { "today-${it.key}" }) { segment ->
                    DaySegment(segment, Modifier.animateItem()) { appointment, modifier, framed ->
                        AppointmentCard(
                            appointment,
                            onClick = { onOpenAppointment(appointment.id) },
                            onOutcome = if (HomeOutcomes.needsOutcome(appointment, now)) {
                                { viewModel.setOutcomeFromHome(appointment, it) }
                            } else {
                                null
                            },
                            framed = framed,
                            modifier = modifier,
                        )
                    }
                }
            }

            if (tomorrows.isNotEmpty()) {
                item(key = "tomorrow-section") {
                    TomorrowHeader(tomorrows.size, onRemindAll = if (remindable.isNotEmpty()) ({ remindingAll = true }) else null)
                }
                items(tomorrowSegments, key = { "tomorrow-${it.key}" }) { segment ->
                    DaySegment(segment, Modifier.animateItem()) { appointment, modifier, framed ->
                        AppointmentCard(
                            appointment,
                            onClick = { onOpenAppointment(appointment.id) },
                            // The reminder is the same one as the Appointment screen's, to the primary Client.
                            onRemind = if (ClientReminder.canRemindInOneTap(appointment, now)) {
                                { composeClientReminder(context, viewModel, appointment, format.zone) }
                            } else {
                                null
                            },
                            reminded = ReminderLog.remindedAt(reminded, appointment)?.let { stringResource(R.string.reminded_at, format.stamp(it, now)) },
                            question = nightStartQuestion(
                                appointment,
                                keptNightStarts,
                                enabled = !busy,
                                onKeep = { nightStarts.keep(appointment.id, Instant.parse(appointment.startsAt)) },
                                onDayTime = { moveNightStartToDayTime(viewModel, appointment, format) },
                            ),
                            framed = framed,
                            modifier = modifier,
                        )
                    }
                }
            }
        }

        // Across from the new-Appointment button, centred on its height (56 dp, 16 dp above the tab bar).
        cornerUpdate?.let { offer ->
            AppUpdateCornerButton(offer, viewModel, Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = 20.dp))
        }
    }

    if (remindingAll) {
        BatchReminderSheet(viewModel, remindable, onDismiss = { remindingAll = false })
    }
}

/**
 * "Starts at 11:00 PM. Did you mean 11:00 AM?" with "Time is right" ([onKeep]) and "Change to 11:00 AM"
 * ([onDayTime]), for a card of an Appointment whose start at night is asked about ([NightStart.asks]),
 * as its Appointment screen asks; null for any other. A kept time is in [kept] from then on, on both.
 */
@Composable
private fun nightStartQuestion(
    appointment: Appointment,
    kept: Set<String>,
    enabled: Boolean,
    onKeep: () -> Unit,
    onDayTime: () -> Unit,
): CardQuestion? {
    val format = LocalTimeFormat.current

    if (!NightStart.asks(appointment, format.zone, kept)) {
        return null
    }
    val start = format.zoned(appointment.startsAt).toLocalTime()
    val dayTime = NightStart.dayTime(start) ?: return null

    return CardQuestion(
        text = stringResource(R.string.night_start_question, format.time(start), format.time(dayTime)),
        action = stringResource(R.string.night_start_change, format.time(dayTime)),
        onAction = onDayTime,
        actionEnabled = enabled,
        secondAction = stringResource(R.string.night_start_keep),
        onSecondAction = onKeep,
    )
}

/** "Tomorrow" with its count, and 'Remind all' ([onRemindAll]; null when no card can be reminded) beside it, or under it when it does not fit. */
@Composable
private fun TomorrowHeader(count: Int, onRemindAll: (() -> Unit)?) {
    if (onRemindAll == null) {
        ListSectionLabel(stringResource(R.string.home_tomorrow_section), count)
        return
    }

    TextBesideOrAbove {
        ListSectionLabel(stringResource(R.string.home_tomorrow_section), count)
        TextAction(stringResource(R.string.home_remind_all), onClick = onRemindAll, icon = Icons.Rounded.Sms)
    }
}

/** "Fri, Oct 16 — 3 Appointments need an outcome" with a button that completes all of them. [day] is the day as the row names it. */
@Composable
private fun CloseDayRow(day: String, count: Int, onCompleteAll: () -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = HcmColors.WarningSoft) {
        TextBesideOrAbove(Modifier.padding(start = 18.dp, end = 12.dp, top = 12.dp, bottom = 12.dp)) {
            val text = stringResource(R.string.home_day_not_closed, day, pluralStringResource(R.plurals.home_day_not_closed_count, count, count))
            val dayAt = text.indexOf(day)

            Text(
                buildAnnotatedString {
                    append(text)
                    // The day stands out, wherever the language puts it.
                    if (dayAt >= 0) {
                        addStyle(SpanStyle(fontWeight = FontWeight.Bold), dayAt, dayAt + day.length)
                    }
                },
                style = MaterialTheme.typography.bodyMedium,
                color = HcmColors.Warning,
            )
            Button(
                onClick = onCompleteAll,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = HcmColors.Ink, contentColor = HcmColors.Surface),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.home_complete_all), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/**
 * A text and a button: side by side while what the button leaves of the width holds each word of
 * the text whole, and the button under the text when it does not, as with a large font. Side by
 * side the text was broken inside its words to fit.
 */
@Composable
private fun TextBesideOrAbove(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val (text, button) = measurables
        val gap = 12.dp.roundToPx()
        val width = constraints.maxWidth
        val buttonPlaceable = button.measure(constraints.copy(minWidth = 0, minHeight = 0))
        val besideWidth = width - buttonPlaceable.width - gap

        if (besideWidth >= text.minIntrinsicWidth(Constraints.Infinity) && besideWidth >= 96.dp.roundToPx()) {
            val textPlaceable = text.measure(Constraints(maxWidth = besideWidth))
            val height = maxOf(textPlaceable.height, buttonPlaceable.height)

            layout(width, height) {
                textPlaceable.placeRelative(0, (height - textPlaceable.height) / 2)
                buttonPlaceable.placeRelative(width - buttonPlaceable.width, (height - buttonPlaceable.height) / 2)
            }
        } else {
            val textPlaceable = text.measure(Constraints(maxWidth = width))

            layout(width, textPlaceable.height + gap + buttonPlaceable.height) {
                textPlaceable.placeRelative(0, 0)
                buttonPlaceable.placeRelative(0, textPlaceable.height + gap)
            }
        }
    }
}

/**
 * [count] is null while the list is not loaded: a number, even 0, would say that it is. The count
 * keeps its place beside a [title] of any length, which goes on as many lines as it takes.
 */
@Composable
fun ListSectionLabel(title: String, count: Int?, modifier: Modifier = Modifier, warning: Boolean = false) {
    Row(
        modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, modifier = Modifier.weight(1f, fill = false), style = MaterialTheme.typography.headlineSmall)
        if (count != null) {
            Tag(
                count.toString(),
                content = if (warning) HcmColors.Warning else MaterialTheme.colorScheme.onSurfaceVariant,
                container = if (warning) HcmColors.WarningSoft else MaterialTheme.colorScheme.surfaceVariant,
            )
        }
    }
}

@Composable
fun LoadingRow(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(strokeWidth = 2.5.dp)
    }
}
