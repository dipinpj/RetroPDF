package org.example.project.pdf

import android.graphics.Bitmap
import android.graphics.Matrix as BitmapMatrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.multipdf.LayerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.util.Matrix
import java.io.File

internal fun PDPage.layoutPage(): LayoutPage {
    val box = cropBox
    return LayoutPage(LayoutRect(box.lowerLeftX.toDouble(), box.lowerLeftY.toDouble(), box.width.toDouble(),
        box.height.toDouble()), rotationAfter(0, rotation))
}

internal fun PDDocument.interactiveLayout(): Boolean =
    documentCatalog.cosObject.containsKey(COSName.ACRO_FORM) ||
        documentCatalog.cosObject.containsKey(COSName.getPDFName("Perms")) ||
        pages.any { page -> page.annotations.any { it.subtype == "Widget" } }

internal fun PDDocument.unsupportedLayout(): Boolean = pages.any { page ->
    val geometry = page.layoutPage()
    page.userUnit != 1f || listOf(geometry.box.x, geometry.box.y, geometry.width, geometry.height).any { !it.isFinite() } ||
        geometry.width !in 1.0..14_400.0 || geometry.height !in 1.0..14_400.0
}

internal fun writeLayout(source: PDDocument, output: PDDocument, sheets: List<LayoutSheet>, cropOnly: Boolean, check: () -> Unit) {
    if (cropOnly) {
        sheets.forEach { sheet ->
            check()
            val placement = sheet.placements.single()
            if (placement.matrix.isEmpty()) source.getPage(placement.source).cropBox = placement.clip.pdfBox()
        }
        return
    }
    val utility = LayerUtility(output)
    val forms = mutableMapOf<Int, com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject>()
    sheets.forEach { sheet ->
        check()
        val page = PDPage(PDRectangle(sheet.width.toFloat(), sheet.height.toFloat()))
        output.addPage(page)
        PDPageContentStream(output, page).use { stream ->
            sheet.placements.forEach { placement ->
                val form = forms.getOrPut(placement.source) {
                    utility.importPageAsForm(source, placement.source).apply {
                        setMatrix(com.tom_roush.harmony.awt.geom.AffineTransform())
                        bBox = source.getPage(placement.source).cropBox
                    }
                }
                val (x, y, w, h) = placement.clip
                val matrix = placement.matrix.map(Double::toFloat)
                stream.saveGraphicsState()
                stream.addRect(x.toFloat(), y.toFloat(), w.toFloat(), h.toFloat())
                stream.clip()
                stream.transform(Matrix(matrix[0], matrix[1], matrix[2], matrix[3], matrix[4], matrix[5]))
                stream.drawForm(form)
                stream.restoreGraphicsState()
            }
        }
    }
}

private fun LayoutRect.pdfBox() = PDRectangle(x.toFloat(), y.toFloat(), width.toFloat(), height.toFloat())

internal fun detectedTrim(source: File, indices: List<Int>, check: () -> Unit): Map<Int, LayoutRect> {
    val descriptor = ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY)
    val renderer = try { PdfRenderer(descriptor) } catch (error: Exception) {
        descriptor.close()
        throw error
    }
    return renderer.use {
        buildMap {
            indices.forEach { index ->
                check()
                renderer.openPage(index).use { page ->
                    val scale = 192f / maxOf(page.width, page.height)
                    val w = (page.width * scale).toInt().coerceAtLeast(1)
                    val h = (page.height * scale).toInt().coerceAtLeast(1)
                    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    try {
                        bitmap.eraseColor(android.graphics.Color.WHITE)
                        page.render(bitmap, null, BitmapMatrix().apply { setScale(w.toFloat() / page.width, h.toFloat() / page.height) },
                            PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        var left = w
                        var top = h
                        var right = 0
                        var bottom = 0
                        val pixels = IntArray(w * h)
                        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
                        for (y in 0 until h) for (x in 0 until w) {
                            val rgb = pixels[y * w + x]
                            if ((rgb and 0xFFFFFF) != 0xFFFFFF) {
                                left = minOf(left, x); top = minOf(top, y)
                                right = maxOf(right, x + 1); bottom = maxOf(bottom, y + 1)
                            }
                        }
                        if (right > left && bottom > top) {
                            val x = (left - 2).coerceAtLeast(0)
                            val y = (top - 2).coerceAtLeast(0)
                            put(index, LayoutRect(x.toDouble() / w, (h - (bottom + 2).coerceAtMost(h)).toDouble() / h,
                                ((right + 2).coerceAtMost(w) - x).toDouble() / w, ((bottom + 2).coerceAtMost(h) - y).toDouble() / h))
                        }
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
        }
    }
}
