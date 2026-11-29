package org.example.project.pdf

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.zip.ZipFile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidPdfExportTest {
    @Test
    fun rendersSelectedPagesAndExtractsPositionedUnicode() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = File.createTempFile("export-test-", ".pdf", context.cacheDir)
        val destination = File.createTempFile("export-test-", ".zip", context.cacheDir)
        val port = AndroidPdfExportPort(context)
        try {
            writeConversionPdf(context, listOf(
                ConversionPage(300, 400, listOf(
                    ConversionMark(25f, 365f, size = 12f, text = "Café"),
                    ConversionMark(145f, 365f, size = 12f, text = "Price"),
                    ConversionMark(25f, 340f, size = 12f, text = "Καφές"),
                    ConversionMark(145f, 340f, size = 12f, text = "12"),
                )),
                ConversionPage(400, 200, emptyList()),
            ), source) {}
            val input = port.open(Uri.fromFile(source).toString(), "report.pdf")
            assertEquals(2, input.count)
            val text = port.collect(input, listOf(1, 2), ExportOptions(format = PdfExportFormat.Csv))
            assertEquals(listOf(listOf("Café", "Price"), listOf("Καφές", "12")),
                inferExportTable(text.first(), exportRegion("0,0,100,100")))
            assertTrue(text[1].text.isBlank())

            val options = ExportOptions(format = PdfExportFormat.Png, dpi = 144)
            val rendered = port.collect(input, listOf(2, 1), options)
            val first = requireNotNull(rendered.first().image)
            val bitmap = BitmapFactory.decodeByteArray(first, 0, first.size)
            try { assertEquals(800 to 400, bitmap.width to bitmap.height) } finally { bitmap.recycle() }
            port.stage(buildPdfExport(options, rendered, emptyList()), true)
            port.save(Uri.fromFile(destination).toString(), "render.zip", "application/zip")
            ZipFile(destination).use { zip ->
                assertEquals(listOf("page-0002.png", "page-0001.png"), zip.entries().toList().map { it.name })
            }
            val tiff = port.collect(input, listOf(2), options.copy(format = PdfExportFormat.Tiff)).single()
            assertEquals(listOf<Byte>(73, 73, 42, 0), tiff.image?.take(4))
            assertNotNull(tiff.thumbnail)
        } finally {
            port.close()
            source.delete()
            destination.delete()
        }
    }
}
