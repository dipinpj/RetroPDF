package org.example.project.pdf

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
internal fun Modifier.enterReveal(key: Any? = Unit, offset: Dp = 12.dp): Modifier {
    val reduced = LocalReducedMotion.current
    val progress = remember(key) { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(key) { progress.animateTo(1f, Motion.emphasized()) }
    return graphicsLayer {
        alpha = progress.value.coerceIn(0f, 1f)
        translationY = (1f - progress.value) * offset.toPx()
    }
}

/* ---------- Building blocks ---------- */

@Composable
internal fun IconTile(icon: ImageVector, tint: CategoryTint, size: Dp = 42.dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).clip(RoundedCornerShape(size * 0.3f)).background(tint.container),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(size * 0.5f), tint = tint.content)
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
internal fun ToolTopBar(onBack: () -> Unit, title: String? = null, trailing: @Composable RowScope.() -> Unit = {}) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Row(
            Modifier.widthIn(max = 1160.dp).fillMaxWidth().height(64.dp).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RoundIconButton(ToolkitIcons.Back, "Back", onBack)
            if (title != null) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            } else Spacer(Modifier.weight(1f))
            trailing()
        }
    }
}

@Composable
internal fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text, modifier.padding(top = 8.dp, bottom = 2.dp, start = 4.dp),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
internal fun ToolTile(tool: PdfTool, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    Surface(
        onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
            onClick()
        },
        modifier = modifier.pressScale(interaction),
        shape = MaterialTheme.shapes.large,
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
        interactionSource = interaction,
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(min = 128.dp).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            IconTile(tool.icon, categoryTint(tool.category), 42.dp, Modifier.sharedTool("tool-icon-${tool.name}"))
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
    Surface(
        onClick = onClick, modifier = modifier.pressScale(interaction), shape = MaterialTheme.shapes.large,
        color = colors.surface, border = BorderStroke(1.dp, colors.outlineVariant), interactionSource = interaction,
    ) {
        Column(Modifier.fillMaxWidth().heightIn(min = 128.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            IconTile(action.icon, categoryTint(action.category), 42.dp, Modifier.sharedTool("tool-icon-${action.destination}"))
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
    Surface(
        onClick = onClick, modifier = modifier.fillMaxWidth().pressScale(interaction, 0.98f),
        shape = MaterialTheme.shapes.medium, color = colors.surface, interactionSource = interaction,
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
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
internal fun SearchField(query: String, onQuery: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier.fillMaxWidth().height(54.dp), shape = CircleShape, color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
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
                    Modifier.fillMaxWidth().semantics { contentDescription = placeholder },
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
internal fun ToolkitWorkspace(content: @Composable ColumnScope.() -> Unit) {
    Box(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 48.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier.widthIn(max = 720.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            content = content,
        )
    }
}

@Composable
internal fun ToolHeading(title: String, description: String, action: CatalogAction? = null) {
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

/**
 * Home's empty state. [onLoad] is kept for platform callers; link import now has its
 * own screen in the catalog.
 */
@Composable
internal fun HomePdfPicker(
    onPick: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onLoad: (String) -> Unit,
    checking: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val reduced = LocalReducedMotion.current
    val interaction = remember { MutableInteractionSource() }
    val dash = colors.outline.copy(alpha = 0.45f)
    val bob = if (reduced) 0f else {
        rememberInfiniteTransition(label = "bob").animateFloat(
            -3f, 3f, infiniteRepeatable(tween(1600, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "bob",
        ).value
    }
    Surface(
        onClick = onPick,
        enabled = !checking,
        modifier = Modifier.fillMaxWidth().pressScale(interaction, 0.985f).drawWithContent {
            drawContent()
            val inset = 1.dp.toPx()
            drawRoundRect(
                dash, topLeft = Offset(inset, inset), size = Size(size.width - inset * 2, size.height - inset * 2),
                cornerRadius = CornerRadius(24.dp.toPx()),
                style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))),
            )
        },
        shape = MaterialTheme.shapes.large,
        color = colors.surfaceContainerLow,
        interactionSource = interaction,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                Modifier.size(64.dp).graphicsLayer { translationY = bob * density }
                    .clip(CircleShape).background(colors.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(ToolkitIcons.Upload, null, Modifier.size(28.dp), tint = colors.onSecondaryContainer)
            }
            Text("Open a PDF", style = MaterialTheme.typography.headlineSmall)
            Text(
                "It stays on your device.",
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(2.dp))
            Button(onPick, Modifier.heightIn(min = 52.dp).widthIn(min = 200.dp), enabled = !checking) {
                if (checking) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = colors.onPrimary, strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Opening…")
                } else {
                    Icon(ToolkitIcons.File, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Choose file")
                }
            }
        }
    }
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
