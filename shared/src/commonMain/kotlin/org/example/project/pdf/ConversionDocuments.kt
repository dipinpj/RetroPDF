package org.example.project.pdf

internal const val CONVERSION_INPUT_BYTES = 8 * 1024 * 1024
internal const val CONVERSION_PART_BYTES = 2 * 1024 * 1024
internal const val CONVERSION_EXPANDED_BYTES = 12 * 1024 * 1024
internal const val CONVERSION_PARTS = 256
internal const val CONVERSION_TEXT_LIMIT = 240_000

internal enum class ConversionFormat(val label: String, vararg val extensions: String) {
    Plain("Plain text", "txt"),
    Html("HTML", "html", "htm", "xhtml"),
    Markdown("Markdown", "md", "markdown"),
    Word("Word", "docx"),
    Excel("Excel", "xlsx"),
    PowerPoint("PowerPoint", "pptx"),
    Book("EPUB", "epub");

    val archive get() = ordinal >= Word.ordinal
    fun accepts(name: String) = name.substringAfterLast('.', "").lowercase() in extensions

    val detail get() = when (this) {
        Plain -> "Paste text or choose a UTF-8 text file."
        Html -> "Reflows headings, paragraphs, lists and tables. Scripts, CSS layout and linked media are excluded."
        Markdown -> "Supports headings, lists, tables and fenced code. Links use their labels and external resources are excluded."
        Word -> "Reflows paragraphs, headings and tables. Word fields, section layout, images and pagination can differ."
        Excel -> "Prints selected sheets using stored values. Formulas are never recalculated. Charts, styles and print layouts may differ."
        PowerPoint -> "Renders supported text boxes and simple shapes on one PDF page per slide. Images, charts, masters and animations are excluded."
        Book -> "Reflows the reading order of DRM-free EPUB chapters. Publisher styles, images and fixed layouts are excluded."
    }
}

internal enum class ConversionStyle(val size: Float, val leading: Float) {
    Body(11f, 16f), Heading(17f, 23f), Code(10f, 14f), Table(9f, 14f),
}

internal sealed interface ConversionBlock {
    data class Row(val cells: List<String>, val style: ConversionStyle = ConversionStyle.Body,
                   val widths: List<Int> = emptyList()) : ConversionBlock
    data object Break : ConversionBlock
    data class Slide(val width: Double, val height: Double, val objects: List<SlideObject>) : ConversionBlock
}

internal data class SlideObject(
    val x: Double, val y: Double, val width: Double, val height: Double,
    val type: Int, val text: String,
)

internal data class ConversionSection(
    val label: String, val blocks: List<ConversionBlock> = emptyList(), val sheet: ConversionSheet? = null,
)

internal data class ConversionDocument(val name: String, val sections: List<ConversionSection>)
internal class ConversionProblem(message: String) : Exception(message)

internal fun conversionArchivePart(path: String): Boolean =
    path == "mimetype" || path.substringAfterLast('.', "").lowercase() in
        setOf("xml", "rels", "html", "htm", "xhtml", "opf")

internal fun safeConversionPath(path: String): Boolean =
    path.length in 1..240 && !path.startsWith('/') && !path.contains('\\') && ':' !in path &&
        path.none { it.code < 32 || it.code == 127 } && path.split('/').none { it in listOf("", ".", "..") }

private fun resolvePart(origin: String, reference: String): String? {
    val target = reference.substringBefore('#')
    if (target.isEmpty() || target.startsWith("//") || target.contains('\\') || ':' in target || '?' in target || '%' in target) return null
    val path = if (target.startsWith('/')) mutableListOf() else origin.split('/').dropLast(1).toMutableList()
    for (segment in target.trimStart('/').split('/')) when (segment) {
        ".", "" -> Unit
        ".." -> if (path.isEmpty()) return null else path.removeAt(path.lastIndex)
        else -> path.add(segment)
    }
    return path.joinToString("/").takeIf(::safeConversionPath)
}

