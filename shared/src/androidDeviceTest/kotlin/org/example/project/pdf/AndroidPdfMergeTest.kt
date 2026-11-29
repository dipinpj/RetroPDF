package org.example.project.pdf

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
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
class AndroidPdfMergeTest {
    @Test
    fun orderedMergeKeepsTextDimensionsAndRepeatedSources() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        PDFBoxResourceLoader.init(context)
        val directory = kotlin.io.path.createTempDirectory(context.cacheDir.toPath(), "merge-test-").toFile()
        try {
            val first = File(directory, "a.pdf")
            val second = File(directory, "b.pdf")
            writePdf(first, "Document A", 200f)
            writePdf(second, "Document B", 300f)
            val originals = listOf(first.readBytes(), second.readBytes())
            val output = File(directory, "result.pdf")
            mergeAndroidPdfFiles(listOf(second, first, second), output, directory) {}
            PDDocument.load(output).use { merged ->
                assertEquals(listOf(300f, 200f, 300f), merged.pages.map { it.mediaBox.width })
                assertEquals(
                    listOf("Document B", "Document A", "Document B"),
                    PDFTextStripper().getText(merged).lineSequence().filter { it.isNotBlank() }.toList(),
                )
            }
            assertArrayEquals(originals[0], first.readBytes())
            assertArrayEquals(originals[1], second.readBytes())
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun writePdf(file: File, label: String, width: Float) {
        PDDocument().use { document ->
            val page = PDPage(PDRectangle(width, 200f))
            document.addPage(page)
            PDPageContentStream(document, page).use { stream ->
                stream.beginText()
                stream.setFont(PDType1Font.HELVETICA, 16f)
                stream.newLineAtOffset(25f, 100f)
                stream.showText(label)
                stream.endText()
            }
            document.save(file)
        }
    }
}
