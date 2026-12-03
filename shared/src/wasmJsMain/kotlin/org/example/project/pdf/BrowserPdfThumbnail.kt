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

@JsFun("(id, done) => globalThis.pdfToolkitConversion.then(m => m.thumbnailConversion(id, done)).catch(() => done(''))")
private external fun thumbnailConversion(id: Int, done: (String) -> Unit)

@JsFun("(id, done) => globalThis.pdfToolkitScan.then(m => m.thumbnailScan(id, done)).catch(() => done(''))")
private external fun thumbnailScan(id: Int, done: (String) -> Unit)

@JsFun("(id, page, source, done) => globalThis.pdfToolkitForms.then(m => m.thumbnailForm(id, page, source, done)).catch(() => done(''))")
private external fun thumbnailForm(id: Int, page: Int, source: Boolean, done: (String) -> Unit)

@JsFun("(id, input, done) => globalThis.pdfToolkitInspection.then(m => m.thumbnailInspection(id, input, done)).catch(() => done(''))")
private external fun thumbnailInspection(id: Int, input: String, done: (String) -> Unit)

@JsFun("(id, done) => globalThis.pdfToolkitInspection.then(m => m.thumbnailPublished(id, done)).catch(() => done(''))")
private external fun thumbnailPublished(id: Int, done: (String) -> Unit)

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
        else if (mode == "forms-source" || mode == "forms-result") thumbnailForm(id, page, mode == "forms-source", done)
        else if (mode == "published") thumbnailPublished(id, done)
        else if (mode == "inspection") thumbnailInspection(id, input, done)
        else if (mode == "scan") thumbnailScan(id, done)
        else if (mode == "conversion") thumbnailConversion(id, done)
        else thumbnailPdf(id, mode, index, input, page, done)
    }
}, open)