internal fun convertSource(format: ConversionFormat, name: String, source: String?, files: Map<String, String>): ConversionDocument {
    if (!format.archive) {
        val text = source ?: throw ConversionProblem("Choose a UTF-8 text file.")
        if (text.isBlank()) throw ConversionProblem("Enter or choose some text.")
        if (text.length > CONVERSION_TEXT_LIMIT) throw ConversionProblem("Choose at most 240,000 characters.")
        val blocks = when (format) {
            ConversionFormat.Plain -> plainBlocks(text)
            ConversionFormat.Html -> htmlBlocks(readMarkup(text, html = true))
            ConversionFormat.Markdown -> markdownBlocks(text)
            else -> error("Expected a text format")
        }
        if (blocks.none { it is ConversionBlock.Row && it.cells.any(String::isNotBlank) })
            throw ConversionProblem("The document has no supported text.")
        return ConversionDocument(name, listOf(ConversionSection("Document", blocks)))
    }
    val sections = when (format) {
        ConversionFormat.Word -> wordSections(files)
        ConversionFormat.Excel -> excelSections(files)
        ConversionFormat.PowerPoint -> slideSections(files)
        ConversionFormat.Book -> epubSections(files)
        else -> error("Expected an archive")
    }
    if (sections.isEmpty() || sections.size > 120) throw ConversionProblem("Choose a document containing 1 to 120 supported sections.")
    return ConversionDocument(name, sections)
}

private fun plainBlocks(text: String): List<ConversionBlock> = buildList {
    text.split('\u000c').forEachIndexed { index, page ->
        if (index > 0) add(ConversionBlock.Break)
        page.lines().forEach { add(ConversionBlock.Row(listOf(it.replace("\t", "    ")))) }
    }
}

private val listLine = Regex("""^\s{0,8}(?:[-+*]|\d+[.)])\s+(.*)$""")
private val headingLine = Regex("""^#{1,6}\s+(.*)$""")
private val markdownLink = Regex("""!?\[([^\]]{0,500})\]\([^\n)]{0,1000}\)""")
private val markdownDecoration = Regex("""(\*\*|__|~~|\x60)(.+?)\1""")
private val tableDivider = Regex("""^\s*\|?\s*:?-{3,}:?\s*(?:\|\s*:?-{3,}:?\s*)*\|?\s*$""")

private fun markdownInline(text: String) = text.replace(markdownLink, "$1").replace(markdownDecoration, "$2")

private fun markdownBlocks(text: String): List<ConversionBlock> {
    val raw = text.lines()
    val output = mutableListOf<ConversionBlock>()
    var at = 0
    var fence: String? = null
    fun cells(line: String) = line.trim().trim('|').split('|').map { markdownInline(it.trim()) }
    while (at < raw.size) {
        val line = raw[at++]
        val marker = line.trimStart().take(3)
        if (marker == "```" || marker == "~~~") {
            if (fence == null) { fence = marker; continue }
            if (fence == marker) { fence = null; continue }
        }
        if (fence != null) {
            output += ConversionBlock.Row(listOf(line.replace("\t", "    ")), ConversionStyle.Code)
            continue
        }
        if ('|' in line && raw.getOrNull(at)?.let(tableDivider::matches) == true) {
            val headers = cells(line)
            if (headers.size > 12) throw ConversionProblem("Tables support up to 12 columns.")
            output += ConversionBlock.Row(headers, ConversionStyle.Table)
            at++
            while (raw.getOrNull(at)?.let { it.isNotBlank() && '|' in it } == true) {
                val next = cells(raw[at++])
                output += ConversionBlock.Row(List(headers.size) { next.getOrElse(it) { "" } }, ConversionStyle.Table)
            }
            continue
        }
        val heading = headingLine.matchEntire(line)
        val list = listLine.matchEntire(line)
        output += when {
            heading != null -> ConversionBlock.Row(listOf(markdownInline(heading.groupValues[1])), ConversionStyle.Heading)
            list != null -> ConversionBlock.Row(listOf("• " + markdownInline(list.groupValues[1])))
            else -> ConversionBlock.Row(listOf(markdownInline(line)))
        }
    }
    return output
}

