@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)
package org.example.project.pdf

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlin.io.encoding.Base64
import org.koin.compose.viewmodel.koinViewModel

@JsFun("(w, h, data, done, fail) => globalThis.pdfToolkitInspection.then(m => done(m.comparisonPicture(w, h, data, 'image/jpeg'))).catch(() => fail('Could not prepare the archival image.'))")
private external fun archiveJpeg(w: Int, h: Int, data: String, done: (String) -> Unit, fail: (String) -> Unit)
@JsFun("(data, done, fail) => globalThis.pdfToolkitInspection.then(m => { m.stagePublished(data); done(); }).catch(() => fail('Could not stage the result.'))")
private external fun stagePublished(data: String, done: () -> Unit, fail: (String) -> Unit)
@JsFun("(name, pdf, done, fail) => globalThis.pdfToolkitInspection.then(m => m.savePublished(name, pdf) ? done() : fail('Could not download this file.')).catch(() => fail('Could not download this file.'))")
private external fun savePublished(name: String, pdf: Boolean, done: () -> Unit, fail: (String) -> Unit)
@JsFun("() => globalThis.pdfToolkitInspection.then(m => m.clearPublished())")
private external fun clearPublished()
@JsFun("(id) => globalThis.pdfToolkitInspection.then(m => m.closePublished(id))")
private external fun closePublished(id: String)
@JsFun("(name) => globalThis.pdfToolkitInspection.then(m => m.previewPublished(name))")
private external fun previewPublished(name: String)
@JsFun("(name, done, fail) => globalThis.pdfToolkitInspection.then(m => m.usePublished(name, done, fail)).catch(() => fail('processing-failed'))")
private external fun usePublished(name: String, done: (String) -> Unit, fail: (String) -> Unit)

internal class BrowserPublishingPort : PublishingPort {
    private val inspection = BrowserInspectionPort()
    private var input = ""

    override suspend fun open(handle: String, name: String, workspace: Boolean): InspectSource? =
        inspection.open(2, handle, name, workspace)?.also { input = it.handle }

    override suspend fun inspect(source: InspectSource): PublishingInventory {
        var editable = false
        var hasTree = false
        val tags = mutableListOf<PublishingTag>()
        val checks = mutableListOf<InspectRow>()
        for (line in inspection.publishing(source).lineSequence().filter(String::isNotBlank)) {
            val (type, id, label, value) = line.split('\t', limit = 4)
            val title = Base64.decode(label).decodeToString()
            val content = Base64.decode(value).decodeToString()
            when (type) {
                "Publishing source" -> {
                    editable = content == "editable"
                    hasTree = title == "tagged"
                }
                "Publishing tag" -> tags.add(PublishingTag(id.toInt(), title, content))
                else -> checks.add(InspectRow(type, null, title, content))
            }
        }
        return PublishingInventory(tags, checks, editable, hasTree)
    }

    override suspend fun edit(source: InspectSource, change: PublishingEdit): ByteArray {
        val request = ""","edit":{"operation":${inspectionJson(change.operation)},"id":${change.id},"value":${inspectionJson(change.value)}}"""
        return Base64.decode(inspection.publishing(source, request).substringAfter('\t'))
    }

    override suspend fun archivePage(source: InspectSource, page: Int): ArchivePage {
        val (raster, width, height) = inspection.raster(source, page, ARCHIVE_EDGE)
        val jpeg = inspectionRequest<String> { done, fail ->
            archiveJpeg(raster.width, raster.height, Base64.encode(raster.rgb), done, fail)
        }
        return ArchivePage(Base64.decode(jpeg), raster.width, raster.height, width, height)
    }

    override suspend fun stage(bytes: ByteArray): String? {
        inspectionRequest<Unit> { done, fail -> stagePublished(Base64.encode(bytes), { done(Unit) }, fail) }
        return null
    }

    override suspend fun save(destination: String, result: Published): Unit =
        inspectionRequest { done, fail -> savePublished(result.name, result.pdf, { done(Unit) }, fail) }

    override fun clear() = clearPublished()
    override fun close() = closePublished(input)
}

@Composable
internal fun BrowserPublishing(workspace: BrowserWorkspace, model: PublishingModel = koinViewModel()) {
    val home = LocalContinueAtHome.current
    val selected = workspace.selected
    LaunchedEffect(selected?.id) { selected?.let { model.open(it.handle, it.name, workspace = true) } }
    PublishingScreen(model, { model.open("") }, { model.save("") }, { source ->
        browserFilePreview(source.handle, "inspection", input = source.handle) { previewInspection(source.handle, source.name) }
    }, { result ->
        browserFilePreview(result.name, "published") { previewPublished(result.name) }
    }, { result ->
        usePublished(result.name, { workspace.accept(it); home() }, workspace::fail)
    }, web = true)
    BrowserWorkspaceError(workspace)
}
