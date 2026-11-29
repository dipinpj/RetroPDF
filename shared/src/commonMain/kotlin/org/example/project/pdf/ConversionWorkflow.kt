package org.example.project.pdf

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

internal data class ConversionMark(
    val x: Float, val y: Float, val width: Float = 0f, val height: Float = 0f,
    val size: Float = 0f, val text: String = "", val shape: Int = 0,
)
internal data class ConversionPage(val width: Int, val height: Int, val marks: List<ConversionMark>)

internal fun conversionPages(
    sections: List<ConversionSection>, range: SpreadsheetRange?, paper: ImagePdfOptions,
    checkCanceled: () -> Unit = {},
): List<ConversionPage> {
    val margin = 32f
    val maxWidth = paper.width - 2 * margin
    val pages = mutableListOf<ConversionPage>()
    var marks = mutableListOf<ConversionMark>()
    var y = paper.height - margin
    var remainingText = CONVERSION_TEXT_LIMIT
    fun finish() {
        if (pages.size == 200) throw ConversionProblem("Select fewer sections or a smaller print area. The limit is 200 pages.")
        pages += ConversionPage(paper.width, paper.height, marks)
        marks = mutableListOf()
        y = paper.height - margin
    }
    fun wrapped(text: String, width: Float, size: Float): List<String> {
        remainingText -= text.length
        if (remainingText < 0) throw ConversionProblem("Select less text. The limit is 240,000 characters.")
        val limit = (width / (size * 1.15f)).toInt().coerceAtLeast(1)
        return text.replace("\t", "    ").filter { it >= ' ' || it == '\n' }.split('\n').flatMap { line ->
            buildList {
                var start = 0
                while (line.length - start > limit) {
                    checkCanceled()
                    val boundary = start + limit
                    var split = line.lastIndexOf(' ', boundary).takeIf { it > start } ?: boundary
                    if (line[split - 1].isHighSurrogate() && line[split].isLowSurrogate()) {
                        split = if (split > start + 1) split - 1 else split + 1
                    }
                    add(line.substring(start, split))
                    start = split
                    while (start < line.length && line[start] == ' ') start++
                }
                add(line.substring(start))
            }
        }
    }
    for (section in sections) {
        checkCanceled()
        val blocks = section.sheet?.let {
            listOf(ConversionBlock.Row(listOf(section.label), ConversionStyle.Heading)) + sheetRows(it, range)
        } ?: section.blocks
        for (block in blocks) {
            checkCanceled()
            when (block) {
                ConversionBlock.Break -> finish()
                is ConversionBlock.Slide -> {
                    val scale = minOf(maxWidth / block.width, (paper.height - 2 * margin) / block.height).toFloat()
                    val left = (paper.width - block.width.toFloat() * scale) / 2
                    val top = (paper.height + block.height.toFloat() * scale) / 2
                    for (obj in block.objects) {
                        val x = left + obj.x.toFloat() * scale
                        val topY = top - obj.y.toFloat() * scale
                        val w = obj.width.toFloat() * scale
                        val h = obj.height.toFloat() * scale
                        if (obj.type != 0) marks += ConversionMark(x, topY - h, w, h, shape = obj.type)
                        if (obj.text.isNotBlank() && w > 8 && h > 8) {
                            val size = minOf(13f, h / 1.4f)
                            val lines = wrapped(obj.text, w - 6, size)
                            val available = ((h - 3) / (size * 1.2f)).toInt()
                            if (lines.size > available) throw ConversionProblem("Text did not fit a supported slide object. Try landscape or select other slides.")
                            lines.forEachIndexed { index, line ->
                                marks += ConversionMark(x + 3, topY - size - index * size * 1.2f, size = size, text = line)
                            }
                        }
                    }
                    finish()
                }
                is ConversionBlock.Row -> {
                    if (block.cells.isEmpty()) continue
                    val table = block.style == ConversionStyle.Table
                    val weight = block.widths.takeIf { it.size == block.cells.size } ?: List(block.cells.size) { 1 }
                    val widths = weight.map { maxWidth * it / weight.sum() }
                    val padding = if (table) 3f else 0f
                    val style = block.style
                    val lines = block.cells.mapIndexed { index, cell -> wrapped(cell, widths[index] - padding * 2, style.size) }
                    val count = lines.maxOf { it.size }
                    var row = 0
                    while (row < count) {
                        val room = ((y - margin - 2 * padding) / style.leading).toInt()
                        if (room < 1) { finish(); continue }
                        val chunk = minOf(room, count - row)
                        val height = chunk * style.leading + 2 * padding
                        var x = margin
                        lines.forEachIndexed { column, cell ->
                            if (table) marks += ConversionMark(x, y - height, widths[column], height, shape = 1)
                            for (offset in 0 until chunk) {
                                val line = cell.getOrNull(row + offset).orEmpty()
                                if (line.isNotEmpty()) marks += ConversionMark(
                                    x + padding, y - padding - style.size - offset * style.leading, size = style.size, text = line,
                                )
                            }
                            x += widths[column]
                        }
                        row += chunk
                        y -= height
                    }
                }
            }
        }
        if (y < paper.height - margin || marks.isNotEmpty()) finish()
    }
    if (pages.isEmpty()) throw ConversionProblem("The selected content produced no pages.")
    return pages
}

