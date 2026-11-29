package org.example.project.pdf

import android.content.res.AssetManager
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSFloat
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSObject
import com.tom_roush.pdfbox.cos.COSString
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDMetadata
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDNamedDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDDestination
import com.tom_roush.pdfbox.util.Matrix
import java.io.IOException
import java.util.IdentityHashMap
import kotlin.math.PI

private fun key(value: String) = COSName.getPDFName(value)
private fun COSBase?.dictionary(): COSDictionary? =
    (if (this is COSObject) this.`object` else this) as? COSDictionary
private fun COSDictionary.dict(name: String) = getDictionaryObject(key(name)) as? COSDictionary
private fun COSDictionary.array(name: String) = getDictionaryObject(key(name)) as? COSArray
private fun COSDictionary.name(name: String) = getNameAsString(key(name))
private fun unsupported(): Nothing = throw WatermarkFailure(SplitValidation.Issue.UnsupportedContentEdit)

private data class Bookmark(val node: COSDictionary, val parent: COSDictionary, val depth: Int)

private fun siblingRefs(parent: COSDictionary): List<COSBase> {
    val refs = mutableListOf<COSBase>()
    val unique = IdentityHashMap<COSDictionary, Boolean>()
    var ref = parent.getItem(key("First"))
    while (ref != null) {
        val node = ref.dictionary() ?: unsupported()
        if (unique.put(node, true) != null || refs.size >= 500) unsupported()
        refs.add(ref)
        ref = node.getItem(key("Next"))
    }
    return refs
}

private fun lookupBookmarks(document: PDDocument, check: () -> Unit): List<Bookmark> {
    val root = document.documentCatalog.cosObject.dict("Outlines") ?: return emptyList()
    val seen = IdentityHashMap<COSDictionary, Boolean>()
    val entries = mutableListOf<Bookmark>()
    fun visit(parent: COSDictionary, depth: Int) {
        if (depth > 24) unsupported()
        for (ref in siblingRefs(parent)) {
            check()
            val node = ref.dictionary() ?: unsupported()
            if (seen.put(node, true) != null || entries.size >= 500) unsupported()
            entries.add(Bookmark(node, parent, depth))
            if (node.containsKey(key("First"))) visit(node, depth + 1)
        }
    }
    visit(root, 0)
    return entries
}

private fun moveBookmark(bookmark: Bookmark, up: Boolean) {
    val refs = siblingRefs(bookmark.parent).toMutableList()
    val index = refs.indexOfFirst { it.dictionary() === bookmark.node }
    if (index < 0) unsupported()
    val other = index + if (up) -1 else 1
    if (other !in refs.indices) return
    refs[index] = refs[other].also { refs[other] = refs[index] }
    bookmark.parent.setItem(key("First"), refs.first())
    bookmark.parent.setItem(key("Last"), refs.last())
    refs.forEachIndexed { i, ref ->
        val node = ref.dictionary() ?: unsupported()
        fun update(name: String, index: Int) {
            val adjacent = refs.getOrNull(index)
            if (adjacent == null) node.removeItem(key(name)) else node.setItem(key(name), adjacent)
        }
        update("Prev", i - 1)
        update("Next", i + 1)
    }
}

private fun supportedLink(node: COSDictionary): Boolean {
    if (node.name("Subtype") != "Link" || node.containsKey(key("AA"))) return false
    if (!node.containsKey(key("A"))) return node.containsKey(key("Dest"))
    val action = node.dict("A") ?: return false
    return action.name("S") in listOf("URI", "GoTo") && !action.containsKey(key("Next"))
}

private fun linkTarget(document: PDDocument, node: COSDictionary): String {
    val action = node.dict("A")
    val uri = action?.getString(key("URI")).orEmpty()
    if (uri.isNotBlank()) return uri.takeIf { contentDestination(it, document.numberOfPages) }.orEmpty()
    return try {
        when (val dest = PDDestination.create(action?.getDictionaryObject(key("D")) ?: node.getDictionaryObject(key("Dest")))) {
            is PDPageDestination -> (dest.retrievePageNumber() + 1).takeIf { it in 1..document.numberOfPages }?.let { "#$it" }.orEmpty()
            is PDNamedDestination -> "@${dest.namedDestination}".takeIf { contentDestination(it, document.numberOfPages) }.orEmpty()
            else -> ""
        }
    } catch (_: IOException) { "" }
}

private fun layerGroups(document: PDDocument): Pair<COSDictionary, COSArray>? {
    val properties = document.documentCatalog.cosObject.dict("OCProperties") ?: return null
    val settings = properties.dict("D") ?: return null
    val groups = properties.array("OCGs") ?: return null
    if (groups.size() > 500) unsupported()
    return settings to groups
}

private fun containsGroup(array: COSArray?, node: COSDictionary): Boolean =
    array != null && (0 until array.size()).any { array.getObject(it) === node }

