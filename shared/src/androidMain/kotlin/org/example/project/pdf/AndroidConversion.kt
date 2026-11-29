package org.example.project.pdf

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import java.io.*
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipInputStream
import kotlinx.coroutines.*
import org.koin.compose.viewmodel.koinViewModel

@Composable
internal fun AndroidConversion(workspace: AndroidPdfWorkspace, model: ConversionViewModel = koinViewModel()) {
    val state by model.state.collectAsState()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { model.pick(it.toString()) }
    }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        uri?.let { model.save(it.toString()) }
    }
    val context = LocalContext.current
    AndroidResultControls(workspace) { preview, use ->
        ConversionScreen(model, { picker.launch(arrayOf("*/*")) }, { state.output?.let { saver.launch(it) } },
            preview = { _, name -> androidFilePreview(context, model.outputHandle(), name, open = preview) },
            use = { _, name -> model.outputHandle()?.let { use(it, name) } })
    }
}

internal class AndroidConversionPort(private val context: Context) : ConversionPort {
    private var output: File? = null

    override suspend fun read(handle: String, format: ConversionFormat): ConversionDocument = withContext(Dispatchers.IO) {
        val uri = Uri.parse(handle)
        val resolver = context.contentResolver
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: uri.lastPathSegment.orEmpty().substringAfterLast('/')
        if (!format.accepts(name)) throw ConversionProblem("Choose a file with extension ${format.extensions.joinToString(" or ") { ".$it" }}.")
        val bytes = resolver.openInputStream(uri)?.use { readLimited(it, CONVERSION_INPUT_BYTES) { ensureActive() } }
            ?: throw ConversionProblem("Could not open the selected file.")
        if (format.archive) {
            val files = linkedMapOf<String, String>()
            val seen = mutableSetOf<String>()
            var remaining = CONVERSION_EXPANDED_BYTES
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                while (true) {
                    ensureActive()
                    val entry = zip.nextEntry ?: break
                    val path = entry.name.removeSuffix("/")
                    if (!safeConversionPath(path) || !seen.add(path) || seen.size > CONVERSION_PARTS)
                        throw ConversionProblem("The archive contains too many, duplicate, or invalid entries.")
                    val textual = !entry.isDirectory && conversionArchivePart(path)
                    val (size, data) = readEntry(zip, if (textual) minOf(remaining, CONVERSION_PART_BYTES) else remaining, textual) { ensureActive() }
                    remaining -= size
                    if (textual) files[path] = strictText(data)
                    zip.closeEntry()
                }
            }
            convertSource(format, name, null, files)
        } else convertSource(format, name, strictText(bytes), emptyMap())
    }

    override suspend fun render(pages: List<ConversionPage>) {
        val target = File.createTempFile("converted-", ".pdf", context.cacheDir)
        try {
            withContext(Dispatchers.IO) {
                writeConversionPdf(context, pages, target) { ensureActive() }
            }
            clear()
            output = target
        } catch (error: Exception) {
            target.delete()
            throw error
        }
    }

    override suspend fun save(destination: String, name: String): Unit = withContext(Dispatchers.IO) {
        val file = output ?: throw ConversionProblem("Create the PDF before saving.")
        context.contentResolver.openOutputStream(Uri.parse(destination), "wt")?.use { sink ->
            file.inputStream().use { it.copyTo(sink) }
        } ?: throw ConversionProblem("Could not open that destination.")
    }

    override fun outputHandle() = output?.absolutePath
    override fun clear() { output?.delete(); output = null }
}

private fun strictText(bytes: ByteArray): String = try {
    Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
} catch (_: IOException) {
    throw ConversionProblem("The document contains text that is not valid UTF-8.")
}

private fun readLimited(input: InputStream, limit: Int, check: () -> Unit): ByteArray =
    readEntry(input, limit, true, check).second

private fun readEntry(input: InputStream, limit: Int, keep: Boolean, check: () -> Unit): Pair<Int, ByteArray> {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    var total = 0
    while (true) {
        check()
        val count = input.read(buffer)
        if (count < 0) break
        total += count
        if (total > limit) throw ConversionProblem("Choose a smaller document. The input or expanded archive exceeded its size limit.")
        if (keep) output.write(buffer, 0, count)
    }
    return total to output.toByteArray()
}

internal fun writeConversionPdf(context: Context, pages: List<ConversionPage>, target: File, check: () -> Unit) {
    PDFBoxResourceLoader.init(context.applicationContext)
    PDDocument().use { document ->
        val font = context.assets.open("pdf-engine/NotoSans-Regular.ttf").use { PDType0Font.load(document, it) }
        for (plan in pages) {
            check()
            val page = PDPage(PDRectangle(plan.width.toFloat(), plan.height.toFloat()))
            document.addPage(page)
            PDPageContentStream(document, page).use { stream ->
                for (mark in plan.marks) {
                    check()
                    val (x, y, w, h) = mark
                    when (mark.shape) {
                        1 -> { stream.addRect(x, y, w, h); stream.stroke() }
                        2 -> {
                            val a = w / 2; val b = h / 2
                            val k = 0.55228475f
                            val cx = x + a; val cy = y + b
                            stream.moveTo(cx + a, cy)
                            stream.curveTo(cx + a, cy + k*b, cx + k*a, cy + b, cx, cy + b)
                            stream.curveTo(cx - k*a, cy + b, cx - a, cy + k*b, cx - a, cy)
                            stream.curveTo(cx - a, cy - k*b, cx - k*a, cy - b, cx, cy - b)
                            stream.curveTo(cx + k*a, cy - b, cx + a, cy - k*b, cx + a, cy)
                            stream.stroke()
                        }
                        else -> {
                            try { font.getStringWidth(mark.text) } catch (_: IllegalArgumentException) {
                                throw ConversionProblem("The embedded font is missing a character in this document.")
                            }
                            stream.beginText()
                            stream.setFont(font, mark.size)
                            stream.newLineAtOffset(x, y)
                            stream.showText(mark.text)
                            stream.endText()
                        }
                    }
                }
            }
        }
        document.save(target)
    }
    if (target.length() > 40L * 1024 * 1024) throw ConversionProblem("The PDF exceeds 40 MiB.")
    PDDocument.load(target).use {
        if (it.numberOfPages != pages.size) throw ConversionProblem("The generated PDF could not be verified.")
    }
}
