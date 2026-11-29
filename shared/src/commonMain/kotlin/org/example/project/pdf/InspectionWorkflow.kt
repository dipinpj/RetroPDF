package org.example.project.pdf

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

internal data class InspectionResult(val name: String, val mime: String, val sample: ImageBitmap? = null)
internal data class ComparisonPreview(val row: Int, val before: ImageBitmap?, val after: ImageBitmap?, val overlay: ImageBitmap?)

internal interface InspectionPort {
    suspend fun open(side: Int, handle: String, name: String, workspace: Boolean): InspectSource?
    suspend fun inventory(source: InspectSource, mode: InspectionMode, pages: List<Int>): InspectionInventory
    suspend fun asset(source: InspectSource, mode: InspectionMode, pages: List<Int>, keys: List<String>, jpeg: Boolean): List<ExportPart>
    suspend fun text(source: InspectSource, pages: List<Int>): Map<Int, String>
    suspend fun raster(source: InspectSource, page: Int, edge: Int = INSPECTION_EDGE): ComparisonRaster
    suspend fun thumbnail(raster: ScanRaster): ImageBitmap?
    fun picture(bytes: ByteArray): ImageBitmap?
    suspend fun stage(parts: List<ExportPart>, archive: Boolean)
    suspend fun save(destination: String, result: InspectionResult)
    fun clear()
    fun close() = clear()
}

internal data class InspectionState(
    val before: InspectSource? = null, val after: InspectSource? = null, val mode: InspectionMode = InspectionMode.Images,
    val range: String = "", val catalog: InspectionInventory? = null, val selected: Set<String> = emptySet(),
    val compare: ComparisonSettings = ComparisonSettings(), val report: ComparisonReport? = null,
    val detail: ComparisonPreview? = null, val jpeg: Boolean = false, val reportType: ReportType = ReportType.Json,
    val busy: String? = null, val error: String? = null, val result: InspectionResult? = null, val saved: Boolean = false,
)

internal class InspectionViewModel(private val port: InspectionPort, private val onSaved: () -> Unit = {}) : ViewModel() {
    val state = MutableStateFlow(InspectionState())
    private var task: Job? = null

    fun open(side: Int, handle: String, name: String = "", workspace: Boolean = false) = job("Opening PDF") {
        port.open(side, handle, name, workspace)?.let { document ->
            port.clear()
            val current = state.value
            state.value = if (side == 0) current.copy(before = document, range = "", compare = current.compare.copy(beforePages = ""),
                catalog = null, selected = emptySet(), report = null, detail = null, result = null, saved = false)
            else current.copy(after = document, compare = current.compare.copy(afterPages = ""), report = null, detail = null, result = null, saved = false)
        }
    }

    private fun edit(revise: (InspectionState) -> InspectionState) {
        if (state.value.busy != null) return
        port.clear()
        state.value = revise(state.value).copy(result = null, saved = false, error = null)
    }

    fun changeMode(mode: InspectionMode) = edit {
        it.copy(mode = mode, catalog = null, selected = emptySet(), report = null, detail = null)
    }
    fun range(value: String) = edit { it.copy(range = value.take(120), catalog = null, selected = emptySet()) }
    fun settings(value: ComparisonSettings) = edit { it.copy(compare = value, report = null, detail = null) }
    fun format(type: ReportType) = edit { it.copy(reportType = type) }
    fun imageFormat(jpg: Boolean) = edit { it.copy(jpeg = jpg) }
    fun select(key: String) = edit {
        it.copy(selected = if (key in it.selected) it.selected - key else it.selected + key)
    }

    fun inspect() = job("Inspecting PDF") { current ->
        val source = current.before ?: return@job
        val pages = inventoryPages(source, current.range)
        val found = port.inventory(source, current.mode, pages)
        val notice = listOfNotNull(found.notice,
            "Only the first $COMPARE_PAGES pages were inspected. Enter a range to inspect other pages."
                .takeIf { current.range.isBlank() && source.count > COMPARE_PAGES && current.mode != InspectionMode.Attachments },
        ).joinToString(" ").ifBlank { null }
        port.clear()
        state.value = state.value.copy(catalog = found.copy(notice = notice), selected = emptySet(), result = null, saved = false)
    }

    private fun inventoryPages(source: InspectSource, range: String) =
        if (range.isBlank()) (1..minOf(source.count, COMPARE_PAGES)).toList() else comparePageSelection(range, source.count)

