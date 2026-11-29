package org.example.project.pdf

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.hypot
import kotlin.math.roundToInt

internal data class ScanInput(val name: String, val pages: Int, val pdf: Boolean)
internal data class ScanResult(val name: String, val mode: ScanOutput, val sample: String)
internal interface ScanPort {
    suspend fun open(handles: List<String>, name: String, workspace: Boolean): ScanInput?
    suspend fun raster(number: Int): ScanRaster
    suspend fun thumbnail(raster: ScanRaster): ImageBitmap?
    suspend fun png(raster: ScanRaster): ByteArray
    suspend fun hasText(number: Int): Boolean
    suspend fun recognize(raster: ScanRaster, language: ScanLanguage): ScanRecognition
    suspend fun stagePdf(pages: List<ScanPdfPage>, preservePdf: Boolean)
    suspend fun stageText(text: String)
    suspend fun save(destination: String, outcome: ScanResult)
    fun clearOutput()
    fun localOutput(): String? = null
    fun close()
}

internal data class ScanState(
    val input: ScanInput? = null, val page: Int = 1, val selection: String = "",
    val settings: Map<Int, ScanAdjustments> = emptyMap(),
    val language: ScanLanguage = ScanLanguage.English, val mode: ScanOutput = ScanOutput.Clean,
    val original: ImageBitmap? = null, val adjusted: ImageBitmap? = null,
    val busy: String? = null, val error: String? = null, val notice: String? = null,
    val recognized: String? = null, val result: ScanResult? = null, val saved: Boolean = false,
) {
    val edit get() = settings[page] ?: ScanAdjustments()
}

internal class ScanViewModel(private val port: ScanPort, private val onSaved: () -> Unit = {}) : ViewModel() {
    val state = MutableStateFlow(ScanState())
    private var active: Job? = null
    private var currentRaster: ScanRaster? = null

    fun open(handles: List<String>, name: String = "", workspace: Boolean = false) = job("Opening scans") {
        val input = port.open(handles, name, workspace) ?: return@job
        port.clearOutput()
        currentRaster = null
        state.value = ScanState(input = input, busy = state.value.busy)
        loadPage(1)
    }

    fun page(number: Int) {
        if (number !in 1..(state.value.input?.pages ?: 0)) return
        job("Loading page $number") { loadPage(number) }
    }

    private suspend fun loadPage(number: Int) {
        val raster = port.raster(number)
        val thumbnail = port.thumbnail(raster)
        currentRaster = raster
        state.value = state.value.copy(page = number, original = thumbnail, adjusted = null)
    }

    fun config(value: ScanState) {
        if (state.value.busy != null) return
        port.clearOutput()
        state.value = value.copy(result = null, recognized = null, saved = false, error = null, notice = null,
            adjusted = value.adjusted.takeIf { state.value.edit == value.edit })
    }
    fun settings(value: ScanAdjustments) {
        config(state.value.copy(settings = state.value.settings + (state.value.page to value)))
    }
    fun corner(index: Int, point: ScanPoint) {
        val current = state.value.edit
        val points = current.quad.corners.toMutableList()
        points[index] = point
        settings(current.copy(quad = ScanQuad(points)))
    }

    fun findCorners() = job("Finding page edges") { current ->
        val raster = currentRaster ?: return@job
        val quad = withContext(Dispatchers.Default) { detectScanQuad(raster) }
        state.value = if (quad == null) state.value.copy(notice = "Page edges are unclear. Adjust the four corners manually.")
        else {
            port.clearOutput()
            state.value.copy(settings = current.settings + (current.page to current.edit.copy(quad = quad)),
                adjusted = null, recognized = null, result = null, saved = false, notice = "Corners found. Check the outline before applying.")
        }
    }

    fun straighten() = job("Estimating tilt") { current ->
        val raster = currentRaster ?: return@job
        val tilt = withContext(Dispatchers.Default) {
            detectScanSkew(adjustScan(raster, current.edit.copy(angle = 0.0, strength = 0)) { ensureActive() })
        }
        state.value = if (tilt == null) state.value.copy(notice = "Tilt is unclear. Use the angle slider or rotate by 90°.")
        else {
            port.clearOutput()
            state.value.copy(settings = current.settings + (current.page to current.edit.copy(angle = tilt)),
                adjusted = null, recognized = null, result = null, saved = false, notice = "Estimated correction: ${tilt}°.")
        }
    }

    fun preview() = job("Preparing preview") { current ->
        val raster = currentRaster ?: return@job
        state.value = state.value.copy(adjusted = port.thumbnail(process(raster, current.edit)))
    }

