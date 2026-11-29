package org.example.project.pdf

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceGray
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import java.io.File
import java.io.IOException
import java.util.IdentityHashMap
import kotlin.math.roundToInt

private fun COSDictionary.dictionary(key: COSName) = getDictionaryObject(key) as? COSDictionary
private fun named(value: String) = COSName.getPDFName(value)

private fun walkResources(root: COSDictionary?, check: () -> Unit, visit: (COSDictionary) -> Unit) {
    val seen = IdentityHashMap<COSDictionary, Boolean>()
    val queue = ArrayDeque<COSDictionary>()
    root?.let(queue::addLast)
    while (queue.isNotEmpty()) {
        check()
        val resources = queue.removeLast()
        if (seen.put(resources, true) != null) continue
        if (seen.size > 4096) throw IOException("Too many nested resource dictionaries")
        visit(resources)
        val objects = resources.dictionary(COSName.XOBJECT) ?: continue
        objects.keySet().forEach { key ->
            check()
            val form = objects.getDictionaryObject(key) as? COSStream
            if (form?.getNameAsString(COSName.SUBTYPE) == "Form") {
                form.dictionary(COSName.RESOURCES)?.let(queue::addLast)
            }
        }
    }
}

internal fun inspectOptimization(document: PDDocument, indices: List<Int>, check: () -> Unit): List<String> =
    indices.map { index ->
        val page = document.getPage(index)
        val layout = page.layoutPage()
        val fonts = linkedSetOf<String>()
        val images = mutableListOf<String>()
        val seenImages = IdentityHashMap<COSStream, Boolean>()
        walkResources(page.resources?.cosObject, check) { resources ->
            resources.dictionary(COSName.FONT)?.let { entries ->
                entries.keySet().forEach { key ->
                    val font = entries.dictionary(key)
                    val label = font?.getNameAsString(COSName.BASE_FONT)
                        ?: font?.getNameAsString(COSName.SUBTYPE) ?: key.name
                    if (fonts.size < 64) fonts += safeInventoryName(label)
                }
            }
            resources.dictionary(COSName.XOBJECT)?.let { entries ->
                entries.keySet().forEach { key ->
                    val stream = entries.getDictionaryObject(key) as? COSStream
                    if (stream?.getNameAsString(COSName.SUBTYPE) == "Image" && seenImages.put(stream, true) == null) {
                        val w = stream.getInt(COSName.WIDTH)
                        val h = stream.getInt(COSName.HEIGHT)
                        images += if (w > 0 && h > 0) "$w × $h px" else "Unknown dimensions"
                    }
                }
            }
        }
        inventoryLine(index + 1, layout.width * page.userUnit, layout.height * page.userUnit, layout.rotation, fonts, images)
    }

internal fun optimizeSelectedImages(document: PDDocument, selected: Set<Int>, edge: Int, grayscale: Boolean, check: () -> Unit): Int {
    val excluded = IdentityHashMap<COSDictionary, Boolean>()
    if (selected.size < document.numberOfPages) document.pages.forEachIndexed { index, page ->
        if (index !in selected) walkResources(page.resources?.cosObject, check) { resource ->
            resource.dictionary(COSName.XOBJECT)?.let { excluded[it] = true }
        }
    }
    val replacements = IdentityHashMap<COSStream, PDImageXObject?>()
    val visited = IdentityHashMap<COSDictionary, Boolean>()
    var budget = 36_000_000L
    var changed = 0
    for (index in selected) walkResources(document.getPage(index).resources?.cosObject, check) { dictionary ->
        val entries = dictionary.dictionary(COSName.XOBJECT) ?: return@walkResources
        if (excluded.containsKey(entries) || visited.put(entries, true) != null) return@walkResources
        val resources = PDResources(dictionary)
        for (key in entries.keySet().toList()) {
            check()
            val stream = entries.getDictionaryObject(key) as? COSStream ?: continue
            if (stream.getNameAsString(COSName.SUBTYPE) != "Image") continue
            if (!replacements.containsKey(stream)) {
                replacements[stream] = try {
                    val image = resources.getXObject(key) as? PDImageXObject
                    val pixels = (image?.width ?: 0).toLong() * (image?.height ?: 0)
                    if (image == null || pixels !in 1..minOf(6_000_000, budget) ||
                        image.isStencil || image.bitsPerComponent != 8 ||
                        listOf("SMask", "Mask", "SMaskInData", "ImageMask", "Decode", "Alternates", "OC", "Metadata").any { stream.containsKey(named(it)) } ||
                        image.colorSpace !is PDDeviceRGB && image.colorSpace !is PDDeviceGray ||
                        (!grayscale && maxOf(image.width, image.height) <= edge) ||
                        (grayscale && image.colorSpace is PDDeviceGray)
                    ) null else {
                        budget -= pixels
                        val bitmap = image.image ?: continue
                        encodeOptimizedImage(document, bitmap, edge, grayscale, check)
                    }
                } catch (_: IOException) {
                    null
                } catch (_: IllegalArgumentException) {
                    null
                }
                if (replacements[stream] != null) changed++
            }
            replacements[stream]?.let { resources.put(key, it) }
        }
    }
    return changed
}

