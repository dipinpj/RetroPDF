package org.example.project.pdf

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

internal data class ExportSource(val name: String, val count: Int, val handle: String)
internal data class ExportResult(val name: String, val mime: String, val previewText: String, val previewImage: ImageBitmap?)
internal interface PdfExportPort {
    suspend fun open(handle: String, name: String): ExportSource?
    suspend fun collect(source: ExportSource, indices: List<Int>, options: ExportOptions): List<ExportPage>
    suspend fun stage(parts: List<ExportPart>, archive: Boolean)
    suspend fun save(destination: String, name: String, mime: String)
    fun preview(bytes: ByteArray): ImageBitmap?
    fun clear()
    fun close() = clear()
}

internal data class PdfExportState(
    val source: ExportSource? = null, val options: ExportOptions = ExportOptions(),
    val busy: String? = null, val error: String? = null, val result: ExportResult? = null,
    val table: List<List<String>> = emptyList(), val preview: String? = null, val saved: Boolean = false,
)

internal class PdfExportViewModel(
    private val port: PdfExportPort, private val onSaved: () -> Unit = {},
) : ViewModel() {
    val state = MutableStateFlow(PdfExportState())
    private var job: Job? = null

    fun open(handle: String, name: String = "") = launch("Opening PDF") {
        port.open(handle, name)?.let { source ->
            port.clear()
            state.value = PdfExportState(source = source, busy = state.value.busy, options = state.value.options.copy(pages = ""))
        }
    }
    fun edit(options: ExportOptions) {
        if (state.value.busy != null) return
        port.clear()
        state.value = state.value.copy(options = options, table = emptyList(), preview = null, result = null, error = null, saved = false)
    }
    fun create() = launch("Preparing export") { current ->
        val source = current.source ?: return@launch
        val options = current.options
        val indices = exportSelection(options.pages, source.count, options.format.table)
        val region = if (options.format.table) exportRegion(options.region) else emptyList()
        val pages = port.collect(source, indices, options)
        if (pages.map { it.number } != indices) throw PdfExportProblem("Some selected pages could not be exported.")
        if (options.raster && pages.any { it.image == null }) throw PdfExportProblem("Some selected pages could not be rendered.")
        if (!options.raster && !options.format.table && pages.all { it.text.isBlank() })
            throw PdfExportProblem("No selectable text found. Try an image export for scanned pages.")
        val incomplete = if (!options.raster && !options.format.table && pages.any { it.text.isBlank() })
            "Some pages have no selectable text." else null
        if (options.format.table) {
            val rows = inferExportTable(pages.single(), region)
            state.value = state.value.copy(table = rows, preview = "Review the inferred table before exporting.", result = null, saved = false)
        } else finish(current, pages, emptyList(), incomplete)
    }
    fun updateCell(row: Int, col: Int, value: String) {
        val current = state.value
        if (current.busy != null) return
        port.clear()
        state.value = current.copy(table = current.table.mapIndexed { index, cells ->
            if (index == row) cells.mapIndexed { column, text -> if (col == column) value.take(2000) else text } else cells
        }, result = null, saved = false)
    }
    fun confirmTable() = launch("Preparing table export") { current ->
        if (current.table.isNotEmpty()) finish(current, emptyList(), current.table, null)
    }
    private suspend fun finish(
        current: PdfExportState, pages: List<ExportPage>, table: List<List<String>>, note: String?,
    ) {
        val format = current.options.format
        val parts = buildPdfExport(current.options, pages, table)
        if (parts.sumOf { it.bytes.size.toLong() } > 32L * 1024 * 1024) throw PdfExportProblem("Export exceeds 32 MiB. Select fewer pages or lower the DPI.")
        val container = format in setOf(PdfExportFormat.Word, PdfExportFormat.Slides, PdfExportFormat.Excel)
        val zip = parts.size > 1 && !container
        val extension = if (zip) "zip" else format.extension
        val name = exportName(current.source?.name.orEmpty(), "to-${format.extension}").removeSuffix(".pdf") + ".$extension"
        val image = pages.firstOrNull()?.let { it.thumbnail ?: it.image }?.let(port::preview)
        val text = if (table.isNotEmpty()) "${table.size} rows × ${table.first().size} columns" else
            "${pages.size} ${if (pages.size == 1) "page" else "pages"}" +
                if (!current.options.raster) "\n\n" + pages.joinToString("\n\n") { it.text }.take(2500) else ""
        port.stage(parts, zip || container)
        state.value = state.value.copy(
            result = ExportResult(name, if (zip) "application/zip" else format.mime, text, image), preview = note, saved = false,
        )
    }
    fun save(destination: String) = launch("Saving export") { current ->
        val output = current.result ?: return@launch
        port.save(destination, output.name, output.mime)
        state.value = state.value.copy(saved = true)
        onSaved()
    }
    fun cancel() { job?.cancel() }
    private fun launch(label: String, block: suspend (PdfExportState) -> Unit) {
        val current = state.value
        if (current.busy != null) return
        job = viewModelScope.launch {
            state.value = current.copy(busy = label, error = null)
            try {
                block(current)
            } catch (error: CancellationException) {
                throw error
            } catch (error: PdfExportProblem) {
                state.value = state.value.copy(error = error.message)
            } catch (_: Exception) {
                state.value = state.value.copy(error = "Could not finish this export. Check the PDF and try again.")
            } finally {
                state.value = state.value.copy(busy = null)
            }
        }
    }
    override fun onCleared() { cancel(); port.close() }
}

