package com.shadow.ascend.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.shadow.ascend.ui.theme.AscendColors
import com.shadow.ascend.ui.theme.AscendMotion
import com.shadow.ascend.ui.theme.AscendShape
import com.shadow.ascend.ui.theme.AscendSpace
import com.shadow.ascend.ui.theme.AscendType
import com.shadow.ascend.ui.theme.LocalHaptics

// ---------------------------------------------------------------- text

@Composable
fun Overline(text: String, modifier: Modifier = Modifier, color: Color = AscendColors.textSecondary, maxLines: Int = Int.MAX_VALUE) {
    Text(text.uppercase(), style = AscendType.overline, color = color, maxLines = maxLines, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = modifier.semantics { heading() })
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Overline(text, modifier.padding(top = AscendSpace.xl, bottom = AscendSpace.m))
}

// ---------------------------------------------------------------- surfaces

@Composable
fun AscendCard(
    modifier: Modifier = Modifier,
    shape: Shape = AscendShape.rL,
    fill: Color = AscendColors.surface1,
    border: Color = AscendColors.hairline,
    contentPadding: PaddingValues = PaddingValues(horizontal = AscendSpace.cardH, vertical = AscendSpace.cardV),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .clip(shape)
            .background(fill)
            .border(1.dp, border, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(contentPadding),
        content = content,
    )
}

@Composable
fun Hairline(modifier: Modifier = Modifier, color: Color = AscendColors.hairline) {
    Box(modifier.fillMaxWidth().height(1.dp).background(color))
}

/** Grouped list: a card whose rows are separated by hairlines inset 20dp (design.md 3.4). */
@Composable
fun ListGroup(modifier: Modifier = Modifier, rows: List<@Composable () -> Unit>) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(AscendShape.rL)
            .background(AscendColors.surface1)
            .border(1.dp, AscendColors.hairline, AscendShape.rL),
    ) {
        rows.forEachIndexed { i, row ->
            if (i > 0) Hairline(Modifier.padding(start = AscendSpace.cardH))
            row()
        }
    }
}

@Composable
fun GroupFooter(text: String, modifier: Modifier = Modifier) {
    Text(text, style = AscendType.label, color = AscendColors.textTertiary, modifier = modifier.padding(horizontal = 4.dp, vertical = AscendSpace.s))
}

// ---------------------------------------------------------------- rows

@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    supportingColor: Color = AscendColors.textSecondary,
    value: String? = null,
    valueColor: Color = AscendColors.textSecondary,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    chevron: Boolean = false,
    titleColor: Color = AscendColors.textPrimary,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = if (supporting != null) AscendSpace.rowTwoLine else AscendSpace.rowOneLine)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = AscendSpace.cardH, vertical = AscendSpace.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(AscendSpace.l))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = AscendType.body, color = titleColor)
            if (supporting != null) Text(supporting, style = AscendType.label, color = supportingColor)
        }
        if (value != null) {
            Spacer(Modifier.width(AscendSpace.m))
            Text(value, style = AscendType.body, color = valueColor, textAlign = TextAlign.End, modifier = Modifier.widthIn(max = 160.dp))
        }
        if (trailing != null) {
            Spacer(Modifier.width(AscendSpace.m))
            trailing()
        }
        if (chevron) {
            Spacer(Modifier.width(AscendSpace.s))
            Icon(AscendIcons.Chevron, contentDescription = null, tint = AscendColors.textTertiary, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    supporting: String? = null,
) {
    val haptics = LocalHaptics.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = if (supporting != null) AscendSpace.rowTwoLine else AscendSpace.rowOneLine)
            .toggleable(value = checked, role = Role.Switch, onValueChange = { haptics.segment(); onChange(it) })
            .padding(horizontal = AscendSpace.cardH, vertical = AscendSpace.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = AscendType.body, color = AscendColors.textPrimary)
            if (supporting != null) Text(supporting, style = AscendType.label, color = AscendColors.textSecondary)
        }
        Spacer(Modifier.width(AscendSpace.m))
        AscendSwitch(checked = checked, onChange = null)
    }
}

@Composable
fun AscendSwitch(checked: Boolean, onChange: ((Boolean) -> Unit)?) {
    Switch(
        checked = checked,
        onCheckedChange = onChange,
        colors = SwitchDefaults.colors(
            checkedThumbColor = AscendColors.bg,
            checkedTrackColor = AscendColors.textPrimary,
            checkedBorderColor = AscendColors.textPrimary,
            uncheckedThumbColor = AscendColors.textTertiary,
            uncheckedTrackColor = AscendColors.surface2,
            uncheckedBorderColor = AscendColors.hairlineStrong,
        ),
    )
}

// ---------------------------------------------------------------- buttons

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = 56.dp,
) {
    val haptics = LocalHaptics.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val fill by animateColorAsState(
        when {
            !enabled -> AscendColors.surface2
            pressed -> AscendColors.accentPressed
            else -> AscendColors.accent
        },
        AscendMotion.quick(),
        label = "primaryFill",
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(AscendShape.rM)
            .background(fill)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button) {
                haptics.confirm()
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = AscendType.bodyStrong,
            color = if (enabled) AscendColors.textOnAccent else AscendColors.textTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = AscendSpace.l),
        )
    }
}

