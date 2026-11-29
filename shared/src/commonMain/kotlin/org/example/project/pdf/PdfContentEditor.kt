package org.example.project.pdf

internal enum class ContentKind(val label: String) {
    AddText("Add text"), AddImage("Add image"), AddLink("Add link"), EditLink("Edit link"),
    RenameBookmark("Rename bookmark"), MoveBookmark("Move bookmark"), Metadata("Document metadata"),
    Layer("Layer visibility"), ExistingContent("Edit existing block"),
}

enum class ContentOperation {
    Text, Image, Link, LinkEdit, BookmarkRename, BookmarkMove, Metadata, Layer, SimpleBlock,
}

data class ContentEdit(
    val operation: ContentOperation,
    val page: Int = 1,
    val id: Int = -1,
    val points: List<StampPoint> = emptyList(),
    val values: List<String> = emptyList(),
    val size: Int = 14,
    val color: Int = 2,
)

internal data class ContentItem(val id: Int, val label: String, val page: Int = 0, val depth: Int = 0, val value: String = "")
internal data class ContentInventory(
    val links: List<ContentItem> = emptyList(),
    val bookmarks: List<ContentItem> = emptyList(),
    val layers: List<ContentItem> = emptyList(),
    val metadata: List<String> = List(5) { "" },
    val xmp: Boolean = false,
    val blocks: List<ContentItem> = emptyList(),
)

internal fun contentDestination(value: String, pageCount: Int): Boolean {
    if (value.startsWith("@")) return value.drop(1).matches(Regex("[A-Za-z0-9_. -]{1,120}")) && value.drop(1).isNotBlank()
    if (value.startsWith("#")) return value.drop(1).all { it in '0'..'9' } && value.drop(1).toIntOrNull() in 1..pageCount
    if (!value.startsWith("https://", ignoreCase = true) && !value.startsWith("http://", ignoreCase = true)) return false
    if (value.length !in 8..2048 || value.any { it <= ' ' || it >= '\u007f' || it == '\\' }) return false
    val authority = value.substringAfter("://").takeWhile { it !in "/?#" }
    if (authority.isEmpty() || '@' in authority) return false
    val host = authority.substringBeforeLast(':', authority)
    val port = if (host != authority) authority.substringAfterLast(':').toIntOrNull() else 80
    return port in 1..65535 && host.matches(Regex("[A-Za-z0-9](?:[A-Za-z0-9.-]*[A-Za-z0-9])?")) &&
        ".." !in host
}

internal fun contentIssue(edits: List<ContentEdit>, count: Int, image: Boolean): SplitValidation.Issue? {
    val invalid = SplitValidation.Issue.InvalidContentEdit
    if (edits.isEmpty() || edits.size > 100) return invalid
    for (edit in edits) {
        val value = edit.values.firstOrNull().orEmpty()
        val placement = edit.operation in listOf(ContentOperation.Text, ContentOperation.Image, ContentOperation.Link)
        if (placement && (edit.page !in 1..count || edit.points.size != 2 ||
                edit.points.any { it.x !in 0f..1f || it.y !in 0f..1f } ||
                edit.points[0].x == edit.points[1].x || edit.points[0].y == edit.points[1].y)) return invalid
        when (edit.operation) {
            ContentOperation.Text -> {
                val issue = watermarkIssue(WatermarkStyle(value, size = edit.size.toString(), opacity = "100"))
                if (edit.color !in stampColors.indices) return invalid
                if (issue != null) return issue
            }
            ContentOperation.Image -> if (!image) return invalid
            ContentOperation.Link, ContentOperation.LinkEdit ->
                if (!contentDestination(value, count) || edit.operation == ContentOperation.LinkEdit &&
                    (edit.id < 0 || edit.page !in 1..count)) return invalid
            ContentOperation.BookmarkRename -> if (edit.id < 0 || value.isBlank() || value.length > 160) return invalid
            ContentOperation.BookmarkMove -> if (edit.id < 0 || value !in listOf("up", "down")) return invalid
            ContentOperation.Metadata -> if (edit.values.size !in 4..5 || !publishingLanguageAllowed(edit.values.getOrNull(4).orEmpty()) || edit.values.any { it.length > 500 } ||
                edit.values.any { item -> item.any { c -> c.code < 32 && c !in "\t\n\r" || c in "\ufffe\uffff" } }) return invalid
            ContentOperation.SimpleBlock -> if (edit.id < 0 || edit.page !in 1..count || edit.values.size != 5 ||
                edit.values.take(2).any { it.toFloatOrNull()?.let { number -> number in -1000f..1000f } != true } ||
                edit.values[2].isNotEmpty() && !simpleReplacementText(edit.values[2]) ||
                edit.values[3] !in listOf("keep", "blue", "black") ||
                edit.values[4] !in listOf("keep", "replace") || edit.values[4] == "replace" && !image) return invalid
            ContentOperation.Layer -> if (edit.id < 0 || value !in listOf("on", "off")) return invalid
        }
    }
    return null
}

