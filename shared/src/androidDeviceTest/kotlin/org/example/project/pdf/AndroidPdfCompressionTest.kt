package org.example.project.pdf

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.rendering.PDFRenderer
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.util.concurrent.CancellationException
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidPdfCompressionTest {
    @Test
    fun compressesScanAndKeepsSearchableText() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val splitter = AndroidPdfSplitter(context, ValidateSplitSelection(30))
        val input = File.createTempFile("compression-scan-", ".pdf", context.cacheDir)
        try {
            PDDocument().use { document ->
                val page = PDPage()
                document.addPage(page)
                document.addPage(PDPage())
                val random = Random(27)
                val pixels = IntArray(850 * 850) { index ->
                    val intensity = (if (index % 850 < 425) 180 else 40) + random.nextInt(50)
                    -0x1000000 or (intensity * 0x010101)
                }
                val bitmap = Bitmap.createBitmap(pixels, 850, 850, Bitmap.Config.ARGB_8888)
                bitmap.setHasAlpha(false)
                try {
                    PDPageContentStream(document, page).use { out ->
                        out.drawImage(LosslessFactory.createFromImage(document, bitmap), 0f, 0f, 400f, 400f)
                        out.beginText()
                        out.setFont(PDType1Font.HELVETICA, 16f)
                        out.newLineAtOffset(25f, 450f)
                        out.showText("Searchable scan caption")
                        out.endText()
                    }
                } finally {
                    bitmap.recycle()
                }
                document.save(input)
            }
            val original = input.readBytes()
            val high = splitter.split(input, SplitSelection.Compress(92)) {} as StagedPdfSplit.Ready
            try {
                val lower = splitter.split(input, SplitSelection.Compress(42)) {} as StagedPdfSplit.Ready
                try {
                    assertTrue(checkNotNull(lower.compression).candidate < checkNotNull(high.compression).candidate)
                    PDDocument.load(lower.files.single()).use { output ->
                        assertEquals(2, output.numberOfPages)
                        assertEquals("Searchable scan caption", PDFTextStripper().getText(output).trim())
                    }
                } finally {
                    lower.directory.deleteRecursively()
                }
            } finally {
                high.directory.deleteRecursively()
            }
            val result = splitter.split(input, SplitSelection.Compress(78)) {} as StagedPdfSplit.Ready
            try {
                val report = checkNotNull(result.compression)
                assertTrue(report.scanApplied)
                assertEquals(original.size.toLong(), report.original)
                assertTrue(report.candidate < report.original / 2)
                PDDocument.load(result.files.single()).use { output ->
                    assertEquals(2, output.numberOfPages)
                    assertEquals("Searchable scan caption", PDFTextStripper().getText(output).trim())
                    val rendered = PDFRenderer(output).renderImage(0)
                    assertTrue((rendered.getPixel(70, 600) and 255) > (rendered.getPixel(300, 600) and 255) + 75)
                    rendered.recycle()
                }
                assertArrayEquals(original, input.readBytes())
            } finally {
                result.directory.deleteRecursively()
            }
        } finally {
            input.delete()
        }
    }

    @Test
    fun losslessCompressionPreservesDecodedTextStream() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val splitter = AndroidPdfSplitter(context, ValidateSplitSelection(30))
        val input = File.createTempFile("compression-text-", ".pdf", context.cacheDir)
        try {
            PDDocument().use { document ->
                val page = PDPage()
                document.addPage(page)
                PDPageContentStream(document, page, PDPageContentStream.AppendMode.OVERWRITE, false).use { out ->
                    out.beginText()
                    out.setFont(PDType1Font.HELVETICA, 10f)
                    out.newLineAtOffset(20f, 700f)
                    repeat(200) { out.showText("Searchable text fixture ") }
                    out.endText()
                }
                document.save(input)
            }
            val result = splitter.split(input, SplitSelection.Compress(100)) {} as StagedPdfSplit.Ready
            try {
                PDDocument.load(input).use { original ->
                    PDDocument.load(result.files.single()).use { output ->
                        assertEquals(original.numberOfPages, output.numberOfPages)
                        val before = original.getPage(0).contents.use { it.readBytes() }
                        val after = output.getPage(0).contents.use { it.readBytes() }
                        assertArrayEquals(before, after)
                        val text = PDFTextStripper().getText(output)
                        assertTrue(text.contains("Searchable text fixture"))
                        assertEquals(PDFTextStripper().getText(original), text)
                    }
                }
            } finally {
                result.directory.deleteRecursively()
            }
        } finally {
            input.delete()
        }
    }

    @Test
    fun losslessCompressionCancelsCleanlyAndSkipsLargerExport() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val splitter = AndroidPdfSplitter(context, ValidateSplitSelection(30))
        val input = File.createTempFile("compression-clean-", ".pdf", context.cacheDir)
        val command = SplitSelection.Compress(100)
        try {
            PDDocument().use { document ->
                document.addPage(PDPage())
                document.save(input)
            }
            val baseline = input.readBytes()
            val compact = splitter.split(input, command) {} as StagedPdfSplit.NoSavings
            assertFalse(compact.report.smaller)
            input.appendText(" ".repeat(500))
            val original = input.readBytes()
            val directories = context.cacheDir.list()?.filter { it.startsWith("pdf-split-") }?.toSet()
            var checks = 0
            assertThrows(CancellationException::class.java) {
                splitter.split(input, command) {
                    if (++checks == 2) throw CancellationException()
                }
            }
            assertEquals(directories, context.cacheDir.list()?.filter { it.startsWith("pdf-split-") }?.toSet())
            val retry = splitter.split(input, command) {} as StagedPdfSplit.Ready
            try {
                assertTrue(checkNotNull(retry.compression).smaller)
                assertArrayEquals(original, input.readBytes())
                assertEquals(baseline.size.toLong(), retry.files.single().length())
            } finally {
                retry.directory.deleteRecursively()
            }
        } finally {
            input.delete()
        }
    }
}
