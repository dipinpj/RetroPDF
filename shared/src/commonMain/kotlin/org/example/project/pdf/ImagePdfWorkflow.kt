package org.example.project.pdf

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.style.TextOverflow
import kotlin.math.roundToInt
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
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                state.value = state.value.copy(error = "Could not create the PDF. Check the images and try again.")
            } finally {
                state.value = state.value.copy(busy = null, canCancel = false)
            }
        }
    }

    override fun onCleared() = port.close()
}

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
    val goHome = LocalCompletedExportHome.current
    val canAdd = enabled && state.images.size < IMAGE_PDF_MAX_FILES
    ToolkitWorkspace(bottomBar = if (state.images.isEmpty() && state.busy == null) null else { {
        when {
            state.ready && state.saved -> ToolActionBar(
                if (goHome != null) "Done" else "Saved", { goHome?.invoke() }, goHome != null, icon = ToolkitIcons.Check,
            )
            state.ready -> ToolActionBar(if (download) "Download PDF" else "Save PDF", save, enabled, busy = state.busy)
            else -> ToolActionBar(
                "Create PDF · ${state.images.size} ${if (state.images.size == 1) "page" else "pages"}",
                model::create, enabled && options.margin != null && state.images.isNotEmpty(),
                busy = state.busy, onCancel = model::cancel.takeIf { state.canCancel },
            )
        }
    } }) {
        ToolHeading("Image to PDF", if (state.images.size > 1) "Drag images into page order." else "Each image becomes a page.")
        if (state.images.isEmpty()) {
            ChooseFileCard("Add photos or images", "Choose images", pick, canAdd, ToolkitIcons.Image,
                secondary = if (capture != null) { {
                    OutlinedButton(capture, Modifier.heightIn(min = 48.dp), enabled = canAdd) {
                        Icon(ToolkitIcons.Camera, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Camera")
                    }
                } } else null)
        } else {
            ReorderableColumn(state.images, { it.id }, model::move, enabled) { input, index, _, handle ->
                ImageItem(input, index, input.id == state.previewId, enabled, handle, { model.preview(input) }) {
                    model.remove(index)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(pick, enabled = canAdd) {
                    Icon(ToolkitIcons.Plus, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add images")
                }
                capture?.let { take ->
                    TextButton(take, enabled = canAdd) {
                        Icon(ToolkitIcons.Camera, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Camera")
                    }
                }
            }
            RetroPanel {
                val selected = state.images.firstOrNull { it.id == state.previewId } ?: state.images.first()
                PagePreview(selected.thumbnail, options)
                SegmentedControl(ImagePaper.entries.map { it.label }, ImagePaper.entries.indexOf(options.paper),
                    { model.changeOptions(options.copy(paper = ImagePaper.entries[it])) }, enabled)
                SegmentedControl(listOf("Portrait", "Landscape"), if (options.landscape) 1 else 0,
                    { model.changeOptions(options.copy(landscape = it == 1)) }, enabled)
                val margin = options.margin ?: 0
                SliderRow("Margin", margin.toFloat(), 0f..72f, "$margin pt", enabled) {
                    model.changeOptions(options.copy(marginText = it.roundToInt().toString()))
                }
            }
        }
        state.error?.let { ToolMessage(it, error = true) }
        if (state.ready) {
            Column(Modifier.revealOnAppear(state.outputName), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PdfResultActions(listOf(state.outputName), enabled, previewResult, useResult)
                if (state.saved) ToolMessage(if (download) "Download started." else "Saved successfully.")
            }
        }
    }
}

@Composable
private fun ImageItem(
    input: ImagePdfInput,
    index: Int,
    showing: Boolean,
    enabled: Boolean,
    handle: Modifier,
    show: () -> Unit,
    remove: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val edge by androidx.compose.animation.animateColorAsState(
        if (showing) colors.secondary else colors.outlineVariant, label = "image-edge")
    Surface(
        onClick = show, enabled = enabled, modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large, color = colors.surface,
        border = androidx.compose.foundation.BorderStroke(if (showing) 1.5.dp else 1.dp, edge),
    ) {
        Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)).background(colors.surfaceContainer),
                contentAlignment = Alignment.Center) {
                input.thumbnail?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            }
            Column(Modifier.weight(1f)) {
                Text("Page ${index + 1}", style = MaterialTheme.typography.titleSmall)
                Text(input.name, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(remove, enabled = enabled) {
                Icon(ToolkitIcons.Close, "Remove ${input.name}", Modifier.size(20.dp), tint = colors.onSurfaceVariant)
            }
            DragGrip(handle)
        }
    }
}

/** The chosen image fitted onto the page; paper, orientation and margin animate. */
@Composable
private fun PagePreview(thumbnail: ImageBitmap?, options: ImagePdfOptions) {
    val ratio by androidx.compose.animation.core.animateFloatAsState(
        options.width.toFloat() / options.height, Motion.emphasized(), label = "paper")
    val inset by androidx.compose.animation.core.animateFloatAsState(
        (options.margin ?: 0).toFloat() / options.width, Motion.smooth(), label = "margin")
    Box(Modifier.fillMaxWidth().height(260.dp), contentAlignment = Alignment.Center) {
        BoxWithConstraints(
            Modifier.fillMaxHeight().aspectRatio(ratio).shadow(6.dp, RoundedCornerShape(6.dp))
                .background(Color.White, RoundedCornerShape(6.dp)),
        ) {
            thumbnail?.let {
                Image(it, "Image placed on the page", Modifier.fillMaxSize().padding(maxWidth * inset),
                    contentScale = ContentScale.Fit)
            }
        }
    }
}
