package org.example.project.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.*
import org.koin.compose.viewmodel.koinViewModel

@Composable
internal fun AndroidPdfExport(workspace: AndroidPdfWorkspace, model: PdfExportViewModel = koinViewModel()) {
    val context = LocalContext.current
    val current = workspace.selected
    LaunchedEffect(current?.id) { current?.let { model.open(it.handle, it.name) } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { model.open(it.toString()) }
    }
    val output by model.state.collectAsState()
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(output.result?.mime ?: "application/octet-stream")) {
        it?.let { uri -> model.save(uri.toString()) }
    }
    AndroidResultControls(workspace) { preview, _ ->
        PdfExportScreen(model, { picker.launch(arrayOf("application/pdf")) }, { saver.launch(it.name) },
            sourcePreview = { androidFilePreview(context, it.handle, it.name, key = it, open = preview) })
    }
}

internal class AndroidPdfExportPort(private val context: Context) : PdfExportPort {
    private var input: File? = null
    private var output: File? = null

    override suspend fun open(handle: String, name: String): ExportSource = withContext(Dispatchers.IO) {
        PDFBoxResourceLoader.init(context.applicationContext)
        val uri = Uri.parse(handle)
        val resolver = context.contentResolver
        val label = name.ifBlank {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            } ?: "Selected PDF"
        }
        val file = File.createTempFile("export-source-", ".pdf", context.cacheDir)
        var accepted = false
        try {
            resolver.openInputStream(uri)?.use { source ->
                file.outputStream().use { sink ->
                    val buffer = ByteArray(8192)
                    var total = 0L
                    while (true) {
                        ensureActive()
                        val count = source.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > 20L * 1024 * 1024) throw PdfExportProblem("Choose a PDF of 20 MiB or less.")
                        sink.write(buffer, 0, count)
                    }
                }
            } ?: throw PdfExportProblem("Could not open this PDF.")
            val count = try {
                PDDocument.load(file).use {
                    if (it.isEncrypted) throw PdfExportProblem("Unlock the PDF with the password tool first.")
                    it.numberOfPages
                }
            } catch (_: InvalidPasswordException) {
                throw PdfExportProblem("Unlock the PDF with the password tool first.")
            }
            if (count < 1) throw PdfExportProblem("The PDF has no pages.")
            ensureActive()
            input?.delete()
            input = file
            accepted = true
            ExportSource(label, count, file.absolutePath)
        } finally {
            if (!accepted) file.delete()
        }
    }

    override suspend fun collect(source: ExportSource, indices: List<Int>, options: ExportOptions): List<ExportPage> =
        withContext(Dispatchers.IO) {
            val file = File(source.handle)
            var total = 0L
            var textLength = 0
            if (options.raster) {
                val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                val renderer = try { PdfRenderer(fd) } catch (error: Exception) { fd.close(); throw error }
                renderer.use { pdf ->
                    indices.map { number ->
                        ensureActive()
                        pdf.openPage(number - 1).use { page ->
                            val (width, height) = exportPixels(page.width.toDouble(), page.height.toDouble(), options.dpi)
                            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                            try {
                                bitmap.eraseColor(Color.WHITE)
                                val transform = Matrix().apply { setScale(width.toFloat() / page.width, height.toFloat() / page.height) }
                                page.render(bitmap, null, transform, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                val format = when (options.format) {
                                    PdfExportFormat.Jpg -> Bitmap.CompressFormat.JPEG
                                    PdfExportFormat.Webp -> webpFormat()
                                    else -> Bitmap.CompressFormat.PNG
                                }
                                val bytes = if (options.format == PdfExportFormat.Tiff) {
                                    val row = IntArray(width)
                                    encodeExportTiff(width, height, options.dpi) { y, target, offset ->
                                        ensureActive()
                                        bitmap.getPixels(row, 0, width, 0, y, width, 1)
                                        var at = offset
                                        for (color in row) {
                                            target[at++] = (color shr 16).toByte()
                                            target[at++] = (color shr 8).toByte()
                                            target[at++] = color.toByte()
                                        }
                                    }
                                } else ByteArrayOutputStream().use { stream ->
                                    if (!bitmap.compress(format, options.quality, stream)) throw PdfExportProblem("The image encoder could not complete.")
                                    stream.toByteArray()
                                }
                                total += bytes.size
                                if (total > 32L * 1024 * 1024) throw PdfExportProblem("Export exceeds 32 MiB. Select fewer pages or lower the DPI.")
                                val thumbnail = if (number == indices.first() && options.format == PdfExportFormat.Tiff) {
                                    val scale = minOf(1f, 480f / maxOf(width, height))
                                    val small = Bitmap.createScaledBitmap(bitmap, (width * scale).toInt().coerceAtLeast(1),
                                        (height * scale).toInt().coerceAtLeast(1), true)
                                    try { ByteArrayOutputStream().use { sink ->
                                        small.compress(Bitmap.CompressFormat.PNG, 100, sink)
                                        sink.toByteArray()
                                    } } finally { if (small !== bitmap) small.recycle() }
                                } else null
                                ExportPage(number, page.width.toDouble(), page.height.toDouble(), image = bytes, thumbnail = thumbnail)
                            } finally {
                                bitmap.recycle()
                            }
                        }
                    }
                }
            } else PDDocument.load(file).use { document ->
                indices.map { number ->
                    ensureActive()
                    val page = document.getPage(number - 1)
                    val box = page.cropBox
                    val rotated = page.rotation % 180 != 0
                    val runs = mutableListOf<ExportTextRun>()
                    var glyphCount = 0
                    val stripper = object : PDFTextStripper() {
                        override fun processTextPosition(text: TextPosition) {
                            if (++glyphCount > 240_000) throw PdfExportProblem("A page contains too much selectable text.")
                            if (glyphCount % 256 == 0) ensureActive()
                            super.processTextPosition(text)
                        }
                        override fun writeString(text: String, positions: MutableList<TextPosition>) {
                            super.writeString(text, positions)
                            if (!options.format.table) return
                            for (glyph in positions) {
                                if (runs.size >= 12_000) throw PdfExportProblem("Too much table text on this page.")
                                runs += ExportTextRun(glyph.unicode, glyph.x.toDouble(), glyph.y.toDouble(), glyph.width.toDouble(), glyph.height.toDouble())
                            }
                        }
                    }.apply { startPage = number; endPage = number; sortByPosition = true }
                    val text = stripper.getText(document)
                    textLength += text.length
                    if (textLength > 240_000) throw PdfExportProblem("Select fewer pages. The text limit is 240,000 characters.")
                    ExportPage(number, (if (rotated) box.height else box.width).toDouble(),
                        (if (rotated) box.width else box.height).toDouble(), text, runs)
                }
            }
        }

    @Suppress("DEPRECATION")
    private fun webpFormat() = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP

    override suspend fun stage(parts: List<ExportPart>, archive: Boolean) {
        val file = File.createTempFile("pdf-export-", ".stage", context.cacheDir)
        try {
            withContext(Dispatchers.IO) {
                file.outputStream().buffered().use { sink ->
                    if (archive) ZipOutputStream(sink).use { zip ->
                        for (part in parts) {
                            ensureActive()
                            zip.putNextEntry(ZipEntry(part.path))
                            zip.write(part.bytes)
                            zip.closeEntry()
                        }
                    } else sink.write(parts.single().bytes)
                }
            }
            clear()
            output = file
        } catch (error: Exception) {
            file.delete()
            throw error
        }
    }

    override suspend fun save(destination: String, name: String, mime: String): Unit = withContext(Dispatchers.IO) {
        val file = output ?: throw PdfExportProblem("Prepare an export first.")
        context.contentResolver.openOutputStream(Uri.parse(destination), "wt")?.use { sink ->
            file.inputStream().use { it.copyTo(sink) }
        } ?: throw PdfExportProblem("Could not open the save destination.")
    }

    override fun preview(bytes: ByteArray) = BitmapFactory.Options().let { opts ->
        opts.inJustDecodeBounds = true
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        opts.inSampleSize = 1
        while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize > 560) opts.inSampleSize *= 2
        opts.inJustDecodeBounds = false
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.asImageBitmap()
    }

    override fun clear() { output?.delete(); output = null }
    override fun close() { clear(); input?.delete(); input = null }
}