@Composable
internal fun PdfExportScreen(
    model: PdfExportViewModel, choose: () -> Unit, save: (ExportResult) -> Unit, web: Boolean = false,
    webp: Boolean = true, sourcePreview: (ExportSource) -> PdfFilePreview?,
) {
    val state by model.state.collectAsState()
    val enabled = state.busy == null
    val options = state.options
    val goHome = LocalCompletedExportHome.current
    val reviewing = state.table.isNotEmpty() && state.result == null
    ToolkitWorkspace(bottomBar = {
        val result = state.result
        when {
            result != null && state.saved -> ToolActionBar(
                if (goHome != null) "Done" else "Saved", { goHome?.invoke() }, goHome != null, icon = ToolkitIcons.Check,
            )
            result != null -> ToolActionBar(if (web) "Download" else "Save", { save(result) }, enabled, busy = state.busy)
            reviewing -> ToolActionBar("Use this table", model::confirmTable, enabled, busy = state.busy)
            else -> ToolActionBar(
                if (options.format.table) "Find table" else "Convert to ${options.format.label}",
                model::create, enabled && state.source != null, busy = state.busy,
                onCancel = model::cancel.takeIf { state.busy != "Saving export" },
            )
        }
    }) {
        ToolHeading("Convert from PDF", "")
        val source = state.source
        if (source == null) ChooseFileCard("Choose a PDF to convert", "Choose PDF", choose, enabled)
        else PdfFileCard(source.name, "${source.count} pages", sourcePreview(source), enabled, change = choose)
        RetroPanel {
            Text("Convert to", style = MaterialTheme.typography.titleSmall)
            ChoiceChips(PdfExportFormat.entries.filter { webp || it != PdfExportFormat.Webp }, options.format, { it.label }, enabled) {
                model.edit(options.copy(format = it, visual = it == PdfExportFormat.Slides))
            }
            if (options.format in setOf(PdfExportFormat.Markdown, PdfExportFormat.Html, PdfExportFormat.Word, PdfExportFormat.Slides)) {
                SegmentedControl(listOf("Editable text", "Page images"), if (options.visual) 1 else 0,
                    { model.edit(options.copy(visual = it == 1)) }, enabled)
            }
            if (options.raster) {
                val resolutions = listOf(96, 144, 216, 288)
                SegmentedControl(resolutions.map { "$it dpi" }, resolutions.indexOf(options.dpi).coerceAtLeast(0),
                    { model.edit(options.copy(dpi = resolutions[it])) }, enabled)
            }
            if (options.format in setOf(PdfExportFormat.Jpg, PdfExportFormat.Webp)) {
                SliderRow("Image quality", options.quality.toFloat(), 30f..100f, "${options.quality}%", enabled) {
                    model.edit(options.copy(quality = it.toInt()))
                }
            }
            OutlinedTextField(options.pages, { model.edit(options.copy(pages = it.take(130))) },
                modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
                label = { Text(if (options.format.table) "Page with the table" else "Pages (blank for all, up to 30)") },
                placeholder = { Text(if (options.format.table) "1" else "1, 3-5") }, enabled = enabled, singleLine = true)
            if (options.format.table) {
                OutlinedTextField(options.region, { model.edit(options.copy(region = it.take(55))) },
                    modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
                    label = { Text("Table area % (left, top, right, bottom)") }, enabled = enabled, singleLine = true)
            }
        }
        state.error?.let { ToolMessage(it, error = true) }
        state.preview?.let { ToolMessage(it, error = false) }
        if (reviewing) {
            RetroPanel {
                var row by remember(state.table.size) { mutableIntStateOf(0) }
                val current = row.coerceAtMost(state.table.lastIndex)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Row ${current + 1} of ${state.table.size}", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    RoundIconButton(ToolkitIcons.Back, "Previous row", { if (current > 0) row = current - 1 })
                    Spacer(Modifier.width(8.dp))
                    RoundIconButton(ToolkitIcons.ChevronRight, "Next row", { if (current < state.table.lastIndex) row = current + 1 })
                }
                state.table[current].forEachIndexed { index, cell ->
                    OutlinedTextField(cell, { model.updateCell(current, index, it) }, enabled = enabled,
                        shape = MaterialTheme.shapes.medium,
                        label = { Text("Column ${index + 1}") }, modifier = Modifier.fillMaxWidth())
                }
            }
        }
        state.result?.let { output ->
            RetroPanel {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SuccessBadge(32.dp)
                    Text(output.name, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                }
                output.previewImage?.let {
                    Image(it, "First exported page", Modifier.heightIn(max = 300.dp).fillMaxWidth())
                }
                if (output.previewText.isNotBlank()) {
                    Text(output.previewText, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 8)
                }
                if (state.saved) ToolMessage(if (web) "Download started." else "Saved successfully.")
            }
        }
    }
}
