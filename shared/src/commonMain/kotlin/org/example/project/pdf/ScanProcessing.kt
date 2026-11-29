package org.example.project.pdf

import kotlin.math.*

internal const val SCAN_EDGE = 1800
internal const val SCAN_INPUT_LIMIT = 20L * 1024 * 1024
internal const val SCAN_OUTPUT_LIMIT = 36L * 1024 * 1024
internal const val SCAN_PAGE_LIMIT = 12

internal class ScanProblem(message: String) : Exception(message)

internal data class ScanPoint(val x: Double, val y: Double)
internal data class ScanQuad(val corners: List<ScanPoint> = listOf(
    ScanPoint(0.0, 0.0), ScanPoint(1.0, 0.0), ScanPoint(1.0, 1.0), ScanPoint(0.0, 1.0),
)) {
    val valid: Boolean get() = corners.size == 4 &&
        corners.all { it.x in 0.0..1.0 && it.y in 0.0..1.0 } && corners.indices.all { i ->
            val a = corners[i]
            val b = corners[(i + 1) % 4]
            val c = corners[(i + 2) % 4]
            (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x) > .006
        }
}

internal data class ScanAdjustments(
    val quad: ScanQuad = ScanQuad(), val angle: Double = 0.0, val turns: Int = 0, val strength: Int = 0,
)
internal data class ScanRaster(val width: Int, val height: Int, val rgb: ByteArray) {
    init { require(width in 1..SCAN_EDGE && height in 1..SCAN_EDGE && rgb.size == width * height * 3) }
    fun light(x: Int, y: Int): Int {
        val at = (y * width + x) * 3
        return ((rgb[at].toInt() and 255) * 77 + (rgb[at + 1].toInt() and 255) * 150 +
            (rgb[at + 2].toInt() and 255) * 29) ushr 8
    }
}

internal fun scanSize(width: Double, height: Double): Pair<Int, Int> {
    if (!width.isFinite() || !height.isFinite() || width <= 0 || height <= 0)
        throw ScanProblem("The scan has invalid dimensions.")
    val scale = minOf(1.0, SCAN_EDGE / maxOf(width, height))
    return (width * scale).roundToInt().coerceAtLeast(1) to (height * scale).roundToInt().coerceAtLeast(1)
}

internal fun detectScanQuad(img: ScanRaster): ScanQuad? {
    val w = minOf(144, img.width)
    val h = minOf(144, img.height)
    if (w < 20 || h < 20) return null
    fun light(x: Int, y: Int) = img.light(x * (img.width - 1) / (w - 1), y * (img.height - 1) / (h - 1))
    val exterior = (0 until 20).flatMap {
        val x = it * (w - 1) / 19
        val y = it * (h - 1) / 19
        listOf(light(x, 0), light(x, h - 1), light(0, y), light(w - 1, y))
    }.sorted()[40]
    val interior = (1..7).flatMap { i -> (1..7).map { j -> light(i * w / 8, j * h / 8) } }.sorted()[34]
    if (interior - exterior < 28) return null
    val threshold = exterior + (interior - exterior) * 2 / 3
    val bright = BooleanArray(w * h) { light(it % w, it / w) >= threshold }
    val visited = BooleanArray(bright.size)
    val queue = IntArray(bright.size)
    var best = intArrayOf()
    for (start in bright.indices) {
        if (!bright[start] || visited[start]) continue
        visited[start] = true
        queue[0] = start
        var end = 1
        var head = 0
        fun add(target: Int) {
            if (bright[target] && !visited[target]) {
                visited[target] = true
                queue[end++] = target
            }
        }
        while (head < end) {
            val at = queue[head++]
            if (at % w > 0) add(at - 1)
            if (at % w < w - 1) add(at + 1)
            if (at >= w) add(at - w)
            if (at < w * (h - 1)) add(at + w)
        }
        if (end > best.size) best = queue.copyOf(end)
    }
    if (best.size !in (w * h / 5)..(w * h * 95 / 100)) return null
    val region = best.map { ScanPoint((it % w).toDouble() / (w - 1), (it / w).toDouble() / (h - 1)) }
    return ScanQuad(listOf(region.minBy { it.x + it.y }, region.maxBy { it.x - it.y },
        region.maxBy { it.x + it.y }, region.minBy { it.x - it.y })).takeIf { it.valid }
}

