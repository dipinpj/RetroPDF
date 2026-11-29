package org.example.project.pdf

import android.content.Context
import android.net.Uri
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionGoTo
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionURI
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDNamedDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.File
import java.text.Normalizer
import kotlinx.coroutines.*

internal const val VIEWER_SEARCH_PAGES = 300
internal data class ViewerBox(val x: Float, val y: Float, val width: Float, val height: Float)
internal data class ViewerTarget(val page: Int? = null, val url: String? = null)
internal data class ViewerLink(val label: String, val target: ViewerTarget, val box: ViewerBox? = null)
internal data class ViewerSource(val file: File, val count: Int, val bookmarks: List<ViewerLink>)
internal data class ViewerMatch(val page: Int, val excerpt: String, val boxes: List<ViewerBox>)
internal data class ViewerSearch(val matches: List<ViewerMatch>, val hasText: Boolean, val limited: Boolean)

internal fun safeViewerUrl(value: String): String? {
    val sanitized = safeInspectionLink(value)
    return sanitized.takeIf { it.startsWith("https://", true) || it.startsWith("http://", true) }
}

internal suspend fun copyViewerPdf(context: Context, handle: String, destination: File) = withContext(Dispatchers.IO) {
    val uri = if (handle.startsWith("/")) Uri.fromFile(File(handle)) else Uri.parse(handle)
    context.contentResolver.openInputStream(uri)?.use { input ->
        destination.outputStream().use { out ->
            val buffer = ByteArray(8192)
            var size = 0L
            while (true) {
                ensureActive()
                val read = input.read(buffer)
                if (read < 0) break
                size += read
                if (size > 40L * 1024 * 1024) throw InspectionProblem("The viewer supports PDFs up to 40 MiB.")
                out.write(buffer, 0, read)
            }
        }
    } ?: throw InspectionProblem("Could not open the PDF.")
}

internal fun viewerDocument(file: File): PDDocument = PDDocument.load(file, MemoryUsageSetting.setupMixed(5L * 1024 * 1024))

internal suspend fun openViewer(context: Context, handle: String, file: File): ViewerSource {
    copyViewerPdf(context, handle, file)
    return withContext(Dispatchers.IO) {
        PDFBoxResourceLoader.init(context.applicationContext)
        viewerDocument(file).use { doc ->
            if (doc.isEncrypted) throw SecurityException("Unlock this PDF before previewing it.")
            if (doc.numberOfPages == 0) throw InspectionProblem("This PDF has no pages.")
            ViewerSource(file, doc.numberOfPages, viewerBookmarks(doc))
        }
    }
}

private fun viewerDestination(doc: PDDocument, input: PDDestination?): ViewerTarget? {
    val destination = when (input) {
        is PDPageDestination -> input
        is PDNamedDestination -> doc.documentCatalog.findNamedDestinationPage(input)
        else -> null
    } ?: return null
    val result = destination.page?.let { doc.pages.indexOf(it) } ?: destination.retrievePageNumber()
    return result.takeIf { it in 0 until doc.numberOfPages }?.let { ViewerTarget(page = it + 1) }
}

internal fun viewerBookmarks(doc: PDDocument): List<ViewerLink> = buildList {
    val visited = hashSetOf<com.tom_roush.pdfbox.cos.COSDictionary>()
    fun collect(parent: PDOutlineNode?, depth: Int) {
        if (parent == null || depth > 12) return
        var item = parent.firstChild
        while (item != null && size < 150 && visited.add(item.cosObject)) {
            val node = item
            val target = runCatching {
                when (val action = node.action) {
                    is PDActionURI -> safeViewerUrl(action.uri.orEmpty())?.let { ViewerTarget(url = it) }
                    null, is PDActionGoTo -> node.findDestinationPage(doc)?.let { doc.pages.indexOf(it) }
                        ?.takeIf { it >= 0 }?.let { ViewerTarget(page = it + 1) }
                    else -> null
                }
            }.getOrNull()
            if (target != null) add(ViewerLink("  ".repeat(depth) + node.title.orEmpty().take(180).ifBlank { "Bookmark" }, target))
            collect(node, depth + 1)
            item = node.nextSibling
        }
    }
    collect(doc.documentCatalog.documentOutline, 0)
}

internal fun viewerPageBox(x: Double, y: Double, width: Double, height: Double, rotation: Int): Pair<Double, Double> {
    val u = x / width
    val v = y / height
    return when ((rotation % 360 + 360) % 360) {
        90 -> v to u
        180 -> 1 - u to v
        270 -> 1 - v to 1 - u
        else -> u to 1 - v
    }
}

