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
 * Without [framed] it has no frame of its own: it is one of the cards of a block of Appointments
 * that overlap ([OverlappingCards]), which frames them all.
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
    framed: Boolean = true,
) {
    val format = LocalTimeFormat.current
    // Named by a Client who is in it, also when its primary Client is not (AppointmentClients.Fault).
    val name = AppointmentClients.leadName(appointment)
    val others = AppointmentClients.othersCount(appointment)

    HcmCard(modifier.fillMaxWidth(), onClick = onClick, contentPadding = PaddingValues(0.dp), framed = framed) {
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
        if (onOutcome != null) {
            OutcomeChips(name, onOutcome, Modifier.padding(start = 18.dp, end = 18.dp, bottom = 16.dp))
        } else if (onRemind != null) {
            RemindButton(name, onRemind, reminded, question, Modifier.padding(start = 18.dp, end = 18.dp, bottom = 16.dp))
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
 * of, as the chips of several cards sound alike. Only 'Completed', the usual one, has an icon. The
 * three go on one line: with that icon where they fit so (as on a 411 dp phone at the usual font
 * size), without it where only that makes them fit (as on a 360 dp phone, also with bold text), and
 * on to the next line, icon and all, where they do not fit even so (as at a large font size).
 */
@Composable
private fun OutcomeChips(name: String, onOutcome: (AppointmentStatus) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Hairline()
        Layout(
            content = { HomeOutcomes.choices.forEach { outcome -> OutcomeChip(outcome, name, onOutcome) } },
            measurePolicy = OutcomeChipsPolicy,
        )
    }
}

@Composable
private fun OutcomeChip(outcome: AppointmentStatus, name: String, onOutcome: (AppointmentStatus) -> Unit) {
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
        Layout(
            content = {
                if (outcome == AppointmentStatus.COMPLETED) {
                    Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                }
                Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
            },
            modifier = Modifier.heightIn(min = 40.dp).padding(horizontal = 12.dp, vertical = 8.dp),
            measurePolicy = IconIfRoomPolicy,
        )
    }
}

/**
 * A chip's label (the last child) after its icon (the first, if there are two) while there is room
 * for both, and alone where there is room for the label only. The widest it asks to be
 * (maxIntrinsicWidth) is with the icon; the narrowest (minIntrinsicWidth) is the label alone on its
 * one line, so that [OutcomeChipsPolicy] can tell whether leaving the icon out makes the chips fit.
 */
private object IconIfRoomPolicy : MeasurePolicy {
    private val gap = 6.dp

    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val text = measurables.last().measure(loose)
        val icon = if (measurables.size > 1) measurables.first().measure(loose) else null
        val gap = gap.roundToPx()
        val shown = icon?.takeIf { it.width + gap + text.width <= constraints.maxWidth }
        val width = (if (shown != null) shown.width + gap + text.width else text.width).coerceIn(constraints.minWidth, constraints.maxWidth)
        val height = maxOf(text.height, shown?.height ?: 0).coerceIn(constraints.minHeight, constraints.maxHeight)

        return layout(width, height) {
            shown?.placeRelative(0, (height - shown.height) / 2)
            text.placeRelative(if (shown != null) shown.width + gap else 0, (height - text.height) / 2)
        }
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        measurables.last().maxIntrinsicWidth(height)

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        measurables.last().maxIntrinsicWidth(height) + if (measurables.size > 1) measurables.first().maxIntrinsicWidth(height) + gap.roundToPx() else 0

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        shownAt(measurables, width).maxOf { it.minIntrinsicHeight(width) }

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        shownAt(measurables, width).maxOf { it.maxIntrinsicHeight(width) }

    /** What is shown in [width]: the label, and the icon too where there is room for both, as measure() decides. */
    private fun Density.shownAt(measurables: List<IntrinsicMeasurable>, width: Int): List<IntrinsicMeasurable> {
        val text = measurables.last()
        val icon = measurables.takeIf { it.size > 1 }?.first()
        val room = icon != null && icon.maxIntrinsicWidth(Constraints.Infinity).toLong() + gap.roundToPx() + text.maxIntrinsicWidth(Constraints.Infinity) <= width

        return if (room) listOf(icon!!, text) else listOf(text)
    }
}

/**
 * The outcome chips [gap] apart: on one line each as wide as it asks to be when they fit so; on one
 * line each as narrow as it goes (the icon left out) when only that makes them fit; otherwise each
 * as wide as it asks to be, going on to the next line where the line is full. The intrinsic sizes
 * follow the same rule, so a card sized by them (IntrinsicSize) is as tall as the chips it shows.
 */
private object OutcomeChipsPolicy : MeasurePolicy {
    private val gap = 8.dp

    /**
     * The width each chip has on a line of [maxWidth]: its narrowest when only that puts all of them
     * on one line, else its widest, at most the line.
     */
    private fun Density.widths(measurables: List<IntrinsicMeasurable>, maxWidth: Int): List<Int> {
        val gaps = gap.roundToPx() * (measurables.size - 1).coerceAtLeast(0)
        val widest = measurables.map { it.maxIntrinsicWidth(Constraints.Infinity) }
        val narrowest = measurables.map { it.minIntrinsicWidth(Constraints.Infinity) }
        val narrowOnOneLine = maxWidth != Constraints.Infinity && widest.sum() + gaps > maxWidth && narrowest.sum() + gaps <= maxWidth

        return if (narrowOnOneLine) narrowest else widest.map { minOf(it, maxWidth) }
    }

    /** The chips of these [widths], by index, line by line: each after the last one on its line while it fits there. */
    private fun Density.lines(widths: List<Int>, maxWidth: Int): List<List<Int>> {
        val gap = gap.roundToPx()
        val lines = mutableListOf(mutableListOf<Int>())
        var lineWidth = 0

        widths.forEachIndexed { index, width ->
            if (lines.last().isNotEmpty() && lineWidth.toLong() + gap + width > maxWidth) {
                lines += mutableListOf<Int>()
                lineWidth = 0
            }
            lineWidth += (if (lines.last().isEmpty()) 0 else gap) + width
            lines.last() += index
        }

        return lines
    }

    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val gap = gap.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables = widths(measurables, constraints.maxWidth).mapIndexed { index, width ->
            measurables[index].measure(loose.copy(maxWidth = width))
        }
        val lines = lines(placeables.map { it.width }, constraints.maxWidth)
        val lineHeights = lines.map { line -> line.maxOfOrNull { placeables[it].height } ?: 0 }
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else placeables.sumOf { it.width } + gap * (placeables.size - 1).coerceAtLeast(0)
        val height = (lineHeights.sum() + gap * (lines.size - 1)).coerceIn(constraints.minHeight, constraints.maxHeight)

        return layout(width.coerceAtLeast(constraints.minWidth), height) {
            var y = 0

            lines.forEachIndexed { index, line ->
                var x = 0

                line.forEach { chip ->
                    val placeable = placeables[chip]

                    placeable.placeRelative(x, y + (lineHeights[index] - placeable.height) / 2)
                    x += placeable.width + gap
                }
                y += lineHeights[index] + gap
            }
        }
    }

    /** The narrowest the chips go: each on a line of its own, as narrow as it goes. */
    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        measurables.maxOfOrNull { it.minIntrinsicWidth(height) } ?: 0

    /** The widest they ask to be: all on one line, each as wide as it asks to be. */
    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        measurables.sumOf { it.maxIntrinsicWidth(height) } + gap.roundToPx() * (measurables.size - 1).coerceAtLeast(0)

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        heightAt(measurables, width) { measurable, chipWidth -> measurable.minIntrinsicHeight(chipWidth) }

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        heightAt(measurables, width) { measurable, chipWidth -> measurable.maxIntrinsicHeight(chipWidth) }

    /** How tall the chips are on lines of [width], each line as tall as its tallest chip by [heightOf]. */
    private fun Density.heightAt(measurables: List<IntrinsicMeasurable>, width: Int, heightOf: (IntrinsicMeasurable, Int) -> Int): Int {
        val widths = widths(measurables, width)
        val lines = lines(widths, width)

        return lines.sumOf { line -> line.maxOfOrNull { heightOf(measurables[it], widths[it]) } ?: 0 } + gap.roundToPx() * (lines.size - 1)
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