internal fun contentRect(page: WatermarkPage, points: List<StampPoint>): List<Float> {
    val a = page.userPoint(WatermarkPoint(points[0].x * page.displayedWidth, (1 - points[0].y) * page.displayedHeight))
    val b = page.userPoint(WatermarkPoint(points[1].x * page.displayedWidth, (1 - points[1].y) * page.displayedHeight))
    return listOf(minOf(a.x, b.x), minOf(a.y, b.y), maxOf(a.x, b.x), maxOf(a.y, b.y))
}

// Accept common BCP 47 language, script, region and variant forms.
internal fun publishingLanguageAllowed(value: String): Boolean = value.isEmpty() ||
    value.length <= 63 && Regex("[A-Za-z]{2,8}(?:-[A-Za-z]{4})?(?:-(?:[A-Za-z]{2}|[0-9]{3}))?(?:-(?:[A-Za-z0-9]{5,8}|[0-9][A-Za-z0-9]{3}))*")
        .matches(value)

internal fun contentXmp(existing: String?, values: List<String>): String? {
    val begin = "<rdf:Description xmlns:pdf=\"http://ns.adobe.com/pdf/1.3/\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\" rdf:about=\"\">"
    val end = "</rdf:Description>"
    val head = """<?xml version="1.0" encoding="UTF-8"?><x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">$begin"""
    val tail = "$end</rdf:RDF></x:xmpmeta>"
    // Other producers can put metadata in complex RDF structures. Keep those packets intact.
    if (existing != null) {
        if (!existing.startsWith(head) || !existing.endsWith(tail)) return null
        val known = Regex("""<dc:title><rdf:Alt><rdf:li xml:lang="x-default">[^<]*</rdf:li></rdf:Alt></dc:title>|<dc:creator><rdf:Seq><rdf:li>[^<]*</rdf:li></rdf:Seq></dc:creator>|<dc:description><rdf:Alt><rdf:li xml:lang="x-default">[^<]*</rdf:li></rdf:Alt></dc:description>|<pdf:Keywords>[^<]*</pdf:Keywords>|<dc:language><rdf:Bag><rdf:li>[^<]*</rdf:li></rdf:Bag></dc:language>""")
        if (existing.removePrefix(head).removeSuffix(tail).replace(known, "").isNotEmpty()) return null
    }
    fun xml(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    fun alt(tag: String, value: String) = if (value.isBlank()) "" else
        "<dc:$tag><rdf:Alt><rdf:li xml:lang=\"x-default\">${xml(value)}</rdf:li></rdf:Alt></dc:$tag>"
    val author = if (values[1].isBlank()) "" else "<dc:creator><rdf:Seq><rdf:li>${xml(values[1])}</rdf:li></rdf:Seq></dc:creator>"
    val keywords = if (values[3].isBlank()) "" else "<pdf:Keywords>${xml(values[3])}</pdf:Keywords>"
    val language = values.getOrNull(4).orEmpty()
    if (!publishingLanguageAllowed(language)) return null
    val languageXml = if (language.isEmpty()) "" else "<dc:language><rdf:Bag><rdf:li>${xml(language)}</rdf:li></rdf:Bag></dc:language>"
    return head + alt("title", values[0]) + author + alt("description", values[2]) + keywords + languageXml + tail
}

internal fun StampOptions.needsImage(): Boolean = action == StampAction.Image ||
    action == StampAction.Content && edits.any(ContentEdit::usesImage)

internal fun ContentEdit.usesImage(): Boolean = operation == ContentOperation.Image ||
    operation == ContentOperation.SimpleBlock && values.getOrNull(4) == "replace"

// Only match a complete, isolated graphics-state block. No partial token replacement.
internal data class SimpleContentBlock(
    val resource: String, val x: Float, val y: Float, val fontSize: Float?,
    val text: String?, val width: Float = 0f, val height: Float = 0f, val blue: Boolean = false,
)

private const val NUMBER_TOKEN = "(-?(?:[0-9]{1,6}(?:\\.[0-9]{1,6})?|\\.[0-9]{1,6}))"
private val simpleText = Regex("""\s*q\s+(?:(?:0\.15\s+0\.32\s+0\.77|0\.000\s+0\.000\s+0\.000)\s+rg\s+)?BT\s+/([A-Za-z0-9_-]{1,64})\s+$NUMBER_TOKEN\s+Tf\s+$NUMBER_TOKEN\s+$NUMBER_TOKEN\s+Td\s+\(([A-Za-z0-9 .,!?_-]{1,120})\)\s+Tj\s+ET\s+Q\s*""")
private val simpleImage = Regex("""\s*q\s+$NUMBER_TOKEN\s+0\s+0\s+$NUMBER_TOKEN\s+$NUMBER_TOKEN\s+$NUMBER_TOKEN\s+cm\s+/([A-Za-z0-9_-]{1,64})\s+Do\s+Q\s*""")
internal val simpleFonts = setOf("Helvetica", "Helvetica-Bold", "Helvetica-Oblique", "Helvetica-BoldOblique",
    "Times-Roman", "Times-Bold", "Times-Italic", "Times-BoldItalic", "Courier", "Courier-Bold", "Courier-Oblique", "Courier-BoldOblique")

internal fun simpleContentBlock(stream: String): SimpleContentBlock? {
    if (stream.length !in 1..2048) return null
    val text = simpleText.matchEntire(stream)
    if (text != null) {
        val (font, size, x, y, value) = text.destructured
        if (size.toFloat() !in 8f..144f) return null
        return SimpleContentBlock(font, x.toFloat(), y.toFloat(), size.toFloat(), value, blue = stream.trimStart().startsWith("q 0.15"))
    }
    val image = simpleImage.matchEntire(stream) ?: return null
    val (w, h, x, y, resource) = image.destructured
    if (w.toFloat() !in 1f..14400f || h.toFloat() !in 1f..14400f) return null
    return SimpleContentBlock(resource, x.toFloat(), y.toFloat(), null, null, w.toFloat(), h.toFloat())
}

internal fun simpleReplacementText(value: String) = value.length in 1..120 &&
    value.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it in " .,!?_-" }

