package org.example.project.pdf

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

internal enum class OptimizationAction(val label: String) {
    Inspect("Inspect PDF"), Compact("Remove unused objects"), Metadata("Remove metadata"),
    Downsample("Downsample images"), GrayImages("Grayscale images"), GrayPages("Grayscale whole pages"),
    Linearize("Fast web viewing"), Repair("Repair PDF"),
}

@ConsistentCopyVisibility
data class OptimizationOptions internal constructor(
    internal val action: OptimizationAction = OptimizationAction.Inspect,
    val ranges: String = "",
    val edge: Int = 1200,
    val info: Boolean = true,
    val xmp: Boolean = true,
)

internal data class OptimizationReport(val original: Long, val result: Long?, val notes: List<String>)

internal fun optimizationOptionsValid(options: OptimizationOptions) =
    (options.action != OptimizationAction.Metadata || options.info || options.xmp) &&
        (options.action != OptimizationAction.Downsample || options.edge in listOf(800, 1200, 1600))

internal val OptimizationAction.scoped: Boolean get() = this in listOf(
    OptimizationAction.Inspect, OptimizationAction.Downsample, OptimizationAction.GrayImages, OptimizationAction.GrayPages,
)

internal fun inventoryLine(page: Int, width: Double, height: Double, rotation: Int,
                           fonts: Collection<String>, images: Collection<String>): String {
    fun points(value: Double) = if (value.isFinite() && value in 0.0..1_000_000.0)
        ((value * 10).roundToInt() / 10.0).toString() else "?"
    return "Page $page · ${points(width)} × ${points(height)} pt · $rotation°\n" +
        "Fonts: ${fonts.take(24).joinToString().ifBlank { "None listed" }}\n" +
        "Images: ${images.size}${images.take(16).joinToString(prefix = if (images.isEmpty()) "" else " · ")}"
}

internal fun safeInventoryName(name: String) = name.take(80).filter { it >= ' ' && it !in "\u007f\u202a\u202b\u202c\u202d\u202e\u2066\u2067\u2068\u2069" }

@Composable
internal fun OptimizationControls(options: OptimizationOptions, browser: Boolean, enabled: Boolean,
                                  validation: SplitValidation, count: Int, repairOnly: Boolean, update: (OptimizationOptions) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val action = options.action
    if (repairOnly) Text("This PDF needs repair before other tools can use it.")
    else OutlinedButton({ expanded = !expanded }, enabled = enabled) { Text(action.label + if (expanded) " ▴" else " ▾") }
    if (expanded) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OptimizationAction.entries.forEach { item ->
            FilterChip(action == item, {
                expanded = false
                update(options.copy(action = item))
            }, enabled = enabled, label = { Text(item.label) })
        }
    }
    if (action == OptimizationAction.Metadata) {
        Row {
            FilterChip(options.info, { update(options.copy(info = !options.info)) }, label = { Text("Document info") }, enabled = enabled)
            Spacer(Modifier.width(8.dp))
            FilterChip(options.xmp, { update(options.copy(xmp = !options.xmp)) }, label = { Text("Document XMP") }, enabled = enabled)
        }
    }
    if (action == OptimizationAction.Downsample) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(800 to "Small", 1200 to "Balanced", 1600 to "High detail").forEach { (edge, label) ->
                FilterChip(options.edge == edge, { update(options.copy(edge = edge)) }, label = { Text("$label · $edge px") }, enabled = enabled)
            }
        }
    }
    if (action.scoped) {
        OutlinedTextField(options.ranges, { update(options.copy(ranges = it.take(20_000))) }, Modifier.fillMaxWidth(),
            label = { Text("Pages and ranges") }, supportingText = { Text("Leave blank for all $count pages. Example: 1–3, 5.") },
            enabled = enabled, singleLine = true)
    }
    Text(when (action) {
        OptimizationAction.Inspect -> "Lists visible page sizes and declared font and image resources, including nested forms."
        OptimizationAction.Compact -> "Rewrites reachable objects. PDF attachments and interactive forms are retained where supported."
        OptimizationAction.Metadata -> "Removes the selected document-level stores. Page content, embedded files, and nested metadata may still contain information."
        OptimizationAction.Downsample, OptimizationAction.GrayImages -> "Updates supported opaque RGB or gray images. Shared images on unselected pages and unsupported images are left intact."
        OptimizationAction.GrayPages -> "Turns up to 30 selected pages into grayscale images. Their text, forms, and links become pixels or are removed."
        OptimizationAction.Linearize -> if (browser) "Reorders PDF data for progressive loading on servers that support byte ranges. File size may increase."
            else "Fast web viewing is available in the web app."
        OptimizationAction.Repair -> "Rebuilds the PDF if its pages can be recovered. Some damaged content may still be missing. Review the result."
    })
    if (action != OptimizationAction.Inspect) Text("Rewriting can invalidate digital signatures.")
    if (validation is SplitValidation.Invalid) Text(validation.message(count), color = MaterialTheme.colorScheme.error)
}

@Composable
internal fun OptimizationResults(report: OptimizationReport) {
    var index by remember(report) { mutableIntStateOf(0) }
    RetroPanel {
        Text(if (report.result == null) "Inspection report" else "Optimization report", style = MaterialTheme.typography.titleLarge)
        Text(report.result?.let { "Original ${report.original} bytes · Output $it bytes" } ?: "Source ${report.original} bytes")
        if (report.result == null && report.notes.isNotEmpty()) {
            Text(report.notes[index])
            if (report.notes.size > 1) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton({ index-- }, enabled = index > 0) { Text("Previous report page") }
                    TextButton({ index++ }, enabled = index < report.notes.lastIndex) { Text("Next report page") }
                }
                Text("Result ${index + 1} of ${report.notes.size}")
            }
        } else report.notes.forEach { Text(it) }
    }
}
