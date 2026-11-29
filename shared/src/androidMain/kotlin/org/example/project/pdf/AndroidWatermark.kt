package org.example.project.pdf

import android.content.res.AssetManager
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.util.Matrix
import kotlin.math.PI

internal fun appendWatermark(
    document: PDDocument,
    assets: AssetManager,
    spans: List<PageSpan>,
    style: WatermarkStyle,
    checkCanceled: () -> Unit,
) {
    val font = assets.open("pdf-engine/NotoSans-Regular.ttf").use { PDType0Font.load(document, it) }
    val size = checkNotNull(style.fontSize).toFloat()
    val width = try {
        font.getStringWidth(style.text) * size / 1000f
    } catch (_: IllegalArgumentException) {
        throw WatermarkFailure(SplitValidation.Issue.WatermarkGlyph)
    }
    val descriptor = font.fontDescriptor
    val opacity = PDExtendedGraphicsState().apply {
        nonStrokingAlphaConstant = checkNotNull(style.opacityPercent) / 100f
    }
    for (span in spans) {
        for (index in span.first - 1 until span.last) {
            checkCanceled()
            val page = document.getPage(index)
            val crop = page.cropBox
            val geometry = WatermarkPage(crop.lowerLeftX, crop.lowerLeftY, crop.width, crop.height, page.rotation)
            val baseline = watermarkBaseline(geometry, width, descriptor.ascent * size / 1000f, descriptor.descent * size / 1000f, style)
                ?: throw WatermarkFailure(SplitValidation.Issue.WatermarkFit)
            val radians = (checkNotNull(style.angleDegrees) + page.rotation) * PI / 180
            PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, true, true).use { stream ->
                stream.saveGraphicsState()
                stream.setGraphicsStateParameters(opacity)
                stream.setNonStrokingColor(0.5f)
                stream.beginText()
                stream.setFont(font, size)
                stream.setTextMatrix(Matrix.getRotateInstance(radians, baseline.x, baseline.y))
                stream.showText(style.text)
                stream.endText()
                stream.restoreGraphicsState()
            }
        }
    }
}