internal suspend fun viewerLinks(file: File, index: Int): List<ViewerLink> = withContext(Dispatchers.IO) {
    viewerDocument(file).use { doc ->
        val page = doc.getPage(index - 1)
        val crop = page.cropBox
        page.annotations.asSequence().filterIsInstance<PDAnnotationLink>().take(120).mapNotNull { link ->
            ensureActive()
            val action = link.action
            val target = runCatching {
                when (action) {
                    is PDActionURI -> safeViewerUrl(action.uri.orEmpty())?.let { ViewerTarget(url = it) }
                    null, is PDActionGoTo -> viewerDestination(doc, (action as? PDActionGoTo)?.destination ?: link.destination)
                    else -> null
                }
            }.getOrNull() ?: return@mapNotNull null
            val box = link.rectangle?.takeIf { crop.width > 0 && crop.height > 0 }?.let {
                fun map(x: Float, y: Float) = viewerPageBox((x - crop.lowerLeftX).toDouble(), (y - crop.lowerLeftY).toDouble(),
                    crop.width.toDouble(), crop.height.toDouble(), page.rotation)
                val a = map(it.lowerLeftX, it.lowerLeftY)
                val b = map(it.upperRightX, it.upperRightY)
                ViewerBox(minOf(a.first, b.first).toFloat(), minOf(a.second, b.second).toFloat(),
                    kotlin.math.abs(a.first - b.first).toFloat(), kotlin.math.abs(a.second - b.second).toFloat())
            }
            ViewerLink(target.page?.let { "Go to page $it" } ?: target.url.orEmpty(), target, box)
        }.toList()
    }
}

private fun viewerNormalized(text: String) =
    Normalizer.normalize(text, Normalizer.Form.NFD).lowercase().filterNot {
        Character.getType(it).toInt() in setOf(Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt())
    }
private class ViewerTextLimit : RuntimeException()

internal suspend fun searchViewer(source: ViewerSource, query: String): ViewerSearch = withContext(Dispatchers.IO) {
    val needle = viewerNormalized(query.trim()).replace(Regex("\\s+"), " ")
    if (needle.isEmpty()) return@withContext ViewerSearch(emptyList(), false, false)
    var hasText = false
    var limited = source.count > VIEWER_SEARCH_PAGES
    var total = 0
    val matches = mutableListOf<ViewerMatch>()
    viewerDocument(source.file).use { doc ->
        for (number in 1..minOf(source.count, VIEWER_SEARCH_PAGES)) {
            ensureActive()
            val pdfPage = doc.getPage(number - 1)
            val crop = pdfPage.cropBox
            val swap = pdfPage.rotation % 180 != 0
            val width = (if (swap) crop.height else crop.width).coerceAtLeast(1f)
            val height = (if (swap) crop.width else crop.height).coerceAtLeast(1f)
            val text = StringBuilder()
            val boxes = mutableListOf<ViewerBox?>()
            fun append(value: Char, box: ViewerBox?) {
                val char = if (value.isWhitespace()) ' ' else value
                if (char == ' ' && (text.isEmpty() || text.last() == ' ')) return
                text.append(char)
                boxes.add(box)
            }
            val stripper = object : PDFTextStripper() {
                var glyphs = 0
                override fun processTextPosition(text: TextPosition) {
                    if (++glyphs > 24_000) throw ViewerTextLimit()
                    if (glyphs % 128 == 0) ensureActive()
                    super.processTextPosition(text)
                }
                override fun writeString(text: String, positions: MutableList<TextPosition>) {
                    for (item in positions) {
                        val box = ViewerBox(item.x / width, (item.y - item.height) / height,
                            (item.width / width).coerceAtLeast(.002f), (item.height / height).coerceAtLeast(.006f))
                        for (char in viewerNormalized(item.unicode.orEmpty())) append(char, box)
                    }
                }
                override fun writeWordSeparator() = append(' ', null)
                override fun writeLineSeparator() = append(' ', null)
            }.apply { startPage = number; endPage = number; sortByPosition = true }
            try { stripper.getText(doc) } catch (_: ViewerTextLimit) { limited = true; continue }
            hasText = hasText || text.any { !it.isWhitespace() }
            total += text.length
            if (total > 600_000) { limited = true; break }
            var at = text.indexOf(needle)
            while (at >= 0 && matches.size < 200) {
                val end = at + needle.length
                matches += ViewerMatch(number, text.substring((at - 24).coerceAtLeast(0), (end + 42).coerceAtMost(text.length)),
                    boxes.subList(at, end).filterNotNull().distinct())
                at = text.indexOf(needle, end)
            }
            if (matches.size == 200) { limited = true; break }
        }
    }
    ViewerSearch(matches, hasText, limited)
}

internal fun viewerSpread(page: Int, count: Int, spread: Boolean, cover: Boolean): List<Int> {
    if (!spread || count < 2 || cover && page == 1) return listOf(page)
    val offset = if (cover) 2 else 1
    val start = offset + (page - offset) / 2 * 2
    return (start..minOf(start + 1, count)).toList()
}

internal suspend fun viewerSelectableText(source: ViewerSource, page: Int): String = withContext(Dispatchers.IO) {
    viewerDocument(source.file).use { doc ->
        val output = StringBuilder()
        fun append(value: String) { if (output.length < 24_000) output.append(value.take(24_000 - output.length)) }
        val stripper = object : PDFTextStripper() {
            var glyphs = 0
            override fun processTextPosition(text: TextPosition) {
                if (++glyphs > 24_000) throw ViewerTextLimit()
                if (glyphs % 128 == 0) ensureActive()
                super.processTextPosition(text)
            }
            override fun writeString(text: String) = append(text)
            override fun writeWordSeparator() = append(" ")
            override fun writeLineSeparator() = append("\n")
        }.apply { startPage = page; endPage = page; sortByPosition = true }
        try { stripper.getText(doc); output.toString() }
        catch (_: ViewerTextLimit) { throw InspectionProblem("This page exceeds the selectable-text preview limit.") }
    }
}
