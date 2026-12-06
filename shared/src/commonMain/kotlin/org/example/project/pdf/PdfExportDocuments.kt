package org.example.project.pdf

import kotlin.math.roundToInt

internal enum class PdfExportFormat(val label: String, val extension: String, val mime: String) {
    Jpg("JPG", "jpg", "image/jpeg"), Png("PNG", "png", "image/png"), Webp("WebP", "webp", "image/webp"),
    Tiff("TIFF", "tiff", "image/tiff"),
    Text("Plain text", "txt", "text/plain"), Markdown("Markdown", "md", "text/markdown"), Html("HTML", "html", "text/html"),
    Word("Word", "docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
    Slides("PowerPoint", "pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation"),
    Csv("CSV table", "csv", "text/csv"),
    Excel("Excel table", "xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    val imageFile get() = ordinal <= Tiff.ordinal
    val table get() = this == Csv || this == Excel
}

internal data class ExportOptions(
    val format: PdfExportFormat = PdfExportFormat.Png, val pages: String = "", val dpi: Int = 144,
    val quality: Int = 85, val visual: Boolean = false, val region: String = "0,0,100,100",
) {
    val raster get() = format.imageFile ||
        visual && format in setOf(PdfExportFormat.Markdown, PdfExportFormat.Html, PdfExportFormat.Word, PdfExportFormat.Slides)
}

internal data class ExportTextRun(val text: String, val x: Double, val y: Double, val width: Double, val height: Double)
internal data class ExportPage(
    val number: Int, val width: Double, val height: Double, val text: String = "",
    val runs: List<ExportTextRun> = emptyList(), val image: ByteArray? = null, val thumbnail: ByteArray? = null,
)
internal data class ExportPart(val path: String, val bytes: ByteArray)
internal class PdfExportProblem(message: String) : Exception(message)

internal fun exportSelection(value: String, count: Int, table: Boolean): List<Int> {
    if (value.isBlank()) {
        if (table) throw PdfExportProblem("Enter one page number for the table.")
        if (count > 30) throw PdfExportProblem("Select up to 30 pages.")
        return (1..count).toList()
    }
    val selected = linkedSetOf<Int>()
    for (chunk in value.split(',')) {
        val pair = chunk.trim().replace('–', '-').split('-')
        val first = pair.first().trim().toIntOrNull()
        val last = pair.last().trim().toIntOrNull()
        if (pair.size > 2 || first == null || last == null || first !in 1..count || last !in first..count)
            throw PdfExportProblem("Enter pages from 1 to $count, such as 1,3-5.")
        if (last - first >= 30) throw PdfExportProblem("Select up to 30 pages.")
        for (number in first..last) if (!selected.add(number)) throw PdfExportProblem("Each page can be selected once.")
        if (selected.size > 30) throw PdfExportProblem("Select up to 30 pages.")
    }
    if (table && selected.size != 1) throw PdfExportProblem("Enter one page number for the table.")
    return selected.toList()
}

internal fun exportPixels(width: Double, height: Double, dpi: Int): Pair<Int, Int> {
    val w = width * dpi / 72
    val h = height * dpi / 72
    if (!w.isFinite() || !h.isFinite() || w !in 1.0..4096.0 || h !in 1.0..4096.0 || w * h > 12_000_000)
        throw PdfExportProblem("This page is too large at the selected DPI. Choose a lower resolution.")
    return w.roundToInt() to h.roundToInt()
}

internal fun exportRegion(value: String): List<Double> {
    val fields = value.split(',').map { it.trim().toDoubleOrNull() ?: -1.0 }
    if (fields.size != 4 || fields.any { it !in 0.0..100.0 } || fields[0] >= fields[2] || fields[1] >= fields[3])
        throw PdfExportProblem("Enter left, top, right, bottom as percentages, such as 0,20,100,80.")
    return fields
}

internal fun inferExportTable(page: ExportPage, region: List<Double>): List<List<String>> {
    val runs = page.runs.filter {
        it.text.isNotBlank() && it.x / page.width * 100 in region[0]..region[2] &&
            it.y / page.height * 100 in region[1]..region[3]
    }.sortedBy { it.y }
    if (runs.isEmpty() || runs.size > 12_000) throw PdfExportProblem("No supported table text in that region. Choose a smaller text-based region.")
    val lines = mutableListOf<MutableList<ExportTextRun>>()
    for (run in runs) {
        val previous = lines.lastOrNull()
        if (previous != null && run.y - previous.first().y <= maxOf(2.0, previous.first().height * .45)) previous.add(run)
        else lines.add(mutableListOf(run))
    }
    val groups = lines.map { line ->
        val cells = mutableListOf<ExportTextRun>()
        for (run in line.sortedBy { it.x }) {
            val last = cells.lastOrNull()
            if (last != null && run.x - last.x - last.width < maxOf(9.0, last.height * .8)) {
                val gap = if (run.x - last.x - last.width > last.height * .23) " " else ""
                cells[cells.lastIndex] = last.copy(text = last.text + gap + run.text, width = run.x + run.width - last.x)
            } else cells.add(run)
        }
        cells
    }
    val anchors = mutableListOf<Double>()
    for (x in groups.flatten().map { it.x }.sorted()) if (anchors.lastOrNull()?.let { x - it > 14 } != false) {
        anchors.add(x)
        if (anchors.size > 24) throw PdfExportProblem("Too many inferred columns. Choose a tighter table region.")
    }
    if (anchors.size < 2 || groups.size < 2) throw PdfExportProblem("Could not infer table rows and columns in that region.")
    return groups.map { row ->
        val cells = MutableList(anchors.size) { "" }
        for (run in row) {
            val index = anchors.indices.minBy { kotlin.math.abs(anchors[it] - run.x) }
            cells[index] = listOf(cells[index], run.text.trim()).filter(String::isNotEmpty).joinToString(" ")
        }
        cells
    }
}

internal fun exportXml(text: String): String = buildString {
    for (c in text) when (c) {
        '&' -> append("&amp;")
        '<' -> append("&lt;")
        '>' -> append("&gt;")
        '"' -> append("&quot;")
        '\'' -> append("&apos;")
        else -> if (c in "\r\n\t" || c >= ' ' && c != '\uFFFE' && c != '\uFFFF') append(c)
    }
}

internal fun exportCsv(rows: List<List<String>>): String = rows.joinToString("\r\n", postfix = "\r\n") { row ->
    row.joinToString(",") { cell ->
        val leading = cell.dropWhile { it.isWhitespace() || it == '\uFEFF' || it == '\u200B' || it < ' ' }
        val value = if (leading.firstOrNull() in listOf('=', '+', '-', '@', '＝', '＋', '－', '＠') ||
            cell.firstOrNull() in listOf('\t', '\r', '\n')) "'$cell" else cell
        "\"${value.replace("\"", "\"\"")}\""
    }
}

