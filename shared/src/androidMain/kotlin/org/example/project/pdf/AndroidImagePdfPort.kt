package org.example.project.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.asImageBitmap
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.koin.compose.viewmodel.koinViewModel

@Composable
internal fun AndroidImagePdfContent(workspace: AndroidPdfWorkspace, model: ImagePdfViewModel = koinViewModel()) {
    val state by model.state.collectAsState()
    val chooser = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) model.add(uris.map(Uri::toString))
    }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) model.save(uri.toString())
    }
    val context = LocalContext.current
    var pendingPath by rememberSaveable { mutableStateOf<String?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        pendingPath?.let { path ->
            val file = File(path)
            if (success) model.add(listOf(FileProvider.getUriForFile(context, "${context.packageName}.capture", file).toString()))
            else file.delete()
        }
        pendingPath = null
    }
    AndroidResultControls(workspace) { preview, use ->
        ImagePdfScreen(model, { chooser.launch(arrayOf("image/jpeg", "image/png")) }, { saver.launch(state.outputName) },
            capture = {
                try {
                    val folder = File(context.cacheDir, "camera-capture").apply {
                        mkdirs()
                        listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000 }?.forEach { it.delete() }
                    }
                    val photo = File.createTempFile("photo-", ".jpg", folder)
                    pendingPath = photo.absolutePath
                    camera.launch(FileProvider.getUriForFile(context, "${context.packageName}.capture", photo))
                } catch (_: Exception) {
                    pendingPath?.let { File(it).delete() }
                    pendingPath = null
                    model.captureFailure()
                }
            },
            previewResult = { _, name -> androidFilePreview(context, model.localOutput(), name, open = preview) },
            useResult = { _, name -> model.localOutput()?.let { use(it, name) } })
    }
}

internal class AndroidImagePdfPort(private val context: Context) : ImagePdfPort {
    private val files = mutableMapOf<String, File>()
    private var output: File? = null
    private val scratch get() = context.cacheDir

    override suspend fun pick(handles: List<String>, remaining: Int): List<ImagePdfInput> {
        if (handles.size > remaining) throw ImagePdfFailure("Choose at most $remaining more images.")
        val pending = mutableListOf<File>()
        try {
            val images = withContext(Dispatchers.IO) {
                var remainingBytes = IMAGE_PDF_MAX_BYTES
                var pixels = 0L
                handles.map { handle ->
                    val uri = Uri.parse(handle)
                    val file = File.createTempFile("image-pdf-input-", ".image", scratch)
                    pending += file
                    context.contentResolver.openInputStream(uri)?.use { source ->
                        file.outputStream().use { sink ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            while (true) {
                                ensureActive()
                                val count = source.read(buffer)
                                if (count < 0) break
                                remainingBytes -= count
                                if (remainingBytes < 0) throw ImagePdfFailure("Choose images with a combined size of 20 MiB or less.")
                                sink.write(buffer, 0, count)
                            }
                        }
                    } ?: throw IOException("Could not read image")
                    val info = inspectAndroidImage(file)
                    pixels += info.width.toLong() * info.height
                    if (pixels > IMAGE_PDF_TOTAL_PIXELS) throw ImagePdfFailure("Choose at most 48 megapixels across all images.")
                    val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                        if (it.moveToFirst()) it.getString(0) else null
                    } ?: "Selected image"
                    val largest = maxOf(info.width, info.height)
                    var sample = 1
                    while (largest / sample > 320) sample *= 2
                    val thumbnail = decodeAndroidImage(file, info.orientation, sample).asImageBitmap()
                    ImagePdfInput(file.name, name, info.width, info.height, file.length(), thumbnail)
                }
            }
            files.putAll(pending.associateBy(File::getName))
            pending.clear()
            return images
        } catch (_: IOException) {
            throw ImagePdfFailure("Could not read an image. Choose a valid JPEG or PNG.")
        } catch (_: SecurityException) {
            throw ImagePdfFailure("Could not read the selected images.")
        } finally {
            pending.forEach { it.delete() }
            handles.map(Uri::parse).filter { it.authority == "${context.packageName}.capture" }.forEach {
                runCatching { context.contentResolver.delete(it, null, null) }
            }
        }
    }

    override suspend fun create(inputs: List<ImagePdfInput>, options: ImagePdfOptions) {
        val selected = inputs.map { files[it.id] ?: throw ImagePdfFailure("Add the missing image again.") }
        var pending: File? = null
        try {
            withContext(Dispatchers.IO) {
                val file = File.createTempFile("image-pdf-output-", ".pdf", scratch)
                pending = file
                writeAndroidImagePdf(selected, options, file) { ensureActive() }
            }
            clearOutput()
            output = pending
            pending = null
        } catch (_: IOException) {
            throw ImagePdfFailure("Could not create the PDF. Check available storage and retry.")
        } finally {
            pending?.delete()
        }
    }

    override fun localOutput(): String? = output?.absolutePath

    override suspend fun export(destination: String, name: String) {
        val file = output ?: throw ImagePdfFailure("Create the PDF before saving.")
        try {
            withContext(Dispatchers.IO) {
                context.contentResolver.openOutputStream(Uri.parse(destination), "wt")?.use { sink ->
                    file.inputStream().use { it.copyTo(sink) }
                } ?: throw IOException("No destination")
            }
        } catch (_: IOException) {
            throw ImagePdfFailure("Could not finish saving. Choose a new destination and retry.")
        } catch (_: SecurityException) {
            throw ImagePdfFailure("Could not write to that destination.")
        }
    }

    override fun remove(input: ImagePdfInput) {
        files.remove(input.id)?.delete()
    }

    override fun clearOutput() {
        output?.delete()
        output = null
    }

    override fun close() {
        files.values.forEach { it.delete() }
        files.clear()
        clearOutput()
    }
}