/** The big light button used on Ringing and the Wake-Up Check (design.md 3.5 item 6). */
@Composable
fun LightButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, height: Dp = 88.dp) {
    val haptics = LocalHaptics.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, AscendMotion.spring(), label = "lightScale")
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .scale(scale)
            .clip(AscendShape.rXL)
            .background(AscendColors.textPrimary)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button) {
                haptics.confirm()
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = AscendType.title, color = AscendColors.bg)
    }
}

@Composable
fun OutlineButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 36.dp,
    shape: Shape = AscendShape.rS,
    contentDescription: String? = null,
) {
    // 36dp visible, 48dp touch target.
    Box(
        modifier = modifier
            .heightIn(min = AscendSpace.touch)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { if (contentDescription != null) this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .height(height)
                .border(1.dp, AscendColors.hairlineStrong, shape)
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text, style = AscendType.bodyStrong, color = AscendColors.textPrimary, maxLines = 1)
        }
    }
}

@Composable
fun TextAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = AscendColors.textSecondary,
    style: TextStyle = AscendType.bodyStrong,
) {
    Box(
        modifier = modifier
            .heightIn(min = AscendSpace.touch)
            .clip(AscendShape.rS)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = AscendSpace.m),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = style, color = color, textAlign = TextAlign.Center)
    }
}

@Composable
fun IconAction(icon: ImageVector, contentDescription: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = AscendColors.textSecondary) {
    Box(
        modifier = modifier
            .size(AscendSpace.touch)
            .clip(AscendShape.full)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
    }
}

// ---------------------------------------------------------------- selection

@Composable
fun SegmentedControl(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 44.dp,
) {
    val haptics = LocalHaptics.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = height)
            .clip(AscendShape.rM)
            .background(AscendColors.surface2)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEachIndexed { i, label ->
            val isSel = i == selected
            val fill by animateColorAsState(if (isSel) AscendColors.surface3 else Color.Transparent, AscendMotion.quick(), label = "seg")
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = height - 8.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(fill)
                    .selectable(selected = isSel, role = Role.Tab) {
                        if (!isSel) haptics.segment()
                        onSelect(i)
                    }
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    style = if (isSel) AscendType.bodyStrong.copy(fontSize = AscendType.label.fontSize) else AscendType.label,
                    color = if (isSel) AscendColors.textPrimary else AscendColors.textSecondary,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val haptics = LocalHaptics.current
    Box(
        modifier = modifier
            .heightIn(min = AscendSpace.touch)
            .selectable(selected = selected, role = Role.RadioButton) {
                if (!selected) haptics.segment()
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .heightIn(min = 34.dp)
                .clip(AscendShape.rS)
                .background(if (selected) AscendColors.surface3 else Color.Transparent)
                .border(1.dp, if (selected) AscendColors.surface3 else AscendColors.hairline, AscendShape.rS)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text, style = AscendType.label, color = if (selected) AscendColors.textPrimary else AscendColors.textSecondary, maxLines = 1)
        }
    }
}

@Composable
fun ChipRow(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(AscendSpace.s), verticalAlignment = Alignment.CenterVertically) {
        options.forEachIndexed { i, o -> Chip(o, i == selected, { onSelect(i) }) }
    }
}

/** Pace preset card (design.md 3.3 item 3). */
@Composable
fun PaceCard(title: String, subtitle: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, tag: String? = null) {
    val haptics = LocalHaptics.current
    Box(
        modifier = modifier
            .heightIn(min = 64.dp)
            .clip(AscendShape.rM)
            .background(if (selected) AscendColors.accentMuted else AscendColors.surface1)
            .border(if (selected) BorderStroke(1.5.dp, AscendColors.accent) else BorderStroke(1.dp, AscendColors.hairline), AscendShape.rM)
            .selectable(selected = selected, role = Role.RadioButton) {
                if (!selected) haptics.segment()
                onClick()
            }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Column(verticalArrangement = Arrangement.Center) {
            Text(
                title, style = AscendType.bodyStrong, color = AscendColors.textPrimary, maxLines = 1, softWrap = false,
                modifier = Modifier.padding(end = if (tag != null) 56.dp else 0.dp),
            )
            Text(subtitle, style = AscendType.label, color = AscendColors.textSecondary)
        }
        if (tag != null) {
            Box(Modifier.align(Alignment.TopEnd)) {
                Tag(tag, fill = AscendColors.accentMuted, color = AscendColors.accent, border = AscendColors.accent.copy(alpha = 0.35f))
            }
        }
    }
}

// ---------------------------------------------------------------- tags and pills

