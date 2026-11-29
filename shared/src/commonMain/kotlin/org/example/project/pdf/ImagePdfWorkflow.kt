package org.example.project.pdf

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

internal const val IMAGE_PDF_MAX_FILES = 20
internal const val IMAGE_PDF_MAX_BYTES = 20L * 1024 * 1024
internal const val IMAGE_PDF_MAX_PIXELS = 16_000_000L
internal const val IMAGE_PDF_TOTAL_PIXELS = 48_000_000L

internal enum class ImagePaper(val label: String, val width: Int, val height: Int) {
    A4("A4", 595, 842),
    Letter("Letter", 612, 792),
}

internal data class ImagePdfOptions(
    val paper: ImagePaper = ImagePaper.A4,
    val landscape: Boolean = false,
    val marginText: String = "24",
) {
    val width get() = if (landscape) paper.height else paper.width
    val height get() = if (landscape) paper.width else paper.height
    val margin get() = marginText.trim().toIntOrNull()?.takeIf { it >= 0 && it < minOf(width, height) / 2 + minOf(width, height) % 2 }
}

internal data class ImagePdfInput(
    val id: String,
    val name: String,
    val width: Int,
    val height: Int,
    val bytes: Long,
    val thumbnail: ImageBitmap?,
)

internal data class ImageFit(val left: Float, val top: Float, val width: Float, val height: Float)

internal fun imageFit(width: Int, height: Int, pageWidth: Int, pageHeight: Int, margin: Int): ImageFit {
    val scale = minOf((pageWidth - margin * 2f) / width, (pageHeight - margin * 2f) / height)
    val fittedWidth = width * scale
    val fittedHeight = height * scale
    return ImageFit((pageWidth - fittedWidth) / 2f, (pageHeight - fittedHeight) / 2f, fittedWidth, fittedHeight)
}

internal fun validateImages(inputs: List<ImagePdfInput>): String? = when {
    inputs.size > IMAGE_PDF_MAX_FILES -> "Choose at most 20 images."
    inputs.any { it.width <= 0 || it.height <= 0 || it.width.toLong() * it.height > IMAGE_PDF_MAX_PIXELS } ->
        "Each image must be 16 megapixels or less."
    inputs.sumOf { it.bytes } > IMAGE_PDF_MAX_BYTES -> "Choose images with a combined size of 20 MiB or less."
    inputs.sumOf { it.width.toLong() * it.height } > IMAGE_PDF_TOTAL_PIXELS -> "Choose at most 48 megapixels across all images."
    else -> null
}

internal class ImagePdfFailure(message: String) : Exception(message)

internal interface ImagePdfPort {
    suspend fun pick(handles: List<String>, remaining: Int): List<ImagePdfInput>
    suspend fun create(inputs: List<ImagePdfInput>, options: ImagePdfOptions)
    suspend fun export(destination: String, name: String)
    fun remove(input: ImagePdfInput)
    fun localOutput(): String? = null
    fun clearOutput()
    fun close()
}

internal data class ImagePdfState(
    val images: List<ImagePdfInput> = emptyList(),
    val options: ImagePdfOptions = ImagePdfOptions(),
    val previewId: String? = null,
    val busy: String? = null,
    val canCancel: Boolean = false,
    val error: String? = null,
    val ready: Boolean = false,
    val outputName: String = "",
    val saved: Boolean = false,
)

