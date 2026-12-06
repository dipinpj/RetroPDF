package org.example.project.pdf

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/* ---------- Formatting and page expressions ---------- */

internal fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${(bytes + 512) / 1024} KB"
    else -> {
        val tenths = (bytes * 10 + 512 * 1024) / (1024 * 1024)
        "${tenths / 10}.${tenths % 10} MB"
    }
}

/** Compact, ascending expression such as "1-3, 5, 8-9". */
internal fun pagesToExpression(pages: Collection<Int>): String {
    val sorted = pages.distinct().sorted()
    if (sorted.isEmpty()) return ""
    val parts = mutableListOf<String>()
    var start = sorted.first()
    var previous = start
    for (page in sorted.drop(1) + Int.MIN_VALUE) {
        if (page == previous + 1) {
            previous = page
            continue
        }
        parts += if (start == previous) "$start" else "$start-$previous"
        start = page
        previous = page
    }
    return parts.joinToString(", ")
}

/** Pages in the order the expression lists them, or null if it is invalid. Blank means none. */
internal fun expressionPages(count: Int, expression: String): List<Int>? {
    if (expression.isBlank()) return emptyList()
    val result = ValidateSplitSelection(30)(count, SplitSelection.Extract(expression))
    return (result as? SplitValidation.Valid)?.outputs?.flatMap { (it.first..it.last).toList() }
}

/* ---------- Motion helpers ---------- */

/**
 * Animates an element to its new position whenever its place in a layout changes,
 * for example when a neighbour is dragged past it.
 */
@Composable
internal fun Modifier.animatePlacement(enabled: Boolean = true): Modifier {
    val scope = rememberCoroutineScope()
    var target by remember { mutableStateOf(IntOffset.Zero) }
    var animatable by remember { mutableStateOf<Animatable<IntOffset, AnimationVector2D>?>(null) }
    if (!enabled || LocalReducedMotion.current) {
        animatable = null
        return this
    }
    return this
        .onPlaced { target = it.positionInParent().round() }
        .offset {
            val anim = animatable ?: Animatable(target, IntOffset.VectorConverter).also { animatable = it }
            if (anim.targetValue != target) {
                scope.launch {
                    anim.animateTo(target, spring(dampingRatio = 0.86f, stiffness = 520f,
                        visibilityThreshold = IntOffset.VisibilityThreshold))
                }
            }
            anim.value - target
        }
}

/** Scrolls an element into view when [key] changes, such as a result appearing. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.revealOnAppear(key: Any?): Modifier {
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(key) {
        delay(120)
        requester.bringIntoView()
    }
    return bringIntoViewRequester(requester)
}

/* ---------- Controls ---------- */

/** Two to four mutually exclusive options with a sliding thumb. */
@Composable
internal fun SegmentedControl(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    BoxWithConstraints(
        modifier.fillMaxWidth().height(48.dp).clip(CircleShape).background(colors.surfaceContainer).padding(4.dp),
    ) {
        val segment = maxWidth / options.size
        val offset by animateDpAsState(segment * selected.coerceIn(0, options.lastIndex), Motion.emphasized(), label = "segment")
        Box(
            Modifier.offset(x = offset).width(segment).fillMaxHeight()
                .shadow(2.dp, CircleShape).background(colors.surface, CircleShape),
        )
        Row(Modifier.fillMaxSize()) {
            options.forEachIndexed { index, label ->
                val active = index == selected
                val text by animateColorAsState(if (active) colors.onSurface else colors.onSurfaceVariant, label = "segment-text")
                Box(
                    Modifier.weight(1f).fillMaxHeight().clip(CircleShape)
                        .semantics { role = Role.Tab; this.selected = active }
                        .clickable(enabled = enabled) {
                            if (!active) {
                                haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                                onSelect(index)
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, style = MaterialTheme.typography.labelLarge, color = text, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 8.dp))
                }
            }
        }
    }
}

/** A labelled slider with its value on the right. */
@Composable
internal fun SliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    display: String,
    enabled: Boolean,
    steps: Int = 0,
    onChange: (Float) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text(display, style = MaterialTheme.typography.labelLarge, fontFamily = homeMono(), color = colors.onSurfaceVariant)
        }
        Slider(
            value.coerceIn(range.start, range.endInclusive), onChange,
            Modifier.fillMaxWidth().semantics { contentDescription = label },
            enabled = enabled, valueRange = range, steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = colors.secondary, activeTrackColor = colors.secondary,
                inactiveTrackColor = colors.secondaryContainer,
            ),
        )
    }
}

