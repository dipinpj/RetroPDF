package org.example.project.pdf

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.animation.Crossfade
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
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
    val goHome = LocalCompletedExportHome.current
    var adjusted by remember(state.page) { mutableStateOf(false) }
    val textMode = state.mode in setOf(ScanOutput.Text, ScanOutput.Markdown)
    ToolkitWorkspace(bottomBar = if (state.input == null && state.busy == null) null else { {
        val result = state.result
        val recognized = state.recognized
        when {
            result != null && state.saved -> ToolActionBar(
                if (goHome != null) "Done" else "Saved", { goHome?.invoke() }, goHome != null, icon = ToolkitIcons.Check,
            )
            result != null -> ToolActionBar(if (web) "Download" else "Save", { save(result) }, enabled, busy = state.busy)
            recognized != null -> ToolActionBar("Use this text", model::confirmText, enabled && recognized.isNotBlank(),
                busy = state.busy)
            else -> ToolActionBar(if (textMode) "Recognize text" else "Create ${state.mode.label}", model::create, enabled,
                busy = state.busy, onCancel = model::cancel.takeIf { state.busy != "Saving export" })
        }
    } }) {
        ToolHeading("Scan & OCR", "")
        val input = state.input
        if (input == null) {
            ChooseFileCard("Choose a scanned PDF or photos", "Choose files", choose, enabled, ToolkitIcons.Scan)
        } else {
            PdfFileCard(input.name, "${input.pages} ${if (input.pages == 1) "page" else "pages"}", null, enabled, change = choose)
        }
        state.original?.let { original ->
            RetroPanel {
                if (input != null && input.pages > 1) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RoundIconButton(ToolkitIcons.Back, "Previous page",
                            { if (enabled && state.page > 1) { model.page(state.page - 1); adjusted = false } })
                        Text("Page ${state.page} of ${input.pages}", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                            textAlign = TextAlign.Center)
                        RoundIconButton(ToolkitIcons.ChevronRight, "Next page",
                            { if (enabled && state.page < input.pages) { model.page(state.page + 1); adjusted = false } })
                    }
                }
                SegmentedControl(listOf("Adjust edges", "Preview cleanup"), if (adjusted) 1 else 0, {
                    adjusted = it == 1
                    if (adjusted) model.preview()
                }, enabled && current.quad.valid)
                val corrected = state.adjusted.takeIf { adjusted }
                Crossfade(corrected, label = "scan-view") { image ->
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        if (image != null) {
                            Image(image, "Cleaned scan", modifier = Modifier.heightIn(max = 420.dp).fillMaxWidth())
                        } else {
                            ScanGuides(original, current.quad, enabled && !adjusted, model::corner)
                        }
                    }
                }
                ChoiceRow(enabled, listOf<Pair<String, () -> Unit>>(
                    "Find edges" to { model.findCorners() },
                    "Straighten" to { model.straighten() },
                    "Rotate" to { model.settings(current.copy(turns = (current.turns + 1) % 4)) },
                    "Reset" to { model.settings(ScanAdjustments()); adjusted = false },
                ))
                if (!current.quad.valid) ToolMessage("The outline crosses itself or is too narrow. Move the corners apart.", error = true)
                SliderRow("Tilt", current.angle.toFloat(), -12f..12f, "${current.angle}°", enabled) {
                    model.settings(current.copy(angle = (it * 2).roundToInt() / 2.0))
                }
                SliderRow("Cleanup", current.strength.toFloat(), 0f..100f, "${current.strength}%", enabled) {
                    model.settings(current.copy(strength = it.roundToInt()))
                }
                Disclosure("Fine-tune corners") {
                    val labels = listOf("Top left", "Top right", "Bottom right", "Bottom left")
                    current.quad.corners.forEachIndexed { index, point ->
                        SliderRow("${labels[index]} · across", point.x.toFloat(), 0f..1f, "${(point.x * 100).roundToInt()}%", enabled) {
                            model.corner(index, point.copy(x = it.toDouble()))
                        }
                        SliderRow("${labels[index]} · down", point.y.toFloat(), 0f..1f, "${(point.y * 100).roundToInt()}%", enabled) {
                            model.corner(index, point.copy(y = it.toDouble()))
                        }
                    }
                }
            }
        }
        if (input != null) {
            RetroPanel {
                Text("Output", style = MaterialTheme.typography.titleSmall)
                ChoiceChips(ScanOutput.entries, state.mode, { it.label }, enabled) { model.config(state.copy(mode = it)) }
                if (state.mode != ScanOutput.Clean && web) {
                    ChoiceChips(ScanLanguage.entries, state.language, { it.label }, enabled) { model.config(state.copy(language = it)) }
                }
                OutlinedTextField(state.selection, { model.config(state.copy(selection = it.take(100))) },
                    modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
                    label = { Text("Pages (blank for all, up to $SCAN_PAGE_LIMIT)") }, placeholder = { Text("1, 3-5") },
                    enabled = enabled, singleLine = true)
            }
        }
        state.error?.let { ToolMessage(it, error = true) }
        state.notice?.let { ToolMessage(it, error = false) }
        state.recognized?.let { text ->
            OutlinedTextField(text, model::editText, label = { Text("Check the recognized text") },
                minLines = 4, maxLines = 14, modifier = Modifier.fillMaxWidth().revealOnAppear(state.page),
                enabled = enabled, shape = MaterialTheme.shapes.medium)
        }
        state.result?.let { result ->
            Column(Modifier.revealOnAppear(result.name), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (result.mode.extension == "pdf") {
                    PdfResultActions(listOf(result.name), enabled, { _, n -> preview(n) }, { _, n -> use(n) })
                } else {
                    RetroPanel {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            SuccessBadge(32.dp)
                            Text(result.name, style = MaterialTheme.typography.titleMedium)
                        }
                        Text(result.sample, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 8)
                    }
                }
                if (state.saved) ToolMessage(if (web) "Download started." else "Saved successfully.")
            }
        }
    }
}

/** A row of quiet secondary actions. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChoiceRow(enabled: Boolean, actions: List<Pair<String, () -> Unit>>) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        actions.forEach { (label, action) ->
            FilledTonalButton(action, enabled = enabled) { Text(label) }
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
    val border = MaterialTheme.colorScheme.secondary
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
                drawCircle(Color.White, 11.dp.toPx(), point)
                drawCircle(border, 8.dp.toPx(), point)
            }
        }
    }
}