internal data class AndroidImageInfo(val width: Int, val height: Int, val orientation: Int)

internal fun inspectAndroidImage(file: File): AndroidImageInfo {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    if (bounds.outMimeType !in listOf("image/jpeg", "image/png") || bounds.outWidth < 1 || bounds.outHeight < 1) {
        throw ImagePdfFailure("Choose a valid JPEG or PNG.")
    }
    if (bounds.outWidth.toLong() * bounds.outHeight > IMAGE_PDF_MAX_PIXELS) {
        throw ImagePdfFailure("Each image must be 16 megapixels or less.")
    }
    val orientation = ExifInterface(file.path)
        .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    val swapsAxes = orientation in ExifInterface.ORIENTATION_TRANSPOSE..ExifInterface.ORIENTATION_ROTATE_270
    return if (swapsAxes) AndroidImageInfo(bounds.outHeight, bounds.outWidth, orientation)
    else AndroidImageInfo(bounds.outWidth, bounds.outHeight, orientation)
}

internal fun decodeAndroidImage(file: File, orientation: Int, sample: Int = 1): Bitmap {
    val bitmap = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
        ?: throw ImagePdfFailure("Could not decode a selected image.")
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.setRotate(90f); matrix.postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
        ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.setRotate(-90f); matrix.postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
        else -> return bitmap
    }
    return try {
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    } finally {
        bitmap.recycle()
    }
}

internal fun writeAndroidImagePdf(files: List<File>, options: ImagePdfOptions, target: File, checkCanceled: () -> Unit) {
    val margin = options.margin ?: throw ImagePdfFailure("Enter a margin that fits the page.")
    if (files.isEmpty()) throw ImagePdfFailure("Add at least one image.")
    val document = PdfDocument()
    try {
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        for ((index, file) in files.withIndex()) {
            checkCanceled()
            val info = inspectAndroidImage(file)
            val image = decodeAndroidImage(file, info.orientation)
            try {
                val page = document.startPage(PdfDocument.PageInfo.Builder(options.width, options.height, index + 1).create())
                try {
                    val fit = imageFit(image.width, image.height, options.width, options.height, margin)
                    page.canvas.drawColor(Color.WHITE)
                    page.canvas.drawBitmap(image, null, RectF(fit.left, fit.top, fit.left + fit.width, fit.top + fit.height), paint)
                } finally {
                    document.finishPage(page)
                }
            } finally {
                image.recycle()
            }
        }
        checkCanceled()
        target.outputStream().use(document::writeTo)
        if (target.length() > 40L * 1024 * 1024) {
            throw ImagePdfFailure("The output exceeds 40 MiB. Use fewer or smaller images.")
        }
    } finally {
        document.close()
    }
}
