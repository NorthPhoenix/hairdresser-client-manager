package com.northphoenix.hairdresserclientmanager.ui.components

import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.EventBusy
import androidx.compose.material.icons.rounded.PersonOff
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.northphoenix.hairdresserclientmanager.R
import com.northphoenix.hairdresserclientmanager.data.AppointmentStatus
import com.northphoenix.hairdresserclientmanager.data.ColorFormula
import com.northphoenix.hairdresserclientmanager.domain.Amount
import com.northphoenix.hairdresserclientmanager.domain.ClientRules
import com.northphoenix.hairdresserclientmanager.domain.Money
import com.northphoenix.hairdresserclientmanager.domain.OneLine
import com.northphoenix.hairdresserclientmanager.domain.TextLimits
import com.northphoenix.hairdresserclientmanager.i18n.label
import com.northphoenix.hairdresserclientmanager.i18n.refusalRes
import com.northphoenix.hairdresserclientmanager.ui.theme.DisplayFamily
import com.northphoenix.hairdresserclientmanager.ui.theme.HcmColors
import com.northphoenix.hairdresserclientmanager.ui.theme.colors

val ScreenPadding = 20.dp

/**
 * The standard raised panel: warm surface, hairline border, no shadow. [framed] false leaves out
 * the surface, the border and the rounded corners, for a card inside a frame of its own, such as
 * the block of Appointments that overlap ([OverlappingCards]).
 */
@Composable
fun HcmCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    color: Color = MaterialTheme.colorScheme.surface,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant,
    contentPadding: PaddingValues = PaddingValues(18.dp),
    /** For a card with [onClick]: whether a tap does anything now. */
    enabled: Boolean = true,
    framed: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = if (framed) MaterialTheme.shapes.large else RectangleShape
    val surface = if (framed) color else Color.Transparent
    val border = if (framed) BorderStroke(1.dp, borderColor) else null
    val body: @Composable () -> Unit = { Column(Modifier.fillMaxWidth().padding(contentPadding), content = content) }

    if (onClick != null) {
        Surface(onClick = onClick, modifier = modifier, enabled = enabled, shape = shape, color = surface, border = border, content = body)
    } else {
        Surface(modifier = modifier, shape = shape, color = surface, border = border, content = body)
    }
}

/** Small all-caps label used above sections and screen titles. */
@Composable
fun Kicker(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(text.uppercase(), modifier = modifier, style = MaterialTheme.typography.labelSmall, color = color)
}

/**
 * A Color Formula as it reads wherever it is shown: the formula under where it was placed, or
 * under what it is when no placement was noted. With [onClick] the card is a button.
 */
@Composable
fun ColorFormulaCard(formula: ColorFormula, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val shape = MaterialTheme.shapes.medium
    val color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
    val body: @Composable () -> Unit = {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Kicker(formula.placement.ifBlank { stringResource(R.string.color_formula_label) }, color = MaterialTheme.colorScheme.primary)
            Text(formula.formula, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }

    if (onClick != null) {
        Surface(onClick = onClick, shape = shape, color = color, modifier = modifier.fillMaxWidth(), content = body)
    } else {
        // Not a Surface: one that is no button takes the taps meant for what it lies in.
        Box(modifier.fillMaxWidth().clip(shape).background(color)) { body() }
    }
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, action: (@Composable RowScope.() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
        action?.invoke(this)
    }
}

/** Large serif screen heading with an optional kicker above and supporting line below. */
@Composable
fun ScreenTitle(title: String, modifier: Modifier = Modifier, kicker: String? = null, subtitle: String? = null) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (kicker != null) {
            Kicker(kicker, color = MaterialTheme.colorScheme.primary)
        }
        Text(title, style = MaterialTheme.typography.displaySmall)
        if (subtitle != null) {
            Text(subtitle, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    icon: ImageVector? = null,
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 54.dp),
        enabled = enabled && !loading,
        shape = MaterialTheme.shapes.medium,
        colors = ButtonDefaults.buttonColors(
            containerColor = HcmColors.Ink,
            contentColor = HcmColors.Surface,
            disabledContainerColor = HcmColors.Ink.copy(alpha = 0.35f),
            disabledContentColor = HcmColors.Surface,
        ),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
    ) {
        if (loading) {
            CircularProgressIndicator(Modifier.size(18.dp), color = HcmColors.Surface, strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
        } else if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
    }
}

@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    danger: Boolean = false,
    /** As on [PrimaryButton]: what the button starts is running, so it is off and shows a spinner in the icon's place. */
    loading: Boolean = false,
) {
    val tint = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    val on = enabled && !loading

    OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 50.dp),
        enabled = on,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, if (on) tint.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = tint),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    ) {
        if (loading) {
            CircularProgressIndicator(Modifier.size(17.dp), color = LocalContentColor.current, strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
        } else if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
    }
}

/**
 * Actions of equal weight, such as two buttons: side by side in equal widths while each is as
 * wide there as it asks to be with its label on one line, and one under the other at full width
 * when it is not. A one-word label has nowhere to break, so at a large font size on a narrow
 * screen a button of half the width would break it inside the word.
 */
