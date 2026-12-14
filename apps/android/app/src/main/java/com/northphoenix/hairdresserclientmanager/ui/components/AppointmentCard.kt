package com.northphoenix.hairdresserclientmanager.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.northphoenix.hairdresserclientmanager.R
import com.northphoenix.hairdresserclientmanager.data.Appointment
import com.northphoenix.hairdresserclientmanager.data.AppointmentStatus
import com.northphoenix.hairdresserclientmanager.data.LocationType
import com.northphoenix.hairdresserclientmanager.domain.AppointmentClients
import com.northphoenix.hairdresserclientmanager.domain.HomeOutcomes
import com.northphoenix.hairdresserclientmanager.domain.AppointmentTotals
import com.northphoenix.hairdresserclientmanager.domain.Money
import com.northphoenix.hairdresserclientmanager.domain.OneLine
import com.northphoenix.hairdresserclientmanager.domain.ServiceNames
import com.northphoenix.hairdresserclientmanager.i18n.label
import com.northphoenix.hairdresserclientmanager.ui.LocalTimeFormat
import com.northphoenix.hairdresserclientmanager.ui.theme.HcmColors
import com.northphoenix.hairdresserclientmanager.ui.theme.colors

val LocationType.icon get() = if (this == LocationType.AT_HOME) Icons.Rounded.Home else Icons.Rounded.Storefront

/**
 * The address a card shows after "At home": where the Stylist goes, on one line. None in the
 * salon, so the card says only "In the salon": a Scheduled one is at the salon address the Stylist
 * has now, the same on every such card. A past one keeps the address the salon had then, which
 * after a move is another, and the card does not tell them apart; the Appointment screen shows
 * the address of each, with its map button.
 */
fun cardAddress(appointment: Appointment): String =
    if (appointment.locationType == LocationType.AT_HOME) OneLine.address(appointment.locationAddress) else ""

/**
 * One Appointment in a list: time on the left, who/where/what on the right. With [onOutcome] the
 * card ends in a row of outcome chips ([HomeOutcomes.choices]), and a tap on one gives it that
 * outcome; a tap anywhere else still opens the Appointment. With [onRemind] it ends in a
 * 'Remind' button instead (a card is not given both: one is for an Appointment that has started,
 * the other for one that has not), with the time of the last reminder beside it when there was one.
 * With [overlapping], the other Scheduled Appointments of its day at its time (see `DayOverlaps`),
 * a warning across the card names them, above either.
 */
