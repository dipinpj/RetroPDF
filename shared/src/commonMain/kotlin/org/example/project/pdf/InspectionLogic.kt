package org.example.project.pdf

import kotlin.math.abs
import kotlin.math.roundToInt

internal const val INSPECTION_EDGE = 640
private const val VISUAL_CHANNEL_THRESHOLD = 24
internal const val INSPECTION_BYTES = 8 * 1024 * 1024
internal const val INSPECTION_OUTPUT = 24 * 1024 * 1024
internal const val INSPECTION_ROWS = 160
internal const val COMPARE_PAGES = 30

internal class InspectionProblem(message: String) : Exception(message)
internal enum class InspectionMode(val label: String) {
    Images("Embedded images"), Attachments("Attachments"), Details("Document details"), Compare("Compare PDFs"),
}
internal enum class CompareAlignment(val label: String) { Position("By selected page order"), Anchors("Match identical text pages") }
internal enum class ReportType(val extension: String, val mime: String) { Json("json", "application/json"), Csv("csv", "text/csv") }
internal data class InspectSource(val name: String, val handle: String, val count: Int)
internal data class InspectAsset(val key: String, val name: String, val details: String, val supported: Boolean, val bytes: Int? = null)
internal data class InspectRow(val type: String, val page: Int?, val name: String, val value: String)
internal data class InspectionInventory(
    val assets: List<InspectAsset> = emptyList(), val details: List<InspectRow> = emptyList(), val notice: String? = null,
)
internal data class ComparisonSettings(
    val alignment: CompareAlignment = CompareAlignment.Anchors, val text: Boolean = true, val visual: Boolean = true,
    val beforePages: String = "", val afterPages: String = "",
)
internal data class ComparisonPair(val before: Int?, val after: Int?)
internal data class ComparisonRaster(val raster: ScanRaster, val widthPoints: Double, val heightPoints: Double)
internal data class VisualDelta(val rating: String, val image: ScanRaster?, val geometryChanged: Boolean, val changed: Boolean)
internal data class TextDelta(val status: String, val removed: List<String>, val added: List<String>, val moved: List<String>, val excerpt: Boolean)
internal data class ComparisonRow(val pair: ComparisonPair, val result: String, val text: TextDelta?, val visual: String?)
internal data class ComparisonReport(val settings: ComparisonSettings, val before: String, val after: String, val rows: List<ComparisonRow>)

private val whitespace = Regex("\\s+")
internal fun compareTextKey(text: String) = text.replace("\u00AD", "").trim().replace(whitespace, " ")

internal fun comparePageSelection(text: String, count: Int): List<Int> = try { exportSelection(text, count, table = false) }
catch (error: PdfExportProblem) { throw InspectionProblem(error.message ?: "Choose a valid page range.") }

internal fun alignComparison(
    left: List<Int>, right: List<Int>, leftText: Map<Int, String>, rightText: Map<Int, String>, alignment: CompareAlignment,
): List<ComparisonPair> {
    val anchors = if (alignment == CompareAlignment.Anchors) {
        val before = left.map { compareTextKey(leftText[it].orEmpty()) }
        val after = right.map { compareTextKey(rightText[it].orEmpty()) }
        matchingIndices(before, after) { a, b -> a.isNotEmpty() && a == b }
    } else emptyList()
    val output = mutableListOf<ComparisonPair>()
    var a = 0
    var b = 0
    for ((leftAnchor, rightAnchor) in anchors + (left.size to right.size)) {
        while (a < leftAnchor || b < rightAnchor) {
            output += ComparisonPair(if (a < leftAnchor) left[a++] else null, if (b < rightAnchor) right[b++] else null)
        }
        if (leftAnchor < left.size && rightAnchor < right.size) {
            output += ComparisonPair(left[a++], right[b++])
        }
    }
    return output
}

private fun matchingIndices(left: List<String>, right: List<String>, matches: (String, String) -> Boolean): List<Pair<Int, Int>> {
    val width = right.size + 1
    val lengths = IntArray(width * (left.size + 1))
    for (a in left.indices.reversed()) for (b in right.indices.reversed()) {
        val at = a * width + b
        lengths[at] = if (matches(left[a], right[b])) lengths[at + width + 1] + 1
            else maxOf(lengths[at + width], lengths[at + 1])
    }
    return buildList {
        var a = 0
        var b = 0
        while (a < left.size && b < right.size) {
            if (matches(left[a], right[b])) add(a++ to b++)
            else if (lengths[(a + 1) * width + b] >= lengths[a * width + b + 1]) a++
            else b++
        }
    }
}

