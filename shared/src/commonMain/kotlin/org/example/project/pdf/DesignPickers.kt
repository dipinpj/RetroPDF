package org.example.project.pdf

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/*
 * The app's own selection controls. They replace Material chips, checkboxes, radios,
 * switches and dropdown menus so every tool speaks the same visual language:
 * ink for "selected", ember for "on", springs for every state change.
 */

/** Annotation colours shared by stamps, markup and content edits (Gold, Red, Blue, Green). */
internal val MarkSwatches = listOf(Color(0xFFD4A52C), Color(0xFFE5484D), Color(0xFF3B82F6), Color(0xFF2F9E6E))
internal val MarkColorNames = listOf("Gold", "Red", "Blue", "Green")

/* ---------- Pills ---------- */

/** A selectable pill. Selected pills invert to ink and grow a check. */
@Composable
internal fun OptionPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    swatch: Color? = null,
    role: Role = Role.RadioButton,
) {
    val colors = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val container by animateColorAsState(if (selected) colors.onSurface else colors.surfaceContainer, Motion.smooth(), label = "pill-bg")
    val content by animateColorAsState(if (selected) colors.surface else colors.onSurface, Motion.smooth(), label = "pill-fg")
    val edge by animateColorAsState(if (selected) colors.onSurface else colors.outlineVariant, Motion.smooth(), label = "pill-edge")
    Row(
        modifier
            .heightIn(min = 40.dp)
            .pressScale(interaction, 0.94f)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .clip(CircleShape)
            .background(container)
            .border(1.dp, edge, CircleShape)
            .selectable(
                selected = selected,
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = role,
            ) {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                onClick()
            }
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (swatch != null) {
            Box(Modifier.size(14.dp).clip(CircleShape).background(swatch).border(1.5.dp, content.copy(alpha = 0.3f), CircleShape))
        } else {
            AnimatedVisibility(
                selected,
                enter = expandHorizontally(Motion.emphasized()) + fadeIn(tween(140)),
                exit = shrinkHorizontally(Motion.smooth()) + fadeOut(tween(90)),
            ) {
                Icon(ToolkitIcons.Check, null, Modifier.size(16.dp), tint = content)
            }
        }
        Text(label, style = MaterialTheme.typography.labelLarge, color = content, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** One choice from a short list, laid out as wrapping pills. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PillGroup(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    swatches: List<Color>? = null,
) {
    FlowRow(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEachIndexed { index, label ->
            OptionPill(label, index == selected, { if (index != selected) onSelect(index) },
                enabled = enabled, swatch = swatches?.getOrNull(index))
        }
    }
}

/** Gold, Red, Blue, Green. */
@Composable
internal fun ColorPills(selected: Int, onSelect: (Int) -> Unit, enabled: Boolean = true) {
    PillGroup(MarkColorNames, selected, onSelect, enabled, swatches = MarkSwatches)
}

/* ---------- Check and switch ---------- */

/** A rounded square that fills with ember and draws its tick as it turns on. */
@Composable
internal fun CheckBadge(checked: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val progress by animateFloatAsState(if (checked) 1f else 0f, Motion.emphasized(), label = "check")
    val outline = colors.outline
    val fill = colors.secondary
    val tick = colors.onSecondary
    val path = remember { Path() }
    val segment = remember { Path() }
    val measure = remember { PathMeasure() }
    Canvas(modifier.size(24.dp)) {
        val p = progress.coerceIn(0f, 1f)
        val radius = CornerRadius(7.dp.toPx())
        drawRoundRect(fill.copy(alpha = p), cornerRadius = radius)
        if (p < 1f) {
            val stroke = 1.6.dp.toPx()
            drawRoundRect(
                outline.copy(alpha = 1f - p),
                topLeft = androidx.compose.ui.geometry.Offset(stroke / 2, stroke / 2),
                size = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke),
                cornerRadius = radius,
                style = Stroke(stroke),
            )
        }
        if (p > 0.02f) {
            path.reset()
            path.moveTo(size.width * 0.28f, size.height * 0.52f)
            path.lineTo(size.width * 0.44f, size.height * 0.68f)
            path.lineTo(size.width * 0.73f, size.height * 0.35f)
            measure.setPath(path, false)
            segment.reset()
            measure.getSegment(0f, measure.length * p, segment, true)
            drawPath(segment, tick, style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** An on/off switch: an ember track and a white thumb that springs across. */
@Composable
internal fun PillSwitch(checked: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val progress by animateFloatAsState(if (checked) 1f else 0f, Motion.press(), label = "switch")
    val p = progress.coerceIn(0f, 1f)
    Box(
        modifier.size(width = 50.dp, height = 30.dp).clip(CircleShape)
            .background(lerp(colors.surfaceContainerHighest, colors.secondary, p))
            .padding(3.dp),
    ) {
        Box(
            Modifier.size(24.dp)
                .graphicsLayer {
                    translationX = 20.dp.toPx() * progress
                    shadowElevation = 3.dp.toPx()
                    shape = CircleShape
                    clip = true
                }
                .background(Color.White),
        )
    }
}

/** A tappable row that toggles a boolean. Uses a [CheckBadge] or, with [switch], a [PillSwitch]. */
@Composable
internal fun ToggleTile(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    description: String? = null,
    switch: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(18.dp)
    val container by animateColorAsState(
        if (checked && !switch) colors.secondary.copy(alpha = 0.08f) else colors.surfaceContainerLow, Motion.smooth(), label = "toggle-bg",
    )
    val edge by animateColorAsState(
        if (checked && !switch) colors.secondary.copy(alpha = 0.55f) else colors.outlineVariant, Motion.smooth(), label = "toggle-edge",
    )
    Row(
        modifier.fillMaxWidth()
            .heightIn(min = 56.dp)
            .pressScale(interaction, 0.98f)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .clip(shape)
            .background(container)
            .border(1.dp, edge, shape)
            .toggleable(
                value = checked,
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = if (switch) Role.Switch else Role.Checkbox,
            ) {
                haptics.performHapticFeedback(if (it) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
                onChange(it)
            }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (!switch) CheckBadge(checked)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            if (!description.isNullOrBlank()) {
                Text(description, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        if (switch) PillSwitch(checked)
    }
}

/* ---------- Picker ---------- */

/**
 * Replaces dropdowns. A field that shows the current value; tapping it opens a bottom
 * sheet of large, scrollable options.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun <T> OptionPicker(
    label: String,
    options: List<T>,
    selected: T?,
    display: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    placeholder: String = "Choose",
    detail: ((T) -> String?)? = null,
    onClear: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    var open by rememberSaveable { mutableStateOf(false) }
    val turn by animateFloatAsState(if (open) 180f else 0f, Motion.emphasized(), label = "picker-chevron")
    val shape = RoundedCornerShape(18.dp)
    val current = selected?.let(display) ?: placeholder

    Row(
        modifier.fillMaxWidth()
            .heightIn(min = 60.dp)
            .pressScale(interaction, 0.98f)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .clip(shape)
            .background(colors.surfaceContainerLow)
            .border(1.dp, colors.outlineVariant, shape)
            .selectable(selected = open, interactionSource = interaction, indication = null, enabled = enabled, role = Role.DropdownList) {
                haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                open = true
            }
            .semantics { contentDescription = "$label: $current" }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            MonoLabel(label.uppercase())
            AnimatedContent(
                current,
                transitionSpec = { (fadeIn(tween(160)) togetherWith fadeOut(tween(100))) },
                label = "picker-value",
            ) { value ->
                Text(value, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (selected == null) colors.onSurfaceVariant else colors.onSurface)
            }
        }
        Icon(ToolkitIcons.ChevronDown, null, Modifier.size(20.dp).graphicsLayer { rotationZ = turn }, tint = colors.onSurfaceVariant)
    }

    if (open) {
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = options.size <= 8)
        val scope = rememberCoroutineScope()
        val close: () -> Unit = {
            scope.launch { sheet.hide() }.invokeOnCompletion { open = false }
        }
        ModalBottomSheet(
            onDismissRequest = { open = false },
            sheetState = sheet,
            containerColor = colors.surface,
            contentColor = colors.onSurface,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        ) {
            Text(label, Modifier.padding(horizontal = 24.dp).padding(bottom = 8.dp), style = MaterialTheme.typography.titleLarge)
            LazyColumn(
                Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (onClear != null && selected != null) {
                    item(key = "clear") {
                        PickerRow("Clear selection", null, false) {
                            onClear()
                            close()
                        }
                    }
                }
                itemsIndexed(options) { _, option ->
                    PickerRow(display(option), detail?.invoke(option), option == selected) {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        if (option != selected) onSelect(option)
                        close()
                    }
                }
            }
        }
    }
}

@Composable
private fun PickerRow(label: String, detail: String?, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val container by animateColorAsState(if (selected) colors.surfaceContainerHigh else Color.Transparent, Motion.smooth(), label = "row-bg")
    val dot by animateFloatAsState(if (selected) 1f else 0f, Motion.bouncy(), label = "row-dot")
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 56.dp)
            .pressScale(interaction, 0.98f)
            .clip(RoundedCornerShape(16.dp))
            .background(container)
            .selectable(selected = selected, interactionSource = interaction, indication = null, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            Modifier.size(22.dp).clip(CircleShape)
                .border(1.6.dp, lerp(colors.outline, colors.secondary, dot.coerceIn(0f, 1f)), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(12.dp).graphicsLayer { scaleX = dot; scaleY = dot }.clip(CircleShape).background(colors.secondary))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (!detail.isNullOrBlank()) {
                Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}

/* ---------- Tool bar state ---------- */

/** Lets a tool's [ToolHeading] feed the subtitle shown in the top bar. */
@Stable
internal class ToolBarState {
    var subtitle by mutableStateOf<String?>(null)
}

internal val LocalToolBar = compositionLocalOf<ToolBarState?> { null }

/** Back for the current screen; falls back to Home when unset. */
internal val LocalToolBack = compositionLocalOf<(() -> Unit)?> { null }
