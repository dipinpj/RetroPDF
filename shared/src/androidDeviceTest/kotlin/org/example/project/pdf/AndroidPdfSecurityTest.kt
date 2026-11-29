package org.example.project.pdf

import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocumentNameDictionary
import com.tom_roush.pdfbox.pdmodel.PDEmbeddedFilesNameTreeNode
import com.tom_roush.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification
import com.tom_roush.pdfbox.pdmodel.common.filespecification.PDEmbeddedFile
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDMetadata
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.graphics.optionalcontent.PDOptionalContentGroup
import com.tom_roush.pdfbox.pdmodel.graphics.optionalcontent.PDOptionalContentProperties
import com.tom_roush.pdfbox.text.PDFTextStripper
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.util.Date

class AndroidPdfSecurityTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val engine = AndroidPdfSplitter(context, ValidateSplitSelection(30))
    private fun key(name: String) = COSName.getPDFName(name)

    @Test
    fun decryptWithKnownPasswordAndVerifyPermissionFlags() = fixture { original ->
        val before = original.readBytes()
        ready(engine.split(original, SplitSelection.Protect("test only", canPrint = false, canCopy = false)) {}) { locked ->
            PDDocument.load(locked, "test only").use { pdf ->
                assertFalse(pdf.currentAccessPermission.canPrint())
                assertFalse(pdf.currentAccessPermission.canPrintDegraded())
                assertFalse(pdf.currentAccessPermission.canExtractContent())
            }
            val invalid = engine.split(locked, SplitSelection.Unlock("incorrect")) {} as StagedPdfSplit.Invalid
            assertEquals(SplitValidation.Issue.IncorrectPassword, invalid.validation.issue)
            ready(engine.split(locked, SplitSelection.Unlock("test only")) {}) { unlocked ->
                PDDocument.load(unlocked).use { pdf ->
                    assertFalse(pdf.isEncrypted)
                    assertTrue(PDFTextStripper().getText(pdf).contains("REDACT-ME-ONLY"))
                }
            }
            assertArrayEquals(before, original.readBytes())
        }
    }

    @Test
    fun rasterRedactionDropsSourceTextMetadataAndDocumentActions() = fixture { original ->
        val marks = listOf(StampMark(StampAction.Square, 1, listOf(StampPoint(.10f, .29f), StampPoint(.74f, .45f))))
        val redaction = SplitSelection.Security(SecurityOptions(areas = marks))
        ready(engine.split(original, redaction) {}) { output ->
            PDDocument.load(output).use { pdf ->
                assertTrue(PDFTextStripper().getText(pdf).isBlank())
                assertNull(pdf.documentCatalog.metadata)
                assertNull(pdf.documentCatalog.names?.embeddedFiles)
                assertNull(pdf.documentCatalog.cosObject.getItem(key("OpenAction")))
                assertEquals(1, pdf.getPage(0).resources.xObjectNames.count())
            }
            assertFalse(output.readBytes().decodeToString().contains("REDACT-ME-ONLY"))
            output.copyTo(File(context.cacheDir, "plan20-raster.pdf"), overwrite = true)
        }
        val sanitize = SplitSelection.Security(SecurityOptions(action = SecurityAction.Sanitize))
        ready(engine.split(original, sanitize) {}) { output ->
            PDDocument.load(output).use { pdf ->
                assertFalse(pdf.document.trailer.containsKey(COSName.INFO))
                assertNull(pdf.documentCatalog.metadata)
                assertNull(pdf.documentCatalog.names?.embeddedFiles)
                assertNull(pdf.documentCatalog.cosObject.getItem(key("OpenAction")))
                assertTrue(PDFTextStripper().getText(pdf).contains("REDACT-ME-ONLY"))
            }
        }
    }

    @Test
    fun doesNotPaintDefaultHiddenLayerIntoSanitizedCopy() = fixture { file ->
        val layer = PDOptionalContentGroup("Hidden fixture")
        val input = File.createTempFile("hidden-layer-", ".pdf", context.cacheDir)
        try {
            PDDocument.load(file).use { pdf ->
                val properties = PDOptionalContentProperties().apply { addGroup(layer); setGroupEnabled(layer, false) }
                pdf.documentCatalog.ocProperties = properties
                PDPageContentStream(pdf, pdf.getPage(0), PDPageContentStream.AppendMode.APPEND, false, true).use { writer ->
                    writer.beginMarkedContent(key("OC"), layer)
                    writer.setNonStrokingColor(1f, 0f, 0f)
                    writer.addRect(210f, 290f, 50f, 50f)
                    writer.fill()
                    writer.endMarkedContent()
                }
                pdf.save(input)
            }
            ready(engine.split(input, SplitSelection.Security(SecurityOptions(SecurityAction.Sanitize, layers = true))) {}) { output ->
                PDDocument.load(output).use { pdf ->
                    assertNull(pdf.documentCatalog.ocProperties)
                    val resources = pdf.getPage(0).resources
                    val image = resources.getXObject(resources.xObjectNames.single()) as PDImageXObject
                    val pixels = image.image
                    val sampled = pixels.getPixel((pixels.width * 235 / 300), (pixels.height * 85 / 400))
                    assertTrue("Hidden layer pixels were unexpectedly rendered: $sampled", android.graphics.Color.green(sampled) > 240)
                }
            }
        } finally { input.delete() }
    }

    @Test
    fun visibleInkStaysSeparateFromCertificateSignatures() = fixture { original ->
        val mark = StampMark(StampAction.Ink, 1, listOf(StampPoint(.4f, .72f), StampPoint(.5f, .78f), StampPoint(.65f, .73f)))
        ready(engine.split(original, SplitSelection.Security(SecurityOptions(SecurityAction.Visible, listOf(mark)))) {}) { output ->
            PDDocument.load(output).use { pdf ->
                assertTrue(pdf.signatureDictionaries.isEmpty())
                assertTrue(PDFTextStripper().getText(pdf).contains("Visible marker"))
                assertTrue(pdf.getPage(0).contents.bufferedReader().use { it.readText() }.contains(" w"))
            }
        }
    }

    @Test
    fun signsSyntheticCertificateAndReportsTamperedByteRange() = fixture { original ->
        val credential = generateCredential()
        try {
            val bad = engine.security(original, SplitSelection.Sign("wrong"), null, credential) {}
            assertTrue(bad is StagedPdfSplit.Invalid)
            ready(engine.security(original, SplitSelection.Sign("fixture-pass"), null, credential) {}) { signed ->
                val verification = SplitSelection.Security(SecurityOptions(action = SecurityAction.Verify))
                val report = engine.split(signed, verification) {} as StagedPdfSplit.SecurityOnly
                assertTrue(report.report.lines.toString(), report.report.lines.single().contains("Valid for this file"))
                assertTrue(report.report.lines.single().contains("Trust: Unknown"))
                signed.copyTo(File(context.cacheDir, "plan20-signed.pdf"), overwrite = true)
                val changed = File.createTempFile("signature-change-", ".pdf", context.cacheDir)
                try {
                    val bytes = signed.readBytes()
                    val index = bytes.toString(Charsets.ISO_8859_1).indexOf("REDACT-ME-ONLY")
                    assertTrue("Fixture text must be in an uncompressed signed stream", index > 0)
                    bytes[index] = 'X'.code.toByte()
                    changed.writeBytes(bytes)
                    val invalid = engine.split(changed, verification) {} as StagedPdfSplit.SecurityOnly
                    assertTrue(invalid.report.lines.toString(), invalid.report.lines.single().contains("Integrity: Failed"))
                    changed.copyTo(File(context.cacheDir, "plan20-tampered.pdf"), overwrite = true)
                } finally { changed.delete() }
            }
        } finally { credential.fill(0) }
    }

    private fun generateCredential(): ByteArray {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val provider = BouncyCastleProvider()
        val identity = X500Name("CN=PDF Toolkit Fixture")
        val now = System.currentTimeMillis()
        val signer = JcaContentSignerBuilder("SHA256withRSA").setProvider(provider).build(pair.private)
        val cert = JcaX509CertificateConverter().setProvider(provider).getCertificate(
            JcaX509v3CertificateBuilder(identity, BigInteger.valueOf(20), Date(now - 60_000), Date(now + 86_400_000), identity, pair.public)
                .build(signer))
        val password = "fixture-pass".toCharArray()
        return ByteArrayOutputStream().use { output ->
            KeyStore.getInstance("PKCS12", provider).apply {
                load(null, password)
                setKeyEntry("fixture", pair.private, password, arrayOf(cert))
                store(output, password)
            }
            output.toByteArray()
        }
    }

    private fun ready(result: StagedPdfSplit, action: (File) -> Unit) {
        assertTrue("Expected staged output: $result", result is StagedPdfSplit.Ready)
        result as StagedPdfSplit.Ready
        try { action(result.files.single()) } finally { result.directory.deleteRecursively() }
    }

    private fun fixture(action: (File) -> Unit) {
        val file = File.createTempFile("security-fixture-", ".pdf", context.cacheDir)
        try {
            PDDocument().use { pdf ->
                val page = PDPage(PDRectangle(300f, 400f))
                pdf.addPage(page)
                PDPageContentStream(pdf, page, PDPageContentStream.AppendMode.OVERWRITE, false).use { stream ->
                    stream.beginText()
                    stream.setFont(PDType1Font.HELVETICA, 16f)
                    stream.newLineAtOffset(35f, 235f)
                    stream.showText("REDACT-ME-ONLY")
                    stream.endText()
                    stream.beginText()
                    stream.setFont(PDType1Font.HELVETICA, 16f)
                    stream.newLineAtOffset(35f, 145f)
                    stream.showText("Visible marker")
                    stream.endText()
                }
                pdf.documentInformation.title = "PRIVATE-METADATA"
                val embedded = PDEmbeddedFile(pdf, "PRIVATE-ATTACHMENT".byteInputStream())
                val spec = PDComplexFileSpecification().apply { this.file = "fixture.txt"; embeddedFile = embedded }
                pdf.documentCatalog.names = PDDocumentNameDictionary(pdf.documentCatalog).apply {
                    embeddedFiles = PDEmbeddedFilesNameTreeNode().apply { names = mapOf("fixture.txt" to spec) }
                }
                pdf.documentCatalog.metadata = PDMetadata(pdf).apply { importXMPMetadata("<private>secret</private>".encodeToByteArray()) }
                pdf.documentCatalog.cosObject.setItem(key("OpenAction"), COSDictionary().apply {
                    setName(key("S"), "JavaScript")
                    setString(key("JS"), "void 0")
                })
                pdf.save(file)
            }
            action(file)
        } finally { file.delete() }
    }
}
