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
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.rendering.PDFRenderer
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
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

    fun loadUrl(link: String) {
        if (copying) return
        copying = true
        error = null
        var pending: File? = null
        viewModelScope.launch {
            try {
                val (name, file) = withContext(Dispatchers.IO) {
                    val url = java.net.URI(link).toURL()
                    if (url.protocol != "https" || url.host.isBlank() || url.userInfo != null) throw IOException()
                    val connection = url.openConnection() as javax.net.ssl.HttpsURLConnection
                    try {
                        connection.instanceFollowRedirects = false
                        connection.connectTimeout = 15_000
                        connection.readTimeout = 15_000
                        if (connection.responseCode !in 200..299 || connection.contentLengthLong > MERGE_MAX_BYTES)
                            throw IOException()
                        val file = File.createTempFile("workspace-", ".pdf", context.cacheDir)
                        pending = file
                        connection.inputStream.buffered().use { input ->
                            val header = ByteArray(5)
                            java.io.DataInputStream(input).readFully(header)
                            if (!header.contentEquals("%PDF-".encodeToByteArray())) throw IOException()
                            file.outputStream().use { output ->
                                output.write(header)
                                var total = header.size.toLong()
                                val buffer = ByteArray(8192)
                                while (true) {
                                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    total += count
                                    if (total > MERGE_MAX_BYTES) throw IOException()
                                    output.write(buffer, 0, count)
                                }
                            }
                        }
                        val name = Uri.parse(link).lastPathSegment?.takeIf { it.endsWith(".pdf", true) && it.length <= 180 }
                        (name ?: "Downloaded.pdf") to file
                    } finally {
                        connection.disconnect()
                    }
                }
                replace(name, Uri.fromFile(file), file)
                pending = null
            } catch (failure: CancellationException) {
                throw failure
            } catch (_: Exception) {
                error = "Could not import the link. Use a direct HTTPS PDF link of 20 MiB or less."
            } finally {
                pending?.delete()
                copying = false
            }
        }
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

internal suspend fun renderPdfPage(context: Context, handle: String, index: Int, maxEdge: Int): Pair<Bitmap, Int> =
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

// A thumbnail is optional. Keep automatic previews off the platform PDF renderer
// so picking a file does not depend on the device's native PDF rendering stack.
internal suspend fun renderAndroidThumbnail(context: Context, handle: String, index: Int): Bitmap? =
    withContext(pdfPreviewDispatcher) {
        val local = if (handle.startsWith("/")) File(handle) else null
        val snapshot = if (local == null) File.createTempFile("pdf-thumbnail-", ".pdf", context.cacheDir) else null
        try {
            if (snapshot != null) copyViewerPdf(context, handle, snapshot)
            PDFBoxResourceLoader.init(context.applicationContext)
            viewerDocument(local ?: checkNotNull(snapshot)).use { doc ->
                if (doc.isEncrypted || index !in 0 until doc.numberOfPages) return@use null
                val crop = doc.getPage(index).cropBox
                val longest = maxOf(crop.width, crop.height)
                if (!longest.isFinite() || longest <= 0f || crop.width <= 0f || crop.height <= 0f) return@use null
                ensureActive()
                PDFRenderer(doc).apply { isSubsamplingAllowed = true }
                    .renderImage(index, 192f / longest)
            }
        } finally {
            snapshot?.delete()
        }
    }

internal fun androidFilePreview(
    context: Context, handle: String?, name: String, key: Any? = handle,
    page: Int = 0, preferPlatformRenderer: Boolean = false, open: (String, String) -> Unit,
): PdfFilePreview? = if (handle == null || key == null) null else PdfFilePreview(
    key, {
        val platform = if (preferPlatformRenderer && handle.startsWith("/")) {
            try {
                renderPdfPage(context, handle, page, 192).first
            } catch (failure: CancellationException) {
                throw failure
            } catch (_: Exception) {
                null
            }
        } else null
        val bitmap = platform ?: try {
            renderAndroidThumbnail(context, handle, page)
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            android.util.Log.w("PdfThumbnail", "Page thumbnail failed: ${failure.javaClass.simpleName}")
            if (!preferPlatformRenderer && handle.startsWith("/")) renderPdfPage(context, handle, page, 192).first else null
        }
        bitmap?.asImageBitmap()
    },
    { open(handle, name) },
)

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