internal class MarkupNode(val name: String, val attributes: Map<String, String> = emptyMap(), val literal: String = "") {
    val children = mutableListOf<MarkupNode>()
    fun attr(name: String) = attributes[name] ?: attributes.entries.firstOrNull { it.key.substringAfter(':') == name }?.value
    fun child(name: String) = children.firstOrNull { it.name == name }
    fun nodes(name: String): List<MarkupNode> = buildList {
        fun visit(node: MarkupNode) {
            for (child in node.children) {
                if (child.name == name) add(child)
                visit(child)
            }
        }
        visit(this@MarkupNode)
    }
    fun text(): String = buildString {
        fun add(node: MarkupNode) {
            if (node.name.isEmpty()) append(node.literal)
            else if (node.name == "br") append('\n')
            else node.children.forEach(::add)
        }
        add(this@MarkupNode)
    }
}

private val entity = Regex("&(#(?:x[0-9A-Fa-f]{1,6}|[0-9]{1,7})|[A-Za-z]{2,12});")
private val entities = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'",
    "nbsp" to " ", "ndash" to "–", "mdash" to "—", "bull" to "•", "copy" to "©", "hellip" to "…")

private fun decodeEntities(value: String): String = entity.replace(value) { match ->
    val body = match.groupValues[1]
    if (body.startsWith("#")) {
        val number = if (body.startsWith("#x")) body.drop(2).toIntOrNull(16) else body.drop(1).toIntOrNull()
        when {
            number == null || number !in 1..0x10ffff || number in 0xd800..0xdfff -> "�"
            number <= 0xffff -> number.toChar().toString()
            else -> (0xd800 + ((number - 0x10000) shr 10)).toChar().toString() + (0xdc00 + ((number - 0x10000) and 1023)).toChar()
        }
    } else entities[body] ?: match.value
}