    fun assets() = job("Extracting files") { current ->
        val source = current.before ?: return@job
        val chosen = current.catalog?.assets.orEmpty().filter { it.supported && it.key in current.selected }
        val keys = chosen.map { it.key }
        if (keys.isEmpty()) throw InspectionProblem("Select at least one supported item.")
        if (keys.size > 20) throw InspectionProblem("Select up to 20 files per export.")
        val parts = port.asset(source, current.mode, inventoryPages(source, current.range), keys, current.jpeg)
        if (parts.isEmpty() || parts.size != keys.size) throw InspectionProblem("One or more selected files could not be extracted.")
        val image = current.mode == InspectionMode.Images
        val used = mutableSetOf<String>()
        val named = parts.mapIndexed { i, item ->
            val label = if (image) item.path else chosen[i].name
            item.copy(path = safeAttachmentName(label, i + 1, used))
        }
        val archive = parts.size > 1
        val finalName = if (archive) exportName(source.name, if (image) "images" else "attachments").removeSuffix(".pdf") + ".zip" else named.single().path
        val kind = if (archive) "application/zip" else if (!image) "application/octet-stream" else if (current.jpeg) "image/jpeg" else "image/png"
        stage(named, archive, InspectionResult(finalName, kind, if (image) port.picture(parts.first().bytes) else null))
    }

    fun comparison() = job("Matching pages") { current ->
        val a = current.before ?: return@job
        val b = current.after ?: return@job
        val options = current.compare
        if (!options.visual && !options.text) throw InspectionProblem("Select text comparison, visual comparison, or both.")
        val left = comparePageSelection(options.beforePages, a.count)
        val right = comparePageSelection(options.afterPages, b.count)
        val needText = options.text || options.alignment == CompareAlignment.Anchors
        val textA = if (needText) port.text(a, left) else emptyMap()
        val textB = if (needText) port.text(b, right) else emptyMap()
        val pairs = alignComparison(left, right, textA, textB, options.alignment)
        val rows = pairs.mapIndexed { i, pair ->
            currentCoroutineContext().ensureActive()
            state.value = state.value.copy(busy = "Comparing ${i + 1} of ${pairs.size}")
            val change = if (options.text) textDifference(textA[pair.before], textB[pair.after]) else null
            val visual = if (options.visual && pair.before != null && pair.after != null) {
                val before = port.raster(a, pair.before)
                val after = port.raster(b, pair.after)
                withContext(Dispatchers.Default) { compareVisual(before, after, false) { ensureActive() } }
            } else null
            val status = when {
                pair.before == null -> "Inserted page"
                pair.after == null -> "Deleted page"
                visual?.changed == true || change?.status == "Selectable text changed" -> "Changed page"
                visual == null && change?.status == "No selectable text" -> "Text unavailable"
                else -> "No change detected"
            }
            ComparisonRow(pair, status, change, visual?.rating)
        }
        port.clear()
        state.value = state.value.copy(report = ComparisonReport(options, a.name, b.name, rows), result = null, detail = null, saved = false)
    }

    fun previewRow(index: Int) = job("Preparing page comparison") { current ->
        val row = current.report?.rows?.getOrNull(index) ?: return@job
        val a = row.pair.before?.let { port.raster(requireNotNull(current.before), it) }
        val b = row.pair.after?.let { port.raster(requireNotNull(current.after), it) }
        val heat = if (a != null && b != null && current.compare.visual) withContext(Dispatchers.Default) {
            compareVisual(a, b, true) { ensureActive() }.image
        } else null
        val view = ComparisonPreview(index, a?.let { port.thumbnail(it.raster) }, b?.let { port.thumbnail(it.raster) }, heat?.let { port.thumbnail(it) })
        state.value = state.value.copy(detail = view)
    }

    fun report() = job("Preparing report") { current ->
        val file = current.before ?: return@job
        val type = current.reportType
        val bytes = if (current.mode == InspectionMode.Compare) {
            reportComparison(current.report ?: return@job, type)
        } else {
            reportInspection(current.catalog?.details?.takeIf { it.isNotEmpty() } ?: return@job, type)
        }
        val name = exportName(file.name, if (current.mode == InspectionMode.Compare) "comparison" else "details")
            .removeSuffix(".pdf") + "." + type.extension
        stage(listOf(ExportPart(name, bytes)), false, InspectionResult(name, type.mime))
    }

    private suspend fun stage(parts: List<ExportPart>, archive: Boolean, result: InspectionResult) {
        if (parts.any { it.bytes.size > INSPECTION_BYTES } || parts.sumOf { it.bytes.size.toLong() } > INSPECTION_OUTPUT)
            throw InspectionProblem("The export exceeds allowed size. Select fewer or smaller files.")
        port.stage(parts, archive)
        state.value = state.value.copy(result = result, saved = false)
    }