internal fun inspectAndroidContent(document: PDDocument, check: () -> Unit): ContentInventory {
    val links = mutableListOf<ContentItem>()
    document.pages.forEachIndexed { index, page ->
        check()
        if (links.size >= 500) return@forEachIndexed
        val array = page.cosObject.array("Annots") ?: return@forEachIndexed
        for (slot in 0 until array.size()) {
            val node = array.getObject(slot) as? COSDictionary ?: continue
            if (!supportedLink(node)) continue
            links += ContentItem(slot, "Page ${index + 1} · Link ${slot + 1}", index + 1, value = linkTarget(document, node))
            if (links.size >= 500) break
        }
    }
    val bookmarks = try {
        lookupBookmarks(document, check).mapIndexed { index, bookmark ->
            ContentItem(index, bookmark.node.getString(key("Title")).orEmpty().take(160).ifBlank { "Untitled bookmark" }, depth = bookmark.depth)
        }
    } catch (_: WatermarkFailure) { emptyList() }
    val layers = try {
        layerGroups(document)?.let { (settings, groups) ->
            if (settings.containsKey(key("AS"))) return@let emptyList()
            (0 until groups.size()).mapNotNull { index ->
                val item = groups.getObject(index) as? COSDictionary ?: return@mapNotNull null
                if (item.name("Type") != "OCG" || containsGroup(settings.array("Locked"), item) ||
                    settings.array("RBGroups")?.let { radio ->
                        (0 until radio.size()).any { containsGroup(radio.getObject(it) as? COSArray, item) }
                    } == true) return@mapNotNull null
                val state = when {
                    containsGroup(settings.array("ON"), item) -> "on"
                    containsGroup(settings.array("OFF"), item) -> "off"
                    settings.name("BaseState") == "OFF" -> "off"
                    settings.name("BaseState") == "Unchanged" -> ""
                    else -> "on"
                }
                ContentItem(index, item.getString(key("Name")).orEmpty().take(160).ifBlank { "Layer ${index + 1}" }, value = state)
            }
        }.orEmpty()
    } catch (_: WatermarkFailure) { emptyList() }
    val info = document.document.trailer.dict("Info")
    return ContentInventory(links, bookmarks, layers,
        listOf("Title", "Author", "Subject", "Keywords").map { info?.getString(key(it)).orEmpty().take(500) } + document.documentCatalog.language.orEmpty().take(63),
        document.documentCatalog.metadata != null, inspectSimpleBlocks(document, check))
}