/** − value + for small whole numbers. */
@Composable
internal fun NumberStepper(value: Int, range: IntRange, enabled: Boolean, label: String, onChange: (Int) -> Unit) {
    val haptics = LocalHapticFeedback.current
    fun set(next: Int) {
        if (next in range && next != value) {
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            onChange(next)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        RoundIconButton(ToolkitIcons.Minus, "Fewer", { if (enabled) set(value - 1) })
        AnimatedContent(
            value,
            transitionSpec = {
                val up = targetState > initialState
                (slideInVertically { if (up) it else -it } + fadeIn()) togetherWith
                    (slideOutVertically { if (up) -it else it } + fadeOut())
            },
            label = "stepper",
        ) { number ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("$number", style = MaterialTheme.typography.headlineMedium, fontFamily = homeMono())
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        RoundIconButton(ToolkitIcons.Plus, "More", { if (enabled) set(value + 1) })
    }
}

/** Optional settings, hidden until asked for. */
@Composable
internal fun Disclosure(title: String, initiallyOpen: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    var open by rememberSaveable { mutableStateOf(initiallyOpen) }
    val turn by animateFloatAsState(if (open) 180f else 0f, Motion.emphasized(), label = "chevron")
    Column {
        Row(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { open = !open }
                .padding(vertical = 10.dp, horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Icon(ToolkitIcons.ChevronDown, null, Modifier.size(20.dp).graphicsLayer { rotationZ = turn },
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        AnimatedVisibility(
            open,
            enter = expandVertically(Motion.smooth()) + fadeIn(tween(200)),
            exit = shrinkVertically(Motion.smooth()) + fadeOut(tween(120)),
        ) {
            Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        }
    }
}

/** Large tappable empty state for choosing an input file. */
@Composable
internal fun ChooseFileCard(title: String, button: String, onPick: () -> Unit, enabled: Boolean = true,
                            icon: ImageVector = ToolkitIcons.File, secondary: (@Composable RowScope.() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Surface(
        onClick = onPick, enabled = enabled,
        modifier = Modifier.fillMaxWidth().pressScale(interaction, 0.985f),
        shape = MaterialTheme.shapes.large, color = colors.surfaceContainerLow,
        border = androidx.compose.foundation.BorderStroke(1.dp, colors.outlineVariant),
        interactionSource = interaction,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(Modifier.size(56.dp).clip(CircleShape).background(colors.secondaryContainer), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(26.dp), tint = colors.onSecondaryContainer)
            }
            Text(title, style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onPick, Modifier.heightIn(min = 48.dp), enabled = enabled) { Text(button) }
                secondary?.invoke(this)
            }
        }
    }
}

/**
 * The single primary action, pinned to the bottom of a tool. While work runs it turns
 * into a progress pill with Cancel.
 */
@Composable
internal fun ToolActionBar(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean,
    busy: String? = null,
    onCancel: (() -> Unit)? = null,
    icon: ImageVector? = null,
) {
    var lastBusy by remember { mutableStateOf("") }
    if (busy != null) lastBusy = busy
    AnimatedContent(
        busy != null,
        transitionSpec = {
            (fadeIn(tween(200)) + scaleIn(Motion.emphasized(), 0.94f)) togetherWith fadeOut(tween(120))
        },
        label = "action-bar",
    ) { working ->
        if (working) {
            WorkingPill(lastBusy, onCancel)
        } else {
            val interaction = remember { MutableInteractionSource() }
            Button(
                onClick, Modifier.fillMaxWidth().height(56.dp).pressScale(interaction, 0.97f),
                enabled = enabled, interactionSource = interaction,
            ) {
                AnimatedContent(label, transitionSpec = {
                    (slideInVertically { it / 2 } + fadeIn()) togetherWith (slideOutVertically { -it / 2 } + fadeOut())
                }, label = "action-label") { text ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        icon?.let {
                            Icon(it, null, Modifier.size(20.dp))
                            Spacer(Modifier.width(10.dp))
                        }
                        Text(text, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkingPill(label: String, onCancel: (() -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.fillMaxWidth().height(56.dp).semantics { contentDescription = label },
        shape = CircleShape, color = colors.secondaryContainer, contentColor = colors.onSecondaryContainer,
    ) {
        Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(20.dp), color = colors.secondary, strokeWidth = 2.5.dp,
                trackColor = colors.secondary.copy(alpha = 0.2f))
            Spacer(Modifier.width(14.dp))
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            onCancel?.let { TextButton(it) { Text("Cancel") } }
        }
    }
}

/** Before-and-after file size with animated bars. */
@Composable
internal fun SizeComparison(original: Long, result: Long) {
    val colors = MaterialTheme.colorScheme
    val reduced = LocalReducedMotion.current
    val fraction = if (original > 0) (result.toFloat() / original).coerceIn(0.02f, 1f) else 1f
    val grow = remember(original, result) { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(original, result) { grow.animateTo(1f, Motion.emphasized()) }
    val saved = original > 0 && result < original
    Column(Modifier.fillMaxWidth().enterReveal(result), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                if (saved) "${((original - result) * 100 / original)}% smaller" else "Already as small as it gets",
                Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall,
            )
            Text("${formatBytes(original)} → ${formatBytes(result)}", style = MaterialTheme.typography.labelLarge,
                fontFamily = homeMono(), color = colors.onSurfaceVariant)
        }
        Box(Modifier.fillMaxWidth().height(10.dp).clip(CircleShape).background(colors.surfaceContainerHigh)) {
            Box(
                Modifier.fillMaxHeight().fillMaxWidth(1f - (1f - fraction) * grow.value)
                    .clip(CircleShape).background(if (saved) colors.tertiary else colors.outline),
            )
        }
    }
}

/* ---------- Page grid ---------- */

/**
 * Thumbnail grid for choosing pages. Tap to toggle; long-press and drag to select a run
 * of pages. With [onChange] null the grid is a read-only preview (used to show rotation).
 */
@Composable
internal fun PageGrid(
    count: Int,
    selected: Set<Int>,
    onChange: ((Set<Int>) -> Unit)?,
    enabled: Boolean,
    preview: (OrganizedPage) -> PdfFilePreview?,
    rotation: (Int) -> Int = { 0 },
    header: Boolean = true,
) {
    if (count <= 0) return
    val colors = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()
    val currentSelected by rememberUpdatedState(selected)
    val currentChange by rememberUpdatedState(onChange)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (header && onChange != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AnimatedContent(selected.size, label = "selected-count") { size ->
                    Text(
                        if (size == 0) "Tap pages to select" else "$size of $count selected",
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                Spacer(Modifier.weight(1f))
                val all = selected.size == count
                TextButton({ onChange(if (all) emptySet() else (1..count).toSet()) }, enabled = enabled) {
                    Text(if (all) "Clear" else "Select all")
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = (maxWidth / 96.dp).toInt().coerceIn(3, 6)
            val cell = (maxWidth - 10.dp * (columns - 1)) / columns
            val rows = (count + columns - 1) / columns
            val height = ((cell / 0.75f + 28.dp) * rows + 10.dp * (rows - 1)).coerceAtMost(480.dp)
            val density = LocalDensity.current
            val edge = with(density) { 56.dp.toPx() }
            LazyVerticalGrid(
                GridCells.Fixed(columns),
                Modifier.fillMaxWidth().height(height).pointerInput(enabled, count, onChange != null) {
                    if (!enabled || onChange == null) return@pointerInput
                    var anchor = -1
                    var adding = true
                    var base = emptySet<Int>()
                    fun pageAt(position: Offset): Int? = gridState.layoutInfo.visibleItemsInfo.firstOrNull {
                        IntRect(it.offset, it.size).contains(position.round())
                    }?.let { it.index + 1 }
                    detectDragGesturesAfterLongPress(
                        onDragStart = { position ->
                            val page = pageAt(position) ?: return@detectDragGesturesAfterLongPress
                            anchor = page
                            base = currentSelected
                            adding = page !in base
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            currentChange?.invoke(if (adding) base + page else base - page)
                        },
                        onDragEnd = { anchor = -1 },
                        onDragCancel = { anchor = -1 },
                        onDrag = { change, _ ->
                            if (anchor < 0) return@detectDragGesturesAfterLongPress
                            change.consume()
                            val y = change.position.y
                            if (y < edge) scope.launch { gridState.scrollBy(-24f) }
                            else if (y > size.height - edge) scope.launch { gridState.scrollBy(24f) }
                            val page = pageAt(change.position) ?: return@detectDragGesturesAfterLongPress
                            val span = minOf(anchor, page)..maxOf(anchor, page)
                            val next = if (adding) base + span else base - span.toSet()
                            if (next != currentSelected) {
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                                currentChange?.invoke(next)
                            }
                        },
                    )
                },
                state = gridState,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(count, key = { it }) { index ->
                    val page = index + 1
                    PageCell(
                        page, page in selected, onChange != null, enabled, rotation(page),
                        preview(OrganizedPage(page, 0, page)),
                    ) {
                        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                        onChange?.invoke(if (page in selected) selected - page else selected + page)
                    }
                }
            }
        }
    }
}

@Composable
private fun PageCell(
    page: Int,
    isSelected: Boolean,
    selectable: Boolean,
    enabled: Boolean,
    rotation: Int,
    preview: PdfFilePreview?,
    toggle: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val press by animateFloatAsState(if (isSelected && selectable) 0.9f else 1f, Motion.emphasized(), label = "cell")
    val turn by animateFloatAsState(rotation.toFloat(), Motion.emphasized(), label = "turn")
    val sideways = (rotation / 90) % 2 != 0
    val fit by animateFloatAsState(if (sideways) 0.74f else 1f, Motion.emphasized(), label = "fit")
    val edge by animateColorAsState(if (isSelected && selectable) colors.secondary else colors.outlineVariant, label = "edge")
    Column(
        Modifier.semantics {
            contentDescription = "Page $page"
            if (selectable) this.selected = isSelected
        },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(0.75f).clip(RoundedCornerShape(12.dp))
                .background(colors.surfaceContainer)
                .border(if (isSelected && selectable) 2.dp else 1.dp, edge, RoundedCornerShape(12.dp))
                .then(if (selectable) Modifier.clickable(enabled = enabled, onClick = toggle) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            PdfThumbnail(
                preview, modifier = Modifier.fillMaxSize().padding(6.dp).graphicsLayer {
                    scaleX = press * fit
                    scaleY = press * fit
                    rotationZ = turn
                },
            )
            // The check badge pops in with a bouncy spring and shrinks away when deselected.
            val badge by animateFloatAsState(
                if (isSelected && selectable) 1f else 0f,
                spring(dampingRatio = 0.5f, stiffness = 700f), label = "badge",
            )
            if (badge > 0.01f) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp)
                        .graphicsLayer { scaleX = badge; scaleY = badge; alpha = badge.coerceIn(0f, 1f) }
                        .clip(CircleShape).background(colors.secondary),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(ToolkitIcons.Check, null, Modifier.size(14.dp), tint = colors.onSecondary)
                }
            }
        }
        Text("$page", style = MaterialTheme.typography.labelMedium, fontFamily = homeMono(), color = colors.onSurfaceVariant)
    }
}

/* ---------- Drag to reorder ---------- */

/**
 * A column whose items can be dragged into a new order: long-press anywhere on an item,
 * or drag its handle straight away. Neighbours glide out of the way and the dropped item
 * settles with a spring.
 */
@Composable
internal fun <T> ReorderableColumn(
    items: List<T>,
    key: (T) -> Any,
    onMove: (from: Int, to: Int) -> Unit,
    enabled: Boolean,
    spacing: Dp = 10.dp,
    content: @Composable (item: T, index: Int, dragging: Boolean, handle: Modifier) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val spacingPx = with(LocalDensity.current) { spacing.toPx() }
    val heights = remember { mutableStateMapOf<Any, Int>() }
    val currentItems by rememberUpdatedState(items)
    val currentMove by rememberUpdatedState(onMove)
    var draggingKey by remember { mutableStateOf<Any?>(null) }
    var settlingKey by remember { mutableStateOf<Any?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val settle = remember { Animatable(0f) }

    fun start(itemKey: Any) {
        draggingKey = itemKey
        settlingKey = null
        dragOffset = 0f
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    fun drag(itemKey: Any, amount: Float) {
        if (draggingKey != itemKey) return
        dragOffset += amount
        val list = currentItems
        val index = list.indexOfFirst { key(it) == itemKey }
        if (index < 0) return
        if (dragOffset > 0 && index < list.lastIndex) {
            val next = heights[key(list[index + 1])] ?: return
            if (dragOffset > (next + spacingPx) / 2) {
                currentMove(index, index + 1)
                dragOffset -= next + spacingPx
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            }
        } else if (dragOffset < 0 && index > 0) {
            val previous = heights[key(list[index - 1])] ?: return
            if (-dragOffset > (previous + spacingPx) / 2) {
                currentMove(index, index - 1)
                dragOffset += previous + spacingPx
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            }
        }
    }

    fun end(itemKey: Any) {
        if (draggingKey != itemKey) return
        val from = dragOffset
        draggingKey = null
        dragOffset = 0f
        settlingKey = itemKey
        scope.launch {
            settle.snapTo(from)
            settle.animateTo(0f, Motion.emphasized())
            if (settlingKey == itemKey) settlingKey = null
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(spacing)) {
        items.forEachIndexed { index, item ->
            val itemKey = key(item)
            androidx.compose.runtime.key(itemKey) {
                val dragging = draggingKey == itemKey
                val settling = settlingKey == itemKey
                val lift by animateFloatAsState(if (dragging) 1f else 0f, Motion.emphasized(), label = "lift")
                val handle = Modifier.pointerInput(enabled, itemKey) {
                    if (!enabled) return@pointerInput
                    detectDragGestures(
                        onDragStart = { start(itemKey) },
                        onDragEnd = { end(itemKey) },
                        onDragCancel = { end(itemKey) },
                    ) { change, amount ->
                        change.consume()
                        drag(itemKey, amount.y)
                    }
                }
                Box(
                    Modifier
                        .zIndex(if (dragging || settling) 1f else 0f)
                        .onSizeChanged { heights[itemKey] = it.height }
                        .animatePlacement(!dragging && !settling)
                        .graphicsLayer {
                            translationY = when {
                                dragging -> dragOffset
                                settling -> settle.value
                                else -> 0f
                            }
                            val scale = 1f + 0.03f * lift
                            scaleX = scale
                            scaleY = scale
                            shadowElevation = 16.dp.toPx() * lift
                            shape = RoundedCornerShape(24.dp)
                            clip = false
                        }
                        .pointerInput(enabled, itemKey) {
                            if (!enabled) return@pointerInput
                            detectDragGesturesAfterLongPress(
                                onDragStart = { start(itemKey) },
                                onDragEnd = { end(itemKey) },
                                onDragCancel = { end(itemKey) },
                            ) { change, amount ->
                                change.consume()
                                drag(itemKey, amount.y)
                            }
                        },
                ) {
                    content(item, index, dragging, handle)
                }
            }
        }
    }
}

/** The grip shown on reorderable items. Pass the handle modifier from [ReorderableColumn]. */
@Composable
internal fun DragGrip(handle: Modifier) {
    Box(
        handle.size(44.dp).semantics { contentDescription = "Drag to reorder" },
        contentAlignment = Alignment.Center,
    ) {
        Icon(ToolkitIcons.DragHandle, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Pill choices that wrap onto several lines; used where there are too many options for a segmented control. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun <T> ChoiceChips(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    enabled: Boolean,
    onSelect: (T) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    androidx.compose.foundation.layout.FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { option ->
            val active = option == selected
            val container by animateColorAsState(if (active) colors.primary else colors.surfaceContainer, label = "chip")
            val content by animateColorAsState(if (active) colors.onPrimary else colors.onSurface, label = "chip-text")
            val interaction = remember { MutableInteractionSource() }
            Surface(
                onClick = {
                    if (!active) {
                        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                        onSelect(option)
                    }
                },
                enabled = enabled,
                modifier = Modifier.pressScale(interaction, 0.94f).semantics { this.selected = active },
                shape = CircleShape, color = container, contentColor = content, interactionSource = interaction,
            ) {
                Text(label(option), Modifier.padding(horizontal = 16.dp, vertical = 10.dp), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/** Secondary guidance: small and muted so it never competes with the controls. */
@Composable
internal fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
