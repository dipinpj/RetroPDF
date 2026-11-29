package org.example.project.pdf

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidPdfSplitterTest {
    @Test
    fun selectedPageKeepsItsTextAndSourceIsUnchanged() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val splitter = AndroidPdfSplitter(context, ValidateSplitSelection(maxOutputs = 4))
        val source = File.createTempFile("split-fixture-", ".pdf", context.cacheDir)
        try {
            PDDocument().use { document ->
                for (label in listOf("Page One", "Page Two")) {
                    val page = PDPage()
                    document.addPage(page)
                    PDPageContentStream(document, page).use { content ->
                        content.beginText()
                        content.setFont(PDType1Font.HELVETICA, 16f)
                        content.newLineAtOffset(25f, 100f)
                        content.showText(label)
                        content.endText()
                    }
                }
                document.save(source)
            }
            val original = source.readBytes()
            val result = splitter.split(source, SplitSelection.Rows(listOf("2"))) {}
            check(result is StagedPdfSplit.Ready) { "Expected staged files, got $result" }
            try {
                PDDocument.load(result.files.single()).use { output ->
                    assertEquals(1, output.numberOfPages)
                    assertEquals("Page Two", PDFTextStripper().getText(output).trim())
                }
                assertArrayEquals(original, source.readBytes())
            } finally {
                result.directory.deleteRecursively()
            }
        } finally {
            source.delete()
        }
    }

    @Test
    fun extractWritesOnePdfInTypedPageOrder() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val splitter = AndroidPdfSplitter(context, ValidateSplitSelection(maxOutputs = 30))
        val source = File.createTempFile("extract-fixture-", ".pdf", context.cacheDir)
        try {
            PDDocument().use { document ->
                for (number in 1..10) {
                    val page = PDPage()
                    document.addPage(page)
                    PDPageContentStream(document, page).use { content ->
                        content.beginText()
                        content.setFont(PDType1Font.HELVETICA, 16f)
                        content.newLineAtOffset(25f, 100f)
                        content.showText("Page $number")
                        content.endText()
                    }
                }
                document.save(source)
            }
            val original = source.readBytes()
            val result = splitter.split(source, SplitSelection.Extract("5,1–3")) {}
            check(result is StagedPdfSplit.Ready) { "Expected extracted PDF, got $result" }
            try {
                val file = result.files.single()
                assertEquals("extracted-pages.pdf", file.name)
                PDDocument.load(file).use { output ->
                    assertEquals(4, output.numberOfPages)
                    assertEquals(
                        listOf("Page 5", "Page 1", "Page 2", "Page 3"),
                        PDFTextStripper().getText(output).lineSequence().filter { it.isNotBlank() }.toList(),
                    )
                }
                assertArrayEquals(original, source.readBytes())
            } finally {
                result.directory.deleteRecursively()
            }
        } finally {
            source.delete()
        }
    }
}
