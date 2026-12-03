@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)
package org.example.project.pdf

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.io.encoding.Base64
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.yield
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.koin.compose.viewmodel.koinViewModel

@JsFun("(side, workspace, done, fail, canceled) => globalThis.pdfToolkitInspection.then(m => m.openInspection(side, workspace, done, fail, canceled)).catch(() => fail('Could not open this PDF.'))")
private external fun openInspection(side: Int, workspace: Boolean, done: (String, Int, String) -> Unit, fail: (String) -> Unit, canceled: () -> Unit)
@JsFun("(id, plan, done, fail) => globalThis.pdfToolkitInspection.then(m => m.inspectDocument(id, plan, done, fail)).catch(() => fail('Could not inspect this PDF.'))")
private external fun inspectDocument(id: String, plan: String, done: (String) -> Unit, fail: (String) -> Unit)
@JsFun("(id, pages, done, fail) => globalThis.pdfToolkitInspection.then(m => m.inspectionText(id, pages, done, fail)).catch(() => fail('Could not read selectable text.'))")
private external fun inspectionText(id: String, pages: String, done: (String) -> Unit, fail: (String) -> Unit)
@JsFun("(id, page, edge, done, fail) => globalThis.pdfToolkitInspection.then(m => m.inspectionRaster(id, page, edge, done, fail)).catch(() => fail('Could not render this page.'))")
private external fun inspectionRaster(id: String, page: Int, edge: Int, done: (Int, Int, Double, Double, String) -> Unit, fail: (String) -> Unit)
@JsFun("(w, h, data, done, fail) => globalThis.pdfToolkitInspection.then(m => done(m.comparisonPicture(w, h, data))).catch(() => fail('Could not prepare the page preview.'))")
private external fun comparisonPicture(w: Int, h: Int, data: String, done: (String) -> Unit, fail: (String) -> Unit)
@JsFun("(done, fail) => globalThis.pdfToolkitInspection.then(m => { m.initInspectionStage(); done(); }).catch(() => fail('Could not start the export.'))")
private external fun initStage(done: () -> Unit, fail: (String) -> Unit)
@JsFun("(path, value, done, fail) => globalThis.pdfToolkitInspection.then(m => { m.addInspectionEntry(path, value); done(); }).catch(() => fail('Could not prepare the export.'))")
private external fun stageEntry(path: String, value: String, done: () -> Unit, fail: (String) -> Unit)
@JsFun("(archive, done, fail) => globalThis.pdfToolkitInspection.then(m => { m.finishInspectionStage(archive); done(); }).catch(() => fail('Could not finish the export.'))")
private external fun finishStage(archive: Boolean, done: () -> Unit, fail: (String) -> Unit)
@JsFun("(name, mime, done, fail) => globalThis.pdfToolkitInspection.then(m => m.saveInspection(name, mime) ? done() : fail('Could not download this file.')).catch(() => fail('Could not download this file.'))")
private external fun saveInspection(name: String, mime: String, done: () -> Unit, fail: (String) -> Unit)
@JsFun("() => globalThis.pdfToolkitInspection.then(m => m.clearInspection())")
private external fun clearInspection()
@JsFun("() => globalThis.pdfToolkitInspection.then(m => m.cancelInspection())")
private external fun cancelInspection()
@JsFun("() => globalThis.pdfToolkitInspection.then(m => m.closeInspection())")
private external fun closeInspection()
@JsFun("(id, name) => globalThis.pdfToolkitInspection.then(m => m.previewInspection(id, name))")
internal external fun previewInspection(id: String, name: String)

internal suspend fun <T> inspectionRequest(start: ((T) -> Unit, (String) -> Unit) -> Unit): T =
    suspendCancellableCoroutine { result ->
        result.invokeOnCancellation { cancelInspection() }
        start({ if (result.isActive) result.resume(it) }, { if (result.isActive) result.resumeWithException(InspectionProblem(it)) })
    }

private fun decode(value: String) = Base64.decode(value).decodeToString()

internal class BrowserInspectionPort : InspectionPort {
    override suspend fun open(side: Int, handle: String, name: String, workspace: Boolean): InspectSource? =
        inspectionRequest { done, fail ->
            openInspection(side, workspace, { filename, count, id -> done(InspectSource(filename, id, count)) }, fail, { done(null) })
        }

    internal suspend fun publishing(source: InspectSource, edit: String = ""): String =
        inspectionRequest { done, fail -> inspectDocument(source.handle, "{\"mode\":\"Publishing\"$edit}", done, fail) }

