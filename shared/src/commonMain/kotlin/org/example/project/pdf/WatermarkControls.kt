package org.example.project.pdf

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

@Composable
internal fun WatermarkControls(
    state: SplitScreenState,
    validation: SplitValidation,
    enabled: Boolean,
    preview: (OrganizedPage) -> PdfFilePreview?,
    onSelection: (SplitSelection) -> Unit,
) {
    val style = state.watermarkStyle
    val choosing = state.selectedRotation
    val expression = state.extractExpression.takeIf { choosing }
    fun change(updated: WatermarkStyle) = onSelection(SplitSelection.Watermark(expression, updated))

    OutlinedTextField(
        style.text, { change(style.copy(text = it.take(120))) },
        modifier = Modifier.fillMaxWidth(), label = { Text("Watermark text") },
        placeholder = { Text("e.g. CONFIDENTIAL") },
        enabled = enabled, singleLine = true, shape = MaterialTheme.shapes.medium,
    )
    WatermarkSample(style)
    SegmentedControl(WatermarkPosition.entries.map { it.name }, WatermarkPosition.entries.indexOf(style.position),
        { change(style.copy(position = WatermarkPosition.entries[it])) }, enabled)
    val size = style.fontSize ?: 24
    val opacity = style.opacityPercent ?: 55
    val angle = style.angleDegrees ?: 0
    SliderRow("Size", size.toFloat(), 8f..144f, "$size pt", enabled) {
        change(style.copy(size = it.roundToInt().toString()))
    }
    SliderRow("Opacity", opacity.toFloat(), 10f..100f, "$opacity%", enabled) {
        change(style.copy(opacity = it.roundToInt().toString()))
    }
    SliderRow("Angle", angle.toFloat(), -90f..90f, "$angle°", enabled) {
        // Snap to 15° steps near common angles so 0° and ±45° are easy to hit.
        val raw = it.roundToInt()
        val snapped = if (raw % 15 in -3..3) (raw / 15f).roundToInt() * 15 else raw
        change(style.copy(angle = snapped.toString()))
    }
    SegmentedControl(listOf("All pages", "Choose pages"), if (choosing) 1 else 0, { index ->
        onSelection(SplitSelection.Watermark(if (index == 1) state.extractExpression else null, style))
    }, enabled)
    if (choosing) {
        val chosen = expressionPages(state.pageCount, state.extractExpression)?.toSet().orEmpty()
        PageGrid(state.pageCount, chosen, { onSelection(SplitSelection.Watermark(pagesToExpression(it), style)) },
            enabled, preview)
    }
    if (validation is SplitValidation.Invalid && style.text.isNotEmpty()) {
        val message = validation.message(state.pageCount)
        Text(validation.row?.let { "Item ${it + 1}: $message" } ?: message,
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
    }
}

/** A live page preview: the watermark updates as the controls move. */
@Composable
private fun WatermarkSample(style: WatermarkStyle) {
    val alignment = when (style.position) {
        WatermarkPosition.Top -> Alignment.TopCenter
        WatermarkPosition.Center -> Alignment.Center
        WatermarkPosition.Bottom -> Alignment.BottomCenter
    }
    val angle by animateFloatAsState(-(style.angleDegrees ?: 0).toFloat(), Motion.emphasized(), label = "angle")
    val alpha by animateFloatAsState((style.opacityPercent ?: 55) / 100f, Motion.smooth(), label = "alpha")
    val shape = RoundedCornerShape(14.dp)
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(
            Modifier.widthIn(max = 220.dp).fillMaxWidth().aspectRatio(0.72f).clip(shape)
                .background(Color.White).border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
                .clipToBounds().padding(18.dp),
            contentAlignment = alignment,
        ) {
            Column(Modifier.align(Alignment.Center).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                listOf(1f, 0.9f, 0.95f, 0.7f, 1f, 0.85f, 0.6f).forEach { fraction ->
                    Box(Modifier.fillMaxWidth(fraction).height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFFE2E2DD)))
                }
            }
            Text(
                style.text.ifBlank { "Watermark" },
                Modifier.graphicsLayer {
                    rotationZ = angle
                    this.alpha = if (style.text.isBlank()) 0.25f else alpha
                },
                color = Color(0xFF6B6E76),
                fontSize = ((style.fontSize ?: 24) / 2.2f).coerceIn(7f, 44f).sp,
                textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
