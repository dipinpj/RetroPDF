package org.example.project.pdf

import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class AndroidPageOrganizerTest {
    @Test
    fun orderedCopiesPreserveTextRotationAndInternalLinks() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val engine = AndroidPdfSplitter(context, ValidateSplitSelection(30))
        val original = File.createTempFile("organizer-primary-", ".pdf", context.cacheDir)
        val donor = File.createTempFile("organizer-donor-", ".pdf", context.cacheDir)
        try {
            PDDocument().use { doc ->
                val first = append(doc, "First page", 300f)
                val second = append(doc, "Second page", 400f)
                second.rotation = 90
                second.cropBox = PDRectangle(15f, 20f, 250f, 320f)
                first.annotations = listOf(PDAnnotationLink().apply {
                    rectangle = PDRectangle(0f, 0f, 35f, 35f)
                    destination = PDPageFitDestination().apply { page = second }
                })
                doc.save(original)
            }
            PDDocument().use { doc ->
                append(doc, "Donor page", 333f)
                doc.save(donor)
            }
            val before = original.readBytes()
            val sequence = listOf(0 to 2, 2 to 0, 1 to 1, 0 to 1, 0 to 2, 3 to 0)
                .mapIndexed { i, (source, page) -> OrganizedPage(i + 1, source, page) }
            val result = engine.organize(original, donor, SplitSelection.Organize(sequence, 1)) {} as StagedPdfSplit.Ready
            try {
                PDDocument.load(result.files.single()).use { doc ->
                    assertEquals(listOf(400, 595, 333, 300, 400, 612), doc.pages.map { it.mediaBox.width.toInt() })
                    assertEquals(90, doc.getPage(0).rotation)
                    assertEquals(250, doc.getPage(0).cropBox.width.toInt())
                    val link = doc.getPage(3).annotations.single() as PDAnnotationLink
                    assertEquals(0, (link.destination as PDPageFitDestination).retrievePageNumber())
                    assertEquals(listOf("Second page", "Donor page", "First page", "Second page"),
                        PDFTextStripper().getText(doc).lineSequence().map(String::trim).filter(String::isNotBlank).toList())
                }
                assertArrayEquals(before, original.readBytes())
            } finally {
                result.directory.deleteRecursively()
            }
        } finally {
            original.delete()
            donor.delete()
        }
    }

    private fun append(document: PDDocument, label: String, width: Float): PDPage {
        val page = PDPage(PDRectangle(width, 500f))
        document.addPage(page)
        PDPageContentStream(document, page).use {
            it.beginText()
            it.setFont(PDType1Font.HELVETICA, 14f)
            it.newLineAtOffset(45f, 100f)
            it.showText(label)
            it.endText()
        }
        return page
    }
}
