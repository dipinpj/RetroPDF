package org.example.project.pdf

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.max

/*
 * Home, built from the approved canvas "PDF Toolkit — Home redesign directions":
 * dark theme = Midnight (violet and ember light on ink), light theme = Paper (golden).
 * See docs/design/UI-SYSTEM.md.
 */

/** True inside Home's file slot, so the platform's file widgets render as the Home card. */
internal val LocalHomeHero = compositionLocalOf { false }

/** Opens a shell destination (a tool name, "link" or "tools") from inside Home. */
internal val LocalOpenDestination = compositionLocalOf<(String) -> Unit> { {} }

/** A file the person opened before. [key] is the platform handle used to reopen it. */
internal data class RecentPdf(val key: String, val name: String, val pages: Int?, val bytes: Long?, val openedAt: Long)

/* ---------- Palette for Home's hero card (fixed per theme, not from the colour scheme) ---------- */

private class HeroPalette(
    val base: List<Color>, val glowA: Color, val glowB: Color,
    val ink: Color, val muted: Color, val tag: Color,
    val pill: Color, val pillText: Color, val pillDot: Color, val pillIcon: Color,
    val glass: Color, val glassIcon: Color, val chip: Color, val chipText: Color, val chipDot: Color,
    val edge: Color, val shadow: Color,
)

private val MidnightHero = HeroPalette(
    base = listOf(Color(0xFF1E1C2A), Color(0xFF121216)),
    glowA = Color(0xFF7C6CFF).copy(alpha = 0.55f), glowB = Color(0xFFF2481B).copy(alpha = 0.55f),
    ink = Color.White, muted = Color.White.copy(alpha = 0.66f), tag = Color(0xFFFFB39A),
    pill = Color.White, pillText = Color(0xFF0B0B0D), pillDot = Color(0xFF0B0B0D), pillIcon = Color.White,
    glass = Color.White.copy(alpha = 0.12f), glassIcon = Color.White,
    chip = Color.White.copy(alpha = 0.12f), chipText = Color.White, chipDot = Color(0xFF3DDC97),
    edge = Color.White.copy(alpha = 0.12f), shadow = Color.Black,
)

private val GoldenHero = HeroPalette(
    base = listOf(Color(0xFFFFF4DE), Color(0xFFFBE7C2)),
    glowA = Color(0xFFF2BE5C).copy(alpha = 0.75f), glowB = Color(0xFFFFD696).copy(alpha = 0.9f),
    ink = Color(0xFF2A1C05), muted = Color(0xFF2A1C05).copy(alpha = 0.64f), tag = Color(0xFFA2570A),
    pill = Color(0xFF1A1206), pillText = Color(0xFFFFF6E4), pillDot = Color(0xFFE9A63A), pillIcon = Color(0xFF1A1206),
    glass = Color.White.copy(alpha = 0.55f), glassIcon = Color(0xFF2A1C05),
    chip = Color.White.copy(alpha = 0.6f), chipText = Color(0xFF2A1C05), chipDot = Color(0xFF1F8A4C),
    edge = Color.White.copy(alpha = 0.8f), shadow = Color(0xFFA06E14),
)

@Composable
private fun heroPalette(): HeroPalette = if (LocalDarkTheme.current) MidnightHero else GoldenHero

/** The hero card surface: base gradient, two soft corner lights, a lit top edge and a shadow. */
@Composable
private fun Modifier.heroSurface(palette: HeroPalette, shape: Shape): Modifier = this
    .shadow(20.dp, shape, clip = false, ambientColor = palette.shadow.copy(alpha = 0.25f),
        spotColor = palette.shadow.copy(alpha = 0.45f))
    .clip(shape)
    .drawBehind {
        val reach = max(size.width, size.height)
        drawRect(Brush.linearGradient(palette.base, start = Offset.Zero, end = Offset(size.width, size.height)))
        drawRect(Brush.radialGradient(listOf(palette.glowA, Color.Transparent), center = Offset(size.width, 0f), radius = reach * 0.95f))
        drawRect(Brush.radialGradient(listOf(palette.glowB, Color.Transparent), center = Offset(0f, size.height), radius = reach * 0.85f))
    }
    .border(1.dp, Brush.verticalGradient(listOf(palette.edge, Color.Transparent)), shape)

