package org.example.project.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidScanTest {
    @Test
    fun recognizesPrintedLatinTextAndAddsInvisibleTextWithoutAlteringSourcePages() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val input = File.createTempFile("scan-fixture-", ".pdf", context.cacheDir)
        val port = AndroidScanPort(context)
        try {
            val raster = Bitmap.createBitmap(900, 550, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(raster)
            canvas.drawColor(Color.WHITE)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 37f }
            listOf("SCAN RECEIPT 4589", "Número de operación: 7350", "Gracias por su atención").forEachIndexed { index, text ->
                canvas.drawText(text, 45f, 112f + index * 70, paint)
            }
            val png = ByteArrayOutputStream().use { raster.compress(Bitmap.CompressFormat.PNG, 100, it); it.toByteArray() }
            raster.recycle()
            PDFBoxResourceLoader.init(context)
            PDDocument().use { doc ->
                val page = PDPage(PDRectangle(900f, 550f)).also(doc::addPage)
                PDPageContentStream(doc, page).use {
                    it.drawImage(PDImageXObject.createFromByteArray(doc, png, "Receipt"), 0f, 0f, 900f, 550f)
                }
                val existing = PDPage(PDRectangle(320f, 530f)).also(doc::addPage)
                existing.rotation = 90
                PDPageContentStream(doc, existing).use {
                    it.beginText()
                    it.setFont(PDType1Font.HELVETICA, 14f)
                    it.newLineAtOffset(45f, 45f)
                    it.showText("Existing text")
                    it.endText()
                }
                doc.save(input)
            }

            assertEquals(2, port.open(listOf(Uri.fromFile(input).toString()), "receipt.pdf", false)?.pages)
            assertFalse(port.hasText(1))
            assertTrue(port.hasText(2))
            val page = port.raster(1)
            val process = System.currentTimeMillis()
            val recognition = port.recognize(page, ScanLanguage.English)
            val elapsed = System.currentTimeMillis() - process
            println("OCR on one 1800px scan: ${elapsed}ms, confidence ${recognition.confidence}, ${recognition.words.size} words")
            assertTrue(recognition.text, recognition.text.contains("RECEIPT 4589"))
            assertTrue(recognition.text, recognition.text.contains("operación"))
            val words = validScanWords(recognition.words)
            assertTrue(words.any { it.text == "4589" })

            port.stagePdf(listOf(ScanPdfPage(1, null, page.width, page.height, words)), preservePdf = true)
            val output = File(requireNotNull(port.localOutput()))
            val existingText = PDDocument.load(input).use { original ->
                PDFTextStripper().apply { startPage = 2; endPage = 2 }.getText(original)
                    .trim().replace(Regex("\\s+"), " ")
            }
            PDDocument.load(output).use { doc ->
                assertEquals(2, doc.numberOfPages)
                assertEquals(900f, doc.getPage(0).cropBox.width, .01f)
                assertEquals(90, doc.getPage(1).rotation)
                fun extracted(page: Int) = PDFTextStripper().apply { startPage = page; endPage = page }.getText(doc)
                    .trim().replace(Regex("\\s+"), " ")
                assertTrue(extracted(1), extracted(1).contains("RECEIPT 4589"))
                assertEquals(existingText, extracted(2))
            }
            assertArrayEquals(renderedFirstPage(input), renderedFirstPage(output))
        } finally {
            port.close()
            input.delete()
        }
    }

    private fun renderedFirstPage(file: File): IntArray =
        PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)).use { renderer ->
            renderer.openPage(0).use { page ->
                val bitmap = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
                try {
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    IntArray(page.width * page.height).also {
                        bitmap.getPixels(it, 0, page.width, 0, 0, page.width, page.height)
                    }
                } finally { bitmap.recycle() }
            }
        }
}
