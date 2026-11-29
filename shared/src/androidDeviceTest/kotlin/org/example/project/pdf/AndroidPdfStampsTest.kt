package org.example.project.pdf

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class AndroidPdfStampsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val engine = AndroidPdfSplitter(context, ValidateSplitSelection(30))

    @Test
    fun overlaysLeaveOriginalIntactAndKeepAlpha() = fixture { source ->
        val original = source.readBytes()
        val bitmap = Bitmap.createBitmap(16, 12, Bitmap.Config.ARGB_8888)
        val bytes = try {
            bitmap.eraseColor(Color.argb(120, 210, 80, 50))
            ByteArrayOutputStream().apply { bitmap.compress(Bitmap.CompressFormat.PNG, 100, this) }.toByteArray()
        } finally { bitmap.recycle() }
        staged(source, StampOptions(StampAction.Image, range = "2", hasImage = true), bytes) { pdf ->
            PDDocument.load(pdf).use { doc ->
                assertNull(doc.getPage(0).resources)
                val resources = doc.getPage(1).resources
                val image = resources.getXObject(resources.xObjectNames.single()) as PDImageXObject
                assertNotNull(image.softMask)
                assertEquals(90, doc.getPage(1).rotation)
            }
        }
        staged(source, StampOptions(StampAction.Bates, range = "2", text = "REF-", start = "18", padding = "3")) { pdf ->
            PDDocument.load(pdf).use { doc ->
                assertEquals(2, doc.numberOfPages)
                assertTrue(PDFTextStripper().getText(doc).trim().contains("REF-018"))
            }
        }
        assertArrayEquals(original, source.readBytes())
    }

    @Test
    fun allEditableMarkTypesReopenWithAppearanceAndUnicode() = fixture { source ->
        val marks = StampAction.entries.filter { it.editable }.mapIndexed { index, type ->
            val first = StampPoint(.12f + index * .1f, .2f + index * .07f)
            val points = if (type == StampAction.Text) listOf(first) else listOf(first, StampPoint(first.x + .08f, first.y + .05f))
            StampMark(type, 2, points, index % 4, "നമസ്കാരം — café", "QA")
        }
        staged(source, StampOptions(StampAction.Text, marks = marks)) { pdf ->
            PDDocument.load(pdf).use { doc ->
                assertTrue(doc.getPage(0).annotations.isEmpty())
                val annotations = doc.getPage(1).annotations
                assertEquals(marks.map { it.action.name }, annotations.map { it.subtype })
                assertTrue(annotations.all { it.normalAppearanceStream != null })
                assertEquals("നമസ്കാരം — café", annotations.last().contents)
                assertNotNull(annotations.first().cosObject.getDictionaryObject(COSName.getPDFName("QuadPoints")))
            }
            pdf.copyTo(File(context.cacheDir, "plan18-annotations.pdf"), overwrite = true)
        }
    }

    @Test
    fun barcodeWritesVectorBars() = fixture { source ->
        staged(source, StampOptions(StampAction.Barcode, range = "1", text = "QA-18")) { pdf ->
            PDDocument.load(pdf).use { doc ->
                assertTrue(doc.getPage(0).contents.bufferedReader().readText().count { it == 'r' } >= 35)
            }
            pdf.copyTo(File(context.cacheDir, "plan18-barcode.pdf"), overwrite = true)
        }
    }

    private fun staged(source: File, options: StampOptions, image: ByteArray? = null, verify: (File) -> Unit) {
        val result = engine.stamps(source, SplitSelection.Stamp(options), image) {}
        assertTrue("Expected staged PDF for ${options.action}, got $result", result is StagedPdfSplit.Ready)
        result as StagedPdfSplit.Ready
        try { verify(result.files.single()) } finally { result.directory.deleteRecursively() }
    }

    private fun fixture(run: (File) -> Unit) {
        val file = File.createTempFile("stamp-fixture", ".pdf", context.cacheDir)
        try {
            PDDocument().use { doc ->
                doc.addPage(PDPage(PDRectangle(612f, 792f)))
                doc.addPage(PDPage(PDRectangle(500f, 700f)).apply {
                    cropBox = PDRectangle(30f, 50f, 420f, 600f)
                    rotation = 90
                })
                doc.save(file)
            }
            run(file)
        } finally { file.delete() }
    }
}