/* ---------- Typography helper ---------- */

/** Uppercase monospace micro-label for tags, units and status. */
@Composable
internal fun MonoLabel(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    dot: Color? = null,
    pulse: Boolean = false,
) {
    val reduced = LocalReducedMotion.current
    val glow = if (pulse && !reduced) rememberInfiniteTransition(label = "dot").animateFloat(
        0.35f, 1f, infiniteRepeatable(tween(1000, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "dot",
    ).value else 1f
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        dot?.let { Box(Modifier.size(6.dp).graphicsLayer { alpha = glow }.clip(CircleShape).background(it)) }
        Text(
            text.uppercase(),
            style = TextStyle(fontFamily = homeMono(), fontSize = 10.5.sp, lineHeight = 14.sp,
                letterSpacing = 1.3.sp, fontWeight = FontWeight.Medium),
            color = color,
        )
    }
}

/* ---------- Motion ---------- */

/** Scales down and tilts toward the touch point, then springs back. */
@Composable
internal fun Modifier.pressTilt(interaction: InteractionSource, pressedScale: Float = 0.97f, maxTilt: Float = 4f): Modifier {
    val reduced = LocalReducedMotion.current
    val pressed by interaction.collectIsPressedAsState()
    var tiltX by remember { mutableFloatStateOf(0f) }
    var tiltY by remember { mutableFloatStateOf(0f) }
    val scale by animateFloatAsState(if (pressed && !reduced) pressedScale else 1f, Motion.press(), label = "tilt-scale")
    val rotateX by animateFloatAsState(if (pressed && !reduced) tiltX else 0f, Motion.press(), label = "tilt-x")
    val rotateY by animateFloatAsState(if (pressed && !reduced) tiltY else 0f, Motion.press(), label = "tilt-y")
    return this
        .pointerInput(maxTilt) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val cx = size.width / 2f
                val cy = size.height / 2f
                if (cx > 0f && cy > 0f) {
                    tiltX = -((down.position.y - cy) / cy).coerceIn(-1f, 1f) * maxTilt
                    tiltY = ((down.position.x - cx) / cx).coerceIn(-1f, 1f) * maxTilt
                }
            }
        }
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            rotationX = rotateX
            rotationY = rotateY
            cameraDistance = 14f * density
        }
}

/* ---------- Home header pieces ---------- */

/** 40 dp round button for Home's header: raised white in light, lit ink in dark. */
@Composable
internal fun HomeRoundButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    val dark = LocalDarkTheme.current
    val interaction = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        modifier = Modifier.size(40.dp).pressScale(interaction, 0.9f)
            .shadow(if (dark) 6.dp else 4.dp, CircleShape, clip = false,
                spotColor = Color.Black.copy(alpha = if (dark) 0.5f else 0.12f))
            .semantics { contentDescription = label },
        shape = CircleShape,
        color = if (dark) Color(0xFF17171A) else Color.White,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = if (dark) BorderStroke(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.08f), Color.Transparent))) else null,
        interactionSource = interaction,
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(18.dp)) }
    }
}

/* ---------- Empty hero: "Open a PDF" ---------- */