internal interface ConversionPort {
    suspend fun read(handle: String, format: ConversionFormat): ConversionDocument?
    suspend fun render(pages: List<ConversionPage>)
    suspend fun save(destination: String, name: String)
    fun clear()
    fun outputHandle(): String? = null
}

internal data class ConversionState(
    val format: ConversionFormat = ConversionFormat.Plain,
    val text: String = "",
    val document: ConversionDocument? = null,
    val sections: Set<Int> = emptySet(),
    val paper: ImagePdfOptions = ImagePdfOptions(),
    val range: String = "",
    val busy: String? = null,
    val error: String? = null,
    val output: String? = null,
    val count: Int = 0,
    val saved: Boolean = false,
)

internal class ConversionViewModel(
    private val port: ConversionPort,
    private val onExport: () -> Unit = {},
) : ViewModel() {
    val state = MutableStateFlow(ConversionState())
    private var job: Job? = null

    fun edit(value: ConversionState) {
        if (state.value.busy != null) return
        port.clear()
        state.value = value.copy(error = null, output = null, saved = false)
    }
    fun pick(handle: String) = launch("Reading document") { current ->
        port.read(handle, current.format)?.let { document ->
            port.clear()
            state.value = state.value.copy(document = document, text = "", sections = document.sections.indices.toSet(), output = null, saved = false)
        }
    }
    fun create() = launch("Creating PDF") { current ->
        val document = current.document ?: convertSource(current.format, "text.txt", current.text, emptyMap())
        val sections = if (current.document == null) document.sections else document.sections.filterIndexed { index, _ -> index in current.sections }
        if (sections.isEmpty()) throw ConversionProblem("Select at least one section.")
        val range = current.range.takeIf { current.format == ConversionFormat.Excel && it.isNotBlank() }?.let {
            spreadsheetRange(it) ?: throw ConversionProblem("Enter a cell range such as A1:F40.")
        }
        val pages = withContext(Dispatchers.Default) {
            conversionPages(sections, range, current.paper) { ensureActive() }
        }
        port.render(pages)
        state.value = state.value.copy(output = exportName(document.name, "converted"), saved = false, count = pages.size)
    }
    fun save(destination: String) = launch("Saving PDF") { current ->
        val name = current.output ?: return@launch
        port.save(destination, name)
        state.value = state.value.copy(saved = true)
        onExport()
    }
    fun outputHandle() = port.outputHandle()
    fun cancel() { job?.cancel() }
    private fun launch(label: String, block: suspend (ConversionState) -> Unit) {
        val current = state.value
        if (current.busy != null) return
        job = viewModelScope.launch {
            state.value = current.copy(busy = label, error = null)
            try {
                block(current)
            } catch (error: CancellationException) {
                throw error
            } catch (error: ConversionProblem) {
                state.value = state.value.copy(error = error.message)
            } catch (_: Exception) {
                state.value = state.value.copy(error = "Could not finish conversion. Check the file and try again.")
            } finally {
                state.value = state.value.copy(busy = null)
            }
        }
    }
    override fun onCleared() { cancel(); port.clear() }
}