@Composable
fun AppointmentCard(
    appointment: Appointment,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showDate: Boolean = false,
    onOutcome: ((AppointmentStatus) -> Unit)? = null,
    onRemind: (() -> Unit)? = null,
    /** With [onRemind]: when the reminder went already ("Reminded 19:30"), which the button then offers to send again. */
    reminded: String? = null,
    /** With [onRemind]: what to check before the reminder goes, as it would send it to the Client (a start at night), over the button. */
    question: CardQuestion? = null,
    overlapping: List<Appointment> = emptyList(),
) {
    val format = LocalTimeFormat.current
    // Named by a Client who is in it, also when its primary Client is not (AppointmentClients.Fault).
    val name = AppointmentClients.leadName(appointment)
    val others = AppointmentClients.othersCount(appointment)

    HcmCard(modifier.fillMaxWidth(), onClick = onClick, contentPadding = PaddingValues(0.dp)) {
        Row(Modifier.height(IntrinsicSize.Min).padding(vertical = 16.dp)) {
            Column(
                Modifier.widthIn(min = 84.dp).padding(start = 18.dp, end = 14.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (showDate) {
                    Kicker(format.shortDate(format.zoned(appointment.startsAt).toLocalDate()), color = appointment.status.colors().content)
                }
                Text(format.time(appointment.startsAt), style = MaterialTheme.typography.headlineMedium)
                appointment.endsAt?.let {
                    Text(format.time(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Box(Modifier.width(3.dp).fillMaxHeight().clip(CircleShape).background(appointment.status.colors().content.copy(alpha = 0.7f)))
            Column(Modifier.weight(1f).padding(start = 14.dp, end = 18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        name,
                        modifier = Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.titleLarge,
                        // Two lines: at a large font one line holds only the first name ("Наташа Ор…").
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (others > 0) {
                        Tag("+$others")
                    }
                }
                IconLine(
                    appointment.locationType.icon,
                    listOf(stringResource(appointment.locationType.label), cardAddress(appointment)).filter { it.isNotBlank() }.joinToString(" · "),
                    // An at-home address is where the Stylist goes and differs from card to card, so it may take a second line.
                    maxLines = 2,
                )
                val services = ServiceNames.line(appointment.services)
                if (services.isNotEmpty()) {
                    // Up to three lines: the name of one Service Menu Item can fill a line ("Покраска в один цвет
                    // средний волос"), so on one line the card showed only the first Service. A longer list is cut on the third.
                    IconLine(Icons.Rounded.ContentCut, services, maxLines = 3)
                }
                Spacer(Modifier.height(2.dp))
                StatusAndAmount {
                    StatusChip(appointment.status)
                    // The price of the Services and the Tip together, the Tip also apart under it.
                    if (AppointmentTotals.hasAmount(appointment)) {
                        Column(horizontalAlignment = Alignment.End) {
                            Text(Money.format(AppointmentTotals.totalCents(appointment)), style = MaterialTheme.typography.titleMedium)
                            appointment.tipCents?.let { tip ->
                                Text(
                                    stringResource(R.string.appointment_tip_included, Money.formatShort(tip)),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
        if (overlapping.isNotEmpty()) {
            OverlapStrip(overlapping, Modifier.padding(start = 18.dp, end = 18.dp, bottom = 16.dp))
        }
        if (onOutcome != null) {
            OutcomeChips(name, onOutcome, Modifier.padding(start = 18.dp, end = 18.dp, bottom = 16.dp))
        } else if (onRemind != null) {
            RemindButton(name, onRemind, reminded, question, Modifier.padding(start = 18.dp, end = 18.dp, bottom = 16.dp))
        }
    }
}

/**
 * "Time overlap", as the Appointment screen's warning is titled, in the colours of a warning across
 * the card, and under it each of [overlapping] by its start and the Client its card is named by
 * ("10:00 · Emily Carter"), on a line of its own: the day's list has them both.
 */
@Composable
private fun OverlapStrip(overlapping: List<Appointment>, modifier: Modifier = Modifier) {
    val format = LocalTimeFormat.current

    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = HcmColors.WarningSoft) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Rounded.WarningAmber, contentDescription = null, modifier = Modifier.padding(top = 1.dp).size(18.dp), tint = HcmColors.Warning)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.appointment_overlap_title), style = MaterialTheme.typography.bodyMedium, color = HcmColors.Warning)
                overlapping.forEach { other ->
                    Text(
                        format.time(other.startsAt) + " · " + AppointmentClients.leadName(other),
                        style = MaterialTheme.typography.titleSmall,
                        color = HcmColors.Ink,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * A question on a card: [text] says what to check, [action] ([onAction]) puts it right in one tap,
 * and [secondAction] ([onSecondAction]), when there is one, answers that it is right as it is.
 */
data class CardQuestion(
    val text: String,
    val action: String,
    val onAction: () -> Unit,
    val actionEnabled: Boolean = true,
    val secondAction: String? = null,
    val onSecondAction: () -> Unit = {},
)

/**
 * The Client Reminder in one tap, under a hairline: opens the SMS app with the message ready.
 * It is read out with the Client the card is of, as the buttons of several cards sound alike.
 * A [question] about what the reminder would say comes first.
 */
@Composable
private fun RemindButton(name: String, onRemind: () -> Unit, reminded: String?, question: CardQuestion?, modifier: Modifier = Modifier) {
    val label = stringResource(if (reminded == null) R.string.home_remind else R.string.home_remind_again)
    val description = stringResource(R.string.home_outcome_chip_description, label, name)

    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Hairline()
        question?.let { CardQuestionBox(it) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            Surface(
                onClick = onRemind,
                modifier = Modifier.semantics {
                    role = Role.Button
                    contentDescription = description
                },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Row(
                    Modifier.heightIn(min = 40.dp).padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Rounded.Sms, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
            reminded?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = HcmColors.Success) }
        }
    }
}

/**
 * [question] in the colours of a warning, its actions under the text at the end, side by side, or
 * one under the other when they do not fit on one line.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CardQuestionBox(question: CardQuestion) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = HcmColors.WarningSoft) {
        Column(Modifier.padding(start = 12.dp, top = 10.dp, end = 4.dp)) {
            Row(Modifier.padding(end = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.WarningAmber, contentDescription = null, modifier = Modifier.padding(top = 1.dp).size(18.dp), tint = HcmColors.Warning)
                Text(question.text, style = MaterialTheme.typography.bodyMedium, color = HcmColors.Ink)
            }
            FlowRow(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.End) {
                question.secondAction?.let { TextAction(it, onClick = question.onSecondAction) }
                TextAction(question.action, onClick = question.onAction, enabled = question.actionEnabled)
            }
        }
    }
}

/**
 * The outcomes a card offers, under a hairline. Each chip is read out with the Client the card is
 * of, as the chips of several cards sound alike. Only 'Completed', the usual one, has an icon: so
 * the three fit on one line of a phone at the usual font size, and go on to the next one beyond it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OutcomeChips(name: String, onOutcome: (AppointmentStatus) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Hairline()
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            HomeOutcomes.choices.forEach { outcome ->
                val label = stringResource(outcome.label)
                val description = stringResource(R.string.home_outcome_chip_description, label, name)

                Surface(
                    onClick = { onOutcome(outcome) },
                    modifier = Modifier.semantics {
                        role = Role.Button
                        contentDescription = description
                    },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Row(
                        Modifier.heightIn(min = 40.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (outcome == AppointmentStatus.COMPLETED) {
                            Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
            }
        }
    }
}

/**
 * The last line of a card: the status chip at the start and the amount at the end. When the two
 * do not fit beside each other, the amount goes on a line of its own under the chip. Each is
 * measured with the whole width, so the amount is never broken to fit what the chip leaves over;
 * in a Row it was, in the middle of the number, with a long chip text or a large font.
 */
@Composable
private fun StatusAndAmount(content: @Composable () -> Unit) = Layout(content, measurePolicy = StatusAndAmountPolicy)

private object StatusAndAmountPolicy : MeasurePolicy {
    private val between = 8.dp
    private val lineSpacing = 6.dp

    /** Whether items of these widths go on one line of [width]. */
    private fun Density.onOneLine(widths: List<Int>, width: Int) = widths.sum().toLong() + between.roundToPx() * (widths.size - 1) <= width

    private fun Density.heightOf(heights: List<Int>, onOneLine: Boolean) =
        if (onOneLine) heights.maxOrNull() ?: 0 else heights.sum() + lineSpacing.roundToPx() * (heights.size - 1)

    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
        val onOneLine = onOneLine(placeables.map { it.width }, constraints.maxWidth)
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else placeables.sumOf { it.width } + between.roundToPx() * (placeables.size - 1).coerceAtLeast(0)
        val height = heightOf(placeables.map { it.height }, onOneLine)

        return layout(width, height) {
            var y = 0

            placeables.forEachIndexed { index, placeable ->
                val x = if (index == 0) 0 else width - placeable.width

                placeable.placeRelative(x, if (onOneLine) (height - placeable.height) / 2 else y)
                y += placeable.height + lineSpacing.roundToPx()
            }
        }
    }

    // The card takes its height from this (IntrinsicSize.Min), so it has to be the height measure() arrives at.
    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int {
        val widths = measurables.map { minOf(it.maxIntrinsicWidth(Constraints.Infinity), width) }

        return heightOf(measurables.map { it.minIntrinsicHeight(width) }, onOneLine(widths, width))
    }

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int = minIntrinsicHeight(measurables, width)
}