private const val office = "http://schemas.openxmlformats.org/officeDocument/2006"
private const val pack = "http://schemas.openxmlformats.org/package/2006"
private const val word = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
private const val pres = "http://schemas.openxmlformats.org/presentationml/2006/main"
private const val draw = "http://schemas.openxmlformats.org/drawingml/2006/main"
private const val sheet = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"

private fun part(path: String, text: String) = ExportPart(path, text.encodeToByteArray())
private fun relation(id: Int, type: String, target: String) =
    """<Relationship Id="rId$id" Type="$office/relationships/$type" Target="$target"/>"""
private fun rels(content: String) = """<Relationships xmlns="$pack/relationships">$content</Relationships>"""
private fun types(vararg overrides: Pair<String, String>) =
    """<Types xmlns="$pack/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="png" ContentType="image/png"/>""" +
        overrides.joinToString("") { (path, type) -> """<Override PartName="/$path" ContentType="$type"/>""" } + "</Types>"

internal fun buildPdfExport(
    options: ExportOptions, pages: List<ExportPage>, table: List<List<String>>,
): List<ExportPart> {
    val format = options.format
    val images = pages.mapNotNull { page ->
        page.image?.let { ExportPart("page-${page.number.toString().padStart(4, '0')}.${if (format.imageFile) format.extension else "png"}", it) }
    }
    if (format.imageFile) return images
    val content = pages.joinToString("\n\n\u000c\n\n") { it.text.trim() }
    return when (format) {
        PdfExportFormat.Text -> listOf(part("document.txt", content))
        PdfExportFormat.Csv -> listOf(part("table.csv", "\uFEFF" + exportCsv(table)))
        PdfExportFormat.Excel -> workbook(table)
        PdfExportFormat.Word -> wordDocument(pages, options.raster)
        PdfExportFormat.Slides -> slideDocument(pages, options.raster)
        PdfExportFormat.Markdown, PdfExportFormat.Html -> {
            val markdown = format == PdfExportFormat.Markdown
            val body = pages.mapIndexed { index, page ->
                val text = page.text.trim()
                val src = images.getOrNull(index)?.path.orEmpty()
                val first = text.lineSequence().first()
                val title = first.takeIf { it.length in 3..72 && it.count(Char::isLetter) >= 3 &&
                    it.any(Char::isUpperCase) && it.none(Char::isLowerCase) }
                val bodyText = if (title == null) text else text.removePrefix(title).trimStart()
                if (markdown) {
                    val fence = "~".repeat(maxOf(3, Regex("~+").findAll(text).maxOfOrNull { it.value.length + 1 } ?: 0))
                    if (options.raster) "## Page ${page.number}\n\n![Page ${page.number}]($src)"
                    else {
                        val heading = title?.let { value -> "### " + value.map { char ->
                            if (char.isLetterOrDigit() || char == ' ') "$char" else "&#${char.code};"
                        }.joinToString("") + "\n\n" }.orEmpty()
                        "## Page ${page.number}\n\n$heading$fence\n$bodyText\n$fence"
                    }
                } else if (options.raster) """<section><h2>Page ${page.number}</h2><img alt="Page ${page.number}" src="$src"></section>"""
                else {
                    val heading = title?.let { "<h3>${exportXml(it)}</h3>" }.orEmpty()
                    "<section><h2>Page ${page.number}</h2>$heading<pre>${exportXml(bodyText)}</pre></section>"
                }
            }.joinToString("\n\n")
            val document = if (markdown) body else """<!doctype html><html lang="en"><meta charset="utf-8"><title>PDF export</title><style>pre{white-space:pre-wrap}img{max-width:100%;height:auto}</style>$body</html>"""
            listOf(part("document.${format.extension}", document)) + images
        }
        else -> error("Expected a document format")
    }
}