    private suspend fun process(raster: ScanRaster, options: ScanAdjustments) = withContext(Dispatchers.Default) {
        adjustScan(raster, options) { ensureActive() }
    }

    fun create() = job("Preparing scans") { current ->
        val input = current.input ?: return@job
        if (current.selection.isBlank() && input.pages > SCAN_PAGE_LIMIT)
            throw ScanProblem("Select up to $SCAN_PAGE_LIMIT pages.")
        val numbers = try { exportSelection(current.selection, input.pages, table = false).toSet().sorted() }
        catch (error: PdfExportProblem) { throw ScanProblem(error.message ?: "Enter valid page numbers.") }
        if (numbers.size > SCAN_PAGE_LIMIT) throw ScanProblem("Select up to $SCAN_PAGE_LIMIT pages.")
        val preserve = current.mode == ScanOutput.Searchable && input.pdf
        val textMode = current.mode in setOf(ScanOutput.Text, ScanOutput.Markdown)
        val output = mutableListOf<ScanPdfPage>()
        val text = mutableListOf<String>()
        val confidence = mutableListOf<Int>()
        var skipped = 0
        var empty = 0
        var size = 0L
        var textSize = 0
        for ((index, page) in numbers.withIndex()) {
            currentCoroutineContext().ensureActive()
            state.value = state.value.copy(busy = "Page ${index + 1} of ${numbers.size}")
            if (preserve && port.hasText(page)) { skipped++; continue }
            val original = port.raster(page)
            val raster = if (current.mode == ScanOutput.Searchable) original
                else process(original, current.settings[page] ?: ScanAdjustments())
            val recognition = if (current.mode != ScanOutput.Clean) port.recognize(raster, current.language) else null
            val words = recognition?.let { validScanWords(it.words) }.orEmpty()
            if (recognition != null) {
                if (recognition.text.isBlank() || !textMode && words.isEmpty()) empty++
                val body = recognition.text.trim()
                textSize += body.length
                if (textSize > 160_000) throw ScanProblem("Select fewer pages. The OCR text limit is 160,000 characters.")
                recognition.confidence?.let(confidence::add)
                if (textMode) {
                    val section = if (current.mode == ScanOutput.Markdown) {
                        val fence = "~".repeat(maxOf(3, Regex("~+").findAll(body).maxOfOrNull { it.value.length + 1 } ?: 0))
                        "## Page $page\n\n$fence\n$body\n$fence"
                    } else "Page $page\n\n$body"
                    text += section
                }
            }
            if (!textMode) {
                val prepared = if (preserve) null else port.png(raster)
                size += prepared?.size ?: 0
                if (size > SCAN_OUTPUT_LIMIT) throw ScanProblem("The PDF exceeds 36 MiB. Select fewer pages.")
                val (pointsWide, pointsHigh) = scanPagePoints(raster.width, raster.height)
                output += ScanPdfPage(page, prepared, pointsWide, pointsHigh, words)
            }
        }
        val summary = buildList {
            if (skipped > 0) add("$skipped page(s) already had selectable text and were left as they were.")
            if (empty > 0) add("OCR found no usable text on $empty page(s).")
            if (confidence.isNotEmpty()) add("Average OCR confidence: ${confidence.average().roundToInt()}%. Review the result for mistakes.")
            if (confidence.isEmpty() && current.mode != ScanOutput.Clean && empty < numbers.size) add("Review OCR text for mistakes.")
        }.joinToString(" ")
        if (current.mode != ScanOutput.Clean && empty + skipped == numbers.size)
            throw ScanProblem(if (skipped == numbers.size) "These pages already have selectable text." else "No new text found on the selected pages.")
        if (textMode) {
            state.value = state.value.copy(recognized = text.joinToString("\n\n").take(160_000), notice = summary.ifBlank { null },
                result = null, saved = false)
        } else {
            port.stagePdf(output, preserve)
            state.value = state.value.copy(result = outcome(current, if (preserve) input.pages else output.size),
                notice = summary.ifBlank { null }, saved = false)
        }
    }

    private fun outcome(current: ScanState, pages: Int): ScanResult {
        val action = when (current.mode) {
            ScanOutput.Clean -> "scan-cleaned"
            ScanOutput.Searchable -> "searchable"
            else -> "ocr"
        }
        val file = exportName(current.input?.name.orEmpty(), action).removeSuffix(".pdf") + "." + current.mode.extension
        return ScanResult(file, current.mode, if (pages == 0) "Reviewed text" else "$pages page(s)")
    }

    fun editText(text: String) {
        if (state.value.busy != null) return
        port.clearOutput()
        state.value = state.value.copy(recognized = text.take(160_000), result = null, saved = false)
    }

