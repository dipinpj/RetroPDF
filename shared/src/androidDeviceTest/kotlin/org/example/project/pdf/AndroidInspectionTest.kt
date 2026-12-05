package org.example.project.pdf

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification
import com.tom_roush.pdfbox.pdmodel.common.filespecification.PDEmbeddedFile
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionURI
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidInspectionTest {
    @Test fun extractsImagesAttachmentsAndDetailsAndComparesRenderedPages() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        PDFBoxResourceLoader.init(context)
        val one = File.createTempFile("inspect-", ".pdf", context.cacheDir)
        val two = File.createTempFile("inspect-", ".pdf", context.cacheDir)
        val port = AndroidInspectionPort(context)
        try {
            fixture(one, false, false)
            fixture(two, true, true)
            val left = port.open(0, Uri.fromFile(one).toString(), "before.pdf", false)
            val right = port.open(1, Uri.fromFile(two).toString(), "after.pdf", false)
            val images = port.inventory(left, InspectionMode.Images, listOf(1)).assets
            assertEquals(1, images.size)
            assertTrue(images.single().supported)
            val pictures = port.asset(left, InspectionMode.Images, listOf(1), listOf(images.single().key), false)
            val png = pictures.single().bytes
            val bitmap = BitmapFactory.decodeByteArray(png, 0, png.size)
            try {
                assertEquals(30, bitmap.width)
                assertEquals(20, bitmap.height)
                assertTrue(Color.alpha(bitmap.getPixel(0, 0)) < 10)
                assertTrue(Color.red(bitmap.getPixel(12, 10)) > 200)
            } finally { bitmap.recycle() }

            val files = port.inventory(left, InspectionMode.Attachments, listOf(1)).assets
            assertEquals(listOf("note.txt", "note-2.txt"), files.map { it.name })
            val attachments = port.asset(left, InspectionMode.Attachments, listOf(1), files.map { it.key }, false)
            assertEquals(setOf("first", "second"), attachments.map { it.bytes.decodeToString() }.toSet())

            val details = port.inventory(left, InspectionMode.Details, listOf(1)).details
            assertTrue(details.any { it.type == "Metadata" && it.value == "Inspection fixture" })
            assertTrue(details.any { it.type == "Bookmark" && it.name == "Start" && it.value == "Internal page 1" })
            assertTrue(details.any { it.type == "Link" && it.value == "Blocked or malformed address" })
            val before = port.text(left, listOf(1))
            val after = port.text(right, listOf(1, 2))
            assertEquals(listOf(ComparisonPair(null, 1), ComparisonPair(1, 2)),
                alignComparison(listOf(1), listOf(1, 2), before, after, CompareAlignment.Anchors))
            assertFalse(compareVisual(port.raster(left, 1), port.raster(left, 1), false).changed)
            assertTrue(compareVisual(port.raster(left, 1), port.raster(right, 2), true).changed)
        } finally {
            port.close()
            one.delete()
            two.delete()
        }
    }

    @Test fun automaticThumbnailRendersFromFilePickerUri() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        PDFBoxResourceLoader.init(context)
        val file = File.createTempFile("thumbnail-fixture-", ".pdf", context.cacheDir)
        try {
            fixture(file, false, false)
            val uri = Uri.fromFile(file).toString()
            val image = requireNotNull(renderAndroidThumbnail(context, uri, 0))
            try {
                assertTrue(maxOf(image.width, image.height) in 190..193)
            } finally {
                image.recycle()
            }
            assertNull(renderAndroidThumbnail(context, uri, Int.MAX_VALUE))
        } finally {
            file.delete()
        }
    }

    @Test fun organizerThumbnailUsesRequestedPageFromStagedFile() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("organizer-thumbnail-", ".pdf", context.cacheDir)
        try {
            PDDocument().use { doc ->
                doc.addPage(PDPage(PDRectangle(200f, 400f)))
                doc.addPage(PDPage(PDRectangle(400f, 200f)))
                doc.save(file)
            }
            val first = requireNotNull(renderAndroidThumbnail(context, file.absolutePath, 0))
            try {
                val second = requireNotNull(renderAndroidThumbnail(context, file.absolutePath, 1))
                try {
                    assertTrue(first.height > first.width)
                    assertTrue(second.width > second.height)
                } finally {
                    second.recycle()
                }
            } finally {
                first.recycle()
            }
        } finally {
            file.delete()
        }
    }

    private fun fixture(file: File, insert: Boolean, bold: Boolean) {
        PDDocument().use { doc ->
            if (insert) {
                val added = PDPage(PDRectangle(360f, 410f)).also(doc::addPage)
                PDPageContentStream(doc, added).use {
                    it.beginText()
                    it.setFont(PDType1Font.HELVETICA, 18f)
                    it.newLineAtOffset(40f, 360f)
                    it.showText("Inserted page")
                    it.endText()
                }
            }
            val page = PDPage(PDRectangle(360f, 410f)).also(doc::addPage)
            val bitmap = Bitmap.createBitmap(30, 20, Bitmap.Config.ARGB_8888)
            bitmap.setPixel(12, 10, Color.RED)
            val image = try { LosslessFactory.createFromImage(doc, bitmap) } finally { bitmap.recycle() }
            PDPageContentStream(doc, page).use {
                it.beginText()
                it.setFont(if (bold) PDType1Font.HELVETICA_BOLD else PDType1Font.HELVETICA, 20f)
                it.newLineAtOffset(40f, 340f)
                it.showText("Identical selectable text")
                it.endText()
                it.drawImage(image, 50f, 100f, 100f, 66f)
                it.drawImage(image, 180f, 100f, 100f, 66f)
            }
            page.annotations.add(PDAnnotationLink().apply {
                rectangle = PDRectangle(40f, 240f, 60f, 12f)
                action = PDActionURI().apply { uri = "javascript:alert(1)" }
            })
            doc.documentInformation.title = "Inspection fixture"
            doc.documentCatalog.documentOutline = PDDocumentOutline().apply {
                addLast(PDOutlineItem().apply { title = "Start"; setDestination(page) })
            }
            fun entry(name: String, text: String) = PDComplexFileSpecification().apply {
                setFile(name)
                embeddedFile = PDEmbeddedFile(doc, text.byteInputStream()).apply {
                    size = text.length
                    subtype = "text/plain"
                }
            }
            val dictionary = PDDocumentNameDictionary(doc.documentCatalog).apply {
                embeddedFiles = PDEmbeddedFilesNameTreeNode().apply {
                    names = linkedMapOf("A" to entry("../a/note.txt", "first"), "B" to entry("../b/note.txt", "second"))
                }
            }
            doc.documentCatalog.names = dictionary
            doc.save(file)
        }
    }
}