internal class ImagePdfViewModel(
    private val port: ImagePdfPort,
    private val onExportCompleted: () -> Unit = {},
) : ViewModel() {
    val state = MutableStateFlow(ImagePdfState())
    private var active: Job? = null

    fun add(handles: List<String>) {
        val existing = state.value.images
        if (existing.size >= IMAGE_PDF_MAX_FILES) return
        run("Checking images…") {
            val added = port.pick(handles, IMAGE_PDF_MAX_FILES - existing.size)
            if (added.isEmpty()) return@run
            val combined = existing + added
            validateImages(combined)?.let {
                added.forEach(port::remove)
                throw ImagePdfFailure(it)
            }
            edit(state.value.copy(images = combined, previewId = state.value.previewId ?: combined.first().id))
        }
    }

    fun captureFailure() {
        state.value = state.value.copy(error = "Could not take a photo. You can still choose images from your device.")
    }

    fun changeOptions(options: ImagePdfOptions) {
        if (state.value.busy == null) edit(state.value.copy(options = options))
    }

    fun preview(input: ImagePdfInput) {
        state.value = state.value.copy(previewId = input.id)
    }

    fun move(from: Int, to: Int) {
        val current = state.value
        if (current.busy != null || from !in current.images.indices || to !in current.images.indices) return
        edit(current.copy(images = current.images.toMutableList().apply { add(to, removeAt(from)) }))
    }

    fun remove(index: Int) {
        val current = state.value
        if (current.busy != null || index !in current.images.indices) return
        val item = current.images[index]
        port.remove(item)
        val left = current.images.filterIndexed { i, _ -> i != index }
        edit(current.copy(images = left, previewId = current.previewId.takeUnless { it == item.id } ?: left.firstOrNull()?.id))
    }

    fun create() {
        val snapshot = state.value
        if (snapshot.images.isEmpty() || snapshot.options.margin == null || validateImages(snapshot.images) != null) return
        run("Creating PDF…") {
            port.create(snapshot.images, snapshot.options)
            val name = exportName(snapshot.images.first().name, "image-to-pdf")
            state.value = state.value.copy(ready = true, outputName = name)
        }
    }

    fun save(destination: String) {
        if (!state.value.ready) return
        run("Preparing export…", canCancel = false) {
            port.export(destination, state.value.outputName)
            onExportCompleted()
            state.value = state.value.copy(saved = true)
        }
    }

    fun localOutput(): String? = port.localOutput()

    fun cancel() {
        if (!state.value.canCancel) return
        state.value = state.value.copy(busy = "Canceling…", canCancel = false)
        active?.cancel()
    }

    private fun edit(updated: ImagePdfState) {
        port.clearOutput()
        state.value = updated.copy(ready = false, saved = false, error = null)
    }

    private fun run(label: String, canCancel: Boolean = true, body: suspend () -> Unit) {
        if (state.value.busy != null) return
        state.value = state.value.copy(busy = label, canCancel = canCancel, error = null, saved = false)
        active = viewModelScope.launch {
            try {
                body()
            } catch (error: ImagePdfFailure) {
                state.value = state.value.copy(error = error.message)
            } finally {
                state.value = state.value.copy(busy = null, canCancel = false)
            }
        }
    }

    override fun onCleared() = port.close()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ImagePdfScreen(
    model: ImagePdfViewModel,
    pick: () -> Unit,
    save: () -> Unit,
    download: Boolean = false,
    capture: (() -> Unit)? = null,
    previewResult: ((Int, String) -> PdfFilePreview?)? = null,
    useResult: ((Int, String) -> Unit)? = null,
) {
    val state by model.state.collectAsState()
    val enabled = state.busy == null
    val options = state.options
    ToolkitWorkspace {
        ToolHeading("Image to PDF", "Add JPEG or PNG images. Each image gets its own page.")
        RetroPanel {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val canAdd = enabled && state.images.size < IMAGE_PDF_MAX_FILES
                if (state.images.isEmpty()) Button(pick, enabled = canAdd) { Text("Add images") }
                else OutlinedButton(pick, enabled = canAdd) { Text("Add images") }
                capture?.let { OutlinedButton(it, enabled = canAdd) { Text("Take photo") } }
            }
            state.images.forEachIndexed { index, input ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text("${index + 1}. ${input.name}")
                        Text("${input.width} × ${input.height} px")
                        FlowRow {
                            TextButton({ model.preview(input) }, enabled = enabled) { Text("Preview") }
                            TextButton({ model.move(index, index - 1) }, enabled = enabled && index > 0) { Text("Move up") }
                            TextButton({ model.move(index, index + 1) }, enabled = enabled && index < state.images.lastIndex) { Text("Move down") }
                            TextButton({ model.remove(index) }, enabled = enabled) { Text("Remove") }
                        }
                    }
                }
            }
            if (state.images.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (paper in ImagePaper.entries) {
                        FilterChip(options.paper == paper, { model.changeOptions(options.copy(paper = paper)) },
                            enabled = enabled, label = { Text(paper.label) })
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!options.landscape, { model.changeOptions(options.copy(landscape = false)) },
                        enabled = enabled, label = { Text("Portrait") })
                    FilterChip(options.landscape, { model.changeOptions(options.copy(landscape = true)) },
                        enabled = enabled, label = { Text("Landscape") })
                }
                OutlinedTextField(
                    options.marginText, { model.changeOptions(options.copy(marginText = it)) },
                    label = { Text("Margin (pt)") }, singleLine = true, enabled = enabled,
                    isError = options.margin == null,
                    supportingText = { Text(if (options.margin == null) "Enter a whole-number margin that leaves room for the image." else "Fit image inside margins.") },
                )
                val selected = state.images.indexOfFirst { it.id == state.previewId }
                val thumbnail = state.images.getOrNull(selected)?.thumbnail
                val margin = options.margin
                if (thumbnail != null && margin != null) {
                    Text("Page ${selected + 1} preview", style = MaterialTheme.typography.titleMedium)
                    BoxWithConstraints(
                        Modifier.widthIn(max = 220.dp).fillMaxWidth()
                            .aspectRatio(options.width.toFloat() / options.height)
                            .background(Color.White).border(1.dp, MaterialTheme.colorScheme.outline),
                    ) {
                        val padding = maxWidth * (margin.toFloat() / options.width)
                        Image(thumbnail, "Fitted image on a white PDF page",
                            modifier = Modifier.fillMaxSize().padding(padding), contentScale = ContentScale.Fit)
                    }
                }
                Button(model::create, enabled = enabled && options.margin != null) { Text("Create PDF") }
            }
        }
        state.busy?.let { JobProgress(it, model::cancel.takeIf { state.canCancel }) }
        state.error?.let { ToolMessage(it, error = true) }
        if (state.ready) {
            RetroPanel {
                Text(if (download) "Ready to download" else "Ready to save", style = MaterialTheme.typography.titleLarge)
                PdfResultActions(listOf(state.outputName), enabled, previewResult, useResult)
                Button(save, enabled = enabled) { Text(if (download) "Download PDF" else "Save PDF") }
                if (state.saved) {
                    ToolMessage(if (download) "Download started." else "Saved successfully.")
                    CompletedExportHome()
                }
            }
        }
    }
}
