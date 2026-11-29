package org.example.project.pdf

import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import java.util.IdentityHashMap

private fun key(name: String) = COSName.getPDFName(name)

private fun contentStreams(page: PDPage): List<COSStream?> =
    when (val contents = page.cosObject.getDictionaryObject(COSName.CONTENTS)) {
        is COSStream -> listOf(contents)
        is COSArray -> (0 until contents.size()).map { contents.getObject(it) as? COSStream }
        else -> emptyList()
    }

internal fun sharedContentStreams(document: PDDocument, check: () -> Unit): Set<COSStream> {
    val seen = IdentityHashMap<COSStream, Boolean>()
    val shared = java.util.Collections.newSetFromMap(IdentityHashMap<COSStream, Boolean>())
    document.pages.forEach { page ->
        check()
        for (stream in contentStreams(page)) {
            if (stream != null && seen.put(stream, true) != null) shared.add(stream)
        }
    }
    return shared
}

private fun editableBlock(page: PDPage, shared: Set<COSStream>): SimpleContentBlock? {
    val stream = contentStreams(page).singleOrNull() ?: return null
    if (stream in shared || stream.keySet().any { it != COSName.LENGTH } || stream.length !in 1..2048) return null
    val block = stream.createRawInputStream().use { simpleContentBlock(it.readBytes().decodeToString()) } ?: return null
    val resources = page.resources?.cosObject ?: return null
    val name = key(block.resource)
    if (block.fontSize != null) {
        val table = resources.getDictionaryObject(COSName.FONT) as? COSDictionary ?: return null
        val font = table.getDictionaryObject(name) as? COSDictionary ?: return null
        if (font.getNameAsString(COSName.SUBTYPE) != "Type1" ||
            font.getNameAsString(COSName.BASE_FONT) !in simpleFonts ||
            listOf("FontDescriptor", "ToUnicode", "Widths").any { font.containsKey(key(it)) }) return null
        val encoding = font.getDictionaryObject(key("Encoding"))
        if (encoding != null && encoding !in listOf(key("StandardEncoding"), key("WinAnsiEncoding"))) return null
    } else {
        val table = resources.getDictionaryObject(COSName.XOBJECT) as? COSDictionary ?: return null
        val image = table.getDictionaryObject(name) as? COSStream ?: return null
        if (image.getNameAsString(COSName.SUBTYPE) != "Image") return null
    }
    return block
}

internal fun inspectSimpleBlocks(document: PDDocument, check: () -> Unit): List<ContentItem> {
    val shared = sharedContentStreams(document, check)
    return buildList {
        document.pages.forEachIndexed { index, page ->
            check()
            val block = editableBlock(page, shared) ?: return@forEachIndexed
            val name = block.text?.let { "Text · ${it.take(40)}" } ?: "Image · ${block.resource}"
            add(ContentItem(0, "Page ${index + 1} · $name", index + 1, value = if (block.text == null) "image" else "text"))
        }
    }
}

internal fun applySimpleBlock(document: PDDocument, edit: ContentEdit, shared: Set<COSStream>, image: PDImageXObject?) {
    val page = document.getPage(edit.page - 1)
    if (edit.id != 0) throw WatermarkFailure(SplitValidation.Issue.UnsupportedContentEdit)
    var block = editableBlock(page, shared) ?: throw WatermarkFailure(SplitValidation.Issue.UnsupportedContentEdit)
    if (edit.usesImage()) {
        if (image == null || block.fontSize != null) throw WatermarkFailure(SplitValidation.Issue.InvalidContentEdit)
        val pageResources = COSDictionary(page.resources.cosObject)
        val objects = pageResources.getDictionaryObject(COSName.XOBJECT) as COSDictionary
        pageResources.setItem(COSName.XOBJECT, COSDictionary(objects))
        val owned = PDResources(pageResources)
        val name = owned.add(image).name
        page.resources = owned
        val scale = minOf(block.width / image.width, block.height / image.height)
        block = block.copy(resource = name, width = image.width * scale, height = image.height * scale)
    }
    val commands = simpleContentCommands(block, edit, stampPage(page)) ?: throw WatermarkFailure(SplitValidation.Issue.InvalidContentEdit)
    val stream = document.document.createCOSStream()
    stream.createOutputStream().use { it.write(commands.encodeToByteArray()) }
    page.cosObject.setItem(COSName.CONTENTS, stream)
}
