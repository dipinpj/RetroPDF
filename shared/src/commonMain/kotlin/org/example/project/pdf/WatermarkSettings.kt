package org.example.project.pdf

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

internal const val WATERMARK_MAX_LENGTH = 120

enum class WatermarkPosition { Top, Center, Bottom }

data class WatermarkStyle(
    val text: String = "",
    val position: WatermarkPosition = WatermarkPosition.Center,
    val size: String = "24",
    val opacity: String = "55",
    val angle: String = "0",
) {
    internal val fontSize get() = size.trim().toIntOrNull()?.takeIf { it in 8..144 }
    internal val opacityPercent get() = opacity.trim().toIntOrNull()?.takeIf { it in 10..100 }
    internal val angleDegrees get() = angle.trim().toIntOrNull()?.takeIf { it in -180..180 }
}

internal fun watermarkIssue(style: WatermarkStyle): SplitValidation.Issue? = when {
    style.text.isBlank() || style.text.length > WATERMARK_MAX_LENGTH -> SplitValidation.Issue.WatermarkText
    style.text.any { !watermarkCharacter(it) } -> SplitValidation.Issue.WatermarkGlyph
    style.fontSize == null || style.opacityPercent == null || style.angleDegrees == null -> SplitValidation.Issue.WatermarkStyle
    else -> null
}

private fun watermarkCharacter(character: Char): Boolean = character.code.let {
    it in 0x20..0x7e || it in 0xa0..0x24f && it != 0xad ||
        it in 0x370..0x52f || it in 0x1e00..0x1fff || it in 0x2010..0x2027
}

internal class WatermarkFailure(val issue: SplitValidation.Issue) : Exception()

internal data class WatermarkPoint(val x: Float, val y: Float)

internal data class WatermarkPage(
    val left: Float, val bottom: Float,
    val width: Float, val height: Float, val rotation: Int,
) {
    val displayedWidth get() = if (rotation % 180 == 0) width else height
    val displayedHeight get() = if (rotation % 180 == 0) height else width

    fun userPoint(point: WatermarkPoint): WatermarkPoint = when (rotation) {
        90 -> WatermarkPoint(left + width - point.y, bottom + point.x)
        180 -> WatermarkPoint(left + width - point.x, bottom + height - point.y)
        270 -> WatermarkPoint(left + point.y, bottom + height - point.x)
        else -> WatermarkPoint(left + point.x, bottom + point.y)
    }
}

internal fun watermarkBaseline(
    page: WatermarkPage, width: Float, ascent: Float, descent: Float, style: WatermarkStyle,
): WatermarkPoint? {
    val angle = checkNotNull(style.angleDegrees) * PI / 180
    val c = cos(angle).toFloat()
    val s = sin(angle).toFloat()
    val height = ascent - descent
    val boundWidth = abs(c) * width + abs(s) * height
    val boundHeight = abs(s) * width + abs(c) * height
    val margin = minOf(16f, minOf(page.displayedWidth, page.displayedHeight) * 0.05f)
    if (boundWidth + margin * 2 > page.displayedWidth || boundHeight + margin * 2 > page.displayedHeight) return null
    val centerX = page.displayedWidth / 2
    val centerY = when (style.position) {
        WatermarkPosition.Top -> page.displayedHeight - margin - boundHeight / 2
        WatermarkPosition.Center -> page.displayedHeight / 2
        WatermarkPosition.Bottom -> margin + boundHeight / 2
    }
    val middle = (ascent + descent) / 2
    return page.userPoint(WatermarkPoint(centerX - c * width / 2 + s * middle, centerY - s * width / 2 - c * middle))
}
