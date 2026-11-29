@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package org.example.project.pdf

import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.io.encoding.Base64
import kotlinx.coroutines.suspendCancellableCoroutine
import org.jetbrains.compose.resources.decodeToImageBitmap

@JsFun("(max, capture, item, done, fail) => globalThis.pdfToolkitImages.then(m => m.chooseImages(max, capture, item, done, fail)).catch(() => fail('processing-failed'))")
private external fun chooseImages(
    max: Int,
    capture: Boolean,
    item: (String, String, Int, Int, Int, String) -> Unit,
    done: () -> Unit,
    fail: (String) -> Unit,
)

@JsFun("(ids, width, height, margin, done, fail) => globalThis.pdfToolkitImages.then(m => m.createImagePdf(ids, width, height, margin, done, fail)).catch(() => fail('processing-failed'))")
private external fun createImagePdf(ids: String, width: Int, height: Int, margin: Int, done: () -> Unit, fail: (String) -> Unit)

@JsFun("(name, done, fail) => globalThis.pdfToolkitImages.then(m => m.exportImagePdf(name, done, fail)).catch(() => fail('processing-failed'))")
private external fun exportImagePdf(name: String, done: () -> Unit, fail: (String) -> Unit)

@JsFun("(id) => globalThis.pdfToolkitImages.then(m => m.removeImage(id))")
private external fun removeImage(id: String)

@JsFun("() => globalThis.pdfToolkitImages.then(m => m.clearImagePdf())")
private external fun clearImagePdf()

@JsFun("() => globalThis.pdfToolkitImages.then(m => m.cancelImageJob())")
private external fun cancelImageJob()

@JsFun("() => globalThis.pdfToolkitImages.then(m => m.closeImagePdf())")
private external fun closeImagePdf()

internal class BrowserImagePdfPort : ImagePdfPort {
    override suspend fun pick(handles: List<String>, remaining: Int): List<ImagePdfInput> = suspendCancellableCoroutine { result ->
        val selected = mutableListOf<ImagePdfInput>()
        result.invokeOnCancellation {
            cancelImageJob()
            selected.forEach { removeImage(it.id) }
        }
        chooseImages(
            remaining, handles.isNotEmpty(),
            { id, name, width, height, bytes, image ->
                if (result.isActive) {
                    val thumbnail = runCatching { Base64.decode(image).decodeToImageBitmap() }.getOrNull()
                    selected += ImagePdfInput(id, name, width, height, bytes.toLong(), thumbnail)
                } else removeImage(id)
            },
            { if (result.isActive) result.resume(selected.toList()) },
            { code ->
                selected.forEach { removeImage(it.id) }
                if (result.isActive) result.resumeWithException(failure(code))
            },
        )
    }

    override suspend fun create(inputs: List<ImagePdfInput>, options: ImagePdfOptions) = suspendCancellableCoroutine { result ->
        val margin = options.margin ?: throw ImagePdfFailure("Enter a margin that fits the page.")
        result.invokeOnCancellation { cancelImageJob() }
        createImagePdf(
            inputs.joinToString(",") { it.id }, options.width, options.height, margin,
            { if (result.isActive) result.resume(Unit) },
            { if (result.isActive) result.resumeWithException(failure(it)) },
        )
    }

    override suspend fun export(destination: String, name: String) = suspendCancellableCoroutine { result ->
        exportImagePdf(
            name,
            { if (result.isActive) result.resume(Unit) },
            { if (result.isActive) result.resumeWithException(failure(it)) },
        )
    }

    override fun remove(input: ImagePdfInput) = removeImage(input.id)
    override fun clearOutput() = clearImagePdf()
    override fun close() = closeImagePdf()

    private fun failure(code: String) = ImagePdfFailure(when (code) {
        "pixel-limit" -> "Each image must be 16 megapixels or less."
        "total-pixels" -> "Choose at most 48 megapixels across all images."
        "byte-limit" -> "Choose images with a combined size of 20 MiB or less."
        "image-count" -> "Choose at most 20 images in total."
        "invalid-image" -> "Choose valid JPEG or PNG images."
        "output-limit" -> "The output exceeds 40 MiB. Use fewer or smaller images."
        else -> "Could not finish this operation. Try again."
    })
}
