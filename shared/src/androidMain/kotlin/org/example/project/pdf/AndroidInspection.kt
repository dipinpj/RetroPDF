package org.example.project.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import com.tom_roush.pdfbox.cos.*
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.common.PDNameTreeNode
import com.tom_roush.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionGoTo
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionURI
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationFileAttachment
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDNamedDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.zip.InflaterInputStream
import kotlin.math.roundToInt
import kotlinx.coroutines.*
import org.koin.compose.viewmodel.koinViewModel

@Composable
internal fun AndroidInspection(workspace: AndroidPdfWorkspace, model: InspectionViewModel = koinViewModel()) {
    val context = LocalContext.current
    val selected = workspace.selected
    val state by model.state.collectAsState()
    LaunchedEffect(selected?.id) { selected?.let { model.open(0, it.handle, it.name, workspace = true) } }
    val before = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { uri -> model.open(0, uri.toString()) } }
    val after = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { uri -> model.open(1, uri.toString()) } }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(state.result?.mime ?: "application/octet-stream")) {
        it?.let { uri -> model.save(uri.toString()) }
    }
    AndroidResultControls(workspace) { show, _ ->
        InspectionScreen(model, { side -> (if (side == 0) before else after).launch(arrayOf("application/pdf")) },
            { saver.launch(it.name) }, { source -> androidFilePreview(context, source.handle, source.name, open = show) })
    }
}

internal class AndroidInspectionPort(private val context: Context) : InspectionPort {
    private val sources = arrayOfNulls<AndroidPdfExportPort>(2)
    private val output = AndroidPdfExportPort(context)
    override suspend fun open(side: Int, handle: String, name: String, workspace: Boolean): InspectSource {
        val candidate = AndroidPdfExportPort(context)
        try {
            val source = candidate.open(handle, name)
            sources[side]?.close()
            sources[side] = candidate
            return InspectSource(source.name, source.handle, source.count)
        } catch (error: Exception) {
            candidate.close()
            if (error is PdfExportProblem) throw InspectionProblem(error.message ?: "Could not open the PDF.")
            throw error
        }
    }

    override suspend fun inventory(source: InspectSource, mode: InspectionMode, pages: List<Int>): InspectionInventory =
        withContext(Dispatchers.IO) {
            openInspection(source).use { document ->
                if (mode == InspectionMode.Details) androidDetails(document, pages) { ensureActive() }
                else {
                    val found = androidAssets(document, mode, pages) { ensureActive() }
                    InspectionInventory(assets = found.map(AndroidAsset::record),
                        notice = "Only the first $INSPECTION_ROWS items are listed.".takeIf { found.size >= INSPECTION_ROWS })
                }
            }
        }

    override suspend fun asset(source: InspectSource, mode: InspectionMode, pages: List<Int>, keys: List<String>, jpeg: Boolean): List<ExportPart> =
        withContext(Dispatchers.IO) {
            openInspection(source).use { document ->
                val found = androidAssets(document, mode, pages) { ensureActive() }.associateBy { it.record.key }
                var total = 0
                keys.map { key ->
                    ensureActive()
                    val item = found[key]?.takeIf { it.record.supported } ?: throw InspectionProblem("A selected item is no longer available.")
                    val image = item.image
                    val bytes = when {
                        image != null -> encodeEmbeddedImage(image, jpeg) { ensureActive() }
                        item.file != null -> readAttachment(item.file) { ensureActive() }
                        else -> throw InspectionProblem("The attachment data is unavailable.")
                    }
                    total += bytes.size
                    if (total > INSPECTION_OUTPUT) throw InspectionProblem("The export exceeds 24 MiB. Select fewer files.")
                    val name = if (image == null) item.record.name else "${item.record.key}.${if (jpeg) "jpg" else "png"}"
                    ExportPart(name, bytes)
                }
            }
        }

    override suspend fun text(source: InspectSource, pages: List<Int>): Map<Int, String> =
        try {
            output.collect(ExportSource(source.name, source.count, source.handle), pages, ExportOptions(PdfExportFormat.Text))
                .associate { it.number to it.text }
        } catch (error: PdfExportProblem) { throw InspectionProblem(error.message ?: "Could not read selectable text.") }

