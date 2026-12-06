package org.example.project.pdf

import androidx.compose.animation.togetherWith
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.border
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/* ---------- Shell-wide state ---------- */

internal val LocalReducedMotion = compositionLocalOf { false }
internal val LocalCompletedExportHome = compositionLocalOf<(() -> Unit)?> { null }

/** The tool currently on screen, so shared headings can show its icon. */
internal val LocalCurrentTool = compositionLocalOf<PdfTool?> { null }

@OptIn(ExperimentalSharedTransitionApi::class)
internal val LocalSharedScope = compositionLocalOf<SharedTransitionScope?> { null }
internal val LocalNavScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

/* ---------- Motion modifiers ---------- */

/** Morphs an element between screens, for example a tool icon from Home into the tool. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun Modifier.sharedTool(key: String): Modifier {
    val shared = LocalSharedScope.current ?: return this
    val scope = LocalNavScope.current ?: return this
    if (LocalReducedMotion.current) return this
    return with(shared) {
        this@sharedTool.sharedBounds(
            rememberSharedContentState(key),
            scope,
            boundsTransform = BoundsTransform { _, _ -> spring(dampingRatio = 0.84f, stiffness = 360f) },
        )
    }
}

/** Shrinks slightly while pressed and springs back on release. */
@Composable
internal fun Modifier.pressScale(interaction: InteractionSource, pressedScale: Float = 0.96f): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val reduced = LocalReducedMotion.current
    val scale by animateFloatAsState(if (pressed && !reduced) pressedScale else 1f, Motion.press(), label = "press")
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/** Fades and lifts content into place the first time it appears (or when [key] changes). */
@Composable
internal fun Modifier.enterReveal(key: Any? = Unit, offset: Dp = 12.dp, delayMillis: Int = 0): Modifier {
    val reduced = LocalReducedMotion.current
    val progress = remember(key) { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(key) {
        if (delayMillis > 0 && !reduced) kotlinx.coroutines.delay(delayMillis.toLong())
        progress.animateTo(1f, Motion.emphasized())
    }
    return graphicsLayer {
        alpha = progress.value.coerceIn(0f, 1f)
        translationY = (1f - progress.value) * offset.toPx()
    }
}

/* ---------- Building blocks ---------- */

/**
 * Monochrome icon chip. Category colour is deliberately not used here: a calm, ink-only
 * icon set reads as one product rather than a collection of services.
 */
@Composable
internal fun IconTile(
    icon: ImageVector,
    @Suppress("UNUSED_PARAMETER") tint: CategoryTint,
    size: Dp = 42.dp,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val dark = LocalDarkTheme.current
    Box(
        modifier.size(size).clip(RoundedCornerShape(size * 0.3f))
            .background(if (dark) colors.surfaceContainerHigh else colors.surfaceContainer),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(size * 0.48f), tint = colors.onSurface)
    }
}

@Composable
internal fun RoundIconButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        modifier = modifier.size(44.dp).pressScale(interaction, 0.9f).semantics { contentDescription = label },
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        interactionSource = interaction,
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(20.dp)) }
    }
}

/** The app's mark: a red tile with a page. */
/** The mark: an ember tile with a page. Flat by design. */
@Composable
internal fun BrandMark(size: Dp = 34.dp) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.3f)).background(BrandRed),
        contentAlignment = Alignment.Center,
    ) {
        Icon(ToolkitIcons.File, null, Modifier.size(size * 0.56f), tint = androidx.compose.ui.graphics.Color.White)
    }
}

@Composable
internal fun ToolTopBar(
    onBack: () -> Unit,
    title: String? = null,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconKey: String? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Row(
            Modifier.widthIn(max = 1160.dp).fillMaxWidth().height(68.dp).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RoundIconButton(ToolkitIcons.Back, "Back", onBack)
            if (icon != null) {
                IconTile(icon, categoryTint(ToolCategory.Organize), 40.dp,
                    if (iconKey != null) Modifier.sharedTool(iconKey) else Modifier)
            }
            if (title != null) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    androidx.compose.animation.AnimatedContent(
                        subtitle.orEmpty(),
                        transitionSpec = {
                            (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(180)) +
                                androidx.compose.animation.slideInVertically { it / 2 }) togetherWith
                                androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(90))
                        },
                        label = "toolbar-subtitle",
                    ) { text ->
                        if (text.isNotEmpty()) {
                            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            } else Spacer(Modifier.weight(1f))
            trailing()
        }
    }
}

