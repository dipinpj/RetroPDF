package org.example.project.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class AndroidPdfWorkspace(private val context: Context) : ViewModel() {
    var selected by mutableStateOf<WorkspacePdf?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var copying by mutableStateOf(false)
        private set
    private var sequence = 0
    private var retained: File? = null

    fun pick(uri: Uri) {
        if (copying) return
        val name = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull() ?: "Selected PDF"
        replace(name, uri, null)
    }

    fun use(path: String, name: String, ready: () -> Unit) {
        if (copying) return
        var pending: File? = null
        copying = true
        error = null
        viewModelScope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    val source = File(path)
                    if (source.length() !in 1..MERGE_MAX_BYTES) {
                        throw IOException("The result exceeds the 20 MiB input limit.")
                    }
                    val copy = File.createTempFile("workspace-", ".pdf", context.cacheDir)
                    pending = copy
                    source.copyTo(copy, overwrite = true)
                }
                replace(name, Uri.fromFile(file), file)
                pending = null
                ready()
            } catch (failure: IOException) {
                error = failure.message?.takeIf { it.startsWith("The result exceeds") }
                    ?: "Could not prepare the result for another tool."
            } finally {
                pending?.delete()
                copying = false
            }
        }
    }

    fun dismissError() { error = null }

    fun clear() {
        if (copying) return
        retained?.delete()
        retained = null
        selected = null
        error = null
    }

    private fun replace(name: String, uri: Uri, file: File?) {
        clearRetained()
        retained = file
        selected = WorkspacePdf(++sequence, name, uri.toString())
        error = null
    }

    private fun clearRetained() {
        retained?.delete()
        retained = null
    }

    override fun onCleared() = clearRetained()
}

private fun openPdfDescriptor(context: Context, handle: String): ParcelFileDescriptor {
    val uri = if (handle.startsWith("/")) Uri.fromFile(File(handle)) else Uri.parse(handle)
    return context.contentResolver.openFileDescriptor(uri, "r") ?: throw IOException("PDF unavailable")
}

private val pdfPreviewDispatcher = Dispatchers.IO.limitedParallelism(2)

private suspend fun renderPdfPage(context: Context, handle: String, index: Int, maxEdge: Int): Pair<Bitmap, Int> =
    withContext(pdfPreviewDispatcher) {
        val descriptor = openPdfDescriptor(context, handle)
        val renderer = try { PdfRenderer(descriptor) } catch (failure: Exception) {
            descriptor.close()
            throw failure
        }
        renderer.use { pdf ->
            pdf.openPage(index).use { page ->
                val scale = maxEdge.toFloat() / maxOf(page.width, page.height)
                val bitmap = Bitmap.createBitmap(
                    (page.width * scale).toInt().coerceAtLeast(1),
                    (page.height * scale).toInt().coerceAtLeast(1),
                    Bitmap.Config.ARGB_8888,
                )
                bitmap.eraseColor(android.graphics.Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmap to pdf.pageCount
            }
        }
    }

internal fun androidFilePreview(
    context: Context, handle: String?, name: String, key: Any? = handle,
    page: Int = 0, open: (String, String) -> Unit,
): PdfFilePreview? = if (handle == null || key == null) null else PdfFilePreview(
    key, { renderPdfPage(context, handle, index = page, maxEdge = 192).first.asImageBitmap() },
    { open(handle, name) },
)

@Composable
internal fun AndroidPdfPreview(path: String, name: String, firstPage: Int = 0, dismiss: () -> Unit) {
    val context = LocalContext.current
    var index by remember(path, firstPage) { mutableIntStateOf(firstPage) }
    val preview by produceState<Result<Pair<Bitmap, Int>>?>(null, path, index) {
        value = null
        try {
            val pageData = renderPdfPage(context, path, index, maxEdge = 950)
            value = Result.success(pageData)
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            value = Result.failure(failure)
        }
    }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val outcome = preview
                val rendered = outcome?.getOrNull()
                if (rendered == null) {
                    Text(when {
                        outcome == null -> "Loading preview…"
                        outcome.exceptionOrNull() is SecurityException -> "This PDF requires a password or permission to open."
                        else -> "Preview unavailable. Open the PDF in a PDF viewer to view it."
                    })
                } else {
                    Image(rendered.first.asImageBitmap(), "Page ${index + 1} preview",
                        Modifier.fillMaxWidth().heightIn(max = 340.dp))
                    Text("Page ${index + 1} of ${rendered.second}")
                    Row {
                        TextButton({ index-- }, enabled = index > 0) { Text("Previous") }
                        TextButton({ index++ }, enabled = index < rendered.second - 1) { Text("Next") }
                    }
                }
            }
        },
        confirmButton = { TextButton(dismiss) { Text("Close") } },
    )
}

@Composable
internal fun AndroidResultControls(
    workspace: AndroidPdfWorkspace,
    content: @Composable (preview: (String, String) -> Unit, use: (String, String) -> Unit) -> Unit,
) {
    val goHome = LocalContinueAtHome.current
    var dialog by remember { mutableStateOf<Pair<String, String>?>(null) }
    content({ path, name -> dialog = path to name }, { path, name -> workspace.use(path, name, goHome) })
    if (workspace.copying) {
        AlertDialog(
            onDismissRequest = {},
            confirmButton = {},
            title = { Text("Preparing your PDF…") },
            text = { LinearProgressIndicator(Modifier.fillMaxWidth()) },
        )
    } else workspace.error?.let { message ->
        AlertDialog(
            onDismissRequest = workspace::dismissError,
            confirmButton = { TextButton(workspace::dismissError) { Text("Close") } },
            title = { Text("Could not use this PDF") },
            text = { Text(message) },
        )
    }
    dialog?.let { (path, name) -> AndroidPdfPreview(path, name) { dialog = null } }
}