@Composable
fun SideBySideOrStacked(modifier: Modifier = Modifier, spacing: Dp = 10.dp, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val gap = spacing.roundToPx()
        val gaps = gap * (measurables.size - 1).coerceAtLeast(0)
        val asked = measurables.map { it.maxIntrinsicWidth(constraints.maxHeight) }
        // Without a limit to the width they are as wide as they ask to be.
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else asked.sum() + gaps
        val each = sideBySideWidth(asked, width, gap)

        if (each != null) {
            val placeables = measurables.map { it.measure(Constraints.fixedWidth(each)) }

            layout(width, placeables.maxOf { it.height }) {
                placeables.forEachIndexed { index, placeable -> placeable.placeRelative(index * (each + gap), 0) }
            }
        } else {
            val placeables = measurables.map { it.measure(Constraints.fixedWidth(width)) }

            layout(width, placeables.sumOf { it.height } + gaps) {
                var y = 0

                placeables.forEach { placeable ->
                    placeable.placeRelative(0, y)
                    y += placeable.height + gap
                }
            }
        }
    }
}

/**
 * The width each of several things has side by side in [available], [gap] apart and all equally
 * wide, or null when that is less than the widest of them [asked] for: then they do not fit side by side.
 */
internal fun sideBySideWidth(asked: List<Int>, available: Int, gap: Int): Int? {
    if (asked.isEmpty()) {
        return null
    }

    val each = (available - gap * (asked.size - 1)) / asked.size

    return each.takeIf { it >= asked.max() }
}

@Composable
fun TextAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    danger: Boolean = false,
    enabled: Boolean = true,
) {
    TextButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        colors = ButtonDefaults.textButtonColors(
            contentColor = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        ),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/**
 * A [TextAction] that keeps out of the way: small grey text for something that is seldom wanted
 * where it is offered, but must still be there.
 */
@Composable
fun QuietTextAction(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    TextButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(text, style = MaterialTheme.typography.bodySmall)
    }
}

/**
 * Something that is on or off, with its name beside the switch. The whole row is the switch, for
 * a finger and for a screen reader, which is told the name and the state together. Only the
 * switch is drawn as off while the row is not [enabled]: that is for the moment a change takes,
 * and the names of a whole list should not flicker with it.
 */
@Composable
fun SwitchRow(text: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(text, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        // Drawn only: the row takes the tap.
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

/**
 * Text field with its label above, the way forms read throughout the app. [error] is why the
 * text was refused: it is shown under the field, which scrolls into view when it appears. Where
 * the Stylist can scroll away and be refused for the same text again, count the refusals in
 * [errorAttempt]: the field then comes back into view on each of them. [onImeAction] is what the
 * keyboard's own action key ([imeAction]) does. [contentType] says what the field holds to the
 * device's password manager, which then offers what it has saved for it and to save what is typed.
 *
 * [maxLength] is the most the server takes for this text (see [TextLimits]). The field takes no
 * more than that and says so under it once it is full. Text that was not typed into it can be
 * longer (a record saved before there were limits, a copied contact): the same words are then an
 * error, until the text is shortened.
 */
@Composable
fun HcmTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
    keyboardType: KeyboardType = KeyboardType.Text,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.Sentences,
    imeAction: ImeAction = ImeAction.Default,
    leadingIcon: ImageVector? = null,
    trailing: (@Composable () -> Unit)? = null,
    prefix: String? = null,
    enabled: Boolean = true,
    error: String? = null,
    errorAttempt: Int = 0,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    onImeAction: (() -> Unit)? = null,
    contentType: ContentType? = null,
    maxLength: Int? = null,
    /** False for a field whose purpose shows without it, such as a search: [label] is then only read out. */
    labelVisible: Boolean = true,
) {
    val intoView = remember { BringIntoViewRequester() }
    val limit = maxLength?.takeIf { value.length >= it }?.let { stringResource(R.string.text_limit, it) }
    val tooLong = maxLength != null && value.length > maxLength
    // Why a save refused the text comes first: it is what the Stylist has just asked for.
    val refusal = error ?: limit.takeIf { tooLong }

    LaunchedEffect(error, errorAttempt) {
        if (error != null) {
            intoView.bringIntoView()
        }
    }

    Column(modifier.bringIntoViewRequester(intoView), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        if (label.isNotEmpty() && labelVisible) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        OutlinedTextField(
            value = value,
            // A one-line field shows one line only; text pasted with a line break or a control character must not hold more.
            onValueChange = { changed ->
                val text = if (singleLine) OneLine.typed(changed) else changed

                onValueChange(if (maxLength == null) text else TextLimits.typed(text, maxLength, before = value))
            },
            modifier = Modifier.fillMaxWidth().semantics {
                contentDescription = label
                // The reason itself is what a screen reader says, in place of Material's "Invalid input".
                if (refusal != null) {
                    this.error(refusal)
                }
                if (contentType != null) {
                    this.contentType = contentType
                }
            },
            enabled = enabled,
            isError = refusal != null,
            supportingText = (refusal ?: limit)?.let { { Text(it) } },
            placeholder = placeholder?.let { { Text(it, color = HcmColors.Faint) } },
            leadingIcon = leadingIcon?.let { { Icon(it, contentDescription = null, modifier = Modifier.size(20.dp)) } },
            trailingIcon = trailing,
            prefix = prefix?.let { { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) } },
            singleLine = singleLine,
            minLines = minLines,
            maxLines = if (singleLine) 1 else 8,
            textStyle = MaterialTheme.typography.bodyLarge,
            shape = MaterialTheme.shapes.medium,
            visualTransformation = visualTransformation,
            keyboardOptions = KeyboardOptions(capitalization = capitalization, keyboardType = keyboardType, imeAction = imeAction),
            keyboardActions = onImeAction?.let { action -> KeyboardActions { action() } } ?: KeyboardActions.Default,
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                disabledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                focusedLeadingIconColor = MaterialTheme.colorScheme.primary,
                unfocusedLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
        )
    }
}

