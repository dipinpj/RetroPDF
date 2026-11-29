package org.example.project.pdf

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.*
import com.tom_roush.pdfbox.pdmodel.interactive.form.*
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidFormsTest {
    @Test fun createsFillsAndFlattensFormsWithRotatedPlacement() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = File.createTempFile("forms-", ".pdf", context.cacheDir)
        val filled = File.createTempFile("forms-filled-", ".pdf", context.cacheDir)
        val port = AndroidFormsPort(context)
        try {
            PDFBoxResourceLoader.init(context)
            PDDocument().use { doc ->
                val first = PDPage(PDRectangle(420f, 580f)).also(doc::addPage)
                val second = PDPage(PDRectangle(400f, 600f)).also(doc::addPage)
                second.rotation = 90
                second.cropBox = PDRectangle(20f, 30f, 350f, 550f)
                val form = PDAcroForm(doc).also { doc.documentCatalog.acroForm = it }
                val radio = PDRadioButton(form).apply {
                    partialName = "size"
                    alternateFieldName = "Size selection"
                    setWidgets(listOf(radioWidget(doc, first, "Small", 60f), radioWidget(doc, first, "Large", 100f)))
                }
                form.fields.add(radio)
                radio.setValue("Small")
                doc.save(source)
            }
            val doc = requireNotNull(port.open(Uri.fromFile(source).toString(), "address.pdf", false))
            assertEquals(setOf("Small", "Large"), doc.fields.single().options.toSet())
            val definitions = listOf(
                FormCreated(FormKind.Text, "name", "Applicant name", 2, FormRect(10, 15, 40, 8), true, emptyList()),
                FormCreated(FormKind.Check, "ok", "Accepted", 1, FormRect(20, 35, 7, 7), false, emptyList()),
                FormCreated(FormKind.Dropdown, "region", "Region", 1, FormRect(20, 46, 30, 8), false, listOf("North", "South")),
                FormCreated(FormKind.Signature, "signer", "Signature", 2, FormRect(10, 60, 45, 10), false, emptyList()),
            )
            val edits = mapOf("name" to "Café García", "region" to "South", "ok" to "true", "size" to "Large")
            port.stagePdf(doc, FormPlan(edits, definitions, false))
            port.save(Uri.fromFile(filled).toString(), FormsResult("filled.pdf", true))
            PDDocument.load(filled).use { reopened ->
                val form = PDAcroForm(reopened, reopened.documentCatalog.cosObject.getDictionaryObject(COSName.ACRO_FORM) as COSDictionary)
                val fields = androidFormFields(form).associateBy { it.name }
                assertEquals("Café García", fields["name"]?.value)
                assertEquals("Applicant name", fields["name"]?.label)
                assertEquals(true, fields["name"]?.required)
                assertEquals("true", fields["ok"]?.value)
                assertEquals("South", fields["region"]?.value)
                assertEquals("Large", fields["size"]?.value)
                assertNull((form.getField("signer") as PDSignatureField).signature)
                val widget = requireNotNull(form.getField("name")).widgets.single()
                assertEquals(72.5f, widget.rectangle.lowerLeftX, .01f)
                assertEquals(85f, widget.rectangle.lowerLeftY, .01f)
                assertEquals(90, widget.appearanceCharacteristics.rotation)
            }

            port.stagePdf(doc, FormPlan(edits, definitions, true))
            val flattened = File(requireNotNull(port.localOutput()))
            PDDocument.load(flattened).use {
                assertEquals(2, it.numberOfPages)
                assertFalse(it.documentCatalog.cosObject.containsKey(COSName.ACRO_FORM))
                assertTrue(it.pages.all { page -> page.annotations.none { it is PDAnnotationWidget } })
                val text = PDFTextStripper().getText(it).replace(Regex("\\s+"), " ")
                assertTrue(text, "South" in text)
                assertTrue(text, "García" in text.replace(" ", ""))
            }
            for (page in 0..1) {
                val active = raster(filled, page)
                val flat = raster(flattened, page)
                assertEquals(active.size, flat.size)
                val colored = flat.count { it != Color.WHITE }
                assertTrue("Expected visible flattened page $page", colored > 400)
                // PdfRenderer engines differ in whether they display interactive widgets.
                if (active.count { it != Color.WHITE } > 400) {
                    assertTrue("Too many visible changes on page $page", flat.indices.count { active[it] != flat[it] } < flat.size / 18)
                }
            }
        } finally {
            port.close()
            source.delete()
            filled.delete()
        }
    }

    private fun radioWidget(doc: PDDocument, page: PDPage, on: String, x: Float): PDAnnotationWidget {
        val widget = PDAnnotationWidget().apply {
            rectangle = PDRectangle(x, 490f, 18f, 18f)
            this.page = page
            isPrinted = true
        }
        fun appearance(mark: Boolean): PDAppearanceStream {
            val stream = PDAppearanceStream(doc).apply { bBox = PDRectangle(18f, 18f); resources = PDResources() }
            PDPageContentStream(doc, stream).use {
                it.setStrokingColor(0f, 0f, 0f)
                it.addRect(1f, 1f, 16f, 16f)
                it.stroke()
                if (mark) {
                    it.setNonStrokingColor(0f, 0f, 0f)
                    it.addRect(5f, 5f, 8f, 8f)
                    it.fill()
                }
            }
            return stream
        }
        val states = COSDictionary().apply {
            setItem(COSName.Off, appearance(false))
            setItem(COSName.getPDFName(on), appearance(true))
        }
        widget.appearance = PDAppearanceDictionary().apply { setNormalAppearance(PDAppearanceEntry(states)) }
        page.annotations.add(widget)
        return widget
    }

    private fun raster(file: File, index: Int): IntArray =
        PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)).use { renderer ->
            renderer.openPage(index).use { page ->
                val bitmap = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
                try {
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    IntArray(page.width * page.height).also { bitmap.getPixels(it, 0, page.width, 0, 0, page.width, page.height) }
                } finally { bitmap.recycle() }
            }
        }
}