@Composable
internal fun SectionLabel(
    text: String,
    modifier: Modifier = Modifier,
    @Suppress("UNUSED_PARAMETER") category: ToolCategory? = null,
) {
    MonoLabel(text, modifier.padding(top = 12.dp, bottom = 2.dp, start = 4.dp))
}

/** Surface for Home tiles: a soft vertical gradient and a lit top edge. Pair with [cardShadow]. */
@Composable
internal fun Modifier.elevatedCard(shape: androidx.compose.ui.graphics.Shape): Modifier {
    val dark = LocalDarkTheme.current
    val top = if (dark) androidx.compose.ui.graphics.Color(0xFF1E1F26) else androidx.compose.ui.graphics.Color.White
    val bottom = if (dark) androidx.compose.ui.graphics.Color(0xFF141519) else androidx.compose.ui.graphics.Color(0xFFFBFBF9)
    val edge = if (dark) listOf(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.12f), androidx.compose.ui.graphics.Color.White.copy(alpha = 0.02f))
        else listOf(androidx.compose.ui.graphics.Color.White, androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.06f))
    return this
        .clip(shape)
        .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(top, bottom)))
        .border(1.dp, androidx.compose.ui.graphics.Brush.verticalGradient(edge), shape)
}

/**
 * Elevation for cards. Apply it to the outside of a Surface: shadows drawn inside a Surface
 * are clipped by its shape. [glow] tints the shadow with the card's accent colour.
 */
internal fun Modifier.cardShadow(
    shape: androidx.compose.ui.graphics.Shape,
    elevation: Dp,
    dark: Boolean,
    glow: androidx.compose.ui.graphics.Color? = null,
): Modifier {
    val black = androidx.compose.ui.graphics.Color.Black
    val ambient = glow?.copy(alpha = if (dark) 0.28f else 0.16f) ?: black.copy(alpha = if (dark) 0.5f else 0.08f)
    val spot = glow?.copy(alpha = if (dark) 0.45f else 0.28f) ?: black.copy(alpha = if (dark) 0.8f else 0.16f)
    return shadow(elevation, shape, clip = false, ambientColor = ambient, spotColor = spot)
}

