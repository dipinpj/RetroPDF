package org.example.project.pdf

enum class StampAction(val label: String) {
    Image("Image watermark"), Number("Page numbers"), Header("Header and footer"), Label("Dates and labels"),
    Barcode("Code 39 barcode"), Bates("Bates numbering"),
    Highlight("Highlight region"), Underline("Underline region"), StrikeOut("Strike through region"),
    Ink("Freehand drawing"), Square("Rectangle"), Circle("Ellipse"), Text("Comment"), Content("Content editor");

    internal val editable get() = ordinal in Highlight.ordinal..Text.ordinal
}

data class StampPoint(val x: Float, val y: Float)

data class StampMark(
    val action: StampAction, val page: Int, val points: List<StampPoint>,
    val color: Int = 0, val text: String = "", val author: String = "",
)

data class StampOptions(
    val action: StampAction = StampAction.Number,
    val range: String = "",
    val text: String = "",
    val footer: String = "",
    val position: WatermarkPosition = WatermarkPosition.Bottom,
    val size: String = "14",
    val opacity: String = "65",
    val start: String = "1",
    val padding: String = "6",
    val format: Int = 0,
    val scale: String = "35",
    val hasImage: Boolean = false,
    val marks: List<StampMark> = emptyList(),
    val edits: List<ContentEdit> = emptyList(),
)

private const val CODE39 = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ-. $/+%"
private val code39Masks = intArrayOf(
    0x034, 0x121, 0x061, 0x160, 0x031, 0x130, 0x070, 0x025, 0x124, 0x064,
    0x109, 0x049, 0x148, 0x019, 0x118, 0x058, 0x00D, 0x10C, 0x04C, 0x01C,
    0x103, 0x043, 0x142, 0x013, 0x112, 0x052, 0x007, 0x106, 0x046, 0x016,
    0x181, 0x0C1, 0x1C0, 0x091, 0x190, 0x0D0, 0x085, 0x184, 0x0C4, 0x0A8, 0x0A2, 0x08A, 0x02A,
)

internal data class BarcodeBars(val width: Int, val runs: List<Pair<Int, Int>>)

internal fun code39Bars(value: String): BarcodeBars {
    val runs = mutableListOf<Pair<Int, Int>>()
    var cursor = 10
    val data = "*$value*"
    data.forEachIndexed { index, character ->
        val mask = if (character == '*') 0x094 else code39Masks[CODE39.indexOf(character)]
        for (element in 0..8) {
            val width = if (mask and (1 shl (8 - element)) != 0) 3 else 1
            if (element % 2 == 0) runs += cursor to width
            cursor += width
        }
        if (index < data.lastIndex) cursor++
    }
    return BarcodeBars(cursor + 10, runs)
}

internal fun stampIssue(options: StampOptions, count: Int, spans: List<PageSpan>): SplitValidation.Issue? {
    if (options.action == StampAction.Content) return contentIssue(options.edits, count, options.hasImage)
    val invalid = SplitValidation.Issue.InvalidStamp
    val style = WatermarkStyle("x", size = options.size, opacity = options.opacity)
    if (options.action.editable) {
        if (options.marks.isEmpty() || options.marks.size > 100 || options.marks.any { mark ->
                !mark.action.editable || mark.page !in 1..count || mark.color !in 0..3 ||
                    mark.points.size !in when (mark.action) { StampAction.Text -> 1..1; StampAction.Ink -> 2..256; else -> 2..2 } ||
                    mark.points.any { it.x !in 0f..1f || it.y !in 0f..1f } ||
                    (mark.action == StampAction.Text && (mark.text.isBlank() || mark.text.length > 1000 || mark.author.length > 80))
            }) return invalid
        return null
    }
    if (style.fontSize == null || style.opacityPercent == null) return invalid
    return when (options.action) {
        StampAction.Image -> if (!options.hasImage || options.scale.toIntOrNull() !in 5..90) invalid else null
        StampAction.Barcode -> if (options.text.isBlank() || options.text.length > 32 || options.text.any { it !in CODE39 }) invalid else null
        StampAction.Header, StampAction.Label -> {
            val lines = stampText(options, 0, 1).map { it.first }
            if (lines.isEmpty() || lines.size > 6 || lines.any { it.length > 120 }) invalid
            else lines.firstNotNullOfOrNull { watermarkIssue(style.copy(text = it)) }
        }
        StampAction.Number, StampAction.Bates -> {
            val start = options.start.toLongOrNull()
            val length = spans.sumOf { it.last - it.first + 1 }
            val padding = options.padding.toIntOrNull()
            val max = if (options.action == StampAction.Bates && padding in 1..9)
                "9".repeat(checkNotNull(padding)).toLong() else 999_999_999L
            if (start == null || start !in 0..max || start + length - 1 > max ||
                (options.action == StampAction.Bates && (padding !in 1..9 || options.text.length > 24)) ||
                options.format !in 0..2) invalid else
                stampText(options, length - 1, length).firstOrNull()?.let { watermarkIssue(style.copy(text = it.first)) }
        }
        else -> invalid
    }
}

internal fun stampText(options: StampOptions, offset: Int, count: Int): List<Pair<String, WatermarkPosition>> =
    when (options.action) {
        StampAction.Header -> options.text.lines().filter(String::isNotBlank).map { it to WatermarkPosition.Top } +
            options.footer.lines().filter(String::isNotBlank).map { it to WatermarkPosition.Bottom }
        StampAction.Label -> options.text.lines().filter(String::isNotBlank).map { it to options.position }
        StampAction.Number, StampAction.Bates -> {
            val value = (options.start.toLong() + offset).toString()
            val text = if (options.action == StampAction.Bates) options.text + value.padStart(options.padding.toInt(), '0') else when (options.format) {
                1 -> "Page $value"
                2 -> "$value / ${options.start.toLong() + count - 1}"
                else -> value
            }
            listOf(text to options.position)
        }
        else -> emptyList()
    }

