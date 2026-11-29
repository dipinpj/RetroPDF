package org.example.project.pdf

import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSInteger
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import java.io.File

internal fun assembleAndroidPages(
    originals: List<PDDocument>,
    sequence: List<OrganizedPage>,
    output: PDDocument,
    target: File,
    check: () -> Unit,
) {
    val indexByDocument = originals.map { document ->
        document.pages.mapIndexed { index, page -> page.cosObject to index + 1 }.toMap()
    }
    val firstOutput = mutableMapOf<Pair<Int, Int>, PDPage>()
    val pages = sequence.map { entry ->
        check()
        val source = originals.getOrNull(entry.source)?.getPage(entry.page - 1)
        val page = if (source == null) {
            PDPage(if (entry.source == 2) PDRectangle.A4 else PDRectangle.LETTER).also(output::addPage)
        } else output.importPage(source).also {
            it.mediaBox = source.mediaBox
            it.cropBox = source.cropBox
            it.rotation = source.rotation
            it.resources = source.resources
        }
        if (source != null) firstOutput.putIfAbsent(entry.source to entry.page, page)
        source to page
    }
    pages.forEachIndexed { index, (source, page) ->
        check()
        if (source == null) return@forEachIndexed
        val entry = sequence[index]
        val annotations = source.cosObject.getDictionaryObject(COSName.ANNOTS) as? COSArray ?: return@forEachIndexed
        val updated = COSArray()
        for (position in 0 until annotations.size()) {
            val old = annotations.getObject(position) as? COSDictionary ?: continue
            if (old.getNameAsString(COSName.SUBTYPE) == "Widget") continue
            val copy = COSDictionary(old)
            copy.removeItem(COSName.P)
            if (old.getNameAsString(COSName.SUBTYPE) == "Link") {
                val action = old.getDictionaryObject(COSName.A) as? COSDictionary
                val direct = old.containsKey(COSName.DEST)
                if (direct || action?.getNameAsString(COSName.S) == "GoTo") {
                    val dest = (if (direct) old.getDictionaryObject(COSName.DEST)
                        else action?.getDictionaryObject(COSName.D)) as? COSArray ?: continue
                    if (dest.size() == 0) continue
                    val originalNumber = when (val ref = dest.getObject(0)) {
                        is COSDictionary -> indexByDocument[entry.source][ref]
                        is COSInteger -> ref.intValue() + 1
                        else -> null
                    } ?: continue
                    val targetPage = firstOutput[entry.source to originalNumber] ?: continue
                    val replacement = COSArray()
                    replacement.add(targetPage.cosObject)
                    for (i in 1 until dest.size()) replacement.add(dest.get(i))
                    if (direct) copy.setItem(COSName.DEST, replacement)
                    else copy.setItem(COSName.A, COSDictionary(action).apply { setItem(COSName.D, replacement) })
                }
            }
            updated.add(copy)
        }
        page.cosObject.setItem(COSName.ANNOTS, updated)
    }
    check()
    output.save(target)
}
