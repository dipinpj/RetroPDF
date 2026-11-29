@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)
package org.example.project.pdf

import androidx.compose.runtime.*
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.io.encoding.Base64
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.yield
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.koin.compose.viewmodel.koinViewModel

@JsFun("(workspace, opened, fail, canceled) => globalThis.pdfToolkitReady.then(m => workspace ? m.openWorkspacePdf('export', opened, fail) : m.pickPdf('export', opened, fail, canceled)).catch(() => fail('unreadable-input'))")
private external fun openExport(workspace: Boolean, opened: (String, Int, String) -> Unit, fail: (String) -> Unit, canceled: () -> Unit)

@JsFun("() => globalThis.pdfToolkitReady.then(m => m.cancelPdfJob('export'))")
private external fun cancelExportOpen()

@JsFun("(selection, dpi, quality, raster, mime, table, item, done, fail) => globalThis.pdfToolkitExport.then(m => m.collectExport(selection, dpi, quality, raster, mime, table, item, done, fail)).catch(() => fail('Could not start the local exporter.'))")
private external fun collectExport(
    selection: String, dpi: Int, quality: Int, raster: Boolean, mime: String, table: Boolean,
    item: (Int, Double, Double, String, String, String, String) -> Unit, done: () -> Unit, fail: (String) -> Unit,
)
@JsFun("() => globalThis.pdfToolkitExport.then(m => m.cancelExport())")
private external fun cancelExport()
@JsFun("(ready) => globalThis.pdfToolkitExport.then(m => ready(m.supportsWebp())).catch(() => ready(false))")
private external fun webpExport(ready: (Boolean) -> Unit)
@JsFun("(done) => globalThis.pdfToolkitExport.then(m => { m.beginExportStage(); done(true); }).catch(() => done(false))")
private external fun beginStage(done: (Boolean) -> Unit)
@JsFun("(name, bytes, done) => globalThis.pdfToolkitExport.then(m => { m.addExportPart(name, bytes); done(true); }).catch(() => done(false))")
private external fun stagePart(name: String, bytes: String, done: (Boolean) -> Unit)
@JsFun("(archive, done) => globalThis.pdfToolkitExport.then(m => done(m.finishExportStage(archive))).catch(() => done(false))")
private external fun finishStage(archive: Boolean, done: (Boolean) -> Unit)
@JsFun("(name, mime, done) => globalThis.pdfToolkitExport.then(m => done(m.saveExport(name, mime))).catch(() => done(false))")
private external fun saveExport(name: String, mime: String, done: (Boolean) -> Unit)
@JsFun("() => globalThis.pdfToolkitExport.then(m => m.clearExport())")
private external fun clearExport()
@JsFun("(name) => globalThis.pdfToolkitReady.then(m => m.previewStagedPdf('export', -1, name))")
private external fun previewExportSource(name: String)

internal class BrowserPdfExportPort : PdfExportPort {
    override suspend fun open(handle: String, name: String): ExportSource? = suspendCancellableCoroutine { result ->
        result.invokeOnCancellation { cancelExportOpen() }
        openExport(handle.isNotBlank(), { filename, count, _ ->
            if (result.isActive) result.resume(ExportSource(filename, count, "export"))
        }, { code ->
            if (result.isActive) result.resumeWithException(PdfExportProblem(when (code) {
                "protected-input" -> "Unlock the PDF with the password tool first."
                "limit-exceeded" -> "Choose a PDF of 20 MiB or less."
                else -> "Could not open this PDF."
            }))
        }, { if (result.isActive) result.resume(null) })
    }

    override suspend fun collect(source: ExportSource, indices: List<Int>, options: ExportOptions): List<ExportPage> =
        suspendCancellableCoroutine { result ->
            result.invokeOnCancellation { cancelExport() }
            val pages = mutableListOf<ExportPage>()
            collectExport(indices.joinToString(","), options.dpi, options.quality, options.raster,
                if (options.format.imageFile) options.format.mime else "image/png", options.format.table,
                { number, width, height, text, encoded, image, thumbnail ->
                    if (result.isActive) {
                        try {
                            val runs = if (encoded.isEmpty()) emptyList() else encoded.split('\u001e').map { run ->
                                val parts = run.split('\u001f', limit = 5)
                                ExportTextRun(parts[4], parts[0].toDouble(), parts[1].toDouble(), parts[2].toDouble(), parts[3].toDouble())
                            }
                            val bytes = image.takeIf(String::isNotBlank)?.let(Base64::decode)
                            val artifact = if (options.format == PdfExportFormat.Tiff && bytes != null) {
                                val (w, h) = exportPixels(width, height, options.dpi)
                                require(bytes.size == w * h * 3)
                                encodeExportTiff(w, h, options.dpi) { row, target, offset ->
                                    val from = row * w * 3
                                    bytes.copyInto(target, offset, from, from + w * 3)
                                }
                            } else bytes
                            pages += ExportPage(number, width, height, text, runs, artifact,
                                thumbnail.takeIf(String::isNotBlank)?.let(Base64::decode))
                        } catch (_: Exception) {
                            result.resumeWithException(PdfExportProblem("Could not read the page data."))
                        }
                    }
                }, { if (result.isActive) result.resume(pages) },
                { if (result.isActive) result.resumeWithException(PdfExportProblem(it)) })
        }

    override suspend fun stage(parts: List<ExportPart>, archive: Boolean) {
        checked(::beginStage)
        try {
            for (part in parts) {
                yield()
                checked { done -> stagePart(part.path, Base64.encode(part.bytes), done) }
            }
            checked { done -> finishStage(archive, done) }
        } catch (error: Exception) {
            cancelExport()
            throw error
        }
    }

    override suspend fun save(destination: String, name: String, mime: String) =
        checked { done -> saveExport(name, mime, done) }

    private suspend fun checked(begin: ((Boolean) -> Unit) -> Unit): Unit = suspendCancellableCoroutine { result ->
        result.invokeOnCancellation { cancelExport() }
        begin { if (result.isActive) {
            if (it) result.resume(Unit) else result.resumeWithException(PdfExportProblem("Could not prepare or save the export."))
        } }
    }
    override fun preview(bytes: ByteArray) = runCatching { bytes.decodeToImageBitmap() }.getOrNull()
    override fun clear() = clearExport()
}

@Composable
internal fun BrowserPdfExport(workspace: BrowserWorkspace, model: PdfExportViewModel = koinViewModel()) {
    val current = workspace.selected
    var webp by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { webpExport { webp = it } }
    LaunchedEffect(current?.id) { current?.let { model.open(it.handle, it.name) } }
    PdfExportScreen(model, { model.open("") }, { model.save("") }, web = true, webp = webp,
        sourcePreview = { browserFilePreview(it, "export") { previewExportSource(it.name) } })
}
