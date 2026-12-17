package com.northphoenix.hairdresserclientmanager.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.EventBusy
import androidx.compose.material.icons.rounded.PersonOff
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.northphoenix.hairdresserclientmanager.R
import com.northphoenix.hairdresserclientmanager.data.AppointmentStatus
import com.northphoenix.hairdresserclientmanager.i18n.label
import com.northphoenix.hairdresserclientmanager.ui.components.HcmCard
import com.northphoenix.hairdresserclientmanager.ui.components.Kicker
import com.northphoenix.hairdresserclientmanager.ui.components.SideBySideOrStacked
import com.northphoenix.hairdresserclientmanager.ui.components.fittedTextStyle
import com.northphoenix.hairdresserclientmanager.ui.theme.HcmColors
import com.northphoenix.hairdresserclientmanager.ui.theme.colors

/**
 * The «Статус» card of the Appointment screen. While the Appointment is Scheduled it offers the
 * outcomes as buttons: «Завершена», the usual one, first and at the card's full width, then
 * «Отменена» and «Неявка», in the order the Home cards offer them. Once it has another status the
 * card shows that status in its colours, with «Изменить» for a menu of the other three. A tap asks
 * for a status ([onPick]); what follows (the question before an outcome of an Appointment that
 * has not started, the save) is the screen's.
 */
@Composable
fun AppointmentStatusCard(current: AppointmentStatus, onPick: (AppointmentStatus) -> Unit) {
    val described = stringResource(R.string.appointment_status_description, stringResource(current.label))

    HcmCard {
        // TalkBack hears the status from this node, as a live region: after a tap the button it was on is gone. The node
        // stays when the status changes, so its description changes in place, which is what Compose reads out; touching
        // what the card shows of the status reaches it too. What is inside says the status again only to the eye.
        AnimatedContent(
            targetState = current,
            modifier = Modifier.semantics {
                contentDescription = described
                heading()
                liveRegion = LiveRegionMode.Polite
            },
            transitionSpec = { fadeIn(tween(220, delayMillis = 90)) togetherWith fadeOut(tween(90)) },
            label = "status",
        ) { status ->
            if (status == AppointmentStatus.SCHEDULED) {
                Outcomes(onPick)
            } else {
                Result(status, onPick)
            }
        }
    }
}

/**
 * A Scheduled Appointment's outcomes: «Завершена» over «Отменена» and «Неявка», which go one under
 * the other where they would not fit side by side with their labels on one line.
 */