@Composable
internal fun ToolTile(tool: PdfTool, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    val shape = RoundedCornerShape(26.dp)
    val tint = categoryTint(tool.category)
    val pressed by interaction.collectIsPressedAsState()
    val lift by androidx.compose.animation.core.animateDpAsState(
        if (pressed) 2.dp else 12.dp, Motion.press(), label = "tile-lift")
    Surface(
        onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
            onClick()
        },
        modifier = modifier.pressTilt(interaction).cardShadow(shape, lift, LocalDarkTheme.current, tint.end),
        shape = shape,
        color = androidx.compose.ui.graphics.Color.Transparent,
        interactionSource = interaction,
    ) {
        Column(
            Modifier.elevatedCard(shape).fillMaxWidth().heightIn(min = 136.dp).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            IconTile(tool.icon, tint, 44.dp, Modifier.sharedTool("tool-icon-${tool.name}"))
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(tool.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(tool.description, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** A catalog entry that opens a non-tool destination, styled like a tool tile. */
@Composable
internal fun ActionTile(action: CatalogAction, description: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(26.dp)
    val pressed by interaction.collectIsPressedAsState()
    val lift by androidx.compose.animation.core.animateDpAsState(
        if (pressed) 2.dp else 12.dp, Motion.press(), label = "action-lift")
    Surface(
        onClick = onClick,
        modifier = modifier.pressTilt(interaction)
            .cardShadow(shape, lift, LocalDarkTheme.current, categoryTint(action.category).end),
        shape = shape,
        color = androidx.compose.ui.graphics.Color.Transparent, interactionSource = interaction,
    ) {
        Column(Modifier.elevatedCard(shape).fillMaxWidth().heightIn(min = 136.dp).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            IconTile(action.icon, categoryTint(action.category), 44.dp, Modifier.sharedTool("tool-icon-${action.destination}"))
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(action.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(description, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 2)
            }
        }
    }
}

@Composable
internal fun ActionRow(action: CatalogAction, subtitle: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(20.dp)
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().pressTilt(interaction, 0.98f, 2f).cardShadow(shape, 6.dp, LocalDarkTheme.current),
        shape = shape, color = androidx.compose.ui.graphics.Color.Transparent, interactionSource = interaction,
    ) {
        Row(
            Modifier.elevatedCard(shape).padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconTile(action.icon, categoryTint(action.category), 40.dp)
            Column(Modifier.weight(1f)) {
                Text(action.title, style = MaterialTheme.typography.titleSmall)
                subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
            }
            Icon(ToolkitIcons.ChevronRight, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
        }
    }
}

@Composable
internal fun SearchField(
    query: String,
    onQuery: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    focusRequester: androidx.compose.ui.focus.FocusRequester? = null,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier.fillMaxWidth().height(54.dp).cardShadow(CircleShape, 8.dp, LocalDarkTheme.current).elevatedCard(CircleShape),
        shape = CircleShape,
        color = androidx.compose.ui.graphics.Color.Transparent,
    ) {
        Row(
            Modifier.padding(start = 18.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(ToolkitIcons.Search, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) {
                    Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant, maxLines = 1)
                }
                BasicTextField(
                    query, onQuery,
                    Modifier.fillMaxWidth()
                        .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                        .semantics { contentDescription = placeholder },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                    cursorBrush = SolidColor(colors.secondary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                )
            }
            AnimatedVisibility(query.isNotEmpty(), enter = fadeIn() + scaleIn(), exit = fadeOut() + scaleOut()) {
                Surface(onClick = { onQuery("") }, shape = CircleShape, color = colors.surfaceContainerHigh,
                    modifier = Modifier.size(36.dp).semantics { contentDescription = "Clear search" }) {
                    Box(contentAlignment = Alignment.Center) { Icon(ToolkitIcons.Close, null, Modifier.size(16.dp)) }
                }
            }
        }
    }
}

/* ---------- Tool screen primitives (used by every tool) ---------- */

@Composable
internal fun ToolkitWorkspace(
    bottomBar: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxSize().imePadding()) {
        Box(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)
                .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = if (bottomBar == null) 48.dp else 24.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                Modifier.widthIn(max = 720.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                content = content,
            )
        }
        if (bottomBar != null) {
            // The bar lifts with a soft shadow only while content scrolls underneath it.
            val lifted by animateFloatAsState(if (scroll.canScrollForward) 1f else 0f, Motion.smooth(), label = "bar-lift")
            Surface(
                Modifier.fillMaxWidth().graphicsLayer { shadowElevation = 10.dp.toPx() * lifted },
                color = MaterialTheme.colorScheme.background,
            ) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.widthIn(max = 720.dp).fillMaxWidth()) { bottomBar() }
                }
            }
        }
    }
}

