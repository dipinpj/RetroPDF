package org.example.project.pdf

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

internal enum class CompressionPreset(val label: String, val quality: Int, val description: String) {
    Recommended("Recommended", 78, "A balance of image detail and file size."),
    High("High quality", 92, "Keeps more image detail."),
    Medium("Medium", 65, "Reduces image detail to save more space."),
    Lower("Lower quality", 42, "Prioritizes a smaller file. Images may look softer."),
    Lossless("Lossless", 100, "Optimizes the file without changing image quality."),
    Custom("Custom", 78, "Choose how much detail to keep in images."),
}

@Composable
internal fun CompressionOptions(
    selected: CompressionPreset,
    quality: Int,
    enabled: Boolean,
    onChange: (CompressionPreset, Int) -> Unit,
) {
    Text("Compression quality", style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CompressionPreset.entries.forEach { preset ->
            FilterChip(
                selected = preset == selected,
                onClick = { if (preset != selected) onChange(preset, preset.quality) },
                enabled = enabled,
                label = { Text(preset.label) },
            )
        }
    }
    Text(selected.description)
    if (selected == CompressionPreset.Custom) {
        Text("Image quality · $quality%")
        Slider(quality.toFloat(), { onChange(selected, it.roundToInt()) },
            enabled = enabled, valueRange = 35f..99f,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Image quality" })
    }
    if (quality < 100) Text("Preview the result to check that text in scans is still readable.")
}