@Composable
private fun Outcomes(onPick: (AppointmentStatus) -> Unit) {
    BoxWithConstraints {
        val completed = stringResource(AppointmentStatus.COMPLETED.label)
        // At the largest font sizes the label gets smaller rather than break inside the word.
        val completedStyle = fittedTextStyle(listOf(completed), MaterialTheme.typography.labelLarge, maxWidth - MainButtonChrome)

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Kicker(stringResource(R.string.appointment_status_label), Modifier.clearAndSetSemantics {})
            Button(
                onClick = { onPick(AppointmentStatus.COMPLETED) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(containerColor = HcmColors.Success, contentColor = HcmColors.Surface),
                contentPadding = PaddingValues(horizontal = ButtonPadding, vertical = 8.dp),
            ) {
                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(CheckSize))
                Text(completed, style = completedStyle, modifier = Modifier.padding(start = IconGap), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
            SideBySideOrStacked(Modifier.fillMaxWidth()) {
                listOf(AppointmentStatus.CANCELED, AppointmentStatus.NO_SHOW).forEach { status ->
                    OutlinedButton(
                        onClick = { onPick(status) },
                        modifier = Modifier.heightIn(min = 50.dp),
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                        contentPadding = PaddingValues(horizontal = ButtonPadding, vertical = 8.dp),
                    ) {
                        Icon(status.icon, contentDescription = null, modifier = Modifier.size(19.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(stringResource(status.label), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
        }
    }
}

/** A status other than Scheduled, in its colours, with «Изменить» for the menu of the other three. */
@Composable
private fun Result(status: AppointmentStatus, onPick: (AppointmentStatus) -> Unit) {
    val colors = status.colors()
    val changeDescription = stringResource(R.string.appointment_status_change_description)
    var menuOpen by remember { mutableStateOf(false) }

    BoxWithConstraints {
        val label = stringResource(status.label)
        // As «Завершена» on its button: smaller at the largest font sizes rather than broken inside the word.
        val labelStyle = fittedTextStyle(listOf(label), MaterialTheme.typography.headlineSmall, maxWidth - ResultIconSize - ResultGap - 2.dp)

        BesideOrUnder(
            main = {
                Row(
                    Modifier.clearAndSetSemantics {},
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(ResultGap),
                ) {
                    Box(Modifier.size(ResultIconSize).clip(CircleShape).background(colors.container), contentAlignment = Alignment.Center) {
                        Icon(status.icon, contentDescription = null, modifier = Modifier.size(26.dp), tint = colors.content)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Kicker(stringResource(R.string.appointment_status_label))
                        Text(label, style = labelStyle, color = colors.content, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                }
            },
            side = {
                Box {
                    OutlinedButton(
                        onClick = { menuOpen = true },
                        modifier = Modifier.fillMaxWidth().semantics {
                            contentDescription = changeDescription
                            role = Role.DropdownList
                        },
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
                    ) {
                        // Said by the button's description, «Изменить статус», alone.
                        Text(
                            stringResource(R.string.appointment_status_change),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            modifier = Modifier.clearAndSetSemantics {},
                        )
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, containerColor = MaterialTheme.colorScheme.surface) {
                        AppointmentStatus.entries.filter { it != status }.forEach { other ->
                            DropdownMenuItem(
                                text = { Text(stringResource(other.label), style = MaterialTheme.typography.bodyLarge) },
                                leadingIcon = { Icon(other.icon, contentDescription = null, tint = other.colors().content) },
                                onClick = {
                                    menuOpen = false
                                    onPick(other)
                                },
                            )
                        }
                    }
                }
            },
        )
    }
}

/**
 * [main] with [side] beside it at the end, both centred on one line, when they fit there at their
 * full widths; else (a large font, a narrow screen) [side] under [main] at the full width.
 */
@Composable
private fun BesideOrUnder(main: @Composable () -> Unit, side: @Composable () -> Unit) {
    Layout(contents = listOf(main, side)) { (mains, sides), constraints ->
        val mainPart = mains.single()
        val sidePart = sides.single()
        val gap = 14.dp.roundToPx()
        val mainWidth = mainPart.maxIntrinsicWidth(Constraints.Infinity)
        val sideWidth = sidePart.maxIntrinsicWidth(Constraints.Infinity)
        // Without a limit to the width they are as wide as they ask to be.
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else mainWidth + gap + sideWidth

        if (mainWidth + gap + sideWidth <= width) {
            val placedSide = sidePart.measure(Constraints.fixedWidth(sideWidth))
            val placedMain = mainPart.measure(Constraints(maxWidth = width - gap - sideWidth))
            val height = maxOf(placedMain.height, placedSide.height)
            layout(width, height) {
                placedMain.placeRelative(0, (height - placedMain.height) / 2)
                placedSide.placeRelative(width - placedSide.width, (height - placedSide.height) / 2)
            }
        } else {
            val placedMain = mainPart.measure(Constraints(maxWidth = width))
            val placedSide = sidePart.measure(Constraints.fixedWidth(width))
            val under = 12.dp.roundToPx()
            layout(width, placedMain.height + under + placedSide.height) {
                placedMain.placeRelative(0, 0)
                placedSide.placeRelative(0, placedMain.height + under)
            }
        }
    }
}

private val ButtonPadding = 16.dp
private val CheckSize = 20.dp
private val IconGap = 8.dp

/** What «Завершена» shares its button with: the padding at both sides, the tick and the gap after it, and 2 dp for the rounding to pixels. */
private val MainButtonChrome = ButtonPadding * 2 + CheckSize + IconGap + 2.dp

private val ResultIconSize = 48.dp
private val ResultGap = 14.dp

/** The icon of a status in the card and its menu. */
private val AppointmentStatus.icon: ImageVector
    get() = when (this) {
        AppointmentStatus.SCHEDULED -> Icons.Rounded.Schedule
        AppointmentStatus.COMPLETED -> Icons.Rounded.CheckCircle
        AppointmentStatus.NO_SHOW -> Icons.Rounded.PersonOff
        AppointmentStatus.CANCELED -> Icons.Rounded.EventBusy
    }
