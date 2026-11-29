package org.example.project.pdf

import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSString
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageXYZDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class AndroidPdfContentEditorTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val engine = AndroidPdfSplitter(context, ValidateSplitSelection(30))
    private fun key(name: String) = COSName.getPDFName(name)

    @Test
    fun editsNestedStructureWithoutLosingDestinations() = fixture { source ->
        val original = source.readBytes()
        val before = engine.inspectContent(source) {}
        assertEquals(listOf("Same", "Nested", "Same"), before.bookmarks.map(ContentItem::label))
        assertEquals("#2", before.links.single().value)
        assertEquals("on", before.layers.single().value)
        staged(source, listOf(
            ContentEdit(ContentOperation.LinkEdit, 1, 0, values = listOf("@Section1")),
            ContentEdit(ContentOperation.Link, 1, points = listOf(StampPoint(.2f, .2f), StampPoint(.5f, .3f)), values = listOf("#2")),
            ContentEdit(ContentOperation.BookmarkRename, id = 2, values = listOf("Second")),
            ContentEdit(ContentOperation.BookmarkMove, id = 2, values = listOf("up")),
            ContentEdit(ContentOperation.Metadata, values = listOf("Café & notes", "മലയാളം", "", "")),
            ContentEdit(ContentOperation.Layer, id = 0, values = listOf("off"))
        )) { result ->
            val info = engine.inspectContent(result) {}
            assertEquals(listOf("@Section1", "#2"), info.links.map(ContentItem::value))
            assertEquals(listOf("Second", "Same", "Nested"), info.bookmarks.map(ContentItem::label))
            assertEquals(listOf(0, 0, 1), info.bookmarks.map(ContentItem::depth))
            assertEquals("off", info.layers.single().value)
            assertEquals(listOf("Café & notes", "മലയാളം", "", ""), info.metadata)
            assertTrue(info.xmp)
            PDDocument.load(result).use { pdf ->
                val second = pdf.documentCatalog.documentOutline.firstChild
                assertEquals(1, (second.destination as PDPageXYZDestination).retrievePageNumber())
                assertEquals(90, pdf.getPage(0).rotation)
                assertTrue(pdf.documentCatalog.metadata.createInputStream().bufferedReader().use { it.readText() }.contains("Café &amp; notes"))
            }
            staged(result, listOf(ContentEdit(ContentOperation.Metadata, values = List(4) { "" }))) {
                assertEquals(List(4) { "" }, engine.inspectContent(it) {}.metadata)
            }
        }
        assertArrayEquals(original, source.readBytes())
    }

    @Test
    fun editsSafeSimpleBlockAndPlacesNewTextOnlyOnSelectedPage() = fixture { source ->
        assertEquals(listOf(2), engine.inspectContent(source) {}.blocks.map(ContentItem::page))
        staged(source, listOf(
            ContentEdit(ContentOperation.SimpleBlock, 2, 0, values = listOf("5", "0", "Replacement", "blue", "keep")),
            ContentEdit(ContentOperation.Text, 1, points = listOf(StampPoint(.15f, .2f), StampPoint(.7f, .4f)), values = listOf("Added text"))
        )) { result ->
            PDDocument.load(result).use { pdf ->
                val text = PDFTextStripper().getText(pdf)
                assertTrue(text, text.contains("Added text"))
                assertTrue(text, text.contains("Replacement"))
                assertFalse(text.contains("Original"))
                assertTrue(pdf.getPage(1).contents.bufferedReader().use { it.readText() }.contains("0.15 0.32 0.77 rg"))
            }
        }
        val unsafe = engine.stamps(source, SplitSelection.Stamp(StampOptions(StampAction.Content, edits = listOf(
            ContentEdit(ContentOperation.LinkEdit, 1, 0, values = listOf("javascript:alert(1)"))
        ))), null) {}
        assertTrue(unsafe is StagedPdfSplit.Invalid)
    }

    private fun staged(input: File, edits: List<ContentEdit>, inspect: (File) -> Unit) {
        val result = engine.stamps(input, SplitSelection.Stamp(StampOptions(StampAction.Content, edits = edits)), null) {}
        assertTrue("Output should stage: $result", result is StagedPdfSplit.Ready)
        result as StagedPdfSplit.Ready
        try { inspect(result.files.single()) } finally { result.directory.deleteRecursively() }
    }

    private fun fixture(test: (File) -> Unit) {
        val file = File.createTempFile("editor-fixture-", ".pdf", context.cacheDir)
        try {
            PDDocument().use { pdf ->
                val first = PDPage(PDRectangle(300f, 400f)).apply { rotation = 90; cropBox = PDRectangle(20f, 30f, 250f, 350f) }
                val last = PDPage(PDRectangle(300f, 400f))
                pdf.addPage(first); pdf.addPage(last)
                val font = COSDictionary().apply { setName(key("Type"), "Font"); setName(key("Subtype"), "Type1"); setName(key("BaseFont"), "Helvetica") }
                last.cosObject.setItem(key("Resources"), COSDictionary().apply {
                    setItem(key("Font"), COSDictionary().apply { setItem(key("F1"), font) })
                })
                last.cosObject.setItem(key("Contents"), pdf.document.createCOSStream().apply {
                    createOutputStream().use { it.write("q BT /F1 14 Tf 20 80 Td (Original) Tj ET Q".encodeToByteArray()) }
                })
                first.annotations = listOf(PDAnnotationLink().apply {
                    rectangle = PDRectangle(20f, 40f, 50f, 25f)
                    destination = PDPageFitDestination().apply { page = last }
                })
                val catalog = pdf.documentCatalog
                val outline = PDDocumentOutline()
                fun entry(title: String, target: PDPage) = PDOutlineItem().apply { this.title = title; setDestination(target) }
                val a = entry("Same", first)
                a.addLast(entry("Nested", last))
                outline.addLast(a)
                outline.addLast(entry("Same", last))
                catalog.documentOutline = outline
                val destination = PDPageFitDestination().apply { page = last }
                catalog.cosObject.setItem(key("Names"), COSDictionary().apply {
                    setItem(key("Dests"), COSDictionary().apply {
                        setItem(key("Names"), COSArray().apply { add(COSString("Section1")); add(destination.cosObject) })
                    })
                })
                val layer = COSDictionary().apply { setName(key("Type"), "OCG"); setString(key("Name"), "Overlay") }
                catalog.cosObject.setItem(key("OCProperties"), COSDictionary().apply {
                    setItem(key("OCGs"), COSArray().apply { add(layer) })
                    setItem(key("D"), COSDictionary().apply { setName(key("BaseState"), "ON") })
                })
                pdf.save(file)
            }
            test(file)
        } finally { file.delete() }
    }
}
