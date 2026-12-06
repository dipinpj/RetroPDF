package org.example.project.pdf

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.coroutines.cancellation.CancellationException

internal class PdfFilePreview(
    val key: Any,
    val thumbnail: suspend () -> ImageBitmap?,
    val open: () -> Unit,
)

@Composable
internal fun PdfFileCard(
    name: String,
    details: String,
    preview: PdfFilePreview?,
    enabled: Boolean = true,
    locked: Boolean = false,
    change: (() -> Unit)? = null,
    remove: (() -> Unit)? = null,
    eyebrow: String? = null,
    changePainter: androidx.compose.ui.graphics.painter.Painter? = null,
    incoming: Boolean = false,
    changeLabel: String? = null,
    pages: Int? = null,
    bytes: Long? = null,
) {
    if (LocalHomeHero.current) {
        // On Home the selected file becomes the hero card: preview, status, pages, size.
        HeroDocument(name, details, preview, locked, enabled, change, remove, pages, bytes)
        return
    }
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val canOpen = preview != null && !locked
    Surface(
        Modifier.fillMaxWidth().enterReveal(name),
        color = if (incoming) colors.tertiaryContainer else colors.surface,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val cell = Modifier.weight(1f)
            if (canOpen) {
                Surface(
                    onClick = preview!!.open, enabled = enabled,
                    modifier = cell.pressScale(interaction, 0.98f).semantics { role = Role.Button },
                    shape = MaterialTheme.shapes.medium, color = Color.Transparent, interactionSource = interaction,
                ) {
                    FileContents(name, details, preview, "Preview $name", eyebrow = eyebrow)
                }
            } else {
                Box(cell) { FileContents(name, details, null, null, locked, eyebrow) }
            }
            change?.let { action ->
                if (changeLabel != null) {
                    TextButton(action, enabled = enabled) { Text(changeLabel) }
                } else IconButton(action, enabled = enabled, modifier = Modifier.semantics { contentDescription = "Replace PDF" }) {
                    if (changePainter != null) Icon(changePainter, null, Modifier.size(20.dp))
                    else Icon(ToolkitIcons.Swap, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                }
            }
            remove?.let { action ->
                IconButton(action, enabled = enabled, modifier = Modifier.semantics { contentDescription = "Remove PDF selection" }) {
                    Icon(ToolkitIcons.Close, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun FileContents(
    name: String,
    details: String,
    preview: PdfFilePreview?,
    label: String?,
    locked: Boolean = false,
    eyebrow: String? = null,
) {
    Row(
        Modifier.padding(4.dp).then(if (label == null) Modifier else Modifier.semantics { contentDescription = label }),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PdfThumbnail(preview, locked)
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            eyebrow?.let {
                Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (details.isNotBlank()) Text(
                details,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun PdfThumbnail(
    preview: PdfFilePreview?,
    locked: Boolean = false,
    modifier: Modifier = Modifier.size(56.dp, 72.dp),
    animateReveal: Boolean = true,
    backdrop: Color = MaterialTheme.colorScheme.surfaceContainer,
) {
    var loading by remember(preview?.key) { mutableStateOf(preview != null) }
    var image by remember(preview?.key) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(preview?.key) {
        if (preview != null) {
            image = try {
                preview.thumbnail()
            } catch (failure: CancellationException) {
                throw failure
            } catch (_: Exception) {
                null
            }
            loading = false
        }
    }
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier.shadow(if (image != null) 3.dp else 0.dp, shape, clip = false).clip(shape).background(backdrop),
        contentAlignment = Alignment.Center,
    ) {
        val bitmap = image
        if (bitmap != null) {
            val reduced = LocalReducedMotion.current || !animateReveal
            val reveal = remember(preview?.key) { Animatable(if (reduced) 1f else 0f) }
            LaunchedEffect(reduced) {
                if (reduced) reveal.snapTo(1f) else reveal.animateTo(1f, Motion.emphasized())
            }
            Image(
                bitmap, null,
                Modifier.fillMaxSize().background(Color.White).graphicsLayer {
                    val progress = reveal.value
                    alpha = progress.coerceIn(0f, 1f)
                    val scale = 0.92f + 0.08f * progress
                    scaleX = scale
                    scaleY = scale
                },
                contentScale = ContentScale.Fit,
            )
        } else if (locked) {
            Icon(ToolkitIcons.Lock, "Password-protected", Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        } else if (preview != null && !loading && !animateReveal) {
            Text("No preview", Modifier.padding(4.dp), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        } else {
            PaperScan(loading)
        }
    }
}

/** A blank page with a soft scan line while the real thumbnail renders. */
@Composable
private fun PaperScan(loading: Boolean) {
    val reduced = LocalReducedMotion.current
    val sweep = if (loading && !reduced) {
        rememberInfiniteTransition(label = "scan").animateFloat(
            0f, 1f, infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "scan",
        ).value
    } else 0f
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val accent = MaterialTheme.colorScheme.secondary
    Canvas(Modifier.fillMaxSize()) {
        val x = size.width * 0.2f
        val y = size.height * 0.16f
        val page = Size(size.width * 0.6f, size.height * 0.68f)
        drawRoundRect(Color.White, Offset(x, y), page, CornerRadius(3.dp.toPx()))
        repeat(3) {
            val rowY = y + page.height * (0.28f + it * 0.18f)
            drawLine(ink.copy(alpha = 0.3f), Offset(x + page.width * 0.18f, rowY),
                Offset(x + page.width * (0.82f - it * 0.14f), rowY), 1.dp.toPx())
        }
        if (loading && !reduced) {
            val beam = y + page.height * sweep
            drawLine(accent.copy(alpha = 0.25f), Offset(size.width * 0.1f, beam), Offset(size.width * 0.9f, beam), 6.dp.toPx())
            drawLine(accent, Offset(size.width * 0.1f, beam), Offset(size.width * 0.9f, beam), 1.5.dp.toPx())
        }
    }
}
