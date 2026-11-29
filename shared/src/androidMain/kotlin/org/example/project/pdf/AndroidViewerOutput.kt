package org.example.project.pdf

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import androidx.core.content.FileProvider
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.File
import java.io.OutputStream
import kotlinx.coroutines.*

class ViewerShareProvider : FileProvider()

internal fun viewerFilename(name: String): String {
    val stem = safeAttachmentName(name, 1, mutableSetOf()).replace(Regex("(?i)\\.pdf$"), "").take(85)
    return stem.ifBlank { "document" } + ".pdf"
}

private suspend fun outputCopy(context: Context, source: File, directory: String, name: String): File =
    withContext(Dispatchers.IO) {
        val root = File(context.cacheDir, directory).apply { mkdirs() }
        root.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000 }?.forEach { it.deleteRecursively() }
        val folder = File(root, java.util.UUID.randomUUID().toString()).apply { mkdir() }
        val copy = File(folder, viewerFilename(name))
        try {
            source.inputStream().use { input ->
                copy.outputStream().use { target ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        target.write(buffer, 0, count)
                    }
                }
            }
            copy
        } catch (error: Exception) {
            folder.deleteRecursively()
            throw error
        }
    }

internal suspend fun shareViewerFile(context: Context, source: ViewerSource, name: String) {
    val file = outputCopy(context, source.file, "viewer-share", name)
    try {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.viewer", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newUri(context.contentResolver, file.name, uri)
        }
        context.startActivity(Intent.createChooser(intent, "Share PDF").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    } catch (error: Exception) {
        file.parentFile?.deleteRecursively()
        throw error
    }
}

private tailrec fun findViewerActivity(context: Context): Activity? = when (context) {
    is Activity -> context
    is ContextWrapper -> if (context.baseContext !== context) findViewerActivity(context.baseContext) else null
    else -> null
}

internal suspend fun printViewerFile(context: Context, source: ViewerSource, name: String) {
    val activity = findViewerActivity(context) ?: throw InspectionProblem("System printing is unavailable.")
    val manager = activity.getSystemService(Context.PRINT_SERVICE) as? PrintManager
        ?: throw InspectionProblem("System printing is unavailable.")
    val copy = outputCopy(context, source.file, "viewer-print", name)
    try {
        manager.print(viewerFilename(name), ViewerPrintAdapter(copy, source.count), PrintAttributes.Builder().build())
    } catch (error: Exception) {
        copy.parentFile?.deleteRecursively()
        throw error
    }
}

internal fun viewerPrintIndices(count: Int, ranges: Array<PageRange>): List<Int> =
    (0 until count).filter { index -> ranges.any { range -> index in range.start..range.end } }

internal fun writeViewerPrint(source: File, count: Int, pages: List<Int>, out: OutputStream, check: () -> Unit) {
    if (pages.size == count && pages.indices.all { pages[it] == it }) {
        source.inputStream().use { input ->
            val bytes = ByteArray(8192)
            while (true) {
                check()
                val n = input.read(bytes)
                if (n < 0) break
                out.write(bytes, 0, n)
            }
        }
    } else viewerDocument(source).use { original ->
        PDDocument().use { result ->
            for (index in pages) {
                check()
                val page = original.getPage(index)
                result.importPage(page).apply {
                    resources = page.resources
                    cropBox = page.cropBox
                    mediaBox = page.mediaBox
                    rotation = page.rotation
                }
            }
            result.save(out)
            check()
        }
    }
}

private class ViewerPrintAdapter(private val copy: File, private val count: Int) : PrintDocumentAdapter() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    override fun onLayout(
        oldAttributes: PrintAttributes?, newAttributes: PrintAttributes?, cancellationSignal: CancellationSignal,
        callback: LayoutResultCallback, extras: android.os.Bundle?,
    ) {
        if (cancellationSignal.isCanceled) callback.onLayoutCancelled()
        else callback.onLayoutFinished(PrintDocumentInfo.Builder(copy.name).setPageCount(count)
            .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), oldAttributes != newAttributes)
    }

    override fun onWrite(pages: Array<PageRange>, destination: ParcelFileDescriptor,
        cancellationSignal: CancellationSignal, callback: WriteResultCallback) {
        val selected = viewerPrintIndices(count, pages)
        if (selected.isEmpty()) { destination.close(); callback.onWriteFailed("Select pages to print."); return }
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(destination).use { out ->
                    withContext(Dispatchers.IO) {
                        writeViewerPrint(copy, count, selected, out) {
                            ensureActive()
                            if (cancellationSignal.isCanceled) throw CancellationException()
                        }
                    }
                }
                if (cancellationSignal.isCanceled) callback.onWriteCancelled()
                else {
                    val written = mutableListOf<PageRange>()
                    var start = selected.first()
                    var end = start
                    for (index in selected.drop(1)) {
                        if (index == end + 1) end = index
                        else { written += PageRange(start, end); start = index; end = index }
                    }
                    written += PageRange(start, end)
                    callback.onWriteFinished(written.toTypedArray())
                }
            } catch (_: CancellationException) { callback.onWriteCancelled() }
            catch (_: Exception) { callback.onWriteFailed("Could not prepare the requested pages.") }
        }
    }

    override fun onFinish() { scope.cancel(); copy.parentFile?.deleteRecursively() }
}
