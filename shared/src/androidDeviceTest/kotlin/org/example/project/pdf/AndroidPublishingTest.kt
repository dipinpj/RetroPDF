package org.example.project.pdf

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidPublishingTest {
    @Test fun reopensSectionTagsAndPreservesTheirPageReferencesWhenReordered() {
        val tagged = PDDocument().use { doc ->
            repeat(2) {
                val page = PDPage().also(doc::addPage)
                PDPageContentStream(doc, page).use { stream ->
                    stream.addRect(20f, 20f, 40f, 40f)
                    stream.fill()
                }
            }
            changePublishing(doc, PublishingEdit("tag"))
            save(doc)
        }
        val reordered = PDDocument.load(tagged).use { doc ->
            val (root, sections) = structure(doc)
            val keys = (root.value("ParentTree") as COSDictionary).value("Nums") as COSArray
            assertEquals(4, keys.size())
            assertEquals(1, doc.getPage(1).cosObject.getInt(COSName.getPDFName("StructParents")))
            val contents = doc.getPage(0).contents.use { it.readBytes().decodeToString() }
            assertTrue(contents.contains("/MCID 0"))
            changePublishing(doc, PublishingEdit("up", 2))
            (sections.getObject(0) as COSDictionary).setName(COSName.getPDFName("S"), "Figure")
            changePublishing(doc, PublishingEdit("alt", 1, "A flower 🌻"))
            save(doc)
        }
        PDDocument.load(reordered).use { doc ->
            val (_, sections) = structure(doc)
            assertTrue((sections.getObject(0) as COSDictionary).value("Pg") === doc.getPage(1).cosObject)
            assertEquals("A flower 🌻", publishingInventory(doc).tags[1].alternate)
        }
    }

    private fun structure(doc: PDDocument): Pair<COSDictionary, COSArray> {
        val root = doc.documentCatalog.cosObject.value("StructTreeRoot") as COSDictionary
        val structure = root.value("K") as COSDictionary
        return root to (structure.value("K") as COSArray)
    }

    private fun COSDictionary.value(key: String) = getDictionaryObject(COSName.getPDFName(key))
    private fun save(doc: PDDocument) = ByteArrayOutputStream().also { doc.save(it) }.toByteArray()
}
