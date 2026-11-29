package org.example.project.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.util.Matrix as PdfMatrix
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.*
import org.koin.compose.viewmodel.koinViewModel

@Composable
internal fun AndroidScan(workspace: AndroidPdfWorkspace, model: ScanViewModel = koinViewModel()) {
    val context = LocalContext.current
    val source = workspace.selected
    val state by model.state.collectAsState()
    LaunchedEffect(source?.id) { source?.let { model.open(listOf(it.handle), it.name, workspace = true) } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) model.open(uris.map(Uri::toString))
    }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(state.result?.mode?.mime ?: "application/pdf")) {
        it?.let { uri -> model.save(uri.toString()) }
    }
    AndroidResultControls(workspace) { show, use ->
        ScanScreen(model, { picker.launch(arrayOf("application/pdf", "image/jpeg", "image/png")) },
            { saver.launch(it.name) },
            preview = { name -> androidFilePreview(context, model.localOutput(), name, key = name, open = show) },
            use = { name -> model.localOutput()?.let { use(it, name) } })
    }
}

internal class AndroidScanPort(private val context: Context) : ScanPort {
    private var pdf: File? = null
    private var images: List<File> = emptyList()
    private var output: File? = null
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private var usedRecognizer = false

    override suspend fun open(handles: List<String>, name: String, workspace: Boolean): ScanInput? = withContext(Dispatchers.IO) {
        if (handles.isEmpty()) return@withContext null
        if (handles.size > SCAN_PAGE_LIMIT) throw ScanProblem("Choose at most $SCAN_PAGE_LIMIT image files.")
        val pending = mutableListOf<File>()
        val resolver = context.contentResolver
        var remaining = SCAN_INPUT_LIMIT
        try {
            val names = handles.map { handle ->
                val uri = Uri.parse(handle)
                val itemName = if (name.isNotBlank() && handles.size == 1) name else resolver.query(
                    uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null,
                )?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "Scan"
                val file = File.createTempFile("scan-input-", ".stage", context.cacheDir)
                pending += file
                resolver.openInputStream(uri)?.use { input ->
                    file.outputStream().use { sink ->
                        val buffer = ByteArray(8192)
                        while (true) {
                            ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            remaining -= read
                            if (remaining < 0) throw ScanProblem("Choose files totaling 20 MiB or less.")
                            sink.write(buffer, 0, read)
                        }
                    }
                } ?: throw ScanProblem("Could not open the selected file.")
                itemName
            }
            val pdfFile = pending.singleOrNull()?.takeIf {
                it.inputStream().use { source ->
                    val header = ByteArray(1024)
                    val count = source.read(header)
                    count > 5 && header.decodeToString(endIndex = count).contains("%PDF-")
                }
            }
            val count = if (pdfFile != null) {
                PDFBoxResourceLoader.init(context.applicationContext)
                try {
                    PDDocument.load(pdfFile).use {
                        if (it.isEncrypted) throw ScanProblem("Unlock this PDF before scanning.")
                        it.numberOfPages
                    }
                } catch (_: InvalidPasswordException) {
                    throw ScanProblem("Unlock this PDF before scanning.")
                }
            } else {
                pending.forEach { inspectAndroidImage(it) }
                pending.size
            }
            if (count < 1) throw ScanProblem("This PDF has no pages.")
            ensureActive()
            clearInputs()
            pdf = pdfFile
            images = if (pdfFile == null) pending.toList() else emptyList()
            pending.clear()
            ScanInput(names.first() + if (names.size > 1) " and ${names.size - 1} more" else "", count, pdfFile != null)
        } catch (error: ImagePdfFailure) {
            throw ScanProblem(error.message ?: "Choose JPEG or PNG images.")
        } finally {
            pending.forEach { it.delete() }
        }
    }

