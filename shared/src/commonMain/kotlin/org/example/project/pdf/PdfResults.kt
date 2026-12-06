package org.example.project.pdf

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.time.Clock

/** The file open on Home. [pages] and [bytes] fill in once the platform has inspected it. */
internal data class WorkspacePdf(
    val id: Int,
    val name: String,
    val handle: String,
    val pages: Int? = null,
    val bytes: Long? = null,
)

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
    Column(
        Modifier.fillMaxWidth().enterReveal(names, 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SuccessBadge(36.dp)
            Text(
                if (names.size == 1) "Your PDF is ready" else "${names.size} PDFs are ready",
                style = MaterialTheme.typography.titleLarge,
            )
        }
        if (names.size > 1) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(end = 8.dp)) {
                itemsIndexed(names) { index, _ ->
                    OptionPill("File ${index + 1}", selected == index, { selected = index }, enabled = enabled)
                }
            }
        }
        PdfFileCard(name, if (preview != null) "Tap to preview" else "PDF", preview?.invoke(selected, name), enabled)
        use?.let {
            OutlinedButton({ it(selected, name) }, Modifier.fillMaxWidth().height(52.dp), enabled = enabled) {
                Text("Continue with another tool")
                Spacer(Modifier.width(8.dp))
                Icon(ToolkitIcons.ArrowRight, null, Modifier.size(18.dp))
            }
        }
    }
}
