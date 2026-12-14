package com.northphoenix.hairdresserclientmanager.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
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
                    // Room above and below the pill, so that it sits clear of both cards' text.
                    1 -> {
                        Spacer(Modifier.height(6.dp))
                        Seam(stringResource(R.string.appointment_overlap_seam, shared))
                        Spacer(Modifier.height(6.dp))
                    }
                    else -> Seam(null)
                }
                card(appointment)
            }
        }
    }
}

/**
 * A dashed line across the block between two cards, with [pill] on it when there is one. It takes
 * no height: the pill reaches over the edges of the cards on both sides, drawn above the card
 * after it.
 */
@Composable
private fun Seam(pill: String?) {
    val line = HcmColors.WarningOutline.copy(alpha = 0.7f)

    Box(
        Modifier
            .fillMaxWidth()
            .height(0.dp)
            .zIndex(1f)
            .drawBehind {
                val dash = 4.dp.toPx()

                drawLine(line, Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash)))
            },
        contentAlignment = Alignment.Center,
    ) {
        pill?.let { text ->
            Surface(
                Modifier.wrapContentHeight(unbounded = true).padding(horizontal = 16.dp),
                shape = CircleShape,
                color = HcmColors.WarningSoft,
                border = BorderStroke(1.dp, HcmColors.WarningOutline),
            ) {
                Row(
                    Modifier.heightIn(min = 26.dp).padding(horizontal = 11.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(Icons.Rounded.WarningAmber, contentDescription = null, modifier = Modifier.size(15.dp), tint = HcmColors.Warning)
                    Text(
                        text,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = HcmColors.Warning,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
