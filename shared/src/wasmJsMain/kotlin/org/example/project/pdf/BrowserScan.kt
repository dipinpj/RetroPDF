@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package org.example.project.pdf

import androidx.compose.runtime.*
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.io.encoding.Base64
import kotlinx.coroutines.suspendCancellableCoroutine
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.koin.compose.viewmodel.koinViewModel

@JsFun("(workspace, done, fail, canceled) => globalThis.pdfToolkitScan.then(m => m.openScans(workspace, done, fail, canceled)).catch(() => fail('Could not open the file picker.'))")
private external fun openScans(workspace: Boolean, done: (String, Int, Boolean) -> Unit, fail: (String) -> Unit, canceled: () -> Unit)
@JsFun("(number, done, fail) => globalThis.pdfToolkitScan.then(m => m.readScan(number, done, fail)).catch(() => fail('Could not read this page.'))")
private external fun readScan(number: Int, done: (Int, Int, String) -> Unit, fail: (String) -> Unit)
@JsFun("(width, height, bytes, small, done, fail) => globalThis.pdfToolkitScan.then(m => m.encodeScan(width, height, bytes, small, done, fail)).catch(() => fail('Could not encode this scan.'))")
private external fun encodeScan(width: Int, height: Int, bytes: String, small: Boolean, done: (String) -> Unit, fail: (String) -> Unit)
@JsFun("(number, done, fail) => globalThis.pdfToolkitScan.then(m => m.scanHasText(number, done, fail)).catch(() => fail('Could not check the text layer.'))")
private external fun scanHasText(number: Int, done: (Boolean) -> Unit, fail: (String) -> Unit)
@JsFun("(width, height, bytes, language, done, fail) => globalThis.pdfToolkitScan.then(m => m.recognizeScan(width, height, bytes, language, done, fail)).catch(() => fail('Could not start OCR.'))")
private external fun recognizeScan(width: Int, height: Int, bytes: String, language: String, done: (String, String, Int) -> Unit, fail: (String) -> Unit)
@JsFun("(preserve, done, fail) => globalThis.pdfToolkitScan.then(m => m.startScanPdf(preserve, done, fail)).catch(() => fail('Could not start the PDF.'))")
private external fun startScanPdf(preserve: Boolean, done: () -> Unit, fail: (String) -> Unit)
@JsFun("(number, width, height, png, packed, done, fail) => globalThis.pdfToolkitScan.then(m => m.appendScanPage(number, width, height, png, packed, done, fail)).catch(() => fail('Could not add the page.'))")
private external fun appendScanPage(number: Int, width: Int, height: Int, png: String, packed: String, done: () -> Unit, fail: (String) -> Unit)
@JsFun("(done, fail) => globalThis.pdfToolkitScan.then(m => m.finishScanPdf(done, fail)).catch(() => fail('Could not finish the PDF.'))")
private external fun finishScanPdf(done: () -> Unit, fail: (String) -> Unit)
@JsFun("(text, done, fail) => globalThis.pdfToolkitScan.then(m => { m.stageScanText(text); done(); }).catch(() => fail('Could not prepare the text file.'))")
private external fun stageScanText(text: String, done: () -> Unit, fail: (String) -> Unit)
@JsFun("(name, mime, done, fail) => globalThis.pdfToolkitScan.then(m => m.saveScan(name, mime) ? done() : fail('Could not download the file.')).catch(() => fail('Could not download the file.'))")
private external fun saveScan(name: String, mime: String, done: () -> Unit, fail: (String) -> Unit)
@JsFun("() => globalThis.pdfToolkitScan.then(m => m.cancelScan())")
private external fun cancelScan()
@JsFun("() => globalThis.pdfToolkitScan.then(m => m.clearScanOutput())")
private external fun clearScanOutput()
@JsFun("() => globalThis.pdfToolkitScan.then(m => m.closeScan())")
private external fun closeScan()
@JsFun("(name) => globalThis.pdfToolkitScan.then(m => m.previewScan(name))")
private external fun previewScan(name: String)
@JsFun("(name, done, fail) => globalThis.pdfToolkitScan.then(m => m.useScan(name, done, fail)).catch(() => fail('processing-failed'))")
private external fun useScan(name: String, done: (String) -> Unit, fail: (String) -> Unit)