    fun confirmText() = job("Preparing text export") { current ->
        val text = current.recognized?.takeIf(String::isNotBlank) ?: throw ScanProblem("There is no text to export.")
        port.stageText(text)
        state.value = state.value.copy(result = outcome(current, 0), saved = false)
    }

    fun save(destination: String) = job("Saving export") { current ->
        val result = current.result ?: return@job
        port.save(destination, result)
        state.value = state.value.copy(saved = true)
        onSaved()
    }

    fun localOutput() = port.localOutput()
    fun cancel() { active?.cancel() }
    private fun job(label: String, work: suspend (ScanState) -> Unit) {
        val current = state.value
        if (current.busy != null) return
        active = viewModelScope.launch {
            state.value = current.copy(busy = label, error = null, notice = null)
            try {
                work(current)
            } catch (error: CancellationException) {
                throw error
            } catch (error: ScanProblem) {
                state.value = state.value.copy(error = error.message)
            } catch (_: Exception) {
                state.value = state.value.copy(error = "Could not finish this scan. Try a smaller file or fewer pages.")
            } finally {
                state.value = state.value.copy(busy = null)
            }
        }
    }
    override fun onCleared() { cancel(); port.close() }
}

@Composable
internal fun ScanScreen(
    model: ScanViewModel, choose: () -> Unit, save: (ScanResult) -> Unit,
    preview: (String) -> PdfFilePreview?, use: (String) -> Unit, web: Boolean = false,
) {
    val state by model.state.collectAsState()
    val enabled = state.busy == null
    val current = state.edit
    var adjusted by remember(state.page) { mutableStateOf(false) }
    ToolkitWorkspace {
        ToolHeading("Scan & OCR", "Correct scanned pages and recognize printed text on this device.")
        RetroPanel {
            OutlinedButton(choose, enabled = enabled) {
                Text(if (state.input == null) "Choose PDF or images" else "Change files")
            }
            state.input?.let { input ->
                Text(input.name, style = MaterialTheme.typography.titleMedium)
                FlowRow {
                    TextButton({ model.page(state.page - 1); adjusted = false }, enabled = enabled && state.page > 1) { Text("Previous page") }
                    Text("Page ${state.page} of ${input.pages}", modifier = Modifier.padding(top = 12.dp))
                    TextButton({ model.page(state.page + 1); adjusted = false }, enabled = enabled && state.page < input.pages) { Text("Next page") }
                }
            }
            state.original?.let { original ->
                val corrected = state.adjusted.takeIf { adjusted }
                if (corrected != null) {
                    Image(corrected, "Corrected scan", modifier = Modifier.heightIn(max = 380.dp).fillMaxWidth())
                } else {
                    ScanGuides(original, current.quad, enabled, model::corner)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    OutlinedButton(model::findCorners, enabled = enabled) { Text("Find edges") }
                    OutlinedButton(model::straighten, enabled = enabled) { Text("Straighten") }
                    OutlinedButton({ model.settings(current.copy(turns = (current.turns + 1) % 4)) }, enabled = enabled) { Text("Rotate 90°") }
                    OutlinedButton({ model.settings(ScanAdjustments()); adjusted = false }, enabled = enabled) { Text("Reset") }
                }
                var manual by remember(state.page) { mutableStateOf(false) }
                TextButton({ manual = !manual }, enabled = enabled) { Text(if (manual) "Hide corner values" else "Enter corner values") }
                if (manual) {
                    val labels = listOf("Top left", "Top right", "Bottom right", "Bottom left")
                    current.quad.corners.forEachIndexed { index, point ->
                        Text(labels[index], style = MaterialTheme.typography.labelLarge)
                        Text("Horizontal ${(point.x * 100).roundToInt()}%")
                        Slider(point.x.toFloat(), { model.corner(index, point.copy(x = it.toDouble())) }, enabled = enabled)
                        Text("Vertical ${(point.y * 100).roundToInt()}%")
                        Slider(point.y.toFloat(), { model.corner(index, point.copy(y = it.toDouble())) }, enabled = enabled)
                    }
                }
                Text("Tilt correction ${current.angle}°")
                Slider(current.angle.toFloat(), { model.settings(current.copy(angle = (it * 2).roundToInt() / 2.0)) },
                    valueRange = -12f..12f, enabled = enabled)
                Text("Cleanup strength ${current.strength}%")
                Slider(current.strength.toFloat(), { model.settings(current.copy(strength = it.roundToInt())) }, valueRange = 0f..100f, enabled = enabled)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ adjusted = true; model.preview() }, enabled = enabled && current.quad.valid) { Text("Preview cleanup") }
                    if (corrected != null) OutlinedButton({ adjusted = false }, enabled = enabled) { Text("Show original") }
                }
                if (!current.quad.valid) ToolMessage("The outline crosses itself or is too narrow. Move the corners apart.", error = true)
            }
        }
        if (state.input != null) {
            RetroPanel {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ScanOutput.entries.forEach { mode ->
                        FilterChip(state.mode == mode, { model.config(state.copy(mode = mode)) }, enabled = enabled, label = { Text(mode.label) })
                    }
                }
                OutlinedTextField(state.selection, { model.config(state.copy(selection = it.take(100))) },
                    label = { Text("Pages, blank for all (up to $SCAN_PAGE_LIMIT)") }, placeholder = { Text("1,3-5") },
                    enabled = enabled, singleLine = true)
                if (state.mode != ScanOutput.Clean) {
                    if (web) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ScanLanguage.entries.forEach { language ->
                            FilterChip(state.language == language, { model.config(state.copy(language = language)) }, enabled = enabled,
                                label = { Text(language.label) })
                        }
                    } else Text("Language detection is automatic for supported Latin-script text.")
                    Text("OCR works best on clear printed text. Check names, numbers, and accents.")
                }
                if (state.mode == ScanOutput.Searchable) {
                    Text("Searchable PDF adds an invisible text layer to original scans. Existing PDF pages with text are kept as they are. Cleanup settings are used for cleaned PDF and text exports.")
                }
                Button(model::create, enabled = enabled) {
                    Text(if (state.mode in setOf(ScanOutput.Text, ScanOutput.Markdown)) "Recognize text" else "Prepare PDF")
                }
            }
        }
        state.busy?.let { JobProgress(it, model::cancel.takeIf { state.busy != "Saving export" }) }
        state.error?.let { ToolMessage(it, error = true) }
        state.notice?.let { ToolMessage(it, error = false) }
        state.recognized?.let { text ->
            RetroPanel {
                OutlinedTextField(text, model::editText, label = { Text("Review recognized text") },
                    minLines = 4, maxLines = 12, modifier = Modifier.fillMaxWidth(), enabled = enabled)
                Button(model::confirmText, enabled = enabled && text.isNotBlank()) { Text("Prepare reviewed text") }
            }
        }
        state.result?.let { result ->
            RetroPanel {
                Text(result.sample)
                if (result.mode.extension == "pdf") PdfResultActions(listOf(result.name), enabled, { _, n -> preview(n) }, { _, n -> use(n) })
                else Text(result.name)
                Button({ save(result) }, enabled = enabled) { Text(if (web) "Download" else "Save") }
                if (state.saved) {
                    ToolMessage(if (web) "Download started." else "Saved successfully.")
                    CompletedExportHome()
                }
            }
        }
    }
}

