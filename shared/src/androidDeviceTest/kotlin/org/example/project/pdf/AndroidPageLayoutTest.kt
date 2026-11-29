package org.example.project.pdf

import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidPageLayoutTest {
    @Test
    fun stageRotatedVectorResizeAndDetectedTrim() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val engine = AndroidPdfSplitter(context, ValidateSplitSelection(30))
        val source = File.createTempFile("layout-source-", ".pdf", context.cacheDir)
        try {
            PDDocument().use { document ->
                val page = PDPage(PDRectangle(400f, 600f))
                page.cropBox = PDRectangle(20f, 30f, 300f, 500f)
                page.rotation = 90
                document.addPage(page)
                PDPageContentStream(document, page).use { stream ->
                    stream.beginText()
                    stream.setFont(PDType1Font.HELVETICA, 20f)
                    stream.setTextMatrix(Matrix.getRotateInstance(Math.PI / 2, 150f, 150f))
                    stream.showText("Searchable text")
                    stream.endText()
                }
                document.save(source)
            }
            val before = source.readBytes()
            val resized = engine.split(source, SplitSelection.Layout(LayoutOptions(LayoutAction.Resize, paper = 3))) {}
                as StagedPdfSplit.Ready
            try {
                PDDocument.load(resized.files.single()).use { document ->
                    val box = document.getPage(0).mediaBox
                    assertEquals(792f, box.width)
                    assertEquals(612f, box.height)
                    val text = PDFTextStripper().getText(document)
                    assertTrue("Unexpected extracted text: $text", text.contains("Searchable text"))
                }
            } finally {
                resized.directory.deleteRecursively()
            }

            val trimmed = engine.split(source, SplitSelection.Layout(LayoutOptions(LayoutAction.Trim, amount = "3"))) {}
                as StagedPdfSplit.Ready
            try {
                PDDocument.load(trimmed.files.single()).use { document ->
                    val page = document.getPage(0)
                    assertEquals(90, page.rotation)
                    assertTrue("Unexpected trim box: ${page.cropBox}", page.cropBox.width < 300f && page.cropBox.height < 500f)
                    val text = PDFTextStripper().getText(document)
                    assertTrue("Unexpected extracted text: $text", text.contains("Searchable text"))
                }
                assertArrayEquals(before, source.readBytes())
            } finally {
                trimmed.directory.deleteRecursively()
            }
        } finally {
            source.delete()
        }
    }
}