internal fun detectScanSkew(img: ScanRaster): Double? {
    val horizontal = (img.width / 270).coerceAtLeast(1)
    val vertical = (img.height / 270).coerceAtLeast(1)
    val points = mutableListOf<ScanPoint>()
    for (y in vertical until img.height - vertical step vertical) {
        for (x in horizontal until img.width - horizontal step horizontal) {
            if (img.light(x, y) < 125 && img.light(x, y - vertical) > 175)
                points += ScanPoint((x - img.width / 2.0) / horizontal, y.toDouble() / horizontal)
        }
    }
    if (points.size < 22) return null
    val scores = (-24..24).map { step ->
        val angle = step / 2.0
        val slope = tan(angle * PI / 180)
        val projection = mutableMapOf<Int, Int>()
        for ((x, y) in points) {
            val bucket = (y - x * slope).roundToInt()
            projection[bucket] = (projection[bucket] ?: 0) + 1
        }
        angle to projection.values.sumOf { it.toDouble() * it }
    }
    val best = scores.maxBy { it.second }
    val distant = scores.filter { abs(it.first - best.first) >= 1.5 }.maxOf { it.second }
    return (-best.first).takeIf { best.second > distant * 1.07 }
}

internal fun adjustScan(source: ScanRaster, options: ScanAdjustments, check: () -> Unit = {}): ScanRaster {
    if (!options.quad.valid) throw ScanProblem("Move the corners into a clockwise rectangle-shaped outline.")
    if (options == ScanAdjustments()) return source
    val (a, b, c, d) = options.quad.corners
    fun span(p: ScanPoint, q: ScanPoint) = hypot((p.x - q.x) * source.width, (p.y - q.y) * source.height)
    val cropW = maxOf(span(a, b), span(d, c)).coerceAtLeast(1.0)
    val cropH = maxOf(span(a, d), span(b, c)).coerceAtLeast(1.0)
    val angle = options.angle * PI / 180
    val turn = ((options.turns % 4) + 4) % 4
    val rotation = angle + turn * PI / 2
    val w = abs(cos(rotation)) * cropW + abs(sin(rotation)) * cropH
    val h = abs(sin(rotation)) * cropW + abs(cos(rotation)) * cropH
    val (width, height) = scanSize(w, h)
    val out = ByteArray(width * height * 3) { -1 }
    val dx1 = b.x - c.x
    val dx2 = d.x - c.x
    val dx3 = a.x - b.x + c.x - d.x
    val dy1 = b.y - c.y
    val dy2 = d.y - c.y
    val dy3 = a.y - b.y + c.y - d.y
    val denominator = dx1 * dy2 - dx2 * dy1
    if (abs(denominator) < .001) throw ScanProblem("The corners are too close together.")
    val g = (dx3 * dy2 - dx2 * dy3) / denominator
    val k = (dx1 * dy3 - dx3 * dy1) / denominator
    val xx = b.x - a.x + g * b.x
    val xy = d.x - a.x + k * d.x
    val yx = b.y - a.y + g * b.y
    val yy = d.y - a.y + k * d.y
    val cos = cos(rotation)
    val sin = sin(rotation)
    val strength = options.strength.coerceIn(0, 100) / 100.0
    for (row in 0 until height) {
        check()
        for (column in 0 until width) {
            val rx = ((column + .5) / width - .5) * w
            val ry = ((row + .5) / height - .5) * h
            val u = (cos * rx + sin * ry) / cropW + .5
            val v = (-sin * rx + cos * ry) / cropH + .5
            if (u !in 0.0..1.0 || v !in 0.0..1.0) continue
            val z = g * u + k * v + 1
            val x = ((a.x + xx * u + xy * v) / z * (source.width - 1)).coerceIn(0.0, source.width - 1.0)
            val y = ((a.y + yx * u + yy * v) / z * (source.height - 1)).coerceIn(0.0, source.height - 1.0)
            val left = x.toInt()
            val top = y.toInt()
            val right = minOf(left + 1, source.width - 1)
            val bottom = minOf(top + 1, source.height - 1)
            fun sample(start: Int, end: Int, line: Int, ch: Int): Double {
                val a = source.rgb[(line * source.width + start) * 3 + ch].toInt() and 255
                val b = source.rgb[(line * source.width + end) * 3 + ch].toInt() and 255
                return a + (b - a) * (x - left)
            }
            fun color(channel: Int): Double {
                val p = sample(left, right, top, channel)
                return p + (sample(left, right, bottom, channel) - p) * (y - top)
            }
            val r = color(0)
            val green = color(1)
            val blue = color(2)
            val neutral = maxOf(r, green, blue) - minOf(r, green, blue) < 22
            val factor = if (neutral) strength else strength * .18
            fun enhanced(value: Double) =
                ((value - 112) * (1 + .75 * factor) + 112 + 17 * factor).roundToInt().coerceIn(0, 255).toByte()
            val offset = (row * width + column) * 3
            out[offset] = enhanced(r)
            out[offset + 1] = enhanced(green)
            out[offset + 2] = enhanced(blue)
        }
    }
    return ScanRaster(width, height, out)
}

