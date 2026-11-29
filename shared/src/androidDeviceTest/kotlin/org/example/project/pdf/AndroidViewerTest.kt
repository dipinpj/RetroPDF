package org.example.project.pdf

import android.net.Uri
import android.print.PageRange
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionURI
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlinx.coroutines.runBlocking

@RunWith(AndroidJUnit4::class)
class AndroidViewerTest {
    @Test fun findsAccentInsensitiveTextResolvesLinksAndPreparesPrintRanges() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        PDFBoxResourceLoader.init(context)
        val input = File.createTempFile("viewer-input-", ".pdf", context.cacheDir)
        val cached = File.createTempFile("viewer-copy-", ".pdf", context.cacheDir)
        val output = File.createTempFile("viewer-print-", ".pdf", context.cacheDir)
        try {
            PDDocument().use { doc ->
                val page1 = PDPage(PDRectangle(420f, 580f)).also(doc::addPage)
                val page2 = PDPage(PDRectangle(350f, 500f)).also(doc::addPage)
                val page3 = PDPage(PDRectangle(320f, 420f)).also(doc::addPage).apply { rotation = 90 }
                PDPageContentStream(doc, page2).use {
                    it.beginText()
                    it.setFont(PDType1Font.HELVETICA, 24f)
                    it.newLineAtOffset(35f, 465f)
                    it.showText("Café reading")
                    it.endText()
                }
                listOf("https://example.com", "javascript:alert(1)").forEach {
                    page1.annotations.add(PDAnnotationLink().apply {
                        rectangle = PDRectangle(20f, 500f, 130f, 30f)
                        action = PDActionURI().apply { uri = it }
                    })
                }
                doc.documentCatalog.documentOutline = PDDocumentOutline().apply {
                    addLast(PDOutlineItem().apply {
                        title = "Section"
                        setDestination(page1)
                        addLast(PDOutlineItem().apply { title = "Reading"; setDestination(page2) })
                    })
                }
                doc.save(input)
            }
            val source = openViewer(context, Uri.fromFile(input).toString(), cached)
            assertEquals(3, source.count)
            assertEquals(listOf(1, 2), source.bookmarks.map { it.target.page })
            assertEquals("https://example.com", viewerLinks(cached, 1).single().target.url)
            assertTrue(viewerLinks(cached, 1).single().box!!.height > 0)
            val query = searchViewer(source, "CAFE")
            assertTrue(query.hasText)
            assertEquals(2, query.matches.single().page)
            assertTrue(query.matches.single().boxes.size >= 4)
            assertTrue(viewerSelectableText(source, 2).contains("Café"))
            assertEquals(listOf(1), viewerSpread(1, 3, true, true))
            assertEquals(listOf(2, 3), viewerSpread(3, 3, true, true))
            val pages = viewerPrintIndices(3, arrayOf(PageRange(1, 2)))
            assertEquals(listOf(1, 2), pages)
            output.outputStream().use { writeViewerPrint(cached, 3, pages, it) {} }
            PDDocument.load(output).use { result ->
                assertEquals(2, result.numberOfPages)
                assertEquals(350f, result.getPage(0).mediaBox.width, .001f)
                assertEquals(90, result.getPage(1).rotation)
            }
        } finally { input.delete(); cached.delete(); output.delete() }
    }
}
