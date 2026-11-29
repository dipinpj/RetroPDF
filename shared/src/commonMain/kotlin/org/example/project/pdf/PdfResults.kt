package org.example.project.pdf

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import kotlin.time.Clock

internal data class WorkspacePdf(val id: Int, val name: String, val handle: String)

internal fun exportName(source: String, action: String): String {
    val now = Clock.System.now().toString()
    val date = now.take(10).replace("-", "")
    val time = now.substring(11, 19).replace(":", "")
    val stem = source.replace(Regex("\\.[^.]+$"), "")
        .replace(Regex("-[0-9]{8}-[0-9]{6}Z(?:-[0-9]{2})?$"), "")
        .replace(Regex("[\\p{Cc}\\p{Cf}\\\\/:*?\"<>|]"), "-")
        .trim(' ', '.', '-').take(100).ifBlank { "document" }
    return "$stem-$action-$date-${time}Z.pdf"
}

internal fun resultNames(source: String, action: String, count: Int): List<String> {
    if (count == 0) return emptyList()
    val single = exportName(source, action)
    return if (count == 1) listOf(single) else List(count) {
        "${single.removeSuffix(".pdf")}-${(it + 1).toString().padStart(2, '0')}.pdf"
    }
}

internal fun resultArchiveName(names: List<String>): String =
    names.first().removeSuffix(".pdf").removeSuffix("-01") + ".zip"

internal val LocalContinueAtHome = compositionLocalOf<() -> Unit> { {} }

@Composable
internal fun PdfResultActions(
    names: List<String>,
    enabled: Boolean,
    preview: ((Int, String) -> PdfFilePreview?)?,
    use: ((Int, String) -> Unit)?,
) {
    if (names.isEmpty() || preview == null && use == null) return
    var selected by remember(names) { mutableIntStateOf(0) }
    if (names.size > 1) {
        Text("Output ${selected + 1} of ${names.size}")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton({ selected-- }, enabled = enabled && selected > 0) { Text("Previous file") }
            TextButton({ selected++ }, enabled = enabled && selected < names.lastIndex) { Text("Next file") }
        }
    }
    val name = names[selected]
    PdfFileCard(name, if (preview != null) "Tap to preview" else "PDF", preview?.invoke(selected, name), enabled)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        use?.let { OutlinedButton({ it(selected, names[selected]) }, enabled = enabled) { Text("Use in another tool") } }
    }
}
