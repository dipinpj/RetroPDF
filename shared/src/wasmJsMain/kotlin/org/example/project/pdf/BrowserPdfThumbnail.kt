@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package org.example.project.pdf

import org.jetbrains.compose.resources.decodeToImageBitmap
import kotlin.coroutines.resume
import kotlin.io.encoding.Base64
import kotlinx.coroutines.suspendCancellableCoroutine

@JsFun("(id, mode, index, input, page, done) => globalThis.pdfToolkitReady.then(m => m.thumbnailPdf(id, mode, index, input, page, done)).catch(() => done(''))")
private external fun thumbnailPdf(id: Int, mode: String, index: Int, input: String, page: Int, done: (String) -> Unit)

@JsFun("(id, done) => globalThis.pdfToolkitImages.then(m => m.thumbnailImagePdf(id, done)).catch(() => done(''))")
private external fun thumbnailImagePdf(id: Int, done: (String) -> Unit)

@JsFun("(id) => globalThis.pdfToolkitReady.then(m => m.cancelPdfThumbnail(id))")
private external fun cancelPdfThumbnail(id: Int)

private var thumbnailRequest = 0

internal fun browserFilePreview(
    key: Any,
    mode: String,
    index: Int = -1,
    input: String = "",
    page: Int = 1,
    open: () -> Unit,
) = PdfFilePreview(key, {
    val id = ++thumbnailRequest
    suspendCancellableCoroutine { result ->
        result.invokeOnCancellation { cancelPdfThumbnail(id) }
        val done: (String) -> Unit = { encoded ->
            if (result.isActive) {
                val bitmap = if (encoded.isBlank()) null
                    else runCatching { Base64.decode(encoded).decodeToImageBitmap() }.getOrNull()
                result.resume(bitmap)
            }
        }
        if (mode == "images") thumbnailImagePdf(id, done)
        else thumbnailPdf(id, mode, index, input, page, done)
    }
}, open)