    override suspend fun raster(source: InspectSource, page: Int, edge: Int): ComparisonRaster = withContext(Dispatchers.IO) {
        val descriptor = ParcelFileDescriptor.open(File(source.handle), ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = try { PdfRenderer(descriptor) } catch (error: Exception) { descriptor.close(); throw error }
        renderer.use { it.openPage(page - 1).use { sheet ->
            val scale = edge.coerceIn(1, ARCHIVE_EDGE).toDouble() / maxOf(sheet.width, sheet.height)
            val w = (sheet.width * scale).roundToInt().coerceAtLeast(1)
            val h = (sheet.height * scale).roundToInt().coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            try {
                bitmap.eraseColor(Color.WHITE)
                sheet.render(bitmap, null, Matrix().apply { setScale(w.toFloat() / sheet.width, h.toFloat() / sheet.height) },
                    PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                ComparisonRaster(scanRasterFromBitmap(bitmap), sheet.width.toDouble(), sheet.height.toDouble())
            } finally { bitmap.recycle() }
        } }
    }

    override suspend fun thumbnail(raster: ScanRaster) = withContext(Dispatchers.Default) { scanRasterToBitmap(raster).asImageBitmap() }
    override fun picture(bytes: ByteArray) = output.preview(bytes)
    override suspend fun stage(parts: List<ExportPart>, archive: Boolean) = output.stage(parts, archive)
    override suspend fun save(destination: String, result: InspectionResult) = output.save(destination, result.name, result.mime)
    override fun clear() = output.clear()
    override fun close() { output.close(); sources.forEach { it?.close() } }
}

private fun openInspection(source: InspectSource) = PDDocument.load(File(source.handle), MemoryUsageSetting.setupMixed(4L * 1024 * 1024))
private fun icKey(name: String) = COSName.getPDFName(name)

internal data class AndroidAsset(val record: InspectAsset, val image: PDImageXObject? = null, val file: COSStream? = null)

internal fun androidAssets(document: PDDocument, mode: InspectionMode, pages: List<Int>, check: () -> Unit = {}): List<AndroidAsset> {
    val result = mutableListOf<AndroidAsset>()
    val objects = hashSetOf<COSBase>()
    var traversed = 0
    if (mode == InspectionMode.Images) {
        fun walk(resources: PDResources?, page: Int, depth: Int) {
            if (resources == null || depth > 14 || !objects.add(resources.cosObject)) return
            for (name in resources.xObjectNames) {
                check()
                if (result.size >= INSPECTION_ROWS || ++traversed > 2000) return
                when (val resource = runCatching { resources.getXObject(name) }.getOrNull()) {
                    is PDFormXObject -> walk(resource.resources, page, depth + 1)
                    is PDImageXObject -> if (objects.add(resource.cosObject)) {
                        val number = result.size + 1
                        val key = "image-${number.toString().padStart(3, '0')}"
                        val raw = resource.cosObject as COSStream
                        val supported = imageAllowed(raw)
                        result += AndroidAsset(InspectAsset(key, "Image $number",
                            "Page $page · ${resource.width} × ${resource.height} px" + if (supported) "" else " · Unsupported codec or dimensions",
                            supported), image = resource)
                    }
                }
            }
        }
        for (number in pages) walk(document.getPage(number - 1).resources, number, 0)
    } else {
        val namesUsed = mutableSetOf<String>()
        fun append(fallback: String, spec: PDComplexFileSpecification) {
            if (result.size >= INSPECTION_ROWS) return
            val file = (spec.embeddedFileUnicode ?: spec.embeddedFile ?: spec.embeddedFileDos
                ?: spec.embeddedFileMac ?: spec.embeddedFileUnix) ?: return
            val stream = file.cosObject
            if (!objects.add(stream)) return
            val i = result.size + 1
            val fallbackName = spec.filename?.takeIf { it.isNotBlank() } ?: fallback
            val name = safeAttachmentName(fallbackName, i, namesUsed)
            val supported = file.size <= INSPECTION_BYTES && rawFilter(stream) in setOf("", "FlateDecode") &&
                stream.getDictionaryObject(icKey("DecodeParms")) == null && stream.length in 0..INSPECTION_BYTES.toLong()
            val type = file.subtype?.take(100).orEmpty().ifBlank { "Embedded file" }
            result += AndroidAsset(InspectAsset("file-$i", name, type + if (supported) "" else " · Unsupported size or encoding",
                supported, file.size.takeIf { it > 0 }), file = stream)
        }
        val visited = hashSetOf<COSDictionary>()
        fun tree(node: PDNameTreeNode<PDComplexFileSpecification>?, depth: Int) {
            if (node == null || depth > 14 || !visited.add(node.cosObject) || ++traversed > 1000 || result.size >= INSPECTION_ROWS) return
            node.names?.entries?.take(1000 - traversed)?.forEach { (name, value) ->
                check()
                traversed++
                append(name, value)
            }
            node.kids?.forEach { tree(it, depth + 1) }
        }
        tree(document.documentCatalog.names?.embeddedFiles, 0)
        for (number in pages) for (annotation in document.getPage(number - 1).annotations) {
            check()
            if (result.size >= INSPECTION_ROWS) break
            if (annotation is PDAnnotationFileAttachment) (annotation.file as? PDComplexFileSpecification)?.let { append("attachment", it) }
        }
    }
    return result
}

private fun rawFilter(stream: COSStream): String? = when (val filter = stream.getDictionaryObject(icKey("Filter"))) {
    null -> ""
    is COSName -> filter.name
    is COSArray -> if (filter.size() == 1) (filter.getObject(0) as? COSName)?.name else null
    else -> null
}

private fun imageAllowed(raw: COSStream, depth: Int = 0): Boolean {
    val w = raw.getInt(icKey("Width"))
    val h = raw.getInt(icKey("Height"))
    if (depth > 1 || w !in 1..4096 || h !in 1..4096 || w.toLong() * h > 4_000_000 ||
        raw.length !in 0..INSPECTION_BYTES.toLong() || rawFilter(raw) !in setOf("", "FlateDecode", "DCTDecode")) return false
    return listOf("SMask", "Mask").all { key ->
        val mask = raw.getDictionaryObject(icKey(key))
        mask !is COSStream || imageAllowed(mask, depth + 1)
    }
}

private fun encodeEmbeddedImage(image: PDImageXObject, jpeg: Boolean, check: () -> Unit): ByteArray {
    fun verify(stream: COSStream, depth: Int) {
        if (!imageAllowed(stream, depth)) throw InspectionProblem("Unsupported image codec, mask, or dimensions.")
        when (rawFilter(stream)) {
            "FlateDecode" -> InflaterInputStream(stream.createRawInputStream()).use { decoded ->
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    check()
                    val count = decoded.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > 16 * 1024 * 1024) throw InspectionProblem("Decoded image samples exceed 16 MiB.")
                }
            }
            "DCTDecode" -> {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                stream.createRawInputStream().use { BitmapFactory.decodeStream(it, null, opts) }
                if (opts.outWidth != stream.getInt(icKey("Width")) || opts.outHeight != stream.getInt(icKey("Height")))
                    throw InspectionProblem("Embedded JPEG dimensions do not match the PDF image record.")
            }
        }
        for (key in listOf("Mask", "SMask")) {
            val mask = stream.getDictionaryObject(icKey(key)) as? COSStream ?: continue
            verify(mask, depth + 1)
        }
    }
    verify(image.cosObject as COSStream, 0)
    val original = try { image.image } catch (_: Exception) { throw InspectionProblem("The selected image uses an unsupported color space, mask, or codec.") }
        ?: throw InspectionProblem("Could not decode the selected image.")
    val bitmap = if (jpeg) Bitmap.createBitmap(original.width, original.height, Bitmap.Config.ARGB_8888).also {
        android.graphics.Canvas(it).apply { drawColor(Color.WHITE); drawBitmap(original, 0f, 0f, null) }
    } else original
    try {
        val stream = ByteArrayOutputStream()
        if (!bitmap.compress(if (jpeg) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG, 90, stream) || stream.size() > INSPECTION_BYTES)
            throw InspectionProblem("The image cannot be exported within 8 MiB. Try JPG or another image.")
        return stream.toByteArray()
    } finally {
        if (original !== bitmap) bitmap.recycle()
        original.recycle()
    }
}