@Composable
internal fun ConversionScreen(
    model: ConversionViewModel, pick: () -> Unit, save: () -> Unit, download: Boolean = false,
    preview: (Int, String) -> PdfFilePreview?, use: (Int, String) -> Unit,
) {
    val state by model.state.collectAsState()
    val enabled = state.busy == null
    ToolkitWorkspace {
        ToolHeading("Convert to PDF", "Turn text and supported documents into a PDF on this device.")
        RetroPanel {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ConversionFormat.entries.forEach { format ->
                    FilterChip(state.format == format, {
                        model.edit(ConversionState(format = format, paper = state.paper.copy(landscape = format == ConversionFormat.PowerPoint)))
                    }, enabled = enabled, label = { Text(format.label) })
                }
            }
            Text(state.format.detail)
            Text("Text uses the bundled Noto Sans font. Some scripts and emoji are unsupported.")
            OutlinedButton(pick, enabled = enabled) {
                Text(if (state.document == null) "Choose file" else "Change file")
            }
            state.document?.let { Text(it.name) }
            if (state.format == ConversionFormat.Plain && state.document == null) {
                OutlinedTextField(state.text, {
                    if (it.length <= CONVERSION_TEXT_LIMIT) model.edit(state.copy(text = it))
                }, modifier = Modifier.fillMaxWidth(), enabled = enabled, minLines = 3, maxLines = 8,
                    label = { Text("Paste or type text") })
            }
            if (state.format in listOf(ConversionFormat.Excel, ConversionFormat.PowerPoint, ConversionFormat.Book)) {
                state.document?.sections?.forEachIndexed { index, section ->
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Checkbox(index in state.sections, {
                            model.edit(state.copy(sections = if (it) state.sections + index else state.sections - index))
                        }, enabled = enabled)
                        Text(section.label)
                    }
                }
            }
            if (state.format == ConversionFormat.Excel && state.document != null) {
                OutlinedTextField(state.range, { model.edit(state.copy(range = it.take(32))) }, enabled = enabled,
                    label = { Text("Print area for selected sheets") }, placeholder = { Text("A1:F40") }, singleLine = true)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ImagePaper.entries.forEach { paper ->
                    FilterChip(state.paper.paper == paper, { model.edit(state.copy(paper = state.paper.copy(paper = paper))) },
                        enabled = enabled, label = { Text(paper.label) })
                }
                FilterChip(state.paper.landscape, { model.edit(state.copy(paper = state.paper.copy(landscape = !state.paper.landscape))) },
                    enabled = enabled, label = { Text(if (state.paper.landscape) "Landscape" else "Portrait") })
            }
            Button(model::create, enabled = enabled && (state.sections.isNotEmpty() || state.text.isNotBlank())) { Text("Create PDF") }
        }
        state.busy?.let { JobProgress(it, model::cancel.takeIf { state.busy != "Saving PDF" }) }
        state.error?.let { ToolMessage(it, error = true) }
        state.output?.let { name ->
            RetroPanel {
                Text(if (state.count == 1) "1 page" else "${state.count} pages")
                PdfResultActions(listOf(name), enabled, preview, use)
                Button(save, enabled = enabled) { Text(if (download) "Download PDF" else "Save PDF") }
                if (state.saved) {
                    ToolMessage(if (download) "Download started." else "Saved successfully.")
                    CompletedExportHome()
                }
            }
        }
    }
}
