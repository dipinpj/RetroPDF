package org.example.project.pdf

import android.graphics.Bitmap
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import java.io.File
import java.io.IOException
import java.util.Collections
import java.util.IdentityHashMap
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import kotlin.math.max

internal fun optimizePdf(document: PDDocument, directory: File, quality: Int, check: () -> Unit): Boolean {
    val scanApplied = quality < 100 && optimizeImages(document, quality, check)
    val temporary = File(directory, "stream.tmp")
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    var remaining = 80L * 1024 * 1024
    try {
        for (reference in document.document.objects) {
            check()
            if (remaining <= 0) break
            val stream = reference.getObject() as? COSStream ?: continue
            val filter = stream.getDictionaryObject(COSName.FILTER)
            if (filter != null && filter != COSName.FLATE_DECODE) continue
            if (stream.containsKey(COSName.DECODE_PARMS)) continue
            if (stream.getNameAsString(COSName.TYPE) in setOf("ObjStm", "XRef")) continue

            val limit = minOf(remaining, 32L * 1024 * 1024)
            var decoded = 0L
            val deflater = Deflater(Deflater.BEST_COMPRESSION)
            try {
                stream.createInputStream().use { input ->
                    DeflaterOutputStream(temporary.outputStream(), deflater).use { output ->
                        while (decoded <= limit) {
                            check()
                            val length = input.read(buffer)
                            if (length < 0) break
                            decoded += length
                            if (decoded <= limit) output.write(buffer, 0, length)
                        }
                    }
                }
            } catch (_: IOException) {
                continue
            } finally {
                deflater.end()
                remaining -= decoded
            }
            if (decoded <= limit && temporary.length() < stream.length) {
                stream.createRawOutputStream().use { output ->
                    temporary.inputStream().use { it.copyTo(output) }
                }
                stream.setItem(COSName.FILTER, COSName.FLATE_DECODE)
            }
        }
    } finally {
        temporary.delete()
    }
    return scanApplied
}

private fun optimizeImages(document: PDDocument, quality: Int, check: () -> Unit): Boolean {
    val visited = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
    val replacements = IdentityHashMap<COSStream, PDImageXObject?>()
    var pixelBudget = 64_000_000L
    var changed = false

    val pending = ArrayDeque<PDResources>()
    document.pages.forEach { page ->
        check()
        page.resources?.let(pending::addLast)
    }
    while (pending.isNotEmpty()) {
        check()
        val resources = pending.removeLast()
        if (!visited.add(resources.cosObject)) continue
        for (name in resources.xObjectNames) {
            check()
            val xObject = try {
                resources.getXObject(name)
            } catch (_: IOException) {
                continue
            }
            when (xObject) {
                is PDFormXObject -> xObject.resources?.let(pending::addLast)
                is PDImageXObject -> {
                    val stream = xObject.cosObject
                    if (!replacements.containsKey(stream)) {
                        val pixels = xObject.width.toLong() * xObject.height
                        replacements[stream] = if (pixels in 1..minOf(16_000_000, pixelBudget)) {
                            pixelBudget -= pixels
                            try {
                                smallerImage(document, xObject, quality, check)
                            } catch (_: IOException) {
                                null
                            }
                        } else null
                    }
                    replacements[stream]?.let { replacement ->
                        resources.put(name, replacement)
                        changed = true
                    }
                }
            }
        }
    }
    return changed
}

private val unsupportedImageKeys = listOf("SMask", "Mask", "SMaskInData", "Decode", "Alternates")

private fun smallerImage(document: PDDocument, image: PDImageXObject, quality: Int, check: () -> Unit): PDImageXObject? {
    if (image.width < 256 || image.height < 256 || image.isStencil || image.bitsPerComponent != 8 ||
        unsupportedImageKeys.any { image.cosObject.containsKey(COSName.getPDFName(it)) } ||
        image.colorSpace !is PDDeviceRGB
    ) return null
    val edge = max(image.width, image.height)
    val target = 700 + quality * 12
    val decoded = image.getImage(null, max(1, edge / target)) ?: return null
    check()
    val scaled = if (edge > target) {
        Bitmap.createScaledBitmap(decoded, image.width * target / edge, image.height * target / edge, true)
    } else decoded
    return try {
        val replacement = JPEGFactory.createFromImage(document, scaled, quality / 100f)
        check()
        replacement.takeIf { it.cosObject.length < image.cosObject.length }
    } finally {
        if (scaled !== decoded) scaled.recycle()
    }
}