    override suspend fun raster(number: Int): ScanRaster = withContext(Dispatchers.IO) {
        val source = pdf
        if (source != null) {
            val descriptor = ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY)
            val renderer = try { PdfRenderer(descriptor) } catch (error: Exception) { descriptor.close(); throw error }
            renderer.use { it.openPage(number - 1).use { page ->
                val scale = SCAN_EDGE.toFloat() / maxOf(page.width, page.height)
                val (w, h) = scanSize(page.width * scale.toDouble(), page.height * scale.toDouble())
                val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                try {
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, Matrix().apply { setScale(w.toFloat() / page.width, h.toFloat() / page.height) },
                        PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    scanRasterFromBitmap(bitmap)
                } finally { bitmap.recycle() }
            } }
        } else {
            val file = images[number - 1]
            val info = inspectAndroidImage(file)
            var sample = 1
            while (maxOf(info.width, info.height) / sample > SCAN_EDGE * 2) sample *= 2
            val bitmap = decodeAndroidImage(file, info.orientation, sample)
            val (w, h) = scanSize(bitmap.width.toDouble(), bitmap.height.toDouble())
            val scaled = Bitmap.createScaledBitmap(bitmap, w, h, true)
            try { scanRasterFromBitmap(scaled) } finally {
                if (scaled !== bitmap) scaled.recycle()
                bitmap.recycle()
            }
        }
    }

    override suspend fun thumbnail(raster: ScanRaster) = withContext(Dispatchers.Default) {
        val bitmap = scanRasterToBitmap(raster)
        val scale = minOf(1.0, 650.0 / maxOf(bitmap.width, bitmap.height))
        val scaled = Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1), true)
        if (scaled !== bitmap) bitmap.recycle()
        scaled.asImageBitmap()
    }

    override suspend fun png(raster: ScanRaster): ByteArray = withContext(Dispatchers.Default) {
        val bitmap = scanRasterToBitmap(raster)
        try {
            ByteArrayOutputStream().use {
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) throw ScanProblem("Could not encode the scan.")
                it.toByteArray()
            }
        } finally { bitmap.recycle() }
    }

    override suspend fun hasText(number: Int): Boolean = withContext(Dispatchers.IO) {
        val input = pdf ?: return@withContext false
        PDDocument.load(input).use { doc ->
            val stripper = object : PDFTextStripper() {
                var glyphs = 0
                override fun processTextPosition(text: com.tom_roush.pdfbox.text.TextPosition) {
                    if (++glyphs % 256 == 0) ensureActive()
                    if (text.unicode.any(Char::isLetterOrDigit)) throw ExistingScanText()
                }
            }.apply { startPage = number; endPage = number }
            try { stripper.getText(doc); false } catch (_: ExistingScanText) { true }
        }
    }

    override suspend fun recognize(raster: ScanRaster, language: ScanLanguage): ScanRecognition {
        val bitmap = withContext(Dispatchers.Default) { scanRasterToBitmap(raster) }
        usedRecognizer = true
        return suspendCancellableCoroutine { result ->
            // ML Kit detects supported Latin languages automatically.
            val request = try { recognizer.process(InputImage.fromBitmap(bitmap, 0)) } catch (error: Exception) {
                bitmap.recycle()
                result.resumeWithException(error)
                return@suspendCancellableCoroutine
            }
            request.addOnCompleteListener { task ->
                try {
                    if (!result.isActive) return@addOnCompleteListener
                    if (!task.isSuccessful) {
                        result.resumeWithException(ScanProblem("The local OCR engine could not read this page."))
                        return@addOnCompleteListener
                    }
                    val text = task.result
                    val elements = text.textBlocks.flatMap { it.lines }.flatMap { it.elements }
                    val words = elements.mapNotNull { element ->
                        val box = element.boundingBox ?: return@mapNotNull null
                        ScanWord(element.text, box.left.coerceIn(0, raster.width).toDouble() / raster.width,
                            box.top.coerceIn(0, raster.height).toDouble() / raster.height,
                            box.right.coerceIn(0, raster.width).toDouble() / raster.width,
                            box.bottom.coerceIn(0, raster.height).toDouble() / raster.height)
                    }
                    val scores = elements.map { it.confidence }.filter { it > 0f }
                    result.resume(ScanRecognition(text.text, words, scores.takeIf { it.isNotEmpty() }?.average()?.times(100)?.toInt()))
                } finally { bitmap.recycle() }
            }
        }
    }

    override suspend fun stagePdf(pages: List<ScanPdfPage>, preservePdf: Boolean) = stage { target ->
        PDFBoxResourceLoader.init(context.applicationContext)
        val document = if (preservePdf) PDDocument.load(requireNotNull(pdf)) else PDDocument()
        document.use { doc ->
            val font = if (pages.any { it.words.isNotEmpty() }) context.assets.open("pdf-engine/NotoSans-Regular.ttf").use {
                PDType0Font.load(doc, it)
            } else null
            for (record in pages) {
                ensureActive()
                val page = if (preservePdf) doc.getPage(record.number - 1) else PDPage(PDRectangle(record.width.toFloat(), record.height.toFloat())).also(doc::addPage)
                val box = page.cropBox
                PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { stream ->
                    record.png?.let {
                        val image = PDImageXObject.createFromByteArray(doc, it, "Scan")
                        stream.drawImage(image, 0f, 0f, box.width, box.height)
                    }
                    if (font != null) for (word in record.words) {
                        ensureActive()
                        val placement = scanPlacement(word, box.lowerLeftX.toDouble(), box.lowerLeftY.toDouble(),
                            box.width.toDouble(), box.height.toDouble(), page.rotation)
                        val text = word.text.filter { it >= ' ' && it != '\u007F' }.trim()
                        val size = placement.height.toFloat().coerceIn(.5f, 144f)
                        val width = try { font.getStringWidth(text) * size / 1000 } catch (_: IllegalArgumentException) { continue }
                        if (width <= 0) continue
                        stream.beginText()
                        stream.setRenderingMode(RenderingMode.NEITHER)
                        stream.setFont(font, size)
                        stream.setHorizontalScaling((100 * placement.width / width).toFloat().coerceIn(5f, 500f))
                        stream.setTextMatrix(PdfMatrix.getRotateInstance(Math.toRadians(placement.angle.toDouble()),
                            placement.x.toFloat(), placement.y.toFloat()))
                        stream.showText(text)
                        stream.endText()
                    }
                }
            }
            doc.save(target)
        }
        PDDocument.load(target).use { if (it.numberOfPages == 0) throw ScanProblem("The PDF contains no pages.") }
    }

    override suspend fun stageText(text: String) = stage { it.writeText(text) }

    private suspend fun stage(write: suspend CoroutineScope.(File) -> Unit) {
        val target = File.createTempFile("scan-output-", ".stage", context.cacheDir)
        try {
            withContext(Dispatchers.IO) {
                write(target)
                if (target.length() !in 1..SCAN_OUTPUT_LIMIT) throw ScanProblem("The result exceeds 36 MiB. Select fewer pages.")
            }
            clearOutput()
            output = target
        } catch (error: Exception) {
            target.delete()
            throw error
        }
    }

    override suspend fun save(destination: String, outcome: ScanResult): Unit = withContext(Dispatchers.IO) {
        val file = output ?: throw ScanProblem("Prepare a result first.")
        context.contentResolver.openOutputStream(Uri.parse(destination), "wt")?.use { sink ->
            file.inputStream().use { it.copyTo(sink) }
        } ?: throw ScanProblem("Could not save to that destination.")
    }

    override fun localOutput() = output?.absolutePath
    override fun clearOutput() { output?.delete(); output = null }
    private fun clearInputs() { pdf?.delete(); pdf = null; images.forEach { it.delete() }; images = emptyList() }
    override fun close() { clearOutput(); clearInputs(); if (usedRecognizer) recognizer.close() }
}

