package org.example.project.pdf

import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidConversionTest {
    @Test fun embedsUnicodeAndCreatesPreviewablePages() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = convertSource(ConversionFormat.Plain, "note.txt", "Καφές — café\u000cSecond page", emptyMap())
        val pages = conversionPages(source.sections, null, ImagePdfOptions())
        val file = File.createTempFile("conversion-test-", ".pdf", context.cacheDir)
        try {
            writeConversionPdf(context, pages, file) {}
            PDDocument.load(file).use { pdf ->
                val text = PDFTextStripper().getText(pdf)
                assertTrue(text.contains("Καφές — café"))
                assertTrue(text.contains("Second page"))
            }
            PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)).use { preview ->
                assertEquals(2, preview.pageCount)
                preview.openPage(0).use { assertEquals(595, it.width) }
            }
        } finally {
            file.delete()
        }
    }
}
