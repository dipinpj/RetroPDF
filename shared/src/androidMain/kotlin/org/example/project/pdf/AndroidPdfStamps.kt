package org.example.project.pdf

import android.content.res.AssetManager
import android.graphics.BitmapFactory
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSFloat
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.util.Matrix
import java.io.IOException
import kotlin.math.PI

private fun key(value: String) = COSName.getPDFName(value)
private fun numbers(values: List<Float>) = COSArray().apply { values.forEach { add(COSFloat(it)) } }

internal const val STAMP_IMAGE_BYTES = 8 * 1024 * 1024

internal fun stampImageFile(bytes: ByteArray): BitmapFactory.Options {
    require(bytes.size in 1..STAMP_IMAGE_BYTES)
    val image = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, image)
    require(image.outMimeType in listOf("image/png", "image/jpeg") &&
        image.outWidth > 0 && image.outHeight > 0 && image.outWidth.toLong() * image.outHeight <= 12_000_000)
    return image
}

internal fun embedStampImage(document: PDDocument, bytes: ByteArray): PDImageXObject =
    if (stampImageFile(bytes).outMimeType == "image/jpeg") JPEGFactory.createFromByteArray(document, bytes)
    else {
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: throw IOException("Invalid PNG")
        try { LosslessFactory.createFromImage(document, bitmap) } finally { bitmap.recycle() }
    }

internal fun applyAndroidStamps(document: PDDocument, assets: AssetManager, options: StampOptions,
                                pages: List<Int>, image: ByteArray?, check: () -> Unit) {
    if (options.action == StampAction.Content) {
        applyAndroidContent(document, assets, options.edits, image, check)
        return
    }
    if (options.action.editable) {
        options.marks.forEach { mark ->
            check()
            val page = document.getPage(mark.page - 1)
            addAndroidMark(document, page, mark)
        }
        return
    }
    val action = options.action
    val font = if (action != StampAction.Image && action != StampAction.Barcode) {
        assets.open("pdf-engine/NotoSans-Regular.ttf").use { PDType0Font.load(document, it) }
    } else null
    val asset = if (action == StampAction.Image) embedStampImage(document, image ?: throw IOException("Missing image")) else null
    val barcode = if (action == StampAction.Barcode) code39Bars(options.text) else null
    val size = options.size.toFloat()
    val alpha = PDExtendedGraphicsState().apply { nonStrokingAlphaConstant = options.opacity.toFloat() / 100f }
    pages.forEachIndexed { offset, index ->
        check()
        val page = document.getPage(index)
        val geometry = stampPage(page)
        PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, true, true).use { stream ->
            stream.saveGraphicsState()
            val angle = geometry.rotation * PI / 180
            if (asset != null || barcode != null) {
                val unit = .9f / page.userUnit
                val width = if (barcode != null) barcode.width * unit else minOf(
                    geometry.displayedWidth * options.scale.toInt() / 100f,
                    geometry.displayedHeight * .8f * asset!!.width / asset.height)
                val height = if (barcode != null) 36f / page.userUnit else width * asset!!.height / asset.width
                val anchor = stampBox(geometry, width, height, options.position)
                val point = geometry.userPoint(anchor)
                stream.transform(Matrix.getRotateInstance(angle, point.x, point.y))
                if (asset != null) {
                    stream.setGraphicsStateParameters(alpha)
                    stream.drawImage(asset, 0f, 0f, width, height)
                } else {
                    stream.setNonStrokingColor(1f)
                    stream.addRect(0f, 0f, width, height); stream.fill()
                    stream.setNonStrokingColor(0f)
                    checkNotNull(barcode).runs.forEach { (x, w) -> stream.addRect(x * unit, height * .1f, w * unit, height * .8f) }
                    stream.fill()
                }
            } else if (font != null) {
                stream.setGraphicsStateParameters(alpha)
                stream.setNonStrokingColor(.15f)
                val lines = stampText(options, offset, pages.size).groupBy({ it.second }, { it.first })
                for ((position, values) in lines) {
                    values.forEachIndexed { indexInGroup, text ->
                        val width = try { font.getStringWidth(text) * size / 1000f }
                            catch (_: IllegalArgumentException) { throw WatermarkFailure(SplitValidation.Issue.WatermarkGlyph) }
                        val descriptor = font.fontDescriptor
                        val ascent = descriptor.ascent * size / 1000f
                        val descent = descriptor.descent * size / 1000f
                        val lineHeight = (ascent - descent) * 1.18f
                        val height = lineHeight * values.size
                        val anchor = stampBox(geometry, width, height, position)
                        val point = geometry.userPoint(WatermarkPoint(anchor.x, anchor.y + height - (indexInGroup + 1) * lineHeight - descent))
                        stream.beginText()
                        stream.setFont(font, size)
                        stream.setTextMatrix(Matrix.getRotateInstance(angle, point.x, point.y))
                        stream.showText(text)
                        stream.endText()
                    }
                }
            }
            stream.restoreGraphicsState()
        }
    }
}