private class ExistingScanText : RuntimeException()

internal fun scanRasterFromBitmap(bitmap: Bitmap): ScanRaster {
    val w = bitmap.width
    val h = bitmap.height
    val bytes = ByteArray(w * h * 3)
    val row = IntArray(w)
    var index = 0
    for (y in 0 until h) {
        bitmap.getPixels(row, 0, w, 0, y, w, 1)
        for (color in row) {
            val alpha = color ushr 24
            fun blend(shift: Int) = ((color ushr shift and 255) * alpha / 255 + 255 - alpha).toByte()
            bytes[index++] = blend(16)
            bytes[index++] = blend(8)
            bytes[index++] = blend(0)
        }
    }
    return ScanRaster(w, h, bytes)
}

internal fun scanRasterToBitmap(raster: ScanRaster): Bitmap {
    val bitmap = Bitmap.createBitmap(raster.width, raster.height, Bitmap.Config.ARGB_8888)
    val row = IntArray(raster.width)
    val bytes = raster.rgb
    var at = 0
    for (y in 0 until raster.height) {
        for (x in row.indices) {
            row[x] = Color.rgb(bytes[at].toInt() and 255, bytes[at + 1].toInt() and 255, bytes[at + 2].toInt() and 255)
            at += 3
        }
        bitmap.setPixels(row, 0, raster.width, 0, y, raster.width, 1)
    }
    return bitmap
}