    private suspend fun scan(source: InspectSource, mode: InspectionMode, pages: List<Int>, extra: String = ""): String =
        inspectionRequest { done, fail ->
            val plan = "{\"mode\":${inspectionJson(mode.name)},\"pages\":[${pages.joinToString(",")}]$extra}"
            inspectDocument(source.handle, plan, done, fail)
        }

    override suspend fun inventory(source: InspectSource, mode: InspectionMode, pages: List<Int>): InspectionInventory {
        val rows = scan(source, mode, pages).lineSequence().filter(String::isNotBlank).toList()
        val notice = "Only the first $INSPECTION_ROWS items are listed.".takeIf { rows.size >= INSPECTION_ROWS }
        return if (mode == InspectionMode.Details) InspectionInventory(details = rows.map { row ->
            val f = row.split('\t', limit = 4)
            val type = f[0]
            val value = decode(f[3])
            InspectRow(type.removeSuffix("Uri"), f[1].toIntOrNull(), decode(f[2]), if (type.endsWith("Uri")) safeInspectionLink(value) else value)
        }, notice = notice) else {
            val used = mutableSetOf<String>()
            InspectionInventory(assets = rows.mapIndexed { i, row ->
                val f = row.split('\t', limit = 5)
                val raw = decode(f[1])
                InspectAsset(f[0], if (mode == InspectionMode.Attachments) safeAttachmentName(raw, i + 1, used) else raw,
                    decode(f[2]), f[3] == "1", f[4].toIntOrNull())
            }, notice = notice)
        }
    }

    override suspend fun asset(source: InspectSource, mode: InspectionMode, pages: List<Int>, keys: List<String>, jpeg: Boolean): List<ExportPart> {
        val extra = ",\"keys\":${keys.joinToString(",", "[", "]", transform = ::inspectionJson)},\"jpeg\":$jpeg"
        return scan(source, mode, pages, extra).lineSequence().filter(String::isNotBlank).map {
            val f = it.split('\t', limit = 2)
            ExportPart(decode(f[0]), Base64.decode(f[1]))
        }.toList()
    }

    override suspend fun text(source: InspectSource, pages: List<Int>): Map<Int, String> =
        inspectionRequest<String> { done, fail -> inspectionText(source.handle, pages.joinToString(","), done, fail) }
            .lineSequence().filter(String::isNotBlank).associate {
                it.substringBefore('\t').toInt() to decode(it.substringAfter('\t'))
            }

    override suspend fun raster(source: InspectSource, page: Int, edge: Int): ComparisonRaster = inspectionRequest { done, fail ->
        inspectionRaster(source.handle, page, edge, { w, h, width, height, data ->
            try { done(ComparisonRaster(ScanRaster(w, h, Base64.decode(data)), width, height)) }
            catch (_: Exception) { fail("Could not read the rendered pixels.") }
        }, fail)
    }

    override suspend fun thumbnail(raster: ScanRaster) =
        inspectionRequest<String> { done, fail -> comparisonPicture(raster.width, raster.height, Base64.encode(raster.rgb), done, fail) }
            .let { picture(Base64.decode(it)) }

    override fun picture(bytes: ByteArray) = runCatching { bytes.decodeToImageBitmap() }.getOrNull()
    override suspend fun stage(parts: List<ExportPart>, archive: Boolean) {
        inspectionRequest<Unit> { done, fail -> initStage({ done(Unit) }, fail) }
        for (part in parts) {
            yield()
            inspectionRequest<Unit> { done, fail -> stageEntry(part.path, Base64.encode(part.bytes), { done(Unit) }, fail) }
        }
        inspectionRequest<Unit> { done, fail -> finishStage(archive, { done(Unit) }, fail) }
    }
    override suspend fun save(destination: String, result: InspectionResult): Unit =
        inspectionRequest { done, fail -> saveInspection(result.name, result.mime, { done(Unit) }, fail) }
    override fun clear() = clearInspection()
    override fun close() = closeInspection()
}

@Composable
internal fun BrowserInspection(workspace: BrowserWorkspace, model: InspectionViewModel = koinViewModel()) {
    val selected = workspace.selected
    LaunchedEffect(selected?.id) { selected?.let { model.open(0, it.handle, it.name, workspace = true) } }
    InspectionScreen(model, { side -> model.open(side, "") }, { model.save("") }, { source ->
        browserFilePreview(source.handle, "inspection", input = source.handle) { previewInspection(source.handle, source.name) }
    }, web = true)
}
