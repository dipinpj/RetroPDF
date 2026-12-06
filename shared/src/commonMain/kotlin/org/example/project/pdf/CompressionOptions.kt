package org.example.project.pdf

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

internal enum class CompressionPreset(val label: String, val quality: Int, val description: String) {
    Recommended("Recommended", 78, "Good balance of size and quality"),
    High("High quality", 92, "Keeps more image detail"),
    Medium("Smaller", 65, "Softer images, smaller file"),
    Lower("Smallest", 42, "Best for email and uploads"),
    Lossless("Lossless", 100, "Never changes image quality"),
    Custom("Custom", 78, "Choose the image quality"),
}

@Composable
internal fun CompressionOptions(
    selected: CompressionPreset,
    quality: Int,
    enabled: Boolean,
    onChange: (CompressionPreset, Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CompressionPreset.entries.forEach { preset ->
            PresetRow(preset, preset == selected, enabled) {
                if (preset != selected) onChange(preset, preset.quality)
            }
        }
        AnimatedVisibility(
            selected == CompressionPreset.Custom,
            enter = expandVertically(Motion.smooth()) + fadeIn(),
            exit = shrinkVertically(Motion.smooth()) + fadeOut(),
        ) {
            Column(Modifier.padding(top = 8.dp)) {
                SliderRow("Image quality", quality.toFloat(), 35f..99f, "$quality%", enabled) {
                    onChange(selected, it.roundToInt())
                }
            }
        }
    }
}

@Composable
private fun PresetRow(preset: CompressionPreset, active: Boolean, enabled: Boolean, choose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val container by animateColorAsState(if (active) colors.secondaryContainer else colors.surface, label = "preset")
    val edge by animateColorAsState(if (active) colors.secondary else colors.outlineVariant, label = "preset-edge")
    val interaction = remember { MutableInteractionSource() }
    Surface(
        onClick = choose, enabled = enabled,
        modifier = Modifier.fillMaxWidth().pressScale(interaction, 0.98f)
            .semantics { role = Role.RadioButton; this.selected = active },
        shape = MaterialTheme.shapes.medium, color = container,
        border = BorderStroke(if (active) 1.5.dp else 1.dp, edge), interactionSource = interaction,
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(preset.label, style = MaterialTheme.typography.titleSmall)
                Text(preset.description, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            AnimatedVisibility(active, enter = fadeIn(), exit = fadeOut()) {
                Icon(ToolkitIcons.Check, null, Modifier.size(20.dp), tint = colors.secondary)
            }
        }
    }
}