/**
 * A field for an amount of money. [refusal] is what a save made of its text when it refused it,
 * and null otherwise: see [Money.parse]. Nothing but an [Amount.Valid] is ever saved.
 */
@Composable
fun AmountField(value: String, onValueChange: (String) -> Unit, label: String, placeholder: String, modifier: Modifier = Modifier, refusal: Amount? = null) {
    val error = when (val reason = refusal?.refusalRes()) {
        null -> null
        R.string.amount_too_large -> stringResource(reason, Money.format(Money.MAX_CENTS))
        else -> stringResource(reason)
    }

    HcmTextField(value, onValueChange, label, modifier, placeholder = placeholder, prefix = "$", keyboardType = KeyboardType.Decimal, error = error)
}

/**
 * A read-only field that opens a picker, styled to sit beside [HcmTextField].
 * With [wraps] the value is shown whole, on as many lines as it takes: a date or a time cut short says another one.
 * [error] is what is wrong with the value: it is shown under the field, as under a text field.
 */
@Composable
fun PickerField(
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    isPlaceholder: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
    wraps: Boolean = false,
    error: String? = null,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Surface(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth().semantics {
                contentDescription = label
                if (error != null) {
                    this.error(error)
                }
            },
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            border = BorderStroke(1.dp, if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline),
        ) {
            Row(
                Modifier.heightIn(min = 56.dp).padding(start = 14.dp, end = if (trailing != null) 4.dp else 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (icon != null) {
                    Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    value,
                    // The padding only shows once the value takes more lines than the field's least height holds.
                    modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (isPlaceholder) HcmColors.Faint else MaterialTheme.colorScheme.onSurface,
                    maxLines = if (wraps) Int.MAX_VALUE else 1,
                    overflow = TextOverflow.Ellipsis,
                )
                trailing?.invoke()
            }
        }
        if (error != null) {
            // Where a text field has its reason. A screen reader is told it with the field.
            Text(
                error,
                modifier = Modifier.padding(horizontal = 16.dp).clearAndSetSemantics {},
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

/**
 * Two-or-more option pill selector. A screen reader is told which option is the chosen one. The
 * labels are all in one size, in which the longest of them takes one line of its segment: at a
 * large font size on a narrow screen they get smaller together instead of being cut.
 */
@Composable
fun <T> SegmentedControl(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: @Composable (T) -> String,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val labels = options.map { label(it) }
        val labelStyle = fittedTextStyle(labels, MaterialTheme.typography.labelLarge, segmentLabelWidth(maxWidth, options.size))

        Row(
            Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(SegmentGap)
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(SegmentGap),
        ) {
            options.forEachIndexed { index, option ->
                val isSelected = option == selected
                val container by animateColorAsState(if (isSelected) HcmColors.Ink else Color.Transparent, label = "segment")
                val content by animateColorAsState(if (isSelected) HcmColors.Surface else MaterialTheme.colorScheme.onSurface, label = "segmentText")

                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(container)
                        .selectable(selected = isSelected, role = Role.RadioButton) { onSelect(option) }
                        .defaultMinSize(minHeight = 44.dp)
                        .padding(horizontal = SegmentPadding, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(labels[index], style = labelStyle, color = content, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

private val SegmentGap = 4.dp
private val SegmentPadding = 10.dp

/**
 * The width the label of one segment has in a [SegmentedControl] [width] wide with [options]
 * segments: an equal share of the control less its gaps, less the segment's own padding, and 2 dp
 * more for the rounding to whole pixels. The gaps and the padding are rounded one by one and some
 * segments get their share rounded down, so the place can be narrower than the division says, and
 * a label fitted to more than it has is cut.
 */
internal fun segmentLabelWidth(width: Dp, options: Int): Dp = (width - SegmentGap * (options + 1)) / options - SegmentPadding * 2 - 2.dp

/**
 * A tappable chip for picking one of a few values inline. A screen reader is told whether it is
 * the chosen one: put the chips of one choice in a `selectableGroup()`. A chip with [wraps] shows
 * all of its text on as many lines as that takes; the others cut it at one line. A chip [inGrid]
 * is one of a [ChipGrid]'s: its text is in the middle of the column it is given, with as little as
 * 8 dp at each side, so a column as narrow as the widest text and a little more still takes it.
 * A chip whose text changes keeps room for [roomFor] too, and is as wide as the wider of the two,
 * so a text that comes in its place (a Tip of her own where «Другая…» was) moves nothing.
 */
@Composable
fun ChoiceChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    wraps: Boolean = false,
    inGrid: Boolean = false,
    roomFor: String? = null,
) {
    Chip(
        text,
        highlighted = selected,
        onClick = onClick,
        modifier = modifier.semantics {
            role = Role.RadioButton
            this.selected = selected
        },
        wraps = wraps,
        inGrid = inGrid,
        roomFor = roomFor,
    )
}

/**
 * A [ChoiceChip] of an option that can be picked more than once, [count] times, such as a Service
 * Menu Item picked for two people under one Client: "[label] · [detail]" while it is not picked.
 * A tap picks it, or, while it is picked, takes one away, so a chip picked once is unpicked by a
 * tap as a [ChoiceChip] is. While it is picked, a "+" takes the place of [detail] and picks it once
 * more ([onMore]; dimmed and inert when null), and from twice on a badge on its corner says how many
 * times. [moreDescription] is read out for the "+" (and is a TalkBack action of the picked chip,
 * which TalkBack has as one node whatever its form), [lessDescription] for what a tap on a picked
 * chip does, and [countDescription] (from twice on) for the count. A chip that is not [repeatable],
 * or whose text does not fit on one line where it is, keeps its [detail] and has no "+", as a
 * [ChoiceChip], with the badge all the same.
 *
 * Picked or not, and however many times, the chip is as wide and as tall as it is while not picked
 * (the "+" fills the room of [detail]), so nothing moves when it is tapped. Right after a tap picks
 * the chip, a second tap on its "+" as quick as a double tap is a tap on the chip, so it takes the
 * pick back as it always has, rather than adding one more where the price was.
 */
@Composable
fun CountChip(
    label: String,
    detail: String,
    count: Int,
    onClick: () -> Unit,
    onMore: (() -> Unit)?,
    moreDescription: String,
    lessDescription: String,
    countDescription: String?,
    modifier: Modifier = Modifier,
    repeatable: Boolean = true,
) {
    val picked = count > 0
    val container by animateColorAsState(
        if (picked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest,
        label = "chip",
    )
    val border = if (picked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    val content = if (picked) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    val style = MaterialTheme.typography.labelMedium
    // The price stays with its dot when a long name takes the chip onto more lines.
    val unpicked = "$label ·\u00A0$detail"
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    // How wide the chip is on one line while not picked, which a ChipFlow makes its lines by, and how
    // wide its "+" is to keep it that wide, both in pixels as the paddings round.
    val (unpickedWidth, plusWidth) = remember(unpicked, label, style, density) {
        with(density) {
            val padding = CountChipPadding.roundToPx()
            val width = measurer.measure(unpicked, style, softWrap = false).size.width + padding * 2
            val labelWidth = measurer.measure(label, style, softWrap = false).size.width
            val besideLabel = padding + CountChipLabelEnd.roundToPx() + CountChipLine.roundToPx()

            width to countChipPlusWidth(width, labelWidth, besideLabel, CountChipPlusMin.roundToPx()).toDp()
        }
    }
    // When a tap last picked the chip (it was not picked before it), for the quick second tap; kept
    // with the chip's text, as the chips of a list can change places.
    var pickedByTapAt by remember(unpicked) { mutableLongStateOf(Long.MIN_VALUE) }
    val secondTapWithin = LocalViewConfiguration.current.doubleTapTimeoutMillis
    val tap = {
        if (!picked) pickedByTapAt = SystemClock.uptimeMillis()
        onClick()
    }
    val withPlus = picked && repeatable

    @Composable
    fun Chip(plus: Boolean) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = container,
            border = BorderStroke(if (picked) 1.5.dp else 1.dp, border),
        ) {
            Row(Modifier.height(IntrinsicSize.Min).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .weight(1f, fill = false)
                        .fillMaxHeight()
                        .clickable(onClick = tap)
                        // TalkBack has the chip as a whole instead (see the Layout below).
                        .semantics { hideFromAccessibility() }
                        .padding(start = CountChipPadding, end = if (plus) CountChipLabelEnd else CountChipPadding, top = 8.dp, bottom = 8.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(if (plus) label else unpicked, style = style, color = content)
                }
                if (plus) {
                    Box(Modifier.fillMaxHeight().padding(vertical = 8.dp).width(CountChipLine).background(border.copy(alpha = 0.35f)))
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .width(plusWidth)
                            .clickable(enabled = onMore != null, role = Role.Button) {
                                if (countChipQuickSecondTap(SystemClock.uptimeMillis(), pickedByTapAt, secondTapWithin)) tap() else onMore?.invoke()
                            }
                            .semantics { contentDescription = moreDescription },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp), tint = content.copy(alpha = if (onMore != null) 1f else 0.38f))
                    }
                }
            }
        }
    }

    Layout(
        contents = listOf(
            { Chip(plus = false) },
            // The chip with its "+", in place of the one without when its text fits on one line there.
            { if (withPlus) Chip(plus = true) },
            {
                if (count > 1) {
                    Text(
                        count.toString(),
                        modifier = Modifier
                            .clearAndSetSemantics {}
                            .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
                            .background(MaterialTheme.colorScheme.primary, CircleShape)
                            .padding(horizontal = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        textAlign = TextAlign.Center,
                    )
                }
            },
        ),
        modifier = (if (withPlus) modifier.layoutId(UnpickedWidth(unpickedWidth)) else modifier)
            // One node for TalkBack whichever form is drawn, so picking the chip keeps the focus on it;
            // the "+" is a button of its own inside it.
            .semantics(mergeDescendants = true) {
                role = Role.RadioButton
                selected = picked
                // The price too, which a chip with its "+" does not show.
                contentDescription = unpicked
                if (count > 1 && countDescription != null) stateDescription = countDescription
                onClick(label = if (picked) lessDescription else null) { tap(); true }
                // Also where the text takes more lines and the chip has no "+".
                val more = onMore
                if (withPlus && more != null) {
                    customActions = listOf(CustomAccessibilityAction(moreDescription) { more(); true })
                }
            },
    ) { (plain, withItsPlus, badge), constraints ->
        val chip = (withItsPlus.firstOrNull()?.takeIf { unpickedWidth <= constraints.maxWidth } ?: plain.first())
            .measure(constraints.copy(minWidth = 0, minHeight = 0))
        // As big a place to tap as a ChoiceChip has, with the chip in its middle.
        val tapSize = CountChipTapSize.roundToPx()
        val width = maxOf(chip.width, tapSize, constraints.minWidth)
        val height = maxOf(chip.height, tapSize, constraints.minHeight)
        val count = badge.firstOrNull()?.measure(Constraints())
        val chipX = (width - chip.width) / 2

        layout(width, height) {
            chip.placeRelative(chipX, (height - chip.height) / 2)
            // On the chip's corner, at the top of its place to tap and no higher (a group's chips are
            // clipped to their bounds): the chip keeps its width as the count grows.
            count?.placeRelative(chipX + chip.width - count.width, 0)
        }
    }
}

/**
 * Whether a tap on a picked [CountChip]'s "+" at [now] is the quick second tap after the tap that
 * picked it at [pickedByTapAt] (both uptime milliseconds), within the system's time for a double
 * tap ([within]), and so a tap on the chip.
 */
internal fun countChipQuickSecondTap(now: Long, pickedByTapAt: Long, within: Long): Boolean =
    pickedByTapAt != Long.MIN_VALUE && now - pickedByTapAt in 0 until within

private val CountChipTapSize = 48.dp

private val CountChipPadding = 14.dp
private val CountChipLabelEnd = 8.dp
private val CountChipLine = 1.dp
private val CountChipPlusMin = 28.dp


/**
 * How wide the "+" of a picked [CountChip] is, in pixels: the room the chip had beside its label
 * while not picked ([unpickedWidth] less [labelWidth] and the [besideLabel] paddings and line), so
 * it stays as wide, but never narrower than [min], to be tapped.
 */
internal fun countChipPlusWidth(unpickedWidth: Int, labelWidth: Int, besideLabel: Int, min: Int): Int =
    maxOf(unpickedWidth - labelWidth - besideLabel, min)

/** What a picked [CountChip] tells the [ChipFlow] it is in: how wide it is while not picked. */
private data class UnpickedWidth(val px: Int)

private val ChipGap = 8.dp

/**
 * Chips in lines, as a FlowRow with 8 dp between them lays them out, except that the lines are made
 * from how wide each [CountChip] is while not picked (see [ChipFlowLines]): picking a chip never
 * moves a chip to another line, also when its "+" is a little wider than the price it stands for.
 * Such a line then reaches a few dp past the room rather than move a chip from under the finger.
 */
@Composable
fun ChipFlow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val gap = ChipGap.roundToPx()
        val maxWidth = if (constraints.hasBoundedWidth) constraints.maxWidth else Int.MAX_VALUE
        val unpicked = measurables.map { (it.layoutId as? UnpickedWidth)?.px ?: it.maxIntrinsicWidth(Constraints.Infinity) }
        val lines = ChipFlowLines.lay(unpicked, maxWidth, gap).map { line ->
            line.map { index -> measurables[index].measure(Constraints(maxWidth = maxWidth)) }
        }
        val width = (lines.maxOfOrNull { line -> line.sumOf { it.width } + gap * (line.size - 1) } ?: 0)
            .coerceIn(constraints.minWidth, constraints.maxWidth)
        val height = (lines.sumOf { line -> line.maxOf { it.height } } + gap * (lines.size - 1).coerceAtLeast(0))
            .coerceIn(constraints.minHeight, constraints.maxHeight)

        layout(width, height) {
            var y = 0
            lines.forEach { line ->
                var x = 0
                line.forEach { chip ->
                    chip.placeRelative(x, y)
                    x += chip.width + gap
                }
                y += line.maxOf { it.height } + gap
            }
        }
    }
}

/** The lines of a [ChipFlow], apart from drawing. */
internal object ChipFlowLines {
    /**
     * The indices of the chips in lines, from the [unpicked] widths they take while not picked: as
     * many as fit in [maxWidth] with [gap] between them, and a chip wider than that on a line of
     * its own. So the lines are the same whatever is picked.
     */
    fun lay(unpicked: List<Int>, maxWidth: Int, gap: Int): List<List<Int>> {
        val lines = mutableListOf<MutableList<Int>>()
        var used = 0

        unpicked.forEachIndexed { index, width ->
            val base = width.coerceAtMost(maxWidth)
            val line = lines.lastOrNull()

            if (line != null && used + gap + base <= maxWidth) {
                line += index
                used += gap + base
            } else {
                lines += mutableListOf(index)
                used = base
            }
        }

        return lines
    }
}

/**
 * The chips of one choice, such as the Tip's amounts, in even lines: all equally wide, in as many
 * columns as fit each chip's text on one line, and never more than fill every line, so no line ends
 * short of the others with an empty corner after it. Six chips on a phone go three and three; where
 * all of them fit on one line, they take one line. At a text size where not even two fit side by
 * side, they flow as a [ChipFlow] lays them out. Picking a chip changes no chip's width, so nothing
 * moves; a chip whose text changes with the pick keeps room for both (`roomFor`). Give each of its
 * [ChoiceChip]s `inGrid`, which centres the text in its column.
 */
@Composable
fun ChipGrid(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier, ChipGridPolicy)
}

/** How a [ChipGrid] lays out, apart from drawing. */
internal object ChipGridLines {
    /**
     * How many equal columns chips as wide as [asked] take in [available], [gap] apart: the most
     * that leave every line full (a number the count divides by) and give each chip at least what
     * it asks for, and at least two. Null when not even two fit side by side.
     */
    fun columns(asked: List<Int>, available: Int, gap: Int): Int? {
        val widest = asked.maxOrNull() ?: return null

        return (asked.size downTo 2).firstOrNull { columns -> asked.size % columns == 0 && width(available, columns, gap) >= widest }
    }

    /** The width of each of [columns] columns in [available], [gap] apart. */
    fun width(available: Int, columns: Int, gap: Int): Int = (available - gap * (columns - 1)) / columns

    /** How wide the chips need to be all on one line in equal columns: each as wide as the widest. */
    fun oneLine(asked: List<Int>, gap: Int): Int = (asked.maxOrNull() ?: 0) * asked.size + gap * (asked.size - 1).coerceAtLeast(0)
}

/**
 * Its intrinsic heights and its widest are Compose's own, which run [measure] with the chips'
 * intrinsic sizes: a row sized by `IntrinsicSize.Min` gets the height of the grid's lines at its
 * width (TipChipsUiTest), and the widest is all of the chips on one line.
 */
private object ChipGridPolicy : MeasurePolicy {
    // The narrowest it can be is one chip to a line, each as wide as it asks to be.
    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        measurables.maxOfOrNull { it.maxIntrinsicWidth(height) } ?: 0

    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val gap = ChipGap.roundToPx()
        val asked = measurables.map { it.maxIntrinsicWidth(Constraints.Infinity) }
        val available = if (constraints.hasBoundedWidth) constraints.maxWidth else ChipGridLines.oneLine(asked, gap)
        val columns = ChipGridLines.columns(asked, available, gap)
        val lines = if (columns != null) {
            val each = ChipGridLines.width(available, columns, gap)
            measurables.chunked(columns).map { line -> line.map { it.measure(Constraints.fixedWidth(each)) } }
        } else {
            ChipFlowLines.lay(asked, available, gap).map { line -> line.map { measurables[it].measure(Constraints(maxWidth = available)) } }
        }
        // A grid is as wide as its room, its columns spread over it; a flow as wide as its widest line.
        val width = (if (columns != null) available else lines.maxOfOrNull { line -> line.sumOf { it.width } + gap * (line.size - 1) } ?: 0)
            .coerceIn(constraints.minWidth, constraints.maxWidth)
        val height = (lines.sumOf { line -> line.maxOf { it.height } } + gap * (lines.size - 1).coerceAtLeast(0))
            .coerceIn(constraints.minHeight, constraints.maxHeight)

        return layout(width, height) {
            var y = 0
            lines.forEach { line ->
                var x = 0
                line.forEach { chip ->
                    chip.placeRelative(x, y)
                    x += chip.width + gap
                }
                y += line.maxOf { it.height } + gap
            }
        }
    }
}

/**
 * A chip that does something when tapped ('Add Client', a chosen Client that the tap takes away
 * again): a button, where a [ChoiceChip] is an option. [description] is read out in place of
 * [text] when the text alone does not say what the tap does.
 */
@Composable
fun ActionChip(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    description: String? = null,
    /** A dashed outline: the chip adds one more to the chips beside it, such as a person to the people. */
    dashed: Boolean = false,
) {
    Chip(
        text,
        highlighted = highlighted,
        onClick = onClick,
        modifier = modifier.semantics {
            role = Role.Button
            if (description != null) contentDescription = description
        },
        icon = icon,
        dashed = dashed,
    )
}

@Composable
private fun Chip(
    text: String,
    highlighted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
    icon: ImageVector? = null,
    wraps: Boolean = false,
    dashed: Boolean = false,
    inGrid: Boolean = false,
    roomFor: String? = null,
) {
    val container by animateColorAsState(
        if (highlighted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest,
        label = "chip",
    )
    val border = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    val content = if (highlighted) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface

    Surface(
        onClick = onClick,
        // Drawn over the chip, where a border of the Surface would be.
        modifier = if (dashed) modifier.dashedOutline(border, if (wraps) 20.dp else null) else modifier,
        // The corners of a one-line chip, kept at that size when the chip grows taller.
        shape = if (wraps) RoundedCornerShape(20.dp) else CircleShape,
        color = container,
        border = if (dashed) null else BorderStroke(if (highlighted) 1.5.dp else 1.dp, border),
    ) {
        Row(
            Modifier.heightIn(min = 40.dp).padding(horizontal = if (inGrid) 8.dp else 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            // A ChipGrid's column is as wide as the widest chip's text and more: the text goes in the middle.
            horizontalArrangement = if (inGrid) Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally) else Arrangement.spacedBy(6.dp),
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp), tint = content)
            }
            val label: @Composable (String, Modifier) -> Unit = { shown, textModifier ->
                Text(shown, textModifier, style = MaterialTheme.typography.labelMedium, color = content, maxLines = if (wraps) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis)
            }
            if (roomFor == null) {
                label(text, Modifier)
            } else {
                Box(contentAlignment = Alignment.Center) {
                    // Only holds the room: not drawn, and not read out.
                    label(roomFor, Modifier.alpha(0f).clearAndSetSemantics {})
                    label(text, Modifier)
                }
            }
        }
    }
}