@Composable
internal fun HeroEmpty(onPick: () -> Unit, checking: Boolean) {
    val palette = heroPalette()
    val haptics = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val shape = RoundedCornerShape(28.dp)
    Box(
        Modifier.fillMaxWidth().height(184.dp).enterReveal(offset = 16.dp).pressScale(interaction, 0.985f)
            .heroSurface(palette, shape)
            .clickable(interactionSource = interaction, indication = ripple(color = palette.ink), enabled = !checking,
                role = Role.Button) {
                haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                onPick()
            },
    ) {
        Column(Modifier.padding(start = 22.dp, top = 22.dp).width(190.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            MonoLabel("New document", color = palette.tag)
            Text("Open a PDF", style = MaterialTheme.typography.headlineSmall, color = palette.ink)
            Text("Up to 20 MB. Nothing is uploaded.", style = MaterialTheme.typography.bodyMedium, color = palette.muted)
        }
        Row(
            Modifier.align(Alignment.BottomStart).padding(start = 22.dp, bottom = 20.dp).height(44.dp)
                .shadow(8.dp, CircleShape, clip = false, spotColor = Color.Black.copy(alpha = 0.3f))
                .clip(CircleShape).background(palette.pill).padding(start = 18.dp, end = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(if (checking) "Opening…" else "Choose file", style = MaterialTheme.typography.labelLarge, color = palette.pillText)
            Box(Modifier.size(30.dp).clip(CircleShape).background(palette.pillDot), contentAlignment = Alignment.Center) {
                if (checking) CircularProgressIndicator(Modifier.size(14.dp), color = palette.pillIcon, strokeWidth = 2.dp)
                else Icon(ToolkitIcons.Plus, null, Modifier.size(15.dp), tint = palette.pillIcon)
            }
        }
        PageFan(Modifier.align(Alignment.TopEnd).padding(top = 26.dp).size(146.dp, 170.dp), palette, pressed || checking)
    }
}

/** Three sheets fanned like the canvas; they spread on arrival and lift when pressed. */
@Composable
private fun PageFan(modifier: Modifier, palette: HeroPalette, lifted: Boolean) {
    val reduced = LocalReducedMotion.current
    val spread = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(Unit) { spread.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = 200f)) }
    val lift by animateFloatAsState(if (lifted) 1f else 0f, Motion.emphasized(), label = "fan-lift")
    val shadow = palette.shadow.copy(alpha = 0.5f)
    Box(modifier) {
        // Back sheets.
        listOf(Triple(12.dp, 22.dp, -14f), Triple(52.dp, 12.dp, 9f)).forEachIndexed { index, (x, y, turn) ->
            Box(
                Modifier.offset(x = x, y = y).size(86.dp, 112.dp)
                    .graphicsLayer { rotationZ = turn * spread.value }
                    .shadow(10.dp, RoundedCornerShape(8.dp), clip = false, spotColor = shadow)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (index == 0) Color(0xFFE6E5E0) else Color(0xFFEFEEE9)),
            )
        }
        // Front sheet.
        Column(
            Modifier.offset(x = 30.dp, y = 6.dp).size(88.dp, 116.dp)
                .graphicsLayer {
                    translationY = -8.dp.toPx() * lift
                    rotationZ = -3f * lift
                }
                .shadow(16.dp, RoundedCornerShape(8.dp), clip = false, spotColor = shadow)
                .clip(RoundedCornerShape(8.dp)).background(Color.White).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.size(30.dp, 5.dp).clip(CircleShape).background(BrandRed))
            Box(Modifier.size(58.dp, 6.dp).clip(CircleShape).background(Color(0xFF1A1A1D)))
            Spacer(Modifier.height(2.dp))
            listOf(62.dp, 54.dp, 60.dp, 40.dp).forEach { w ->
                Box(Modifier.size(w, 3.dp).clip(CircleShape).background(Color(0xFFD9D8D3)))
            }
            Box(Modifier.padding(top = 2.dp).size(64.dp, 22.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xFFF1F0EC)))
        }
    }
}

/* ---------- File hero: preview, Ready, pages, size, protection ---------- */

@Composable
internal fun HeroDocument(
    name: String,
    details: String,
    preview: PdfFilePreview?,
    locked: Boolean,
    enabled: Boolean,
    change: (() -> Unit)?,
    remove: (() -> Unit)?,
    pages: Int? = null,
    bytes: Long? = null,
) {
    val palette = heroPalette()
    val haptics = LocalHapticFeedback.current
    val reduced = LocalReducedMotion.current
    val arrive = remember(name) { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(name) {
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        arrive.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = 240f))
    }
    val shape = RoundedCornerShape(28.dp)
    Row(
        Modifier.fillMaxWidth().enterReveal(name, 16.dp).heroSurface(palette, shape).padding(18.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        BookPreview(preview, locked, arrive.value, enabled, palette)
        Column(Modifier.weight(1f).heightIn(min = 136.dp), verticalArrangement = Arrangement.SpaceBetween) {
          Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.height(24.dp).clip(CircleShape).background(palette.chip).padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MonoLabel(if (locked) "Locked" else "Ready", color = palette.chipText,
                        dot = if (locked) Color(0xFFE59A1C) else palette.chipDot, pulse = true)
                }
                Spacer(Modifier.weight(1f))
                change?.let { action -> GlassButton(ToolkitIcons.Swap, "Replace PDF", palette, enabled, action) }
                Spacer(Modifier.width(6.dp))
                remove?.let { action -> GlassButton(ToolkitIcons.Close, "Close PDF", palette, enabled, action) }
            }
            Text(name, style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, lineHeight = 21.sp),
                color = palette.ink, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.graphicsLayer {
                    alpha = arrive.value.coerceIn(0f, 1f)
                    translationX = (1f - arrive.value) * 16.dp.toPx()
                })
          }
            Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                pages?.let { DetailRow("Pages", "$it", palette) }
                bytes?.let { DetailRow("Size", formatBytes(it), palette) }
                DetailRow("Protection", if (locked) "Password" else "None", palette)
                if (pages == null && bytes == null && details.isNotBlank() && details != "Tap to preview") {
                    Text(details, style = MaterialTheme.typography.bodySmall, color = palette.muted)
                }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String, palette: HeroPalette) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        MonoLabel(label, Modifier.weight(1f), color = palette.muted)
        Text(value, style = MaterialTheme.typography.labelLarge, color = palette.ink)
    }
}

