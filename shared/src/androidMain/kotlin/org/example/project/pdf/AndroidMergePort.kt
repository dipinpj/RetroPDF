package org.example.project.pdf

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.koin.compose.viewmodel.koinViewModel

@Composable
internal fun AndroidMergeContent(workspace: AndroidPdfWorkspace, model: MergeViewModel = koinViewModel()) {
    val selected = workspace.selected
    LaunchedEffect(selected?.id) { selected?.let { model.add(it.handle, it) } }
    val state by model.state.collectAsState()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) model.add(it.toString())
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) {
        if (it != null) model.save(it.toString())
    }
    val context = LocalContext.current
    AndroidResultControls(workspace) { preview, use ->
        MergeScreen(model, { picker.launch(arrayOf("application/pdf")) }, { save.launch(state.outputName) },
            inputPreview = { input -> androidFilePreview(context, model.localInput(input.id), input.name, open = preview) },
            previewResult = { _, name -> androidFilePreview(context, model.localOutput(), name, open = preview) },
            useResult = { _, name -> model.localOutput()?.let { use(it, name) } })
    }
}

internal class AndroidMergePort(private val context: Context, private val reader: AndroidPdfSplitter) : MergePort {
    private val documents = mutableMapOf<String, File>()
    private var output: File? = null
    private val scratch get() = context.cacheDir

    override suspend fun inspect(handle: String): MergeInput {
        var pending: File? = null
        try {
            val input = withContext(Dispatchers.IO) {
                val uri = Uri.parse(handle)
                val local = File.createTempFile("merge-input-", ".pdf", scratch)
                pending = local
                val resolver = context.contentResolver
                resolver.openInputStream(uri)?.use { source ->
                    local.outputStream().use { sink ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        var total = 0L
                        while (true) {
                            ensureActive()
                            val count = source.read(buffer)
                            if (count < 0) break
                            total += count
                            if (total > MERGE_MAX_BYTES) throw MergeFailure("Choose a PDF of 20 MiB or less.")
                            sink.write(buffer, 0, count)
                        }
                    }
                } ?: throw IOException("No input stream")
                val pages = reader.pageCount(local)
                    ?: throw MergeFailure("This PDF is password-protected. Add an unprotected copy.")
                if (pages !in 1..MERGE_MAX_PAGES) throw MergeFailure("Choose a PDF with 1 to 2,000 pages.")
                val name = if (uri.scheme == "file") (uri.lastPathSegment ?: "Selected PDF") else resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                } ?: "Selected PDF"
                MergeInput(local.name, name, pages, local.length())
            }
            documents[input.id] = checkNotNull(pending)
            pending = null
            return input
        } catch (_: IOException) {
            throw MergeFailure("Could not open this PDF. Choose another file or try again.")
        } catch (_: SecurityException) {
            throw MergeFailure("Could not read the selected PDF.")
        } finally {
            pending?.delete()
        }
    }

    override suspend fun merge(inputs: List<MergeInput>) {
        val files = inputs.map { documents[it.id] ?: throw MergeFailure("Add the missing PDF again.") }
        var pending: File? = null
        try {
            withContext(Dispatchers.IO) {
                if (scratch.usableSpace < inputs.sumOf { it.bytes } * 3) {
                    throw MergeFailure("Free up storage and try again.")
                }
                val file = File.createTempFile("merge-output-", ".pdf", scratch)
                pending = file
                mergeAndroidPdfFiles(files, file, scratch) { ensureActive() }
                if (reader.pageCount(file) != inputs.sumOf { it.pages }) throw IOException("Invalid page count")
            }
            clearOutput()
            output = pending
            pending = null
        } catch (_: IOException) {
            throw MergeFailure("Could not combine these PDFs. Check the selected files and try again.")
        } finally {
            pending?.delete()
        }
    }

    override fun localInput(id: String): String? = documents[id]?.absolutePath

    override fun localOutput(): String? = output?.absolutePath

    override suspend fun export(destination: String, name: String) {
        val file = output ?: throw MergeFailure("Merge the PDFs before saving.")
        try {
            withContext(Dispatchers.IO) {
                context.contentResolver.openOutputStream(Uri.parse(destination), "wt")?.use { sink ->
                    file.inputStream().use { it.copyTo(sink) }
                } ?: throw IOException("No output stream")
            }
        } catch (_: IOException) {
            throw MergeFailure("Could not finish saving. A partial file may remain. Choose a new destination and retry.")
        } catch (_: SecurityException) {
            throw MergeFailure("Could not write to that destination. Choose another location.")
        }
    }

    override fun remove(input: MergeInput) {
        documents.remove(input.id)?.delete()
    }

    override fun clearOutput() {
        output?.delete()
        output = null
    }

    override fun close() {
        documents.values.forEach { it.delete() }
        documents.clear()
        clearOutput()
    }
}

/** Keep every source open until output serialization so imported resources remain readable. */
internal fun mergeAndroidPdfFiles(inputs: List<File>, output: File, scratch: File, checkCanceled: () -> Unit) {
    fun storage() = MemoryUsageSetting.setupTempFileOnly().setTempDir(scratch)
    val sources = mutableListOf<PDDocument>()
    try {
        PDDocument(storage()).use { target ->
            for (file in inputs) {
                checkCanceled()
                val source = PDDocument.load(file, storage())
                sources += source
                if (source.isEncrypted) throw IOException("Encrypted input")
                for (page in source.pages) {
                    checkCanceled()
                    target.importPage(page).resources = page.resources
                }
            }
            checkCanceled()
            target.save(output)
        }
    } finally {
        for (source in sources.asReversed()) runCatching { source.close() }
    }
}