internal fun stampPage(page: PDPage): WatermarkPage {
    val crop = page.cropBox
    if (crop.width !in 1f..14400f || crop.height !in 1f..14400f ||
        !crop.lowerLeftX.isFinite() || !crop.lowerLeftY.isFinite() || page.userUnit != 1f)
        throw WatermarkFailure(SplitValidation.Issue.InvalidStamp)
    return WatermarkPage(crop.lowerLeftX, crop.lowerLeftY, crop.width, crop.height, page.rotation)
}

private fun addAndroidMark(document: PDDocument, page: PDPage, mark: StampMark) {
    val geometry = markGeometry(stampPage(page), mark)
    val normal = document.document.createCOSStream().apply {
        setName(COSName.TYPE, "XObject")
        setName(COSName.SUBTYPE, "Form")
        setInt(key("FormType"), 1)
        setItem(COSName.BBOX, numbers(geometry.rect))
        setItem(COSName.RESOURCES, COSDictionary().apply {
            setItem(COSName.EXT_G_STATE, COSDictionary().apply {
                setItem(key("Translucent"), COSDictionary().apply {
                    setName(COSName.TYPE, "ExtGState")
                    setItem(key("ca"), COSFloat(.35f))
                    setName(key("BM"), "Multiply")
                })
            })
        })
        createOutputStream(COSName.FLATE_DECODE).use { it.write(geometry.appearance.encodeToByteArray()) }
    }
    val annotation = COSDictionary().apply {
        setName(COSName.TYPE, "Annot")
        setName(COSName.SUBTYPE, mark.action.name)
        setInt(COSName.F, 4)
        setItem(COSName.P, page.cosObject)
        setItem(COSName.RECT, numbers(geometry.rect))
        setItem(COSName.C, numbers(stampColors[mark.color]))
        setItem(COSName.AP, COSDictionary().apply { setItem(COSName.N, normal) })
        when (mark.action) {
            StampAction.Highlight, StampAction.Underline, StampAction.StrikeOut -> {
                setItem(key("QuadPoints"), numbers(geometry.quads))
                if (mark.action == StampAction.Highlight) setItem(key("CA"), COSFloat(.35f))
            }
            StampAction.Ink -> setItem(key("InkList"), COSArray().apply { add(numbers(geometry.ink)) })
            StampAction.Text -> {
                setString(COSName.CONTENTS, mark.text)
                if (mark.author.isNotBlank()) setString(COSName.T, mark.author)
                setName(COSName.NAME, "Comment")
            }
            else -> Unit
        }
    }
    val existing = page.cosObject.getDictionaryObject(COSName.ANNOTS) as? COSArray
    val owned = COSArray().apply {
        if (existing != null) addAll(existing)
        add(annotation)
    }
    page.cosObject.setItem(COSName.ANNOTS, owned)
}