@Composable
private fun GlassButton(icon: ImageVector, label: String, palette: HeroPalette, enabled: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick, enabled = enabled,
        modifier = Modifier.size(30.dp).pressScale(interaction, 0.88f).semantics { contentDescription = label },
        shape = CircleShape, color = palette.glass, contentColor = palette.glassIcon, interactionSource = interaction,
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(14.dp)) }
    }
}

/** The real first page with page edges behind it and an eye badge; tapping opens the preview. */
@Composable
private fun BookPreview(preview: PdfFilePreview?, locked: Boolean, arrive: Float, enabled: Boolean, palette: HeroPalette) {
    var image by remember(preview?.key) { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember(preview?.key) { mutableStateOf(false) }
    LaunchedEffect(preview?.key) {
        if (preview == null) return@LaunchedEffect
        // Rendering can briefly fail while the file is still being copied; try once more.
        repeat(2) { attempt ->
            val result = try {
                preview.thumbnail()
            } catch (failure: CancellationException) {
                throw failure
            } catch (_: Exception) {
                null
            }
            if (result != null) {
                image = result
                return@LaunchedEffect
            }
            if (attempt == 0) kotlinx.coroutines.delay(450)
        }
        failed = true
    }
    val haptics = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(5.dp)
    val canOpen = enabled && preview != null && !locked
    Box(
        Modifier.size(111.dp, 141.dp).graphicsLayer {
            translationY = (1f - arrive) * 28.dp.toPx()
            scaleX = 0.85f + 0.15f * arrive
            scaleY = 0.85f + 0.15f * arrive
            alpha = arrive.coerceIn(0f, 1f)
        },
    ) {
        Box(Modifier.offset(7.dp, 5.dp).size(104.dp, 136.dp).clip(shape).background(Color(0xFFD8D7D2)))
        Box(Modifier.offset(3.5.dp, 2.5.dp).size(104.dp, 136.dp).clip(shape).background(Color(0xFFE8E7E2)))
        Box(
            Modifier.size(104.dp, 136.dp).pressTilt(interaction, 0.95f, 8f)
                .shadow(18.dp, shape, clip = false, spotColor = palette.shadow.copy(alpha = 0.6f))
                .clip(shape).background(Color.White)
                .clickable(interactionSource = interaction, indication = ripple(), enabled = canOpen, role = Role.Button) {
                    haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                    preview?.open?.invoke()
                }
                .semantics { contentDescription = "Preview first page" },
        ) {
            Crossfade(image, label = "cover") { bitmap ->
                when {
                    bitmap != null -> Image(bitmap, null, Modifier.fillMaxSize(),
                        alignment = Alignment.TopCenter, contentScale = ContentScale.Crop)
                    locked -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(ToolkitIcons.Lock, "Password-protected", Modifier.size(24.dp), tint = Color(0xFF6A6964))
                    }
                    else -> PageSkeleton(animate = !failed)
                }
            }
        }
        if (canOpen) {
            Box(
                Modifier.align(Alignment.BottomEnd).size(30.dp)
                    .shadow(6.dp, CircleShape, clip = false).clip(CircleShape).background(palette.pill),
                contentAlignment = Alignment.Center,
            ) {
                Icon(ToolkitIcons.Eye, null, Modifier.size(15.dp), tint = palette.pillText)
            }
        }
    }
}

