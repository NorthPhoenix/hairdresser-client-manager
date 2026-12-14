package com.northphoenix.hairdresserclientmanager.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.northphoenix.hairdresserclientmanager.R
import com.northphoenix.hairdresserclientmanager.data.Appointment
import com.northphoenix.hairdresserclientmanager.domain.DayOverlaps
import com.northphoenix.hairdresserclientmanager.ui.LocalTimeFormat
import com.northphoenix.hairdresserclientmanager.ui.theme.HcmColors

/**
 * One part of a day's list ([DayOverlaps.segments]): [card] on its own, or the block of the cards of
 * Appointments that overlap. [card] is given the Appointment, the modifier for it, and whether it
 * has a frame of its own (false inside a block).
 */
@Composable
fun DaySegment(segment: DayOverlaps.Segment, modifier: Modifier = Modifier, card: @Composable (Appointment, Modifier, Boolean) -> Unit) {
    when (segment) {
        is DayOverlaps.Segment.One -> card(segment.appointment, modifier, true)
        is DayOverlaps.Segment.Overlapping -> OverlappingCards(segment, modifier) { card(it, Modifier, false) }
    }
}

/**
 * The cards of Appointments that overlap ([DayOverlaps.Segment.Overlapping]) joined into one block
 * with an amber outline: [card] draws each without a frame of its own (`framed = false`). On the
 * seam between the first two, a pill says that they overlap and when ("Overlapping · 2:00 PM –
 * 3:00 PM"), once for the whole block; the other seams are a dashed line. It takes about the height
 * of the gap the cards had between them, so a day with an overlap is hardly longer.
 */
@Composable
fun OverlappingCards(block: DayOverlaps.Segment.Overlapping, modifier: Modifier = Modifier, card: @Composable (Appointment) -> Unit) {
    val format = LocalTimeFormat.current
    val shared = format.time(block.from.toString()) + " – " + format.time(block.until.toString())

    Surface(
        modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.5.dp, HcmColors.WarningOutline),
    ) {
        Column {
            block.appointments.forEachIndexed { index, appointment ->
                when (index) {
                    0 -> Unit
                    1 -> Seam(stringResource(R.string.appointment_overlap_seam, shared))
                    else -> Seam(null)
                }
                card(appointment)
            }
        }
    }
}

/** How far the pill reaches into each of the cards beside it: less than their padding, so it stays clear of their text. */
private val PillReach = 7.dp

/**
 * A dashed line across the block between two cards, with [pill] on it when there is one. The pill
 * reaches [PillReach] over the edge of the card on either side, drawn above the card after it, and
 * the seam is as tall as the rest of it: taller when a large font sets the pill on two lines. The
 * pill takes no taps, so a tap on it opens the card under it as anywhere else on the card.
 */
@Composable
private fun Seam(pill: String?) {
    val line = HcmColors.WarningOutline.copy(alpha = 0.7f)

    Layout(
        content = { pill?.let { Pill(it) } },
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(1f)
            .drawBehind {
                val dash = 4.dp.toPx()
                val y = size.height / 2

                drawLine(line, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash)))
            },
    ) { measurables, constraints ->
        val placeable = measurables.firstOrNull()?.measure(constraints.copy(minWidth = 0, minHeight = 0))
        val height = ((placeable?.height ?: 0) - PillReach.roundToPx() * 2).coerceAtLeast(0)

        layout(constraints.maxWidth, height) {
            placeable?.place((constraints.maxWidth - placeable.width) / 2, (height - placeable.height) / 2)
        }
    }
}

/** "Overlapping · 2:00 PM – 3:00 PM" in the colours of a warning; on two lines when one does not hold it. */
@Composable
private fun Pill(text: String) {
    val shape = RoundedCornerShape(13.dp)

    Row(
        Modifier
            .padding(horizontal = 16.dp)
            .background(HcmColors.WarningSoft, shape)
            .border(1.dp, HcmColors.WarningOutline, shape)
            .heightIn(min = 26.dp)
            .padding(horizontal = 11.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(Icons.Rounded.WarningAmber, contentDescription = null, modifier = Modifier.size(15.dp), tint = HcmColors.Warning)
        Text(
            text,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = HcmColors.Warning,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