    fun save(destination: String) = job("Saving file") { current ->
        val result = current.result ?: return@job
        port.save(destination, result)
        state.value = state.value.copy(saved = true)
        onSaved()
    }
    fun cancel() { task?.cancel() }
    private fun job(label: String, work: suspend (InspectionState) -> Unit) {
        val start = state.value
        if (start.busy != null) return
        task = viewModelScope.launch {
            state.value = start.copy(busy = label, error = null)
            try { work(start) }
            catch (error: CancellationException) { throw error }
            catch (error: InspectionProblem) { state.value = state.value.copy(error = error.message) }
            catch (_: Exception) { state.value = state.value.copy(error = "Could not finish this operation. Check the PDF and retry.") }
            finally { state.value = state.value.copy(busy = null) }
        }
    }
    override fun onCleared() { cancel(); port.close() }
}

@Composable
internal fun InspectionScreen(
    model: InspectionViewModel, choose: (Int) -> Unit, save: (InspectionResult) -> Unit,
    sourcePreview: (InspectSource) -> PdfFilePreview?, web: Boolean = false,
) {
    val state by model.state.collectAsState()
    val enabled = state.busy == null
    ToolkitWorkspace {
        ToolHeading("Extract & compare", "Inspect data inside a PDF or check what changed between two versions.")
        RetroPanel {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                InspectionMode.entries.forEach { mode ->
                    FilterChip(state.mode == mode, { model.changeMode(mode) }, enabled = enabled, label = { Text(mode.label) })
                }
            }
            val comparison = state.mode == InspectionMode.Compare
            OutlinedButton({ choose(0) }, enabled = enabled) {
                Text(if (comparison) "Choose before PDF" else if (state.before == null) "Choose PDF" else "Change PDF")
            }
            state.before?.let { PdfFileCard(it.name, "${it.count} pages", sourcePreview(it), enabled) }
            if (comparison) {
                OutlinedButton({ choose(1) }, enabled = enabled) { Text("Choose after PDF") }
                state.after?.let { PdfFileCard(it.name, "${it.count} pages", sourcePreview(it), enabled) }
                val settings = state.compare
                OutlinedTextField(settings.beforePages, { model.settings(settings.copy(beforePages = it.take(120))) },
                    label = { Text("Before pages, blank for all") }, placeholder = { Text("1,3-5") }, singleLine = true, enabled = enabled)
                OutlinedTextField(settings.afterPages, { model.settings(settings.copy(afterPages = it.take(120))) },
                    label = { Text("After pages, blank for all") }, placeholder = { Text("1,3-5") }, singleLine = true, enabled = enabled)
                Text("Select up to 30 pages from each file.")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CompareAlignment.entries.forEach { alignment ->
                        FilterChip(settings.alignment == alignment, { model.settings(settings.copy(alignment = alignment)) }, enabled = enabled,
                            label = { Text(alignment.label) })
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(settings.text, { model.settings(settings.copy(text = !settings.text)) }, enabled = enabled,
                        label = { Text("Compare selectable text") })
                    FilterChip(settings.visual, { model.settings(settings.copy(visual = !settings.visual)) }, enabled = enabled,
                        label = { Text("Compare page appearance") })
                }
                Text("Scans may have no selectable text. Text alignment uses identical text as anchors. Font rendering can affect visual results.")
                Button(model::comparison, enabled = enabled && state.before != null && state.after != null && (settings.text || settings.visual)) { Text("Compare selected pages") }
            } else {
                OutlinedTextField(state.range, model::range, label = { Text("Page range, blank for the first 30") },
                    placeholder = { Text("1,3-5") }, singleLine = true, enabled = enabled)
                if (state.mode == InspectionMode.Attachments) Text("Embedded files are saved as data. Only open files you trust.")
                if (state.mode == InspectionMode.Images) Text("Lists supported image objects. Repeated references to the same object are shown once.")
                Button(model::inspect, enabled = enabled && state.before != null) { Text("Inspect PDF") }
            }
        }
        state.busy?.let { JobProgress(it, model::cancel.takeIf { state.busy != "Saving file" }) }
        state.error?.let { ToolMessage(it, error = true) }
        state.catalog?.let { catalog ->
            RetroPanel {
                catalog.notice?.let { ToolMessage(it, error = false) }
                if (catalog.assets.isEmpty() && catalog.details.isEmpty()) Text("No supported items found.")
                if (catalog.assets.isNotEmpty()) {
                    Text("${catalog.assets.size} items · ${state.selected.size} selected")
                    PagedInspectionItems(catalog.assets, enabled) { item ->
                        Column {
                            FilterChip(item.key in state.selected, { model.select(item.key) }, enabled = enabled && item.supported,
                                label = { Text(item.name) })
                            Text(item.details + (item.bytes?.let { " · $it bytes declared" } ?: ""))
                        }
                    }
                    if (state.mode == InspectionMode.Images) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(!state.jpeg, { model.imageFormat(false) }, enabled = enabled, label = { Text("PNG") })
                        FilterChip(state.jpeg, { model.imageFormat(true) }, enabled = enabled, label = { Text("JPG") })
                    }
                    Button(model::assets, enabled = enabled && state.selected.isNotEmpty()) { Text("Prepare selected files") }
                }
                if (catalog.details.isNotEmpty()) {
                    PagedInspectionItems(catalog.details, enabled) { row ->
                        Text(row.type + " · " + row.name + (row.page?.let { " · Page $it" } ?: ""), style = MaterialTheme.typography.titleMedium)
                        Text(row.value)
                    }
                    InspectionReportActions(state.reportType, enabled, model::format, model::report)
                }
            }
        }
        state.report?.let { report ->
            RetroPanel {
                val changed = report.rows.count { it.result in listOf("Changed page", "Inserted page", "Deleted page") }
                val unavailable = report.rows.count { it.result == "Text unavailable" }
                Text("$changed changed, inserted, or deleted · ${report.rows.size} rows", style = MaterialTheme.typography.titleLarge)
                if (unavailable > 0) Text("$unavailable row(s) had no selectable text and no visual comparison.")
                PagedInspectionItems(report.rows.withIndex().toList(), enabled) { (index, row) ->
                    val from = row.pair.before?.toString() ?: "—"
                    val to = row.pair.after?.toString() ?: "—"
                    Text("Page $from → $to · ${row.result}", style = MaterialTheme.typography.titleMedium)
                    row.visual?.let { Text(it) }
                    row.text?.let { Text(it.status) }
                    OutlinedButton({ model.previewRow(index) }, enabled = enabled) { Text("Review row ${index + 1}") }
                }
                InspectionReportActions(state.reportType, enabled, model::format, model::report)
            }
            state.detail?.let { detail ->
                val row = report.rows[detail.row]
                RetroPanel {
                    Text("Comparison row ${detail.row + 1}", style = MaterialTheme.typography.titleLarge)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("Before")
                            detail.before?.let { Image(it, "Before page", Modifier.fillMaxWidth().heightIn(max = 260.dp)) } ?: Text("No page")
                        }
                        Column(Modifier.weight(1f)) {
                            Text("After")
                            detail.after?.let { Image(it, "After page", Modifier.fillMaxWidth().heightIn(max = 260.dp)) } ?: Text("No page")
                        }
                    }
                    detail.overlay?.let {
                        Text("Changed areas are highlighted")
                        Image(it, "Visual difference overlay", Modifier.fillMaxWidth().heightIn(max = 310.dp))
                    }
                    row.text?.let { delta ->
                        delta.removed.forEach { Text("Removed · $it") }
                        delta.added.forEach { Text("Added · $it") }
                        delta.moved.forEach { Text("Possible move · $it") }
                        if (delta.excerpt) Text("Text changes are shown as a bounded excerpt.")
                    }
                }
            }
        }
        state.result?.let { result ->
            RetroPanel {
                Text(result.name, style = MaterialTheme.typography.titleMedium)
                result.sample?.let { Image(it, "First exported image", Modifier.fillMaxWidth().heightIn(max = 250.dp)) }
                Button({ save(result) }, enabled = enabled) { Text(if (web) "Download" else "Save file") }
                if (state.saved) {
                    ToolMessage(if (web) "Download started." else "Saved successfully.")
                    CompletedExportHome()
                }
            }
        }
    }
}

@Composable
private fun InspectionReportActions(type: ReportType, enabled: Boolean, change: (ReportType) -> Unit, prepare: () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ReportType.entries.forEach {
            FilterChip(type == it, { change(it) }, enabled = enabled, label = { Text(it.name.uppercase()) })
        }
    }
    Button(prepare, enabled = enabled) { Text("Prepare report") }
}

@Composable
private fun <T> PagedInspectionItems(items: List<T>, enabled: Boolean, row: @Composable (T) -> Unit) {
    var offset by remember(items) { mutableIntStateOf(0) }
    if (items.size > 8) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton({ offset -= 8 }, enabled = enabled && offset > 0) { Text("Previous items") }
        TextButton({ offset += 8 }, enabled = enabled && offset + 8 < items.size) { Text("Next items") }
    }
    for (item in items.drop(offset).take(8)) row(item)
}
