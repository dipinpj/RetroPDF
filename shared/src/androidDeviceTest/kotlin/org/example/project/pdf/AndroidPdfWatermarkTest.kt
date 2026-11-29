package org.example.project.pdf

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidPdfWatermarkTest {
    @Test
    fun retainsTextAndPlacesVectorMarkOnRotatedCropOnly() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val splitter = AndroidPdfSplitter(context, ValidateSplitSelection(maxOutputs = 30))
        val source = File.createTempFile("watermark-fixture-", ".pdf", context.cacheDir)
        try {
            PDDocument().use { document ->
                val first = PDPage(PDRectangle(320f, 420f)).apply {
                    cropBox = PDRectangle(40f, 20f, 200f, 300f)
                    rotation = 90
                }
                val second = PDPage(PDRectangle(420f, 220f))
                for ((index, page) in listOf(first, second).withIndex()) {
                    document.addPage(page)
                    PDPageContentStream(document, page).use { stream ->
                        stream.beginText()
                        stream.setFont(PDType1Font.HELVETICA, 10f)
                        stream.newLineAtOffset(140f, 135f)
                        stream.showText("Original ${index + 1}")
                        stream.endText()
                    }
                }
                document.save(source)
            }
            val original = source.readBytes()
            val originalStreams = PDDocument.load(source).use { pdf ->
                pdf.pages.map { page -> page.contentStreams.next().createInputStream().use { it.readBytes() } }
            }
            val style = WatermarkStyle("DRAFT (É)", WatermarkPosition.Top, "24", "65", "12")
            val result = splitter.split(source, SplitSelection.Watermark("1", style)) {}
            check(result is StagedPdfSplit.Ready) { "Expected watermarked PDF, got $result" }
            try {
                val output = result.files.single()
                assertEquals("watermarked.pdf", output.name)
                PDDocument.load(output).use { pdf ->
                    assertEquals(2, pdf.numberOfPages)
                    val first = PDFTextStripper().apply { startPage = 1; endPage = 1 }.getText(pdf)
                    val second = PDFTextStripper().apply { startPage = 2; endPage = 2 }.getText(pdf)
                    for (index in originalStreams.indices) {
                        assertTrue(pdf.getPage(index).contentStreams.asSequence().any { stream ->
                            stream.createInputStream().use { it.readBytes() }.contentEquals(originalStreams[index])
                        })
                    }
                    assertTrue("Extracted original and watermark: $first", first.filterNot(Char::isWhitespace).contains("Original1"))
                    assertTrue("Extracted original and watermark: $first", first.filterNot(Char::isWhitespace).contains("DRAFT(É)"))
                    assertTrue(second.contains("Original 2"))
                    assertFalse(second.contains("DRAFT"))
                }
                PdfRenderer(ParcelFileDescriptor.open(output, ParcelFileDescriptor.MODE_READ_ONLY)).use { renderer ->
                    renderer.openPage(0).use { page ->
                        assertEquals(300 to 200, page.width to page.height)
                        val bitmap = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
                        try {
                            bitmap.eraseColor(android.graphics.Color.WHITE)
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            val visible = (10..52).any { y ->
                                (90..210).any { x ->
                                    val shade = android.graphics.Color.red(bitmap.getPixel(x, y))
                                    shade in 120..230
                                }
                            }
                            assertTrue("Watermark visible near the top of the rotated crop", visible)
                        } finally {
                            bitmap.recycle()
                        }
                    }
                }
                assertArrayEquals(original, source.readBytes())
            } finally {
                result.directory.deleteRecursively()
            }
            val tooLarge = splitter.split(source, SplitSelection.Watermark("1", style.copy(size = "144"))) {}
            assertEquals(StagedPdfSplit.Invalid(SplitValidation.Invalid(SplitValidation.Issue.WatermarkFit)), tooLarge)
        } finally {
            source.delete()
        }
    }
}