private suspend fun <T> scanRequest(begin: ((T) -> Unit, (String) -> Unit) -> Unit): T =
    suspendCancellableCoroutine { result ->
        result.invokeOnCancellation { cancelScan() }
        begin({ if (result.isActive) result.resume(it) },
            { if (result.isActive) result.resumeWithException(ScanProblem(it)) })
    }

internal class BrowserScanPort : ScanPort {
    override suspend fun open(handles: List<String>, name: String, workspace: Boolean): ScanInput? =
        scanRequest { ok, fail -> openScans(workspace, { filename, count, pdf -> ok(ScanInput(filename, count, pdf)) }, fail, { ok(null) }) }

    override suspend fun raster(number: Int): ScanRaster = scanRequest { ok, fail ->
        readScan(number, { w, h, encoded ->
            try { ok(ScanRaster(w, h, Base64.decode(encoded))) }
            catch (_: Exception) { fail("Could not read this scan.") }
        }, fail)
    }

    private suspend fun encode(raster: ScanRaster, thumbnail: Boolean): ByteArray = scanRequest { ok, fail ->
        encodeScan(raster.width, raster.height, Base64.encode(raster.rgb), thumbnail, { encoded ->
            try { ok(Base64.decode(encoded)) } catch (_: Exception) { fail("Could not encode this scan.") }
        }, fail)
    }
    override suspend fun png(raster: ScanRaster) = encode(raster, false)
    override suspend fun thumbnail(raster: ScanRaster) = encode(raster, true).decodeToImageBitmap()

    override suspend fun hasText(number: Int): Boolean = scanRequest { ok, fail -> scanHasText(number, ok, fail) }

    override suspend fun recognize(raster: ScanRaster, language: ScanLanguage): ScanRecognition = scanRequest { ok, fail ->
        recognizeScan(raster.width, raster.height, Base64.encode(raster.rgb), language.code, { text, encoded, confidence ->
            try {
                val words = if (encoded.isBlank()) emptyList() else encoded.split('\u001e').map { line ->
                    val f = line.split('\u001f', limit = 5)
                    ScanWord(f[4], f[0].toDouble(), f[1].toDouble(), f[2].toDouble(), f[3].toDouble())
                }
                ok(ScanRecognition(text, words, confidence.takeIf { it in 0..100 }))
            } catch (_: Exception) { fail("Could not read the OCR text positions.") }
        }, fail)
    }

    override suspend fun stagePdf(pages: List<ScanPdfPage>, preservePdf: Boolean) {
        try {
            scanRequest<Unit> { ok, fail -> startScanPdf(preservePdf, { ok(Unit) }, fail) }
            for (page in pages) {
                val packed = page.words.joinToString(",", "[", "]") { word ->
                    "[${word.left},${word.top},${word.right},${word.bottom},${word.text.jsonString()}]"
                }
                scanRequest<Unit> { ok, fail ->
                    appendScanPage(page.number, page.width, page.height, page.png?.let { Base64.encode(it) }.orEmpty(),
                        packed, { ok(Unit) }, fail)
                }
            }
            scanRequest<Unit> { ok, fail -> finishScanPdf({ ok(Unit) }, fail) }
        } catch (error: Exception) {
            cancelScan()
            throw error
        }
    }

    override suspend fun stageText(text: String): Unit = scanRequest { ok, fail -> stageScanText(text, { ok(Unit) }, fail) }
    override suspend fun save(destination: String, outcome: ScanResult): Unit =
        scanRequest { ok, fail -> saveScan(outcome.name, outcome.mode.mime, { ok(Unit) }, fail) }

    override fun clearOutput() = clearScanOutput()
    override fun close() = closeScan()
}

@Composable
internal fun BrowserScan(workspace: BrowserWorkspace, model: ScanViewModel = koinViewModel()) {
    val source = workspace.selected
    val home = LocalContinueAtHome.current
    LaunchedEffect(source?.id) { source?.let { model.open(emptyList(), it.name, workspace = true) } }
    ScanScreen(model, { model.open(emptyList()) }, { model.save("") },
        preview = { name -> browserFilePreview(name, "scan") { previewScan(name) } },
        use = { name -> useScan(name, { workspace.accept(it); home() }, workspace::fail) }, web = true)
    BrowserWorkspaceError(workspace)
}