internal fun applyAndroidContent(document: PDDocument, assets: AssetManager, edits: List<ContentEdit>,
                                 image: ByteArray?, check: () -> Unit) {
    val bookmarks = if (edits.any { it.operation in listOf(ContentOperation.BookmarkRename, ContentOperation.BookmarkMove) })
        lookupBookmarks(document, check) else emptyList()
    val permittedLayers = if (edits.any { it.operation == ContentOperation.Layer })
        inspectAndroidContent(document, check).layers.map(ContentItem::id).toSet() else emptySet()
    val font = if (edits.any { it.operation == ContentOperation.Text })
        assets.open("pdf-engine/NotoSans-Regular.ttf").use { PDType0Font.load(document, it) } else null
    val asset = if (edits.any(ContentEdit::usesImage))
        embedStampImage(document, image ?: throw IOException("Missing image")) else null
    val shared = if (edits.any { it.operation == ContentOperation.SimpleBlock }) sharedContentStreams(document, check) else emptySet()
    for (edit in edits.sortedBy { it.operation != ContentOperation.SimpleBlock }) {
        check()
        val value = edit.values.firstOrNull().orEmpty()
        when (edit.operation) {
            ContentOperation.SimpleBlock -> applySimpleBlock(document, edit, shared, asset)
            ContentOperation.BookmarkRename -> (bookmarks.getOrNull(edit.id) ?: unsupported()).node.setString(key("Title"), value)
            ContentOperation.BookmarkMove -> moveBookmark(bookmarks.getOrNull(edit.id) ?: unsupported(), value == "up")
            ContentOperation.Metadata -> {
                val catalog = document.documentCatalog
                val current = catalog.metadata?.createInputStream()?.use {
                    val buffer = ByteArray(128 * 1024 + 1)
                    var length = 0
                    while (length < buffer.size) {
                        val read = it.read(buffer, length, buffer.size - length)
                        if (read <= 0) break
                        length += read
                    }
                    if (length == buffer.size) unsupported()
                    buffer.decodeToString(0, length)
                }
                val values = if (edit.values.size == 4) edit.values + catalog.language.orEmpty() else edit.values
                val xmp = contentXmp(current, values) ?: unsupported()
                values[4].let { language ->
                    if (language.isEmpty()) catalog.cosObject.removeItem(key("Lang")) else catalog.language = language
                }
                if (values[0].isNotBlank()) {
                    val preferences = catalog.viewerPreferences ?: com.tom_roush.pdfbox.pdmodel.interactive.viewerpreferences.PDViewerPreferences(
                        com.tom_roush.pdfbox.cos.COSDictionary()).also { catalog.viewerPreferences = it }
                    preferences.cosObject.setBoolean(key("DisplayDocTitle"), true)
                }
                val info = document.documentInformation.cosObject
                listOf("Title", "Author", "Subject", "Keywords").zip(edit.values).forEach { (field, text) ->
                    if (text.isBlank()) info.removeItem(key(field)) else info.setString(key(field), text)
                }
                catalog.metadata = PDMetadata(document).apply { importXMPMetadata(xmp.encodeToByteArray()) }
            }
            ContentOperation.Layer -> {
                if (edit.id !in permittedLayers) unsupported()
                val (settings, groups) = layerGroups(document) ?: unsupported()
                val ref = groups.get(edit.id)
                val target = groups.getObject(edit.id)
                listOf("ON", "OFF").forEach { name ->
                    val previous = settings.array(name)
                    val status = COSArray()
                    if (previous != null) for (index in 0 until previous.size()) {
                        if (previous.getObject(index) !== target) status.add(previous.get(index))
                    }
                    if ((name == "ON") == (value == "on")) status.add(ref)
                    settings.setItem(key(name), status)
                }
            }
            ContentOperation.Link, ContentOperation.LinkEdit -> {
                val page = document.getPage(edit.page - 1)
                val old = page.cosObject.array("Annots")
                val node = if (edit.operation == ContentOperation.LinkEdit) {
                    if (old == null || edit.id !in 0 until old.size()) unsupported()
                    (old.getObject(edit.id) as? COSDictionary)?.takeIf(::supportedLink) ?: unsupported()
                } else COSDictionary().apply {
                    setName(key("Type"), "Annot"); setName(key("Subtype"), "Link")
                    setItem(key("P"), page.cosObject)
                    setItem(key("Rect"), COSArray().apply { contentRect(stampPage(page), edit.points).forEach { add(COSFloat(it)) } })
                    setItem(key("Border"), COSArray().apply { repeat(3) { add(COSFloat(0f)) } })
                }
                node.removeItem(key("A"))
                node.removeItem(key("Dest"))
                if (value.startsWith("#")) node.setItem(key("Dest"), COSArray().apply {
                    add(document.getPage(value.drop(1).toInt() - 1).cosObject)
                    add(key("Fit"))
                }) else if (value.startsWith("@")) {
                    val name = value.drop(1)
                    val resolved = document.documentCatalog.findNamedDestinationPage(PDNamedDestination(name))
                    if (resolved == null || resolved.retrievePageNumber() !in 0 until document.numberOfPages) unsupported()
                    node.setItem(key("Dest"), COSString(name))
                } else node.setItem(key("A"), COSDictionary().apply {
                    setName(key("S"), "URI")
                    setItem(key("URI"), COSString(value))
                })
                if (edit.operation == ContentOperation.Link) page.cosObject.setItem(key("Annots"), COSArray().apply {
                    if (old != null) addAll(old)
                    add(node)
                })
            }
            ContentOperation.Text, ContentOperation.Image -> {
                val page = document.getPage(edit.page - 1)
                val geometry = stampPage(page)
                val (a, b) = edit.points
                val width = kotlin.math.abs(a.x - b.x) * geometry.displayedWidth
                val height = kotlin.math.abs(a.y - b.y) * geometry.displayedHeight
                val x = minOf(a.x, b.x) * geometry.displayedWidth
                val y = (1 - maxOf(a.y, b.y)) * geometry.displayedHeight
                val offset = geometry.userPoint(WatermarkPoint(x, y))
                PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, true, true).use { stream ->
                    stream.saveGraphicsState()
                    stream.transform(Matrix.getRotateInstance(geometry.rotation * PI / 180, offset.x, offset.y))
                    if (edit.operation == ContentOperation.Text) {
                        val textFont = requireNotNull(font)
                        val size = edit.size.toFloat()
                        val measure = try { textFont.getStringWidth(value) * size / 1000f }
                            catch (_: IllegalArgumentException) { throw WatermarkFailure(SplitValidation.Issue.WatermarkGlyph) }
                        val ascent = textFont.fontDescriptor.ascent * size / 1000f
                        val descent = textFont.fontDescriptor.descent * size / 1000f
                        if (measure > width || ascent - descent > height) throw WatermarkFailure(SplitValidation.Issue.WatermarkFit)
                        val color = stampColors[edit.color]
                        stream.setNonStrokingColor(color[0], color[1], color[2])
                        stream.beginText()
                        stream.setFont(textFont, size)
                        stream.newLineAtOffset(0f, height - ascent)
                        stream.showText(value)
                        stream.endText()
                    } else {
                        val file = requireNotNull(asset)
                        val scale = minOf(width / file.width, height / file.height)
                        stream.drawImage(file, 0f, 0f, file.width * scale, file.height * scale)
                    }
                    stream.restoreGraphicsState()
                }
            }
        }
    }
}