private fun encodeOptimizedImage(document: PDDocument, source: Bitmap, edge: Int, grayscale: Boolean,
                                 check: () -> Unit): PDImageXObject {
    val scale = if (grayscale) 1.0 else minOf(1.0, edge.toDouble() / maxOf(source.width, source.height))
    val work = if (scale < 1) Bitmap.createScaledBitmap(source, maxOf(1, (source.width * scale).roundToInt()),
        maxOf(1, (source.height * scale).roundToInt()), true)
        else source.copy(Bitmap.Config.ARGB_8888, true)
    return try {
        work.setHasAlpha(false)
        if (grayscale) grayBitmap(work, check)
        JPEGFactory.createFromImage(document, work, .88f)
    } finally {
        work.recycle()
    }
}

private fun grayBitmap(bitmap: Bitmap, check: () -> Unit) {
    val row = IntArray(bitmap.width)
    for (y in 0 until bitmap.height) {
        if (y % 32 == 0) check()
        bitmap.getPixels(row, 0, row.size, 0, y, row.size, 1)
        for (x in row.indices) {
            val pixel = row[x]
            val level = (299 * (pixel shr 16 and 255) + 587 * (pixel shr 8 and 255) + 114 * (pixel and 255) + 500) / 1000
            row[x] = (pixel and -0x1000000) or (level * 0x010101)
        }
        bitmap.setPixels(row, 0, row.size, 0, y, row.size, 1)
    }
}

internal fun rasterGrayPages(document: PDDocument, file: File, selected: List<Int>, check: () -> Unit) {
    val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    val renderer = try { PdfRenderer(descriptor) } catch (error: Exception) { descriptor.close(); throw error }
    renderer.use {
        for (index in selected) {
            check()
            renderer.openPage(index).use { raster ->
                val scale = 1200f / maxOf(raster.width, raster.height)
                val width = maxOf(1, (raster.width * scale).roundToInt())
                val height = maxOf(1, (raster.height * scale).roundToInt())
                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                try {
                    bitmap.setHasAlpha(false)
                    bitmap.eraseColor(android.graphics.Color.WHITE)
                    raster.render(bitmap, null, Matrix().apply { setScale(width.toFloat() / raster.width, height.toFloat() / raster.height) },
                        PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    grayBitmap(bitmap, check)
                    val page = document.getPage(index)
                    val dimensions = page.layoutPage()
                    val w = dimensions.width.toFloat()
                    val h = dimensions.height.toFloat()
                    page.mediaBox = PDRectangle(w, h)
                    page.cropBox = PDRectangle(w, h)
                    page.rotation = 0
                    listOf(COSName.ANNOTS, COSName.ART_BOX, COSName.TRIM_BOX, COSName.BLEED_BOX).forEach(page.cosObject::removeItem)
                    page.resources = PDResources()
                    PDPageContentStream(document, page, PDPageContentStream.AppendMode.OVERWRITE, true).use { stream ->
                        stream.drawImage(JPEGFactory.createFromImage(document, bitmap, .9f), 0f, 0f, w, h)
                    }
                } finally {
                    bitmap.recycle()
                }
            }
        }
    }
}
