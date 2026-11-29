package org.example.project.pdf

import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidPdfRotateTest {
    @Test
    fun rotatesInheritedOrientationAndKeepsUnselectedLandscapePage() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val splitter = AndroidPdfSplitter(context, ValidateSplitSelection(maxOutputs = 30))
        val source = File.createTempFile("rotate-fixture-", ".pdf", context.cacheDir)
        try {
            PDDocument().use { document ->
                document.documentCatalog.pages.cosObject.setInt(COSName.ROTATE, 90)
                val first = PDPage(PDRectangle(200f, 300f))
                val second = PDPage(PDRectangle(400f, 200f)).apply { rotation = 0 }
                for ((index, page) in listOf(first, second).withIndex()) {
                    document.addPage(page)
                    PDPageContentStream(document, page).use { stream ->
                        stream.beginText()
                        stream.setFont(PDType1Font.HELVETICA, 16f)
                        stream.newLineAtOffset(25f, 100f)
                        stream.showText("Page ${index + 1}")
                        stream.endText()
                    }
                }
                document.save(source)
            }
            val original = source.readBytes()
            assertEquals(listOf(90, 0), splitter.inspect(source, rotations = true)?.rotations)
            val result = splitter.split(source, SplitSelection.Rotate("1", 90)) {}
            check(result is StagedPdfSplit.Ready) { "Expected rotated PDF, got $result" }
            try {
                val output = result.files.single()
                assertEquals("rotated.pdf", output.name)
                PDDocument.load(output).use { document ->
                    assertEquals(listOf(180, 0), document.pages.map { it.rotation })
                    assertEquals(
                        listOf("Page 1", "Page 2"),
                        PDFTextStripper().getText(document).lineSequence().filter { it.isNotBlank() }.toList(),
                    )
                }
                val descriptor = ParcelFileDescriptor.open(output, ParcelFileDescriptor.MODE_READ_ONLY)
                PdfRenderer(descriptor).use { renderer ->
                    renderer.openPage(0).use { assertEquals(200 to 300, it.width to it.height) }
                    renderer.openPage(1).use { assertEquals(400 to 200, it.width to it.height) }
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