private fun workbook(rows: List<List<String>>): List<ExportPart> {
    val body = rows.mapIndexed { rowIndex, cells ->
        val i = rowIndex + 1
        val data = cells.mapIndexed { col, value ->
            """<c r="${'A' + col}$i" t="inlineStr"><is><t xml:space="preserve">${exportXml(value)}</t></is></c>"""
        }.joinToString("")
        """<row r="$i">$data</row>"""
    }.joinToString("")
    return listOf(
        part("[Content_Types].xml", types("xl/workbook.xml" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml",
            "xl/worksheets/sheet1.xml" to "application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml")),
        part("_rels/.rels", rels(relation(1, "officeDocument", "xl/workbook.xml"))),
        part("xl/workbook.xml", """<workbook xmlns="$sheet" xmlns:r="$office/relationships"><sheets><sheet name="Table" sheetId="1" r:id="rId1"/></sheets></workbook>"""),
        part("xl/_rels/workbook.xml.rels", rels(relation(1, "worksheet", "worksheets/sheet1.xml"))),
        part("xl/worksheets/sheet1.xml", """<worksheet xmlns="$sheet"><sheetData>$body</sheetData></worksheet>"""),
    )
}

private fun wordDocument(pages: List<ExportPage>, visual: Boolean): List<ExportPart> {
    val body = pages.mapIndexed { index, page ->
        val id = index + 1
        val pageBreak = if (index == 0) "" else """<w:p><w:r><w:br w:type="page"/></w:r></w:p>"""
        val content = if (visual) {
            val scale = minOf(6_150_000 / page.width, 8_000_000 / page.height)
            val w = (page.width * scale).toInt()
            val h = (page.height * scale).toInt()
            """<w:p><w:r><w:drawing><wp:inline><wp:extent cx="$w" cy="$h"/><wp:docPr id="$id" name="Page ${page.number}"/><a:graphic><a:graphicData uri="$draw/picture"><pic:pic><pic:nvPicPr><pic:cNvPr id="$id" name="Page ${page.number}"/><pic:cNvPicPr/></pic:nvPicPr><pic:blipFill><a:blip r:embed="rId$id"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill><pic:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="$w" cy="$h"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></pic:spPr></pic:pic></a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>"""
        } else page.text.lineSequence().joinToString("") { line ->
            """<w:p><w:r><w:t xml:space="preserve">${exportXml(line)}</w:t></w:r></w:p>"""
        }
        pageBreak + content
    }.joinToString("")
    val document = """<w:document xmlns:w="$word" xmlns:r="$office/relationships" xmlns:wp="$draw/wordprocessingDrawing" xmlns:a="$draw" xmlns:pic="$draw/picture"><w:body>$body<w:sectPr><w:pgSz w:w="12240" w:h="15840"/><w:pgMar w:top="720" w:right="720" w:bottom="720" w:left="720" w:header="0" w:footer="0" w:gutter="0"/></w:sectPr></w:body></w:document>"""
    return buildList {
        add(part("[Content_Types].xml", types("word/document.xml" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml")))
        add(part("_rels/.rels", rels(relation(1, "officeDocument", "word/document.xml"))))
        add(part("word/document.xml", document))
        if (visual) {
            add(part("word/_rels/document.xml.rels", rels(pages.indices.joinToString("") { relation(it + 1, "image", "media/page${it + 1}.png") })))
            pages.forEachIndexed { i, page -> add(ExportPart("word/media/page${i + 1}.png", requireNotNull(page.image))) }
        }
    }
}

private fun slideDocument(pages: List<ExportPage>, visual: Boolean): List<ExportPart> = buildList {
    val w = 12_192_000
    val h = 6_858_000
    val root = """xmlns:p="$pres" xmlns:a="$draw" xmlns:r="$office/relationships""""
    val presentation = "ppt/presentation.xml"
    val main = "application/vnd.openxmlformats-officedocument.presentationml"
    val master = "ppt/slideMasters/slideMaster1.xml"
    val layout = "ppt/slideLayouts/slideLayout1.xml"
    val theme = "ppt/theme/theme1.xml"
    val props = "ppt/presProps.xml"
    val masterId = pages.size + 1
    val slideIds = pages.indices.joinToString("") { """<p:sldId id="${256 + it}" r:id="rId${it + 1}"/>""" }
    add(part("[Content_Types].xml", types(*(
        listOf(presentation to "$main.presentation.main+xml", master to "$main.slideMaster+xml",
            layout to "$main.slideLayout+xml", theme to "$officeThemeType", props to "$main.presProps+xml") +
            pages.indices.map { "ppt/slides/slide${it + 1}.xml" to "$main.slide+xml" }
    ).toTypedArray())))
    add(part("_rels/.rels", rels(relation(1, "officeDocument", presentation))))
    add(part(presentation, """<p:presentation $root><p:sldMasterIdLst><p:sldMasterId id="2147483648" r:id="rId$masterId"/></p:sldMasterIdLst><p:sldIdLst>$slideIds</p:sldIdLst><p:sldSz cx="$w" cy="$h"/><p:notesSz cx="$h" cy="$w"/></p:presentation>"""))
    val links = pages.indices.joinToString("") { relation(it + 1, "slide", "slides/slide${it + 1}.xml") }
    add(part("ppt/_rels/presentation.xml.rels", rels(links + relation(masterId, "slideMaster", "slideMasters/slideMaster1.xml") +
        relation(masterId + 1, "presProps", "presProps.xml"))))
    add(part(props, """<p:presentationPr $root/>"""))
    val groups = """<p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="0" cy="0"/><a:chOff x="0" y="0"/><a:chExt cx="0" cy="0"/></a:xfrm></p:grpSpPr>"""
    fun content(body: String = "") = "<p:cSld><p:spTree>$groups$body</p:spTree></p:cSld>"
    val mapping = """<p:clrMap bg1="lt1" tx1="dk1" bg2="lt2" tx2="dk2" accent1="accent1" accent2="accent2" accent3="accent3" accent4="accent4" accent5="accent5" accent6="accent6" hlink="hlink" folHlink="folHlink"/>"""
    val masterLayout = """<p:sldLayoutIdLst><p:sldLayoutId id="2147483649" r:id="rId1"/></p:sldLayoutIdLst>"""
    add(part(master, """<p:sldMaster $root>${content()}$mapping$masterLayout<p:txStyles/></p:sldMaster>"""))
    add(part("ppt/slideMasters/_rels/slideMaster1.xml.rels",
        rels(relation(1, "slideLayout", "../slideLayouts/slideLayout1.xml") + relation(2, "theme", "../theme/theme1.xml"))))
    add(part(layout, """<p:sldLayout $root type="blank" preserve="1">${content()}<p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sldLayout>"""))
    add(part("ppt/slideLayouts/_rels/slideLayout1.xml.rels", rels(relation(1, "slideMaster", "../slideMasters/slideMaster1.xml"))))
    add(part(theme, slideTheme()))
    pages.forEachIndexed { index, page ->
        val id = index + 1
        val body = if (visual) {
            val scale = minOf(w / page.width, h / page.height)
            val dw = (page.width * scale).toInt()
            val dh = (page.height * scale).toInt()
            val x = (w - dw) / 2
            val y = (h - dh) / 2
            """<p:pic><p:nvPicPr><p:cNvPr id="2" name="PDF page ${page.number}"/><p:cNvPicPr/><p:nvPr/></p:nvPicPr><p:blipFill><a:blip r:embed="rId2"/><a:stretch><a:fillRect/></a:stretch></p:blipFill><p:spPr><a:xfrm><a:off x="$x" y="$y"/><a:ext cx="$dw" cy="$dh"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></p:spPr></p:pic>"""
        } else {
            val paragraphs = page.text.trim().lines().joinToString("") { line ->
                """<a:p><a:r><a:rPr sz="1800"/><a:t>${exportXml(line)}</a:t></a:r></a:p>"""
            }
            """<p:sp><p:nvSpPr><p:cNvPr id="2" name="PDF page ${page.number}"/><p:cNvSpPr txBox="1"/><p:nvPr/></p:nvSpPr><p:spPr><a:xfrm><a:off x="457200" y="457200"/><a:ext cx="${w - 914400}" cy="${h - 914400}"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom><a:noFill/></p:spPr><p:txBody><a:bodyPr><a:normAutofit/></a:bodyPr><a:lstStyle/>$paragraphs</p:txBody></p:sp>"""
        }
        add(part("ppt/slides/slide$id.xml", """<p:sld $root>${content(body)}<p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sld>"""))
        val image = if (visual) relation(2, "image", "../media/page$id.png") else ""
        add(part("ppt/slides/_rels/slide$id.xml.rels", rels(relation(1, "slideLayout", "../slideLayouts/slideLayout1.xml") + image)))
        if (visual) add(ExportPart("ppt/media/page$id.png", requireNotNull(page.image)))
    }
}

private const val officeThemeType = "application/vnd.openxmlformats-officedocument.theme+xml"

private fun slideTheme(): String {
    val colors = mapOf(
        "dk1" to "000000", "lt1" to "FFFFFF", "dk2" to "253547", "lt2" to "F4F5F6", "accent1" to "1E6091",
        "accent2" to "3C887E", "accent3" to "C1666B", "accent4" to "A77724", "accent5" to "635D83",
        "accent6" to "3F704D", "hlink" to "0563C1", "folHlink" to "954F72",
    ).entries.joinToString("") { (key, color) -> """<a:$key><a:srgbClr val="$color"/></a:$key>""" }
    val fill = """<a:solidFill><a:schemeClr val="phClr"/></a:solidFill>"""
    fun font(key: String) = """<a:$key><a:latin typeface="Arial"/><a:ea typeface=""/><a:cs typeface=""/></a:$key>"""
    return """<a:theme xmlns:a="$draw" name="PDF export"><a:themeElements><a:clrScheme name="PDF export">$colors</a:clrScheme><a:fontScheme name="PDF export">${font("majorFont")}${font("minorFont")}</a:fontScheme><a:fmtScheme name="PDF export"><a:fillStyleLst>${fill.repeat(3)}</a:fillStyleLst><a:lnStyleLst>${listOf(6350, 12700, 19050).joinToString("") { "<a:ln w=\"$it\">$fill</a:ln>" }}</a:lnStyleLst><a:effectStyleLst>${"<a:effectStyle><a:effectLst/></a:effectStyle>".repeat(3)}</a:effectStyleLst><a:bgFillStyleLst>${fill.repeat(3)}</a:bgFillStyleLst></a:fmtScheme></a:themeElements></a:theme>"""
}
