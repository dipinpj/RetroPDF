package org.example.project.pdf

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.util.concurrent.CancellationException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidPdfProtectionTest {
    @Test
    fun createsAes256PdfAndCanReplaceItsOpenPassword() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val splitter = AndroidPdfSplitter(context, ValidateSplitSelection(maxOutputs = 30))
        val source = fixture(context.cacheDir)
        val passphrase = "--Original sample passphrase !42 "
        val replacement = "Replacement sample passphrase #19"
        try {
            val input = source.readBytes()
            val first = splitter.split(source, SplitSelection.Protect(passphrase)) {}
            check(first is StagedPdfSplit.Ready) { "Expected protected file, got $first" }
            try {
                val output = first.files.single()
                assertEquals("protected.pdf", output.name)
                assertLocked(output, "")
                assertLocked(output, "Incorrect fixture password")
                assertContent(output, passphrase)
                assertArrayEquals(input, source.readBytes())
                assertEquals(
                    StagedPdfSplit.Invalid(SplitValidation.Invalid(SplitValidation.Issue.IncorrectPassword)),
                    splitter.split(output, SplitSelection.Protect(replacement, "incorrect")) {},
                )
                val replaced = splitter.split(output, SplitSelection.Protect(replacement, passphrase)) {}
                check(replaced is StagedPdfSplit.Ready) { "Expected reprotected file, got $replaced" }
                try {
                    assertLocked(replaced.files.single(), passphrase)
                    assertContent(replaced.files.single(), replacement)
                    assertContent(output, passphrase)
                } finally {
                    replaced.directory.deleteRecursively()
                }
            } finally {
                first.directory.deleteRecursively()
            }
        } finally {
            source.delete()
        }
    }

    @Test
    fun cancellationAfterWritingDiscardsTheStagedFile() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val splitter = AndroidPdfSplitter(context, ValidateSplitSelection(maxOutputs = 30))
        val source = fixture(context.cacheDir)
        fun stagedDirectories() = context.cacheDir.list().orEmpty().filter { it.startsWith("pdf-split-") }.toSet()
        val before = stagedDirectories()
        try {
            var checkpoints = 0
            assertThrows(CancellationException::class.java) {
                splitter.split(source, SplitSelection.Protect("Synthetic cancellation fixture")) {
                    if (++checkpoints == 3) throw CancellationException()
                }
            }
            assertEquals(before, stagedDirectories())
        } finally {
            source.delete()
        }
    }

    private fun assertLocked(file: File, password: String) {
        assertThrows(InvalidPasswordException::class.java) { PDDocument.load(file, password).close() }
    }

    private fun assertContent(file: File, password: String) {
        PDDocument.load(file, password).use { document ->
            assertTrue(document.isEncrypted)
            assertEquals(256, document.encryption.length)
            assertEquals(6, document.encryption.revision)
            assertEquals("Protected text", PDFTextStripper().getText(document).trim())
        }
    }

    private fun fixture(directory: File): File {
        val source = File.createTempFile("protect-fixture-", ".pdf", directory)
        PDDocument().use { document ->
            val page = PDPage()
            document.addPage(page)
            PDPageContentStream(document, page).use { stream ->
                stream.beginText()
                stream.setFont(PDType1Font.HELVETICA, 16f)
                stream.newLineAtOffset(25f, 100f)
                stream.showText("Protected text")
                stream.endText()
            }
            document.save(source)
        }
        return source
    }
}