internal fun textDifference(left: String?, right: String?): TextDelta {
    val a = compareTextKey(left.orEmpty())
    val b = compareTextKey(right.orEmpty())
    if (a.isBlank() && b.isBlank()) return TextDelta("No selectable text", emptyList(), emptyList(), emptyList(), false)
    if (a == b) return TextDelta("Same selectable text", emptyList(), emptyList(), emptyList(), false)
    val limit = 400
    val at = if (a.isEmpty()) emptyList() else a.split(' ', limit = limit + 1)
    val bt = if (b.isEmpty()) emptyList() else b.split(' ', limit = limit + 1)
    val aw = at.take(limit)
    val bw = bt.take(limit)
    val pairs = matchingIndices(aw, bw, String::equals)
    val removed = mutableListOf<String>()
    val added = mutableListOf<String>()
    var x = 0
    var y = 0
    for ((i, j) in pairs + (aw.size to bw.size)) {
        if (i > x) removed += aw.subList(x, i).joinToString(" ").take(180)
        if (j > y) added += bw.subList(y, j).joinToString(" ").take(180)
        x = i + 1
        y = j + 1
    }
    val moved = removed.intersect(added.toSet()).filter { ' ' in it }
    return TextDelta("Selectable text changed", removed.filterNot { it in moved }.take(24),
        added.filterNot { it in moved }.take(24), moved.take(24),
        at.size > limit || bt.size > limit || removed.size > 24 || added.size > 24)
}

internal fun compareVisual(left: ComparisonRaster, right: ComparisonRaster, overlay: Boolean, check: () -> Unit = {}): VisualDelta {
    val w = maxOf(left.widthPoints, right.widthPoints)
    val h = maxOf(left.heightPoints, right.heightPoints)
    if (!w.isFinite() || !h.isFinite() || w <= 0 || h <= 0) throw InspectionProblem("A page has invalid dimensions.")
    val factor = INSPECTION_EDGE / maxOf(w, h)
    val width = (w * factor).roundToInt().coerceAtLeast(1)
    val height = (h * factor).roundToInt().coerceAtLeast(1)
    val aW = (left.widthPoints * factor).roundToInt().coerceAtLeast(1)
    val aH = (left.heightPoints * factor).roundToInt().coerceAtLeast(1)
    val bW = (right.widthPoints * factor).roundToInt().coerceAtLeast(1)
    val bH = (right.heightPoints * factor).roundToInt().coerceAtLeast(1)
    fun offset(raster: ScanRaster, x: Int, y: Int, fitW: Int, fitH: Int): Int =
        if (x >= fitW || y >= fitH) -1 else (y * raster.height / fitH * raster.width + x * raster.width / fitW) * 3
    val bytes = if (overlay) ByteArray(width * height * 3) else null
    var count = 0
    for (y in 0 until height) {
        check()
        for (x in 0 until width) {
            val ai = offset(left.raster, x, y, aW, aH)
            val bi = offset(right.raster, x, y, bW, bH)
            val outside = (ai < 0) != (bi < 0)
            var difference = 0
            var total = 0
            for (c in 0..2) {
                val a = if (ai < 0) 255 else left.raster.rgb[ai + c].toInt() and 255
                val b = if (bi < 0) 255 else right.raster.rgb[bi + c].toInt() and 255
                difference = maxOf(difference, abs(a - b))
                total += (a + b) / 2
            }
            val changed = outside || difference >= VISUAL_CHANNEL_THRESHOLD
            if (changed) count++
            if (bytes != null) {
                val p = (y * width + x) * 3
                val gray = (170 + total / 9).coerceAtMost(255).toByte()
                bytes[p] = if (changed) 224.toByte() else gray
                bytes[p + 1] = if (changed) 68 else gray
                bytes[p + 2] = if (changed) 133.toByte() else gray
            }
        }
    }
    val geometry = abs(left.widthPoints - right.widthPoints) >= .5 || abs(left.heightPoints - right.heightPoints) >= .5
    val ratio = count.toDouble() / (width * height)
    val rating = when {
        geometry -> "Page size changed"
        count == 0 -> "No visible change detected"
        ratio < .005 -> "Small visual difference"
        ratio < .05 -> "Visible difference"
        else -> "Large visual difference"
    }
    return VisualDelta(rating, bytes?.let { ScanRaster(width, height, it) }, geometry, count > 0 || geometry)
}