private fun readAttachment(stream: COSStream, check: () -> Unit): ByteArray {
    val raw = stream.createRawInputStream()
    val input = if (rawFilter(stream) == "FlateDecode") InflaterInputStream(raw) else raw
    return input.use { inspectLimited(it, INSPECTION_BYTES, check) }
}

private fun inspectLimited(input: InputStream, limit: Int, check: () -> Unit): ByteArray {
    val bytes = ByteArrayOutputStream()
    val chunk = ByteArray(8192)
    while (true) {
        check()
        val count = input.read(chunk)
        if (count < 0) break
        if (bytes.size() + count > limit) throw InspectionProblem("Embedded data exceeds the allowed size.")
        bytes.write(chunk, 0, count)
    }
    return bytes.toByteArray()
}

internal fun androidDetails(document: PDDocument, pages: List<Int>, check: () -> Unit = {}): InspectionInventory {
    val rows = mutableListOf<InspectRow>()
    fun add(type: String, page: Int?, key: String, value: String) {
        if (rows.size < INSPECTION_ROWS) rows += InspectRow(type, page, key.take(190), value.take(4000))
    }
    val info = document.documentInformation
    for (key in info.metadataKeys.sorted().take(40)) {
        val value = info.getCustomMetadataValue(key) ?: when (val data = info.cosObject.getDictionaryObject(icKey(key))) {
            is COSName -> data.name
            is COSNumber -> data.toString()
            else -> null
        }
        if (value != null) add("Metadata", null, key, value)
    }
    document.documentCatalog.metadata?.let { metadata ->
        try {
            val raw = metadata.cosObject as COSStream
            if (rawFilter(raw) !in setOf("", "FlateDecode") || raw.getDictionaryObject(icKey("DecodeParms")) != null ||
                raw.length > 256 * 1024) throw InspectionProblem("Unsupported XMP stream")
            val encoded = raw.createRawInputStream()
            val input = if (rawFilter(raw) == "FlateDecode") InflaterInputStream(encoded) else encoded
            add("Metadata", null, "XMP packet", input.use { inspectLimited(it, 64 * 1024, check) }.decodeToString())
        } catch (error: CancellationException) { throw error }
        catch (_: Exception) { add("Metadata", null, "XMP packet", "Unavailable or exceeds 64 KiB.") }
    }
    fun destination(value: PDDestination?): Int? {
        val resolved = when (value) {
            is PDPageDestination -> value
            is PDNamedDestination -> document.documentCatalog.findNamedDestinationPage(value)
            else -> null
        } ?: return null
        val page = resolved.page
        val index = if (page != null) document.pages.indexOf(page) else resolved.retrievePageNumber()
        return index.takeIf { it in 0 until document.numberOfPages }?.plus(1)
    }
    val visited = hashSetOf<COSDictionary>()
    fun bookmarks(node: PDOutlineNode?, depth: Int) {
        if (node == null || depth > 14) return
        var item = node.firstChild
        while (item != null && rows.size < INSPECTION_ROWS && visited.add(item.cosObject)) {
            check()
            val action = item.action
            val page = runCatching { item.findDestinationPage(document) }.getOrNull()?.let { document.pages.indexOf(it) + 1 }?.takeIf { it > 0 }
            val value = when (action) {
                is PDActionURI -> safeInspectionLink(action.uri.orEmpty())
                null, is PDActionGoTo -> page?.let { "Internal page $it" } ?: "Broken or unavailable destination"
                else -> "Blocked external action"
            }
            add("Bookmark", page, ("› ".repeat(depth) + item.title.orEmpty()).ifBlank { "Untitled" }, value)
            bookmarks(item, depth + 1)
            item = item.nextSibling
        }
    }
    bookmarks(document.documentCatalog.documentOutline, 0)
    for (number in pages) for (annotation in document.getPage(number - 1).annotations) {
        check()
        if (rows.size >= INSPECTION_ROWS) break
        if (annotation !is PDAnnotationLink) continue
        val action = annotation.action
        val tar = when (action) {
            is PDActionURI -> safeInspectionLink(action.uri.orEmpty())
            null, is PDActionGoTo -> runCatching { destination((action as? PDActionGoTo)?.destination ?: annotation.destination) }
                .getOrNull()?.let { "Internal page $it" } ?: "Broken or unavailable destination"
            else -> "Blocked external action"
        }
        add("Link", number, annotation.contents?.ifBlank { "Page link" } ?: "Page link", tar)
    }
    return InspectionInventory(details = rows, notice = "Only the first $INSPECTION_ROWS records are listed.".takeIf { rows.size >= INSPECTION_ROWS })
}
