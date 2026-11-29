package org.example.project.pdf

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSObject
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import java.io.File
import java.io.IOException
import java.util.IdentityHashMap
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

private fun key(name: String) = COSName.getPDFName(name)
private fun COSBase?.resolved(): COSBase? = if (this is COSObject) this.`object` else this

internal fun rasterSecurePdf(source: File, original: PDDocument, output: PDDocument,
                             areas: List<StampMark>, check: () -> Unit) {
    val pageAreas = areas.groupBy(StampMark::page)
    val descriptor = ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY)
    val renderer = try { PdfRenderer(descriptor) } catch (error: Exception) { descriptor.close(); throw error }
    renderer.use {
        if (renderer.pageCount != original.numberOfPages) throw IOException("Page count mismatch")
        for (index in 0 until renderer.pageCount) {
            check()
            val geometry = stampPage(original.getPage(index))
            renderer.openPage(index).use { opened ->
                val scale = 1800f / maxOf(opened.width, opened.height)
                val width = (opened.width * scale).roundToInt().coerceAtLeast(1)
                val height = (opened.height * scale).roundToInt().coerceAtLeast(1)
                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                try {
                    bitmap.setHasAlpha(false)
                    bitmap.eraseColor(Color.WHITE)
                    opened.render(bitmap, null, Matrix().apply { setScale(width.toFloat() / opened.width, height.toFloat() / opened.height) },
                        PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    check()
                    val canvas = Canvas(bitmap)
                    val paint = Paint().apply { color = Color.BLACK; isAntiAlias = false }
                    for (mark in pageAreas[index + 1].orEmpty()) {
                        val (a, b) = mark.points
                        val left = (floor(minOf(a.x, b.x) * width) - 2).coerceAtLeast(0f)
                        val right = (ceil(maxOf(a.x, b.x) * width) + 2).coerceAtMost(width.toFloat())
                        val top = (floor(minOf(a.y, b.y) * height) - 2).coerceAtLeast(0f)
                        val bottom = (ceil(maxOf(a.y, b.y) * height) + 2).coerceAtMost(height.toFloat())
                        canvas.drawRect(left, top, right, bottom, paint)
                    }
                    val out = PDPage(PDRectangle(geometry.displayedWidth, geometry.displayedHeight))
                    output.addPage(out)
                    PDPageContentStream(output, out).use { writer ->
                        writer.drawImage(JPEGFactory.createFromImage(output, bitmap, .9f), 0f, 0f,
                            geometry.displayedWidth, geometry.displayedHeight)
                    }
                } finally { bitmap.recycle() }
            }
        }
    }
}

internal fun applyVisibleSignature(document: PDDocument, assets: AssetManager, options: SecurityOptions,
                                   image: ByteArray?, check: () -> Unit) {
    if (options.image) {
        val edits = options.areas.map { mark -> ContentEdit(ContentOperation.Image, page = mark.page, points = mark.points) }
        applyAndroidContent(document, assets, edits, image, check)
    } else for (mark in options.areas) {
        check()
        val page = document.getPage(mark.page - 1)
        val geometry = stampPage(page)
        PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, true, true).use { stream ->
            stream.setStrokingColor(.08f, .16f, .36f)
            stream.setLineWidth(2f)
            stream.setLineCapStyle(1)
            stream.setLineJoinStyle(1)
            mark.points.forEachIndexed { index, p ->
                val point = geometry.userPoint(WatermarkPoint(p.x * geometry.displayedWidth, (1 - p.y) * geometry.displayedHeight))
                if (index == 0) stream.moveTo(point.x, point.y) else stream.lineTo(point.x, point.y)
            }
            stream.stroke()
        }
    }
}

private val actionTypes = setOf("GoTo", "GoToR", "GoToE", "Launch", "Thread", "URI", "Sound", "Movie", "Hide",
    "Named", "SubmitForm", "ResetForm", "ImportData", "JavaScript", "SetOCGState", "Rendition", "Trans", "GoTo3DView")

internal fun sanitizeAndroid(document: PDDocument, options: SecurityOptions, edit: Boolean, check: () -> Unit): Int {
    var changes = 0
    val seen = IdentityHashMap<COSBase, Boolean>()
    val pending = ArrayDeque<COSBase>()
    val trailer = document.document.trailer
    if (options.metadata && trailer.containsKey(key("Info"))) {
        changes++
        if (edit) trailer.removeItem(key("Info"))
    }
    pending.add(document.documentCatalog.cosObject)
    while (pending.isNotEmpty()) {
        check()
        val node = pending.removeLast()
        if (seen.put(node, true) != null) continue
        if (seen.size > 150_000) throw IOException("Document structure exceeds cleanup limit")
        when (node) {
            is COSDictionary -> {
                fun remove(name: String) {
                    if (node.containsKey(key(name))) {
                        changes++
                        if (edit) node.removeItem(key(name))
                    }
                }
                if (options.metadata) remove("Metadata")
                if (options.attachments) {
                    listOf("EmbeddedFiles", "AF", "EF", "RF", "Collection").forEach(::remove)
                    val annotations = node.getDictionaryObject(key("Annots")) as? COSArray
                    if (annotations != null) {
                        val retained = COSArray()
                        repeat(annotations.size()) { index ->
                            val value = annotations.getObject(index)
                            if (value is COSDictionary && value.getNameAsString(key("Subtype")) == "FileAttachment") changes++
                            else retained.add(annotations.get(index))
                        }
                        if (edit && retained.size() != annotations.size()) node.setItem(key("Annots"), retained)
                    }
                    if (node.getNameAsString(key("Subtype")) in setOf("RichMedia", "Screen", "Movie", "Sound") ||
                        node.getNameAsString(key("Type")) == "EmbeddedFile") {
                        throw WatermarkFailure(SplitValidation.Issue.UnsupportedSecurity)
                    }
                }
                if (options.actions) {
                    if (node.containsKey(key("XFA"))) throw WatermarkFailure(SplitValidation.Issue.UnsupportedSecurity)
                    listOf("OpenAction", "AA", "JavaScript", "JS").forEach(::remove)
                    val action = node.getDictionaryObject(key("A")) as? COSDictionary
                    if (action?.getNameAsString(key("S")) in actionTypes) remove("A")
                    if (node.getNameAsString(key("S")) in actionTypes) {
                        remove("S")
                        remove("Next")
                    }
                }
                for (name in node.keySet()) {
                    val child = node.getItem(name).resolved()
                    if (child is COSDictionary || child is COSArray) pending.add(child)
                }
            }
            is COSArray -> repeat(node.size()) { index ->
                val child = node.getObject(index)
                if (child is COSDictionary || child is COSArray) pending.add(child)
            }
        }
    }
    return changes
}