internal fun stampBox(page: WatermarkPage, width: Float, height: Float, position: WatermarkPosition): WatermarkPoint {
    val margin = minOf(16f, minOf(page.displayedWidth, page.displayedHeight) * .05f)
    if (width + 2 * margin > page.displayedWidth || height + 2 * margin > page.displayedHeight)
        throw WatermarkFailure(SplitValidation.Issue.WatermarkFit)
    val y = when (position) {
        WatermarkPosition.Top -> page.displayedHeight - margin - height
        WatermarkPosition.Bottom -> margin
        WatermarkPosition.Center -> (page.displayedHeight - height) / 2
    }
    return WatermarkPoint((page.displayedWidth - width) / 2, y)
}

internal val stampColors = listOf(
    listOf(.93f, .64f, .05f), listOf(.82f, .17f, .22f), listOf(.15f, .32f, .77f), listOf(.13f, .5f, .3f),
)

internal data class PdfMarkGeometry(
    val rect: List<Float>, val quads: List<Float>, val ink: List<Float>, val appearance: String,
)

internal fun markGeometry(page: WatermarkPage, mark: StampMark): PdfMarkGeometry {
    val width = page.displayedWidth
    val height = page.displayedHeight
    val points = mark.points.map { WatermarkPoint(it.x * width, (1 - it.y) * height) }
    val left = points.minOf { it.x }
    val bottom = points.minOf { it.y }
    val note = mark.action == StampAction.Text
    val w = if (note) minOf(20f, width) else maxOf(2f, points.maxOf { it.x } - left).coerceAtMost(width)
    val h = if (note) minOf(20f, height) else maxOf(2f, points.maxOf { it.y } - bottom).coerceAtMost(height)
    val x = left.coerceAtMost(width - w)
    val y = bottom.coerceAtMost(height - h)
    val corners = listOf(WatermarkPoint(x, y + h), WatermarkPoint(x + w, y + h), WatermarkPoint(x, y), WatermarkPoint(x + w, y))
        .map(page::userPoint)
    val ink = points.map(page::userPoint).flatMap { listOf(it.x, it.y) }
    val pad = if (mark.action.editable && !note) 2f else 0f
    val rect = listOf(corners.minOf { it.x } - pad, corners.minOf { it.y } - pad, corners.maxOf { it.x } + pad, corners.maxOf { it.y } + pad)
    val color = stampColors[mark.color].joinToString(" ", transform = ::pdfDecimal)
    val basis = page.userPoint(WatermarkPoint(x, y))
    val rotation = when (page.rotation) { 90 -> "0 1 -1 0"; 180 -> "-1 0 0 -1"; 270 -> "0 -1 1 0"; else -> "1 0 0 1" }
    val fw = pdfDecimal(w)
    val fh = pdfDecimal(h)
    val appearance = buildString {
        append("q $rotation ${pdfDecimal(basis.x)} ${pdfDecimal(basis.y)} cm $color rg $color RG 1.8 w 1 J 1 j\n")
        when (mark.action) {
            StampAction.Highlight -> append("/Translucent gs 0 0 $fw $fh re f")
            StampAction.Underline -> append("0 1 m $fw 1 l S")
            StampAction.StrikeOut -> append("0 ${pdfDecimal(h/2)} m $fw ${pdfDecimal(h/2)} l S")
            StampAction.Ink -> {
                points.forEachIndexed { i, p -> append("${pdfDecimal(p.x - x)} ${pdfDecimal(p.y - y)} ${if (i == 0) "m" else "l"} ") }
                append("S")
            }
            StampAction.Square -> append("0 0 $fw $fh re S")
            StampAction.Circle -> {
                val cx = w / 2
                val cy = h / 2
                val kx = cx * .5522848f
                val ky = cy * .5522848f
                fun curve(vararg values: Float) = append(values.joinToString(" ", transform = ::pdfDecimal) + " c ")
                append("${pdfDecimal(cx)} 0 m ")
                curve(cx + kx, 0f, w, cy - ky, w, cy)
                curve(w, cy + ky, cx + kx, h, cx, h)
                curve(cx - kx, h, 0f, cy + ky, 0f, cy)
                curve(0f, cy - ky, cx - kx, 0f, cx, 0f)
                append("h S")
            }
            StampAction.Text -> append("0 0 $fw $fh re f 0.22 G 1 w 1 1 ${pdfDecimal(w-2)} ${pdfDecimal(h-2)} re S " +
                "4 ${pdfDecimal(h*.65f)} m ${pdfDecimal(w-4)} ${pdfDecimal(h*.65f)} l 4 ${pdfDecimal(h*.4f)} m ${pdfDecimal(w-4)} ${pdfDecimal(h*.4f)} l S")
            else -> error("Expected an annotation")
        }
        append("\nQ\n")
    }
    return PdfMarkGeometry(rect, corners.flatMap { listOf(it.x, it.y) }, ink, appearance)
}

internal fun pdfDecimal(value: Float): String {
    val units = kotlin.math.round(value.toDouble() * 1000).toLong()
    return (if (units < 0) "-" else "") + "${kotlin.math.abs(units / 1000)}.${kotlin.math.abs(units % 1000).toString().padStart(3, '0')}"
}
