package org.example.project.pdf

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDMetadata
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDAcroForm
import com.tom_roush.pdfbox.text.PDFTextStripper
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class AndroidPdfOptimizationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val engine = AndroidPdfSplitter(context, ValidateSplitSelection(30))

    @Test
    fun inspectDownsampleAndGrayOnlySelectedPages() {
        fixture { source ->
            val original = source.readBytes()
            val inspection = process(source, OptimizationOptions(OptimizationAction.Inspect, "2"))
                as StagedPdfSplit.OptimizationOnly
            assertNull(inspection.report.result)
            val report = inspection.report.notes.single()
            assertTrue(report, report.contains("Page 2 · 300.0 × 400.0 pt"))
            assertTrue(report, report.contains("Helvetica") && report.contains("1100 × 400 px"))
            PDDocument.load(source).use { document ->
                val raster = image(document, 0)
                val expectedResource = document.getPage(0).resources.xObjectNames.single()
                val imageKeys = raster.cosObject.keySet().joinToString()
                assertTrue("Image color space: ${raster.colorSpace}; keys: $imageKeys", raster.colorSpace is com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB)
                val a = document.getPage(0).resources.cosObject.getDictionaryObject(COSName.XOBJECT)
                val b = document.getPage(1).resources.cosObject.getDictionaryObject(COSName.XOBJECT)
                assertNotSame("Selected and unselected dictionaries share $expectedResource", a, b)
            }
            verify(source, OptimizationOptions(OptimizationAction.Downsample, "1", edge = 800)) { document ->
                assertEquals(800, image(document, 0).width)
                assertEquals(1100, image(document, 1).width)
                assertTrue(PDFTextStripper().getText(document).contains("Searchable page 1"))
            }
            verify(source, OptimizationOptions(OptimizationAction.GrayImages, "1")) { document ->
                val gray = image(document, 0).image.getPixel(30, 30)
                assertTrue(kotlin.math.abs(Color.red(gray) - Color.green(gray)) <= 2)
                assertTrue(Color.red(image(document, 1).image.getPixel(30, 30)) > 200)
                assertTrue(PDFTextStripper().getText(document).contains("Searchable page 1"))
            }
            verify(source, OptimizationOptions(OptimizationAction.GrayPages, "1")) { document ->
                val text = PDFTextStripper().getText(document)
                assertFalse(text.contains("Searchable page 1"))
                assertTrue(text.contains("Searchable page 2"))
                assertEquals(1200, image(document, 0).height)
            }
            assertArrayEquals(original, source.readBytes())
        }
    }

    @Test
    fun removeOnlyRequestedMetadataAndKeepFormsDuringCompaction() {
        fixture { source ->
            verify(source, OptimizationOptions(OptimizationAction.Metadata, xmp = false)) { document ->
                assertFalse(document.document.trailer.containsKey(COSName.INFO))
                assertNotNull(document.documentCatalog.metadata)
            }
            verify(source, OptimizationOptions(OptimizationAction.Metadata, info = false)) { document ->
                assertEquals("Private title", document.documentInformation.title)
                assertNull(document.documentCatalog.metadata)
            }
            val withForm = File.createTempFile("optimization-form-", ".pdf", context.cacheDir)
            try {
                PDDocument.load(source).use { document ->
                    document.documentCatalog.acroForm = PDAcroForm(document)
                    document.save(withForm)
                }
                verify(withForm, OptimizationOptions(OptimizationAction.Compact)) { document ->
                    assertNotNull(document.documentCatalog.acroForm)
                    assertTrue(PDFTextStripper().getText(document).contains("Searchable page 2"))
                }
                assertTrue(process(withForm, OptimizationOptions(OptimizationAction.GrayPages, "1")) is StagedPdfSplit.Invalid)
            } finally {
                withForm.delete()
            }
        }
    }

    @Test
    fun repairBrokenStartXrefAndReopen() {
        fixture { source ->
            val contents = source.readBytes().toString(Charsets.ISO_8859_1)
            source.writeBytes(contents.replace(Regex("startxref\\s+[0-9]+"), "startxref\n1").toByteArray(Charsets.ISO_8859_1))
            verify(source, OptimizationOptions(OptimizationAction.Repair)) { document ->
                assertEquals(2, document.numberOfPages)
                assertTrue(PDFTextStripper().getText(document).contains("Searchable page 2"))
            }
        }
    }

    private fun process(source: File, options: OptimizationOptions) =
        engine.split(source, SplitSelection.Optimize(options)) {}

    private fun verify(source: File, options: OptimizationOptions, check: (PDDocument) -> Unit) {
        val result = process(source, options)
        assertTrue("Expected staged PDF for ${options.action}, got $result", result is StagedPdfSplit.Ready)
        result as StagedPdfSplit.Ready
        try {
            assertEquals(source.length(), result.optimization?.original)
            PDDocument.load(result.files.single()).use(check)
        } finally {
            result.directory.deleteRecursively()
        }
    }

    private fun image(document: PDDocument, page: Int): PDImageXObject {
        val resources = document.getPage(page).resources
        return resources.getXObject(resources.xObjectNames.single()) as PDImageXObject
    }

    private fun fixture(test: (File) -> Unit) {
        val file = File.createTempFile("optimization-fixture-", ".pdf", context.cacheDir)
        try {
            PDDocument().use { document ->
                document.documentInformation.title = "Private title"
                document.documentCatalog.metadata = PDMetadata(document).apply {
                    importXMPMetadata("<fixture>Example XMP</fixture>".encodeToByteArray())
                }
                val bitmap = Bitmap.createBitmap(1100, 400, Bitmap.Config.ARGB_8888)
                val image = try {
                    bitmap.setHasAlpha(false)
                    bitmap.eraseColor(Color.RED)
                    JPEGFactory.createFromImage(document, bitmap, .95f)
                } finally {
                    bitmap.recycle()
                }
                repeat(2) { index ->
                    val page = PDPage(PDRectangle(300f, 400f))
                    document.addPage(page)
                    PDPageContentStream(document, page).use { stream ->
                        stream.drawImage(image, 20f, 20f, 260f, 110f)
                        stream.beginText()
                        stream.setFont(PDType1Font.HELVETICA, 16f)
                        stream.newLineAtOffset(20f, 300f)
                        stream.showText("Searchable page ${index + 1}")
                        stream.endText()
                    }
                }
                document.save(file)
            }
            test(file)
        } finally {
            file.delete()
        }
    }
}