/** A dashed 1 dp outline of a rounded shape with corners of [corner], or of a pill when it is null. */
private fun Modifier.dashedOutline(color: Color, corner: Dp?): Modifier =
    drawWithContent {
        drawContent()
        val width = 1.dp.toPx()
        val radius = corner?.toPx() ?: (size.height / 2)

        drawRoundRect(
            color = color,
            topLeft = Offset(width / 2, width / 2),
            size = Size(size.width - width, size.height - width),
            cornerRadius = CornerRadius(radius - width / 2),
            style = Stroke(width, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))),
        )
    }

/**
 * A status where Appointments are listed (Home's and the Calendar's cards, the Client Profile
 * history) and at the top of the Appointment screen: its name in its colours, after the icon the
 * «Статус» card shows it with, so a status looks the same on every screen.
 */
@Composable
fun StatusChip(status: AppointmentStatus, modifier: Modifier = Modifier) {
    val colors = status.colors()

    Tag(stringResource(status.label), modifier, content = colors.content, container = colors.container, icon = status.icon)
}

/** The icon of a status: in the «Статус» card of the Appointment screen, its menu, and every [StatusChip]. */
val AppointmentStatus.icon: ImageVector
    get() = when (this) {
        AppointmentStatus.SCHEDULED -> Icons.Rounded.Schedule
        AppointmentStatus.COMPLETED -> Icons.Rounded.CheckCircle
        AppointmentStatus.NO_SHOW -> Icons.Rounded.PersonOff
        AppointmentStatus.CANCELED -> Icons.Rounded.EventBusy
    }