@Composable
private fun PageSkeleton(animate: Boolean) {
    val reduced = LocalReducedMotion.current
    val shimmer = if (!animate || reduced) 0.5f else rememberInfiniteTransition(label = "skeleton").animateFloat(
        -0.3f, 1.3f, infiniteRepeatable(tween(1300, easing = LinearEasing)), label = "shimmer",
    ).value
    Column(
        Modifier.fillMaxSize().drawWithContent {
            drawContent()
            if (animate && !reduced) {
                val x = size.width * shimmer
                drawRect(Brush.horizontalGradient(
                    listOf(Color.Transparent, Color.White.copy(alpha = 0.75f), Color.Transparent),
                    startX = x - size.width * 0.3f, endX = x + size.width * 0.3f,
                ))
            }
        }.padding(start = 11.dp, end = 10.dp, top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(Modifier.fillMaxWidth(0.6f).height(5.dp).clip(CircleShape).background(Color(0xFFDDDCD6)))
        listOf(1f, 0.85f, 0.95f, 0.7f, 0.9f, 0.5f).forEach { fraction ->
            Box(Modifier.fillMaxWidth(fraction).height(2.5.dp).clip(CircleShape).background(Color(0xFFEDECE7)))
        }
    }
}

/* ---------- Tools: raised squircle tiles ---------- */

internal data class HomeTool(val label: String, val tool: PdfTool)

internal val homeTools = listOf(
    HomeTool("Merge", PdfTool.Merge), HomeTool("Split", PdfTool.Split),
    HomeTool("Compress", PdfTool.Compress), HomeTool("Scan", PdfTool.Scan),
    HomeTool("Convert", PdfTool.Convert), HomeTool("Organize", PdfTool.Organize),
    HomeTool("Sign", PdfTool.Security), HomeTool("Protect", PdfTool.Protect),
)

internal val fileTools = listOf(
    HomeTool("Compress", PdfTool.Compress), HomeTool("Split", PdfTool.Split),
    HomeTool("Organize", PdfTool.Organize), HomeTool("To images", PdfTool.Export),
    HomeTool("Merge", PdfTool.Merge), HomeTool("Protect", PdfTool.Protect),
    HomeTool("Sign", PdfTool.Security), HomeTool("Stamp", PdfTool.Stamps),
)

/** Section title with a quiet trailing link. */
@Composable
internal fun HomeSectionHeader(title: String, link: String?, onLink: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp))
        link?.let {
            Text(it, Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onLink).padding(horizontal = 8.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun ToolTileGrid(tools: List<HomeTool>, open: (String) -> Unit, revealKey: Any = Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        tools.chunked(4).forEachIndexed { row, items ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items.forEachIndexed { column, item ->
                    HomeToolTile(item, Modifier.weight(1f)
                        .enterReveal(revealKey, 14.dp, delayMillis = 80 + (row * 4 + column) * 40)) { open(item.tool.name) }
                }
                repeat(4 - items.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun HomeToolTile(item: HomeTool, modifier: Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val dark = LocalDarkTheme.current
    val haptics = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val lift by animateDpAsState(if (pressed) 1.dp else 6.dp, Motion.press(), label = "tile-lift")
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier.clip(RoundedCornerShape(16.dp))
            .clickable(interactionSource = interaction, indication = null, role = Role.Button) {
                haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                onClick()
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.size(62.dp).pressScale(interaction, 0.9f)
                .shadow(lift, shape, clip = false,
                    ambientColor = Color.Black.copy(alpha = if (dark) 0.5f else 0.06f),
                    spotColor = Color.Black.copy(alpha = if (dark) 0.6f else 0.14f))
                .clip(shape)
                .background(if (dark) Brush.verticalGradient(listOf(Color(0xFF1E1E22), Color(0xFF151518)))
                    else Brush.verticalGradient(listOf(Color.White, Color.White)))
                .then(if (dark) Modifier.border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.08f), Color.Transparent)), shape)
                    else Modifier)
                .sharedTool("tool-icon-${item.tool.name}"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(item.tool.icon, null, Modifier.size(24.dp), tint = colors.onSurface)
        }
        Text(item.label, style = MaterialTheme.typography.labelMedium,
            color = if (dark) Color(0xFFC9C8C3) else Color(0xFF3A3A3C), maxLines = 1)
    }
}

/* ---------- Recent ---------- */

/** "2h", "1d", "3w": how long ago, for the Recent list. */
internal fun ageLabel(openedAt: Long, now: Long): String {
    val minutes = ((now - openedAt) / 60_000).coerceAtLeast(0)
    return when {
        minutes < 1 -> "now"
        minutes < 60 -> "${minutes}m"
        minutes < 60 * 24 -> "${minutes / 60}h"
        minutes < 60 * 24 * 7 -> "${minutes / (60 * 24)}d"
        else -> "${minutes / (60 * 24 * 7)}w"
    }
}

@Composable
internal fun RecentList(
    recents: List<RecentPdf>,
    preview: (RecentPdf) -> PdfFilePreview?,
    open: (RecentPdf) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val dark = LocalDarkTheme.current
    val now = remember(recents) { kotlin.time.Clock.System.now().toEpochMilliseconds() }
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier.fillMaxWidth()
            .shadow(if (dark) 10.dp else 8.dp, shape, clip = false,
                spotColor = Color.Black.copy(alpha = if (dark) 0.5f else 0.10f))
            .clip(shape)
            .background(if (dark) Color(0xFF141417) else Color.White)
            .then(if (dark) Modifier.border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.06f), Color.Transparent)), shape)
                else Modifier),
    ) {
        recents.forEachIndexed { index, file ->
            val haptics = LocalHapticFeedback.current
            Row(
                Modifier.fillMaxWidth()
                    .clickable(role = Role.Button) {
                        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                        open(file)
                    }
                    .padding(start = 12.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                PdfThumbnail(preview(file), modifier = Modifier.size(36.dp, 46.dp)
                    .shadow(3.dp, RoundedCornerShape(5.dp), clip = false), backdrop = Color(0xFFF1F0EC))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(file.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val meta = listOfNotNull(
                        file.pages?.let { "$it ${if (it == 1) "page" else "pages"}" },
                        file.bytes?.let { formatBytes(it) },
                    ).joinToString(" · ")
                    if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                MonoLabel(ageLabel(file.openedAt, now))
                Icon(ToolkitIcons.ChevronRight, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
            }
            if (index < recents.lastIndex) {
                HorizontalDivider(Modifier.padding(start = 62.dp),
                    color = if (dark) Color.White.copy(alpha = 0.06f) else Color.Black.copy(alpha = 0.07f))
            }
        }
    }
}

/* ---------- All tools: grouped list (used on the All tools screen) ---------- */

@Composable
internal fun ToolGroup(
    category: ToolCategory,
    tools: List<PdfTool>,
    extra: CatalogAction?,
    open: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val dark = LocalDarkTheme.current
    val shape = RoundedCornerShape(22.dp)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        MonoLabel(category.label, Modifier.padding(start = 4.dp))
        Column(
            Modifier.fillMaxWidth().cardShadow(shape, 6.dp, dark).clip(shape).background(colors.surface)
                .border(1.dp, colors.outlineVariant, shape),
        ) {
            tools.forEachIndexed { index, tool ->
                ToolListRow(tool.icon, tool.title, tool.description, "tool-icon-${tool.name}") { open(tool.name) }
                if (index < tools.lastIndex || extra != null) {
                    HorizontalDivider(Modifier.padding(start = 72.dp), color = colors.outlineVariant)
                }
            }
            extra?.let { action ->
                ToolListRow(action.icon, action.title, "Download a PDF by URL", "tool-icon-${action.destination}") {
                    open(action.destination)
                }
            }
        }
    }
}

@Composable
private fun ToolListRow(icon: ImageVector, title: String, description: String, sharedKey: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    Row(
        Modifier.fillMaxWidth()
            .clickable(role = Role.Button) {
                haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                onClick()
            }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        IconTile(icon, categoryTint(ToolCategory.Organize), 40.dp, Modifier.sharedTool(sharedKey))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(description, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(ToolkitIcons.ChevronRight, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
    }
}

/** Width used for Home's centred column on large screens. */
internal val HomeMaxWidth: Dp = 560.dp