@Composable
fun Tag(
    text: String,
    modifier: Modifier = Modifier,
    fill: Color = AscendColors.surface2,
    color: Color = AscendColors.textSecondary,
    border: Color? = null,
    icon: ImageVector? = null,
) {
    Row(
        modifier = modifier
            .clip(AscendShape.rXS)
            .background(fill)
            .then(if (border != null) Modifier.border(1.dp, border, AscendShape.rXS) else Modifier)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(12.dp))
            Spacer(Modifier.width(4.dp))
        }
        Text(text, style = AscendType.overline.copy(letterSpacing = AscendType.label.letterSpacing), color = color, maxLines = 1)
    }
}

enum class Tone { SUCCESS, WARN, ERROR, NEUTRAL }

fun Tone.color(): Color = when (this) {
    Tone.SUCCESS -> AscendColors.success
    Tone.WARN -> AscendColors.warn
    Tone.ERROR -> AscendColors.error
    Tone.NEUTRAL -> AscendColors.textSecondary
}

fun Tone.muted(): Color = when (this) {
    Tone.SUCCESS -> AscendColors.successMuted
    Tone.WARN -> AscendColors.warnMuted
    Tone.ERROR -> AscendColors.errorMuted
    Tone.NEUTRAL -> AscendColors.surface2
}

fun Tone.icon(): ImageVector = when (this) {
    Tone.SUCCESS -> AscendIcons.Check
    Tone.WARN -> AscendIcons.Exclaim
    Tone.ERROR -> AscendIcons.Cross
    Tone.NEUTRAL -> AscendIcons.Exclaim
}

/** Muted rounded pill with an icon: "Clean wake", "Snoozed once" (status is never colour alone). */
@Composable
fun StatusPill(text: String, tone: Tone, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .heightIn(min = 28.dp)
            .clip(AscendShape.full)
            .background(tone.muted())
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(tone.icon(), contentDescription = null, tint = tone.color(), modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, style = AscendType.label, color = tone.color(), maxLines = 1)
    }
}

/** 24dp status icon in a muted circle (Reliability rows). */
@Composable
fun StatusIcon(tone: Tone, modifier: Modifier = Modifier, size: Dp = 24.dp) {
    Box(
        modifier = modifier.size(size).clip(AscendShape.full).background(tone.muted()),
        contentAlignment = Alignment.Center,
    ) {
        Icon(tone.icon(), contentDescription = null, tint = tone.color(), modifier = Modifier.size(size * 0.58f))
    }
}

@Composable
fun Dot(color: Color, modifier: Modifier = Modifier, size: Dp = 8.dp) {
    Box(modifier.size(size).clip(AscendShape.full).background(color))
}

// ---------------------------------------------------------------- misc

/** Inline banner: error 14% fill, rM (design.md 3.1 reliability red). */
@Composable
fun Banner(
    text: String,
    tone: Tone,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(AscendShape.rM)
            .background(tone.muted())
            .padding(start = AscendSpace.l, end = AscendSpace.xs, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (tone == Tone.ERROR) AscendIcons.Warn else tone.icon(), contentDescription = null, tint = tone.color(), modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(AscendSpace.m))
        Text(text, style = AscendType.label, color = AscendColors.textPrimary, modifier = Modifier.weight(1f).padding(vertical = 10.dp))
        actions()
    }
}

/** "Sleep need  [-] 7 h 45 min [+]" */
@Composable
fun Stepper(
    title: String,
    value: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    minusEnabled: Boolean = true,
    plusEnabled: Boolean = true,
) {
    val haptics = LocalHaptics.current
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = AscendSpace.rowTwoLine).padding(start = AscendSpace.cardH, end = AscendSpace.s, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = AscendType.body, color = AscendColors.textPrimary)
            if (supporting != null) Text(supporting, style = AscendType.label, color = AscendColors.textSecondary)
        }
        StepperKey("−", "Decrease $title", minusEnabled) { haptics.tick(); onMinus() }
        Text(value, style = AscendType.numeric, color = AscendColors.textPrimary, textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 64.dp))
        StepperKey("+", "Increase $title", plusEnabled) { haptics.tick(); onPlus() }
    }
}

@Composable
private fun StepperKey(symbol: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(AscendSpace.touch)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier.size(34.dp).clip(AscendShape.rS).background(AscendColors.surface2).border(1.dp, AscendColors.hairlineStrong, AscendShape.rS),
            contentAlignment = Alignment.Center,
        ) {
            Text(symbol, style = AscendType.heading, color = if (enabled) AscendColors.textPrimary else AscendColors.textTertiary)
        }
    }
}

/** Caption over value, used in the arc card and KPI tiles. */
@Composable
fun CaptionValue(caption: String, value: String, modifier: Modifier = Modifier, align: Alignment.Horizontal = Alignment.Start, valueColor: Color = AscendColors.textPrimary) {
    Column(modifier = modifier, horizontalAlignment = align) {
        Text(caption, style = AscendType.label, color = AscendColors.textSecondary, maxLines = 1)
        Text(value, style = AscendType.numeric, color = valueColor, maxLines = 1)
    }
}