@Composable
fun Tag(
    text: String,
    modifier: Modifier = Modifier,
    content: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    container: Color = MaterialTheme.colorScheme.surfaceVariant,
    // Before the text, in its colour and a little larger than its letters ([tagIconSize]). It gives
    // way to the text: where the two do not fit side by side, the tag shows the text alone.
    icon: ImageVector? = null,
    style: TextStyle = tagTextStyle,
) {
    // Where even the text alone does not fit, it ends in an ellipsis, so the cut shows (it was cut off without a sign).
    val label = @Composable { Text(text, style = style, color = content, maxLines = 1, overflow = TextOverflow.Ellipsis) }

    if (icon == null) {
        Row(
            modifier.clip(CircleShape).background(container).padding(horizontal = TagPadding, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            label()
        }
        return
    }

    // A size in sp, as the tags' text has; another counts as Compose's default text size.
    val iconSize = tagIconSize(with(LocalDensity.current) { (style.fontSize.takeIf { it.isSp } ?: 14.sp).toDp() })

    Layout(
        content = {
            Icon(icon, contentDescription = null, modifier = Modifier.size(iconSize), tint = content)
            label()
        },
        // The icon brings the start edge 2 dp closer, as on Material's chips; without it the text keeps its usual padding.
        modifier = modifier.clip(CircleShape).background(container).padding(start = TagPadding - 2.dp, end = TagPadding, top = 5.dp, bottom = 5.dp),
    ) { measurables, constraints ->
        val (iconMeasurable, textMeasurable) = measurables
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val gap = TagIconGap.roundToPx()
        // By the icon's size, not by the width it is measured at: in the measure that asks a card's
        // height (`IntrinsicSize.Min`) that is the whole width, and the icon would count as not fitting.
        val iconWidth = iconSize.roundToPx()
        val withIcon = tagIconFits(iconWidth, gap, textMeasurable.maxIntrinsicWidth(loose.maxHeight), loose.maxWidth)
        val iconPlaceable = iconMeasurable.measure(loose)
        val textStart = if (withIcon) iconWidth + gap else 2.dp.roundToPx()
        val textPlaceable = textMeasurable.measure(
            if (loose.hasBoundedWidth) loose.copy(maxWidth = (loose.maxWidth - textStart).coerceAtLeast(0)) else loose,
        )
        val width = (textStart + textPlaceable.width).coerceIn(constraints.minWidth, constraints.maxWidth)
        val height = (if (withIcon) maxOf(iconPlaceable.height, textPlaceable.height) else textPlaceable.height)
            .coerceIn(constraints.minHeight, constraints.maxHeight)

        layout(width, height) {
            if (withIcon) {
                iconPlaceable.placeRelative(0, (height - iconPlaceable.height) / 2)
            }
            textPlaceable.placeRelative(textStart, (height - textPlaceable.height) / 2)
        }
    }
}

/**
 * The size of a [Tag]'s icon beside text of [fontSize]: 1.35 times it, so it grows with the font
 * size, up to [TagIconLargest].
 */
internal fun tagIconSize(fontSize: Dp): Dp = minOf(fontSize * 1.35f, TagIconLargest)

/**
 * Whether a [Tag]'s icon, [iconWidth] wide, goes before its text: only when all of the text,
 * [textWidth] wide, fits beside it in [maxWidth], with [gap] between them. A status chip at the
 * largest font size, a 12-hour time beside it or a narrow phone keeps its whole label instead.
 */
internal fun tagIconFits(iconWidth: Int, gap: Int, textWidth: Int, maxWidth: Int): Boolean =
    iconWidth.toLong() + gap + textWidth <= maxWidth

/** The text of a [Tag]. A tag in a narrow place is given this fitted to the place (`fittedTextStyle`). */
val tagTextStyle: TextStyle
    @Composable get() = MaterialTheme.typography.labelSmall.copy(letterSpacing = MaterialTheme.typography.labelMedium.letterSpacing)

/** What a [Tag] keeps clear at both sides of its text (2 dp less before an icon). */
internal val TagPadding = 10.dp

/**
 * The largest a [Tag]'s icon grows, reached at about 1.2 times the usual font size: on a card a
 * status chip has little room beside its label at the largest font sizes.
 */
private val TagIconLargest = 18.dp

/** Between a [Tag]'s icon and its text. */
private val TagIconGap = 4.dp

private val avatarPalette = listOf(
    Color(0xFFF3E0D6) to Color(0xFF7D2F1B),
    Color(0xFFDCEBE0) to Color(0xFF2E6B4A),
    Color(0xFFF7E7C9) to Color(0xFF8F5600),
    Color(0xFFE2E4F1) to Color(0xFF3F4A86),
    Color(0xFFEFDDEA) to Color(0xFF7A3566),
    Color(0xFFDDEBEE) to Color(0xFF256273),
)

/** Initials on a tint derived from the name, so the same Client always gets the same colour. */
@Composable
fun Avatar(name: String, modifier: Modifier = Modifier, size: Dp = 44.dp) {
    val (container, content) = remember(name) { avatarPalette[Math.floorMod(name.hashCode(), avatarPalette.size)] }
    val initials = remember(name) { ClientRules.initials(name) }

    Box(modifier.size(size).clip(CircleShape).background(container), contentAlignment = Alignment.Center) {
        Text(
            initials,
            color = content,
            fontFamily = DisplayFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = MaterialTheme.typography.titleMedium.fontSize * (size.value / 44f),
            // Initials wider than the circle (two emoji at a large font size) show the first one whole, not two cut lines.
            maxLines = 1,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, modifier: Modifier = Modifier, body: String? = null, action: (@Composable () -> Unit)? = null) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier.size(64.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.height(2.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        if (body != null) {
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        if (action != null) {
            Spacer(Modifier.height(6.dp))
            action()
        }
    }
}

/** Quieter empty hint for use inside a card. */
@Composable
fun InlineEmpty(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Stands where data that failed to load would be: why it failed and a way to try again. Never an empty state. */
@Composable
fun LoadFailed(@StringRes message: Int, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    EmptyState(Icons.Rounded.CloudOff, stringResource(R.string.load_failed_title), modifier, body = stringResource(message)) {
        PrimaryButton(stringResource(R.string.retry), onClick = onRetry)
    }
}

/** [LoadFailed] for the inside of a card or sheet. */
@Composable
fun InlineLoadFailed(@StringRes message: Int, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(stringResource(message), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        // Pull the text button's own padding back so its label lines up with the message.
        TextAction(stringResource(R.string.retry), onClick = onRetry, modifier = Modifier.offset(x = (-10).dp))
    }
}

/** Stands where one item would be that the server no longer has, with the way back. */
@Composable
fun ItemMissing(title: String, body: String, onBack: () -> Unit, modifier: Modifier = Modifier) {
    EmptyState(Icons.Rounded.SearchOff, title, modifier, body = body) {
        SecondaryButton(stringResource(R.string.back), onClick = onBack)
    }
}

@Composable
fun BackButton(onBack: () -> Unit) {
    IconButton(onClick = onBack) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.back))
    }
}

/** A 44 dp circle. It takes the 48 dp of a touch target wherever it stands: do not give it a smaller size. */
@Composable
fun CircleIconButton(icon: ImageVector, contentDescription: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        // The size is the circle's own, inside the Surface: on the Surface it would also cut the touch target down to 44 dp.
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = contentDescription, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
fun ConfirmDialog(
    title: String,
    body: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    danger: Boolean = false,
    dismissText: String = stringResource(R.string.cancel),
    /** A third answer, between the two, such as "Replace…" beside "Delete". None when null. */
    otherText: String? = null,
    onOther: () -> Unit = {},
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.headlineSmall) },
        text = { Text(body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) },
        confirmButton = { TextAction(confirmText, onClick = onConfirm, danger = danger) },
        dismissButton = {
            Row {
                TextButton(onClick = onDismiss) { Text(dismissText, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                otherText?.let { TextAction(it, onClick = onOther) }
            }
        },
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge,
    )
}

/** Label on the left, value on the right. */
@Composable
fun LabeledValue(label: String, value: String, modifier: Modifier = Modifier, emphasized: Boolean = false) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            modifier = Modifier.weight(1f),
            style = if (emphasized) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
            color = if (emphasized) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(value, style = if (emphasized) MaterialTheme.typography.titleMedium.copy(fontSize = 20.sp) else MaterialTheme.typography.titleMedium)
    }
}

