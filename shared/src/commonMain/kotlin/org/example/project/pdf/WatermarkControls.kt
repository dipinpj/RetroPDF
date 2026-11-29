package org.example.project.pdf

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WatermarkControls(
    state: SplitScreenState,
    validation: SplitValidation,
    enabled: Boolean,
    onSelection: (SplitSelection) -> Unit,
) {
    val style = state.watermarkStyle
    val expression = state.extractExpression.takeIf { state.selectedRotation }
    fun change(updated: WatermarkStyle) = onSelection(SplitSelection.Watermark(expression, updated))
    OutlinedTextField(
        style.text, { change(style.copy(text = it)) },
        modifier = Modifier.fillMaxWidth(), label = { Text("Watermark text") },
        enabled = enabled, singleLine = true, supportingText = { Text("${style.text.length}/120 characters") },
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (position in WatermarkPosition.entries) {
            FilterChip(
                selected = style.position == position, onClick = { change(style.copy(position = position)) },
                enabled = enabled, label = { Text(position.name) },
            )
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(style.size, { change(style.copy(size = it)) }, Modifier.width(120.dp),
            label = { Text("Size (pt)") }, singleLine = true, enabled = enabled, isError = style.fontSize == null)
        OutlinedTextField(style.opacity, { change(style.copy(opacity = it)) }, Modifier.width(120.dp),
            label = { Text("Opacity (%)") }, singleLine = true, enabled = enabled, isError = style.opacityPercent == null)
        OutlinedTextField(style.angle, { change(style.copy(angle = it)) }, Modifier.width(120.dp),
            label = { Text("Angle (°)") }, singleLine = true, enabled = enabled, isError = style.angleDegrees == null)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(!state.selectedRotation, {
            onSelection(SplitSelection.Watermark(null, style))
        }, enabled = enabled, label = { Text("All pages") })
        FilterChip(state.selectedRotation, {
            onSelection(SplitSelection.Watermark(state.extractExpression, style))
        }, enabled = enabled, label = { Text("Selected pages") })
    }
    if (state.selectedRotation) {
        OutlinedTextField(
            state.extractExpression, { onSelection(SplitSelection.Watermark(it, style)) },
            modifier = Modifier.fillMaxWidth(), label = { Text("Pages and ranges") },
            placeholder = { Text("e.g. 1, 3–5") }, enabled = enabled, singleLine = true,
        )
    }
    if (validation is SplitValidation.Invalid && style.text.isNotEmpty()) {
        val message = validation.message(state.pageCount)
        Text(validation.row?.let { "Item ${it + 1}. $message" } ?: message, color = MaterialTheme.colorScheme.error)
    }
    if (style.text.isNotBlank()) {
        Text("Representative preview", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WatermarkSample(style, Color.White, Color(0xffd4d4d4), Modifier.weight(1f))
            WatermarkSample(style, Color(0xff262626), Color(0xff555555), Modifier.weight(1f))
        }
    }
}

@Composable
private fun WatermarkSample(style: WatermarkStyle, background: Color, line: Color, modifier: Modifier) {
    val alignment = when (style.position) {
        WatermarkPosition.Top -> Alignment.TopCenter
        WatermarkPosition.Center -> Alignment.Center
        WatermarkPosition.Bottom -> Alignment.BottomCenter
    }
    Box(
        modifier.height(112.dp).clipToBounds().background(background).padding(8.dp),
        contentAlignment = alignment,
    ) {
        Column(Modifier.align(Alignment.Center), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            repeat(4) { Box(Modifier.fillMaxWidth(0.78f).height(2.dp).background(line)) }
        }
        Text(
            style.text, Modifier.rotate(-(style.angleDegrees ?: 0).toFloat()),
            color = Color(0xff808080).copy(alpha = (style.opacityPercent ?: 55) / 100f),
            fontSize = ((style.fontSize ?: 24) / 2f).coerceIn(8f, 40f).sp,
            textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}
