package org.example.project.pdf

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import kotlinproject.shared.generated.resources.Res
import kotlinproject.shared.generated.resources.result_success
import org.jetbrains.compose.resources.painterResource
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
    val name = names[selected]
    Surface(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.tertiaryContainer, shape = MaterialTheme.shapes.medium) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(Res.drawable.result_success), null, Modifier.size(16.dp))
            Text(if (names.size == 1) "PDF ready" else "${names.size} PDFs ready")
        }
    }
    Text(if (names.size == 1) "Your document is ready" else "Your documents are ready",
        style = MaterialTheme.typography.titleLarge)
    if (names.size > 1) {
        Text("Output ${selected + 1} of ${names.size}", fontFamily = homeMono(),
            style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val start = (selected / 6) * 6
            if (start > 0) OutlinedButton({ selected = start - 1 }, enabled = enabled) { Text("Earlier files") }
            for (index in start until minOf(start + 6, names.size)) {
                FilterChip(selected == index, { selected = index }, enabled = enabled,
                    label = { Text("File ${index + 1}") })
            }
            if (start + 6 < names.size) OutlinedButton({ selected = start + 6 }, enabled = enabled) { Text("More files") }
        }
    }
    PdfFileCard(name, if (preview != null) "Tap to preview" else "PDF", preview?.invoke(selected, name), enabled)
    use?.let {
        OutlinedButton({ it(selected, name) }, Modifier.fillMaxWidth(), enabled = enabled) { Text("Use in another tool") }
    }
}