@Composable
internal fun ToolHeading(title: String, description: String, action: CatalogAction? = null) {
    val bar = LocalToolBar.current
    if (bar != null) {
        // The top bar already shows the title; the heading only feeds it a live subtitle.
        androidx.compose.runtime.LaunchedEffect(bar, description) { bar.subtitle = description.ifBlank { null } }
        return
    }
    val tool = LocalCurrentTool.current
    Column(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        when {
            action != null -> IconTile(action.icon, categoryTint(action.category), 52.dp,
                Modifier.sharedTool("tool-icon-${action.destination}"))
            tool != null -> IconTile(tool.icon, categoryTint(tool.category), 52.dp, Modifier.sharedTool("tool-icon-${tool.name}"))
        }
        Column(Modifier.enterReveal(title, 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.headlineMedium)
            if (description.isNotBlank()) {
                Text(description, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** The standard card. Resizes smoothly when its options change. */
@Composable
internal fun RetroPanel(content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(
            Modifier.animateContentSize(Motion.smooth()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            content = content,
        )
    }
}

@Composable
internal fun JobProgress(label: String, cancel: (() -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    val reduced = LocalReducedMotion.current
    Surface(
        Modifier.fillMaxWidth().enterReveal(),
        shape = MaterialTheme.shapes.large,
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                WorkingGlyph(reduced)
                Text(label, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.titleMedium)
                cancel?.let { TextButton(it) { Text("Cancel") } }
            }
            if (!reduced) {
                LinearProgressIndicator(
                    Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                    color = colors.secondary,
                    trackColor = colors.secondaryContainer,
                )
            }
        }
    }
}

@Composable
private fun WorkingGlyph(reduced: Boolean) {
    val colors = MaterialTheme.colorScheme
    val sweep = if (reduced) 0.5f else {
        val transition = rememberInfiniteTransition(label = "working")
        transition.animateFloat(
            0.18f, 0.82f,
            infiniteRepeatable(tween(950, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "sweep",
        ).value
    }
    val line = colors.secondary
    Box(
        Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(colors.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Icon(ToolkitIcons.File, null, Modifier.size(24.dp), tint = colors.onSecondaryContainer)
        Canvas(Modifier.fillMaxSize()) {
            val y = size.height * sweep
            drawLine(line, Offset(size.width * 0.2f, y), Offset(size.width * 0.8f, y), 2.dp.toPx(), StrokeCap.Round)
        }
    }
}

@Composable
internal fun ToolMessage(message: String, error: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.fillMaxWidth().enterReveal(message).semantics { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.medium,
        color = if (error) colors.errorContainer else colors.tertiaryContainer,
        contentColor = if (error) colors.onErrorContainer else colors.onTertiaryContainer,
    ) {
        Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(if (error) ToolkitIcons.Alert else ToolkitIcons.Check, null, Modifier.size(20.dp))
            Text(message, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
internal fun CompletedExportHome() {
    LocalCompletedExportHome.current?.let { goHome ->
        FilledTonalButton(goHome, Modifier.fillMaxWidth().height(52.dp)) {
            Icon(ToolkitIcons.Check, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Done")
        }
    }
}

/** Animated check used when a result is ready. */
@Composable
internal fun SuccessBadge(size: Dp = 40.dp) {
    val colors = MaterialTheme.colorScheme
    val reduced = LocalReducedMotion.current
    val haptics = LocalHapticFeedback.current
    val scale = remember { Animatable(if (reduced) 1f else 0.3f) }
    val draw = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(Unit) {
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        launch { scale.animateTo(1f, Motion.bouncy()) }
        draw.animateTo(1f, tween(420, delayMillis = 140, easing = FastOutSlowInEasing))
    }
    val fill = colors.tertiary
    val mark = colors.onTertiary
    Canvas(Modifier.size(size).graphicsLayer { scaleX = scale.value; scaleY = scale.value }) {
        drawCircle(fill)
        val w = this.size.width
        val check = Path().apply {
            moveTo(w * 0.29f, w * 0.52f)
            lineTo(w * 0.44f, w * 0.66f)
            lineTo(w * 0.72f, w * 0.37f)
        }
        val measure = PathMeasure()
        measure.setPath(check, false)
        val partial = Path()
        measure.getSegment(0f, measure.length * draw.value, partial, true)
        drawPath(partial, mark, style = Stroke(w * 0.085f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/* ---------- File entry ---------- */

/** Home's empty state: the glowing hero card. Link import has its own screen in the catalog. */
@Composable
internal fun HomePdfPicker(
    onPick: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onLoad: (String) -> Unit,
    checking: Boolean = false,
) {
    HeroEmpty(onPick, checking)
}

/** Opens a PDF from an HTTPS link. Returns Home once the file is ready. */
@Composable
internal fun LinkImportScreen(load: (String) -> Unit, busy: Boolean, error: String?, loadedKey: Any?, done: () -> Unit) {
    var url by rememberSaveable { mutableStateOf("") }
    var invalid by rememberSaveable { mutableStateOf(false) }
    var submitted by rememberSaveable { mutableStateOf(false) }
    val startKey = remember { loadedKey }
    LaunchedEffect(loadedKey) {
        if (submitted && loadedKey != null && loadedKey != startKey) done()
    }
    val submit = {
        val link = url.trim()
        invalid = !link.startsWith("https://", ignoreCase = true) || link.length <= 8
        if (!invalid) {
            submitted = true
            load(link)
        }
    }
    val support = if (invalid) "Enter a link that starts with https://" else error
    ToolkitWorkspace {
        ToolHeading("Open PDF from link", "Paste a direct HTTPS link to a PDF file.", OpenFromLink)
        RetroPanel {
            OutlinedTextField(
                url, { url = it; invalid = false },
                Modifier.fillMaxWidth(),
                label = { Text("PDF link") },
                placeholder = { Text("https://example.com/file.pdf") },
                singleLine = true,
                enabled = !busy,
                isError = invalid || error != null,
                supportingText = if (support != null) { { Text(support) } } else null,
                shape = MaterialTheme.shapes.medium,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { submit() }),
            )
            Button(submit, Modifier.fillMaxWidth().height(52.dp), enabled = !busy && url.isNotBlank()) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Downloading…")
                } else Text("Open PDF")
            }
        }
    }
}