internal enum class ScanLanguage(val label: String, val code: String) {
    English("English", "eng"), Spanish("Spanish", "spa"),
}
internal enum class ScanOutput(val label: String, val extension: String, val mime: String) {
    Clean("Cleaned PDF", "pdf", "application/pdf"), Text("Text", "txt", "text/plain"),
    Markdown("Markdown", "md", "text/markdown"), Searchable("Searchable PDF", "pdf", "application/pdf"),
}
internal data class ScanWord(val text: String, val left: Double, val top: Double, val right: Double, val bottom: Double)
internal data class ScanRecognition(val text: String, val words: List<ScanWord>, val confidence: Int?)
internal data class ScanPdfPage(
    val number: Int, val png: ByteArray?, val width: Int, val height: Int, val words: List<ScanWord>,
)

internal data class ScanPdfPlacement(
    val x: Double, val y: Double, val angle: Int, val width: Double, val height: Double,
)
internal fun scanPlacement(
    word: ScanWord, x: Double, y: Double, width: Double, height: Double, rotation: Int,
): ScanPdfPlacement {
    val angle = ((rotation % 360) + 360) % 360
    val swap = angle == 90 || angle == 270
    val u = word.left
    val v = word.top + (word.bottom - word.top) * .82
    val (px, py) = when (angle) {
        90 -> x + v * width to y + u * height
        180 -> x + (1 - u) * width to y + v * height
        270 -> x + (1 - v) * width to y + (1 - u) * height
        else -> x + u * width to y + (1 - v) * height
    }
    return ScanPdfPlacement(px, py, angle, (word.right - word.left) * (if (swap) height else width),
        (word.bottom - word.top) * (if (swap) width else height))
}

internal fun validScanWords(words: List<ScanWord>) = words.take(10_000).filter {
    it.text.isNotBlank() && it.text.length <= 250 && it.left >= 0.0 && it.right <= 1.0 &&
        it.top >= 0.0 && it.bottom <= 1.0 && it.right > it.left && it.bottom > it.top
}

internal fun scanPagePoints(width: Int, height: Int): Pair<Int, Int> {
    val portrait = width <= height
    val maxWidth = if (portrait) 595 else 842
    val maxHeight = if (portrait) 842 else 595
    val scale = minOf(maxWidth.toDouble() / width, maxHeight.toDouble() / height)
    return (width * scale).roundToInt().coerceAtLeast(1) to (height * scale).roundToInt().coerceAtLeast(1)
}