private val attribute = Regex("""([A-Za-z_][\w:.-]*)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""")
private val htmlVoid = setOf("area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "param", "source", "track", "wbr")
private val htmlHidden = setOf("script", "style", "iframe", "object", "svg", "canvas", "video", "audio", "template", "noscript", "head")
private val htmlAutoClose = setOf("p", "li", "td", "th", "tr", "dt", "dd")

internal fun readMarkup(input: String, html: Boolean = false): MarkupNode {
    if (input.length > CONVERSION_PART_BYTES) throw ConversionProblem("A document part exceeds the 2 MiB limit.")
    val root = MarkupNode("root")
    val stack = mutableListOf(root)
    var at = 0
    var count = 0
    var hidden: String? = null
    val token = Regex("""[A-Za-z_][\w:.-]*""")
    while (at < input.length) {
        if (++count > 90_000) throw ConversionProblem("The markup contains too many elements.")
        if (hidden != null) {
            at = input.indexOf("</$hidden", at, ignoreCase = true).takeIf { it >= 0 } ?: break
            val end = input.indexOf('>', at)
            at = if (end < 0) input.length else end + 1
            hidden = null
            continue
        }
        if (input[at] != '<') {
            val end = input.indexOf('<', at).takeIf { it >= 0 } ?: input.length
            val value = input.substring(at, end)
            if (value.isNotEmpty()) stack.last().children += MarkupNode("", literal = decodeEntities(value))
            at = end
            continue
        }
        if (input.startsWith("<!--", at)) {
            val end = input.indexOf("-->", at + 4)
            at = if (end < 0) input.length else end + 3
            continue
        }
        if (input.startsWith("<![CDATA[", at)) {
            val end = input.indexOf("]]>", at + 9)
            if (end < 0) throw ConversionProblem("The document contains incomplete markup.")
            stack.last().children += MarkupNode("", literal = input.substring(at + 9, end))
            at = end + 3
            continue
        }
        if (input.startsWith("<!", at) && !html) throw ConversionProblem("XML declarations with custom entities are unsupported.")
        var end = at + 1
        var quote = ' '
        while (end < input.length) {
            val ch = input[end]
            if (quote == ' ' && ch == '>') break
            if (ch == quote) quote = ' '
            else if (quote == ' ' && (ch == '"' || ch == '\'')) quote = ch
            end++
        }
        if (end == input.length) {
            if (!html) throw ConversionProblem("The document contains incomplete XML.")
            break
        }
        val inside = input.substring(at + 1, end)
        at = end + 1
        if (inside.length > 16_384) throw ConversionProblem("A markup tag exceeds the supported limit.")
        if (inside.startsWith('?') || inside.startsWith('!')) continue
        val closing = inside.startsWith('/')
        val tail = inside.removePrefix("/")
        val match = token.find(tail)?.takeIf { it.range.first == 0 }
        if (match == null) {
            if (html) stack.last().children += MarkupNode("", literal = "<$inside>")
            continue
        }
        val name = match.value.substringAfter(':').let { if (html) it.lowercase() else it }
        if (closing) {
            val index = stack.indexOfLast { it.name == name }
            if (index > 0) while (stack.size > index) stack.removeAt(stack.lastIndex)
            continue
        }
        if (html && name in htmlHidden) {
            if (!inside.endsWith('/')) hidden = name
            continue
        }
        if (html && name in htmlAutoClose && stack.last().name == name) stack.removeAt(stack.lastIndex)
        val attrs = attribute.findAll(tail.substring(match.value.length)).take(64).associate { group ->
            group.groupValues[1].let { if (html) it.lowercase() else it } to
                decodeEntities(group.groupValues.drop(2).firstOrNull(String::isNotEmpty).orEmpty())
        }
        val node = MarkupNode(name, attrs)
        stack.last().children += node
        if (!inside.endsWith('/') && !(html && name in htmlVoid)) {
            if (stack.size > 48) throw ConversionProblem("The document markup is nested too deeply.")
            stack += node
        }
    }
    return root
}

private val whiteSpace = Regex("[\\t\\r\\n ]+")
private val pageBefore = Regex("""(?:^|;)\s*(?:page-break-before\s*:\s*always|break-before\s*:\s*page)\s*(?:;|$)""", RegexOption.IGNORE_CASE)
private val pageAfter = Regex("""(?:^|;)\s*(?:page-break-after\s*:\s*always|break-after\s*:\s*page)\s*(?:;|$)""", RegexOption.IGNORE_CASE)

private fun htmlBlocks(root: MarkupNode): List<ConversionBlock> = buildList {
    val pending = StringBuilder()
    fun flush() {
        val value = pending.toString().trim()
        if (value.isNotEmpty()) add(ConversionBlock.Row(listOf(value)))
        pending.clear()
    }
    fun visit(node: MarkupNode) {
        val style = node.attr("style").orEmpty()
        if (node.attr("hidden") != null || Regex("display\\s*:\\s*none", RegexOption.IGNORE_CASE).containsMatchIn(style)) return
        if (pageBefore.containsMatchIn(style)) { flush(); add(ConversionBlock.Break) }
        when (node.name) {
            "" -> pending.append(node.literal.replace(whiteSpace, " "))
            "br" -> flush()
            "pre" -> { flush(); node.text().lines().forEach { add(ConversionBlock.Row(listOf(it), ConversionStyle.Code)) } }
            "table" -> {
                flush()
                node.nodes("tr").forEach { row ->
                    val cells = row.children.filter { it.name in listOf("td", "th") }.map { it.text().replace(whiteSpace, " ").trim() }
                    if (cells.size > 12) throw ConversionProblem("Tables support up to 12 columns.")
                    if (cells.isNotEmpty()) add(ConversionBlock.Row(cells, ConversionStyle.Table))
                }
            }
            "h1", "h2", "h3", "h4", "h5", "h6", "p", "li", "blockquote" -> {
                flush()
                val value = node.text().replace(whiteSpace, " ").trim()
                if (value.isNotEmpty()) add(ConversionBlock.Row(listOf(if (node.name == "li") "• $value" else value),
                    if (node.name.startsWith('h')) ConversionStyle.Heading else ConversionStyle.Body))
            }
            "div", "section", "article", "main", "header", "footer", "ul", "ol" -> {
                flush(); node.children.forEach(::visit); flush()
            }
            else -> node.children.forEach(::visit)
        }
        if (pageAfter.containsMatchIn(style)) { flush(); add(ConversionBlock.Break) }
    }
    visit(root)
    flush()
}

private fun part(files: Map<String, String>, path: String): MarkupNode =
    readMarkup(files[path] ?: throw ConversionProblem("A required document part is missing."))

private fun relations(files: Map<String, String>, from: String): Map<String, String> {
    val parent = from.substringBeforeLast('/', "")
    val path = (if (parent.isEmpty()) "" else "$parent/") + "_rels/${from.substringAfterLast('/')}.rels"
    val entry = files[path] ?: return emptyMap()
    return readMarkup(entry).nodes("Relationship").mapNotNull {
        if (it.attr("TargetMode").equals("External", true)) return@mapNotNull null
        val id = it.attr("Id") ?: return@mapNotNull null
        val file = resolvePart(from, it.attr("Target") ?: return@mapNotNull null) ?: return@mapNotNull null
        id to file
    }.toMap()
}

private fun wordSections(files: Map<String, String>): List<ConversionSection> {
    val body = part(files, "word/document.xml").nodes("body").firstOrNull() ?: throw ConversionProblem("Choose a valid DOCX document.")
    fun paragraph(node: MarkupNode): String = buildString {
        fun visit(item: MarkupNode) {
            when (item.name) {
                "t" -> append(item.text())
                "tab" -> append("    ")
                "br" -> append('\n')
                "del", "instrText", "drawing", "object" -> Unit
                else -> item.children.forEach(::visit)
            }
        }
        visit(node)
    }
    val blocks = buildList {
        body.children.forEach { node ->
            when (node.name) {
                "p" -> {
                    val style = node.child("pPr")?.child("pStyle")?.attr("val").orEmpty()
                    val bullet = node.child("pPr")?.child("numPr") != null
                    if (node.nodes("br").any { it.attr("type") == "page" }) add(ConversionBlock.Break)
                    paragraph(node).lines().forEach { line ->
                        add(ConversionBlock.Row(listOf((if (bullet && line.isNotBlank()) "• " else "") + line),
                            if (style.contains("heading", true) || style.equals("Title", true)) ConversionStyle.Heading else ConversionStyle.Body))
                    }
                }
                "tbl" -> node.children.filter { it.name == "tr" }.forEach { row ->
                    val cells = row.children.filter { it.name == "tc" }
                    val text = cells.map { cell -> cell.children.filter { it.name == "p" }.joinToString(" ", transform = ::paragraph) }
                    val widths = cells.map { it.child("tcPr")?.child("gridSpan")?.attr("val")?.toIntOrNull()?.coerceIn(1, 12) ?: 1 }
                    if (widths.sum() > 12) throw ConversionProblem("Tables support up to 12 columns.")
                    if (text.isNotEmpty()) add(ConversionBlock.Row(text, ConversionStyle.Table, widths))
                }
            }
        }
    }
    if (blocks.none { it is ConversionBlock.Row && it.cells.any(String::isNotBlank) })
        throw ConversionProblem("The Word file has no supported text.")
    return listOf(ConversionSection("Document body", blocks))
}

internal data class SpreadsheetCell(val row: Int, val column: Int)
internal data class SpreadsheetRange(val first: SpreadsheetCell, val last: SpreadsheetCell)
internal data class ConversionSheet(val cells: Map<SpreadsheetCell, String>, val merges: List<SpreadsheetRange>)

private val address = Regex("""\$?([A-Za-z]{1,3})\$?([1-9][0-9]{0,6})""")
private fun address(raw: String): SpreadsheetCell? {
    val match = address.matchEntire(raw) ?: return null
    val column = match.groupValues[1].uppercase().fold(0) { sum, c -> sum * 26 + c.code - 'A'.code + 1 }
    val row = match.groupValues[2].toIntOrNull() ?: return null
    return if (column in 1..16384 && row in 1..1048576) SpreadsheetCell(row, column) else null
}

internal fun spreadsheetRange(raw: String): SpreadsheetRange? {
    val fields = raw.trim().split(':')
    if (fields.size !in 1..2) return null
    val first = address(fields.first()) ?: return null
    val last = address(fields.last()) ?: return null
    if (last.column < first.column || last.row < first.row) return null
    return SpreadsheetRange(first, last)
}

private fun excelSections(files: Map<String, String>): List<ConversionSection> {
    val name = "xl/workbook.xml"
    val targets = relations(files, name)
    val shared = files["xl/sharedStrings.xml"]?.let { readMarkup(it).nodes("si").map { node ->
        node.nodes("t").joinToString("") { it.text() }
    } }.orEmpty()
    return part(files, name).nodes("sheet").mapNotNull { sheet ->
        val target = targets[sheet.attributes["r:id"] ?: sheet.attributes.entries.firstOrNull { it.key.endsWith(":id") }?.value] ?: return@mapNotNull null
        val content = part(files, target)
        val cells = linkedMapOf<SpreadsheetCell, String>()
        val rows = content.nodes("row")
        for ((rowIndex, row) in rows.withIndex()) {
            for ((index, cell) in row.children.filter { it.name == "c" }.withIndex()) {
                if (cells.size >= 12000) throw ConversionProblem("Each sheet supports up to 12,000 populated cells.")
                val position = address(cell.attr("r").orEmpty()) ?: SpreadsheetCell(row.attr("r")?.toIntOrNull() ?: rowIndex + 1, index + 1)
                val cached = cell.child("v")?.text().orEmpty()
                val value = when (cell.attr("t")) {
                    "s" -> shared.getOrNull(cached.toIntOrNull() ?: -1).orEmpty()
                    "inlineStr" -> cell.child("is")?.nodes("t")?.joinToString("") { it.text() }.orEmpty()
                    "b" -> if (cached == "1") "TRUE" else if (cached == "0") "FALSE" else ""
                    else -> cached
                }.ifEmpty { if (cell.child("f") != null) "[No cached value]" else "" }
                if (value.isNotEmpty()) cells[position] = value
            }
        }
        val merges = content.nodes("mergeCell").mapNotNull { spreadsheetRange(it.attr("ref").orEmpty()) }
        ConversionSection(sheet.attr("name") ?: "Sheet", sheet = ConversionSheet(cells, merges))
    }
}

internal fun sheetRows(sheet: ConversionSheet, range: SpreadsheetRange?): List<ConversionBlock.Row> {
    val maxRow = sheet.cells.keys.maxOfOrNull { it.row } ?: 1
    val maxColumn = sheet.cells.keys.maxOfOrNull { it.column } ?: 1
    val area = range ?: SpreadsheetRange(SpreadsheetCell(1, 1), SpreadsheetCell(maxRow, maxColumn))
    val (start, end) = area
    if (end.row - start.row >= 1000 || end.column - start.column >= 12)
        throw ConversionProblem("Enter a print area with up to 1,000 rows and 12 columns, such as A1:F30.")
    val merges = sheet.merges.filter {
        it.first.row == it.last.row && it.first.column >= start.column && it.last.column <= end.column &&
            it.first.row in start.row..end.row
    }.associateBy { it.first }
    return (start.row..end.row).map { row ->
        val values = mutableListOf<String>()
        val widths = mutableListOf<Int>()
        var column = start.column
        while (column <= end.column) {
            val cell = SpreadsheetCell(row, column)
            val span = merges[cell]?.let { it.last.column - column + 1 } ?: 1
            values.add(sheet.cells[cell].orEmpty())
            widths.add(span)
            column += span
        }
        ConversionBlock.Row(values, ConversionStyle.Table, widths)
    }
}

private fun slideSections(files: Map<String, String>): List<ConversionSection> {
    val name = "ppt/presentation.xml"
    val presentation = part(files, name)
    val targets = relations(files, name)
    val size = presentation.nodes("sldSz").firstOrNull()
    val w = size?.attr("cx")?.toDoubleOrNull()?.takeIf { it.isFinite() && it in 1000.0..100_000_000.0 } ?: 9144000.0
    val h = size?.attr("cy")?.toDoubleOrNull()?.takeIf { it.isFinite() && it in 1000.0..100_000_000.0 } ?: 6858000.0
    return presentation.nodes("sldId").mapIndexedNotNull { index, node ->
        val link = node.attributes.entries.firstOrNull { it.key.endsWith(":id") }?.value
        val file = targets[link] ?: return@mapIndexedNotNull null
        val tree = part(files, file).nodes("spTree").firstOrNull()
        val fallback = 0.1 * h
        var nextY = fallback
        val shapes = tree?.children.orEmpty().filter { it.name == "sp" }.take(150).mapNotNull { shape ->
            val body = shape.child("txBody")
            val text = body?.children.orEmpty().filter { it.name == "p" }.joinToString("\n") { p ->
                p.nodes("t").joinToString("") { it.text() }
            }
            val properties = shape.child("spPr")
            val xfrm = properties?.child("xfrm")
            if (xfrm?.attr("rot")?.let { it != "0" } == true) return@mapNotNull null
            val off = xfrm?.child("off")
            val ext = xfrm?.child("ext")
            val type = when (properties?.child("prstGeom")?.attr("prst")) { "rect", "roundRect" -> 1; "ellipse" -> 2; else -> 0 }
            if (type == 0 && text.isBlank()) return@mapNotNull null
            fun coordinate(node: MarkupNode?, name: String, default: Double) = node?.attr(name)?.toDoubleOrNull()
                ?.takeIf { it.isFinite() && it >= 0.0 } ?: default
            val x = coordinate(off, "x", w * .08)
            val y = coordinate(off, "y", nextY)
            val width = coordinate(ext, "cx", w * .84)
            val height = coordinate(ext, "cy", h * .15)
            if (off == null) nextY += h * .17
            if (x >= w || y >= h || width <= 0 || height <= 0) return@mapNotNull null
            SlideObject(x, y, minOf(width, w - x), minOf(height, h - y), type, text)
        }
        ConversionSection("Slide ${index + 1}", listOf(ConversionBlock.Slide(w, h, shapes)))
    }
}

private fun epubSections(files: Map<String, String>): List<ConversionSection> {
    if (files["mimetype"]?.trim() != "application/epub+zip") throw ConversionProblem("Choose a valid EPUB book.")
    if (files.keys.any { it.equals("META-INF/encryption.xml", true) || it.equals("META-INF/rights.xml", true) })
        throw ConversionProblem("Protected or obfuscated EPUB resources are unsupported.")
    val container = part(files, "META-INF/container.xml")
    val path = container.nodes("rootfile").firstOrNull()?.attr("full-path")?.takeIf(::safeConversionPath)
        ?: throw ConversionProblem("The EPUB package could not be located.")
    val book = part(files, path)
    val manifest = book.nodes("item").filter { it.attr("media-type") in listOf("application/xhtml+xml", "text/html") }.mapNotNull {
        val id = it.attr("id") ?: return@mapNotNull null
        val href = resolvePart(path, it.attr("href") ?: return@mapNotNull null) ?: return@mapNotNull null
        id to href
    }.toMap()
    return book.nodes("itemref").filterNot { it.attr("linear").equals("no", true) }.mapIndexedNotNull { index, reference ->
        val file = manifest[reference.attr("idref")] ?: return@mapIndexedNotNull null
        val markup = files[file] ?: return@mapIndexedNotNull null
        val blocks = htmlBlocks(readMarkup(markup, html = true))
        if (blocks.none { it is ConversionBlock.Row && it.cells.any(String::isNotBlank) }) return@mapIndexedNotNull null
        ConversionSection("Chapter ${index + 1}", blocks)
    }
}
