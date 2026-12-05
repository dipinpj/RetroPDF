package org.example.project.pdf

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.floor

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
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Surface(
        Modifier.fillMaxWidth(), color = if (incoming) colors.tertiaryContainer else colors.surface, shape = shape,
        border = BorderStroke(1.dp, colors.outlineVariant), shadowElevation = 1.dp,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 11.dp, end = 6.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val cell = Modifier.weight(1f)
            if (preview != null && !locked) {
                Surface(
                    onClick = preview.open, enabled = enabled, modifier = cell.semantics { role = Role.Button },
                    shape = shape, color = Color.Transparent,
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
                    if (changePainter != null) Icon(changePainter, null, Modifier.size(22.dp))
                    else FileActionIcon(delete = false)
                }
            }
            remove?.let { action ->
                IconButton(action, enabled = enabled, modifier = Modifier.semantics { contentDescription = "Remove PDF selection" }) {
                    FileActionIcon(delete = true)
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
        Modifier.padding(end = 6.dp).then(
            if (label == null) Modifier else Modifier.semantics { contentDescription = label },
        ),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PdfThumbnail(preview, locked)
        Column {
            eyebrow?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (details.isNotBlank()) Text(
                details,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = homeMono(),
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
    modifier: Modifier = Modifier.size(54.dp, 66.dp),
    animateReveal: Boolean = true,
    backdrop: Color = MaterialTheme.colorScheme.secondaryContainer,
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
    Box(
        modifier.clip(RoundedCornerShape(7.dp))
            .background(backdrop),
        contentAlignment = Alignment.Center,
    ) {
        val bitmap = image
        if (bitmap != null) {
            val reduced = LocalReducedMotion.current || !animateReveal
            val reveal = remember(preview?.key) { Animatable(if (reduced) 1f else 0f) }
            LaunchedEffect(reduced) {
                if (reduced) reveal.snapTo(1f)
                else reveal.animateTo(1f, keyframes {
                    durationMillis = 300
                    0.82f at 140
                    1.045f at 225
                })
            }
            Image(
                bitmap, null,
                Modifier.fillMaxSize().padding(3.dp).graphicsLayer {
                    val progress = reveal.value
                    alpha = progress.coerceIn(0f, 1f)
                    translationY = 7.dp.toPx() * (1f - progress)
                    rotationZ = -4f * (1f - progress)
                },
                contentScale = ContentScale.Fit,
            )
        } else if (locked) {
            Text("LOCK", style = MaterialTheme.typography.labelSmall)
        } else if (preview != null && !loading && !animateReveal) {
            Text("Preview unavailable", Modifier.padding(4.dp), style = MaterialTheme.typography.labelSmall,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        } else {
            PaperScan(loading)
        }
    }
}

@Composable
private fun PaperScan(loading: Boolean) {
    val reduced = LocalReducedMotion.current
    val sweep = remember { Animatable(0f) }
    LaunchedEffect(loading, reduced) {
        if (loading && !reduced) {
            while (true) {
                sweep.snapTo(0f)
                sweep.animateTo(1f, tween(870, easing = LinearEasing))
            }
        } else sweep.snapTo(0f)
    }
    val ink = MaterialTheme.colorScheme.onSecondaryContainer
    val coral = MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxSize()) {
        val step = floor(sweep.value * 9) / 9
        val y = size.height * if (loading && !reduced) 0.12f + step * 0.05f else 0.17f
        val x = size.width * 0.23f
        val page = Size(size.width * 0.54f, size.height * 0.65f)
        val radius = CornerRadius(3.dp.toPx())
        drawRoundRect(ink.copy(alpha = 0.22f), Offset(x + 2.dp.toPx(), y + 3.dp.toPx()), page, radius)
        drawRoundRect(Color.White, Offset(x, y), page, radius)
        drawRoundRect(ink, Offset(x, y), page, radius, style = Stroke(1.dp.toPx()))
        repeat(3) {
            val rowY = y + page.height * (0.28f + it * 0.17f)
            drawLine(ink.copy(alpha = 0.55f), Offset(x + page.width * 0.19f, rowY),
                Offset(x + page.width * (0.80f - it * 0.12f), rowY), 1.dp.toPx())
        }
        if (loading && !reduced) {
            val beam = size.height * (0.12f + step * 0.73f)
            drawLine(coral.copy(alpha = 0.22f), Offset(size.width * 0.08f, beam), Offset(size.width * 0.92f, beam), 5.dp.toPx())
            drawLine(coral, Offset(size.width * 0.08f, beam), Offset(size.width * 0.92f, beam), 1.5.dp.toPx())
        }
    }
}

@Composable
private fun FileActionIcon(delete: Boolean) {
    val ink = if (delete) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Canvas(Modifier.size(21.dp)) {
        val u = size.minDimension / 24f
        fun line(a: Int, b: Int, c: Int, d: Int) =
            drawLine(ink, Offset(a * u, b * u), Offset(c * u, d * u), 1.7f * u)
        if (delete) {
            line(4, 6, 20, 6)
            line(9, 3, 15, 3)
            line(6, 6, 8, 21)
            line(18, 6, 16, 21)
            line(8, 21, 16, 21)
            line(10, 10, 10, 17)
            line(14, 10, 14, 17)
        } else {
            line(4, 15, 15, 4)
            line(15, 4, 20, 9)
            line(20, 9, 9, 20)
            line(9, 20, 3, 21)
            line(3, 21, 4, 15)
            line(12, 7, 17, 12)
        }
    }
}