internal fun safeInspectionLink(value: String): String {
    val raw = value.trim()
    if (raw.length !in 1..1500 || raw.any { it <= ' ' || it.code == 127 || it == '\\' }) return "Blocked or malformed address"
    val scheme = raw.substringBefore(':').lowercase()
    if (scheme in setOf("http", "https") && raw.substringAfter(':').startsWith("//")) {
        val host = raw.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
        if (host.isNotBlank() && '@' !in host && '%' !in host && '[' !in host && ']' !in host) return raw
    }
    if (scheme == "mailto" && raw.substringAfter(':').substringBefore('?').let { it.count { char -> char == '@' } == 1 }) return raw
    return "Blocked or malformed address"
}

internal fun safeAttachmentName(name: String, index: Int, used: MutableSet<String>): String {
    val base = name.replace('\\', '/').substringAfterLast('/').filterNot {
        it.code < 32 || it.code == 127 || it in "\u202A\u202B\u202C\u202D\u202E\u2066\u2067\u2068\u2069"
    }.map { if (it in ":*?\"<>|") '-' else it }.joinToString("").trim(' ', '.', '-').take(100)
        .ifBlank { "attachment-$index.bin" }
    val stem = base.substringBeforeLast('.', base)
    val extension = base.substringAfterLast('.', "").takeIf { base.contains('.') && it.isNotEmpty() }?.let { ".$it" }.orEmpty()
    val prefix = if (stem.uppercase() in setOf("CON", "PRN", "AUX", "NUL", "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7",
            "COM8", "COM9", "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9") ||
        base.lowercase() in setOf("__proto__", "constructor", "prototype")) "_" else ""
    var candidate = prefix + base
    var sequence = 2
    while (!used.add(candidate.lowercase())) candidate = "$prefix$stem-${sequence++}$extension"
    return candidate
}

internal fun inspectionJson(value: String): String = buildString {
    append('"')
    for (char in value) when (char) {
        '"' -> append("\\\"")
        '\\' -> append("\\\\")
        else -> if (char < ' ' || char.isSurrogate()) append("\\u").append(char.code.toString(16).padStart(4, '0')) else append(char)
    }
    append('"')
}

internal fun reportInspection(inventory: List<InspectRow>, type: ReportType): ByteArray {
    val values = inventory.map { listOf(it.type, it.page?.toString().orEmpty(), it.name, it.value) }
    return reportRows(listOf("type", "page", "name", "value"), values, type)
}

internal fun reportComparison(report: ComparisonReport, type: ReportType): ByteArray {
    val settings = report.settings
    val header = listOf("before_file", "after_file", "alignment", "text_enabled", "visual_enabled", "before_page", "after_page",
        "status", "text", "visual", "added", "removed", "moved", "excerpt_limited", "visual_max_edge_px", "visual_channel_threshold")
    val rows = report.rows.map {
        listOf(report.before, report.after, settings.alignment.label, settings.text.toString(), settings.visual.toString(),
            it.pair.before?.toString().orEmpty(), it.pair.after?.toString().orEmpty(), it.result,
            it.text?.status.orEmpty(), it.visual.orEmpty(), it.text?.added?.joinToString("\n").orEmpty(),
            it.text?.removed?.joinToString("\n").orEmpty(), it.text?.moved?.joinToString("\n").orEmpty(), it.text?.excerpt?.toString().orEmpty(),
            if (settings.visual) INSPECTION_EDGE.toString() else "", if (settings.visual) VISUAL_CHANNEL_THRESHOLD.toString() else "")
    }
    return reportRows(header, rows, type)
}

private fun reportRows(header: List<String>, values: List<List<String>>, type: ReportType): ByteArray =
    if (type == ReportType.Csv) ("\uFEFF" + exportCsv(listOf(header) + values)).encodeToByteArray()
    else values.joinToString(",\n", "[\n", "\n]") { fields ->
        header.zip(fields).joinToString(",", "{", "}") { (key, value) -> inspectionJson(key) + ":" + inspectionJson(value) }
    }.encodeToByteArray()