@Composable
fun Hairline(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
}

/** Icon followed by supporting text, which wraps to at most [maxLines] lines; the icon is centred on the first. */
@Composable
fun IconLine(icon: ImageVector, text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines: Int = 2) {
    val style = MaterialTheme.typography.bodyMedium
    val iconSize = 16.dp
    // The height of one line of the text. The icon and the text are placed by padding worked out from it, not by
    // an alignment line: the Appointment card takes its height from the intrinsic height of what it holds
    // (IntrinsicSize.Min), which leaves alignment lines out. On one line they sit as when both were centred in the row.
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val lineHeight = remember(measurer, style, density) { with(density) { measurer.measure("Ш", style).size.height.toDp() } }

    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(
            icon,
            contentDescription = null,
            modifier = Modifier.padding(top = ((lineHeight - iconSize) / 2).coerceAtLeast(0.dp)).size(iconSize),
            tint = color,
        )
        Text(
            text,
            modifier = Modifier.padding(top = ((iconSize - lineHeight) / 2).coerceAtLeast(0.dp)),
            style = style,
            color = color,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Swallows clicks without a ripple, for scrims over content. */
fun Modifier.consumeClicks(): Modifier = clickable(interactionSource = MutableInteractionSource(), indication = null) {}

@Composable
fun dashedBorderModifier(): Modifier = Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