@Composable
private fun ScanGuides(
    bitmap: ImageBitmap, quad: ScanQuad, enabled: Boolean, onCorner: (Int, ScanPoint) -> Unit,
) {
    val latest by rememberUpdatedState(quad)
    val move by rememberUpdatedState(onCorner)
    val aspect = bitmap.width.toFloat() / bitmap.height
    val border = MaterialTheme.colorScheme.primary
    Box(Modifier.widthIn(max = minOf(520f, 360f * aspect).dp).fillMaxWidth().aspectRatio(aspect)) {
        Image(bitmap, "Original scan and crop outline", modifier = Modifier.fillMaxSize())
        Canvas(Modifier.fillMaxSize().pointerInput(enabled) {
            if (!enabled) return@pointerInput
            var index = -1
            detectDragGestures(onDragStart = { touch ->
                index = latest.corners.indices.minBy { i ->
                    val point = latest.corners[i]
                    hypot(touch.x - point.x * size.width, touch.y - point.y * size.height)
                }.takeIf { i ->
                    val point = latest.corners[i]
                    hypot(touch.x - point.x * size.width, touch.y - point.y * size.height) < 48.dp.toPx()
                } ?: -1
            }, onDragEnd = { index = -1 }, onDragCancel = { index = -1 }) { change, _ ->
                if (index < 0) return@detectDragGestures
                change.consume()
                move(index, ScanPoint((change.position.x / size.width).toDouble().coerceIn(0.0, 1.0),
                    (change.position.y / size.height).toDouble().coerceIn(0.0, 1.0)))
            }
        }) {
            val points = quad.corners.map { Offset((it.x * size.width).toFloat(), (it.y * size.height).toFloat()) }
            points.indices.forEach { index -> drawLine(border, points[index], points[(index + 1) % 4], 3.dp.toPx()) }
            points.forEach { point ->
                drawCircle(Color.White, 8.dp.toPx(), point)
                drawCircle(border, 6.dp.toPx(), point)
            }
        }
    }
}