internal fun simpleContentCommands(block: SimpleContentBlock, edit: ContentEdit, page: WatermarkPage): String? {
    // These are user-space points. Orthogonal page display transforms stay with the original page.
    val x = block.x + edit.values[0].toFloat()
    val y = block.y + edit.values[1].toFloat()
    if (x < page.left || y < page.bottom || x >= page.left + page.width || y >= page.bottom + page.height) return null
    val font = block.fontSize
    if (font == null) {
        if (edit.values[2].isNotEmpty() || edit.values[3] != "keep" ||
            x + block.width > page.left + page.width || y + block.height > page.bottom + page.height) return null
        return "q ${pdfDecimal(block.width)} 0 0 ${pdfDecimal(block.height)} ${pdfDecimal(x)} ${pdfDecimal(y)} cm /${block.resource} Do Q\n"
    }
    val text = edit.values[2].ifEmpty { requireNotNull(block.text) }
    // A conservative one-em width per ASCII character bounds all allowed glyphs in the supported base fonts.
    if (x + text.length * font > page.left + page.width || y - font / 3 < page.bottom || y + font > page.bottom + page.height) return null
    val blue = if (edit.values[3] == "blue" || edit.values[3] == "keep" && block.blue) "0.15 0.32 0.77 rg " else
        if (edit.values[3] == "black") "0.000 0.000 0.000 rg " else ""
    return "q ${blue}BT /${block.resource} ${pdfDecimal(font)} Tf ${pdfDecimal(x)} ${pdfDecimal(y)} Td ($text) Tj ET Q\n"
}
