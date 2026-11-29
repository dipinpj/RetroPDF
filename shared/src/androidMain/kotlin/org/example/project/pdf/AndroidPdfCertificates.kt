package org.example.project.pdf

import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSString
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.digitalsignature.PDSignature
import com.tom_roush.pdfbox.pdmodel.interactive.digitalsignature.SignatureOptions
import org.bouncycastle.asn1.ASN1Encoding
import org.bouncycastle.asn1.ASN1InputStream
import org.bouncycastle.asn1.ASN1ObjectIdentifier
import org.bouncycastle.cert.X509CertificateHolder
import org.bouncycastle.cert.jcajce.JcaCertStore
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cms.CMSProcessableByteArray
import org.bouncycastle.cms.CMSSignedData
import org.bouncycastle.cms.CMSSignedDataGenerator
import org.bouncycastle.cms.jcajce.JcaSignerInfoGeneratorBuilder
import org.bouncycastle.cms.jcajce.JcaSimpleSignerInfoVerifierBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.bouncycastle.operator.jcajce.JcaDigestCalculatorProviderBuilder
import org.bouncycastle.util.Selector
import java.io.File
import java.io.IOException
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.CertPathBuilder
import java.security.cert.CertStore
import java.security.cert.CollectionCertStoreParameters
import java.security.cert.PKIXBuilderParameters
import java.security.cert.TrustAnchor
import java.security.cert.X509CertSelector
import java.security.cert.X509Certificate
import java.util.Calendar

private val cmsProvider by lazy { BouncyCastleProvider() }
private val timestampOid = ASN1ObjectIdentifier("1.2.840.113549.1.9.16.2.14")
private val detachedFormats = setOf("adbe.pkcs7.detached", "ETSI.CAdES.detached")

internal fun signAndroidPdf(document: PDDocument, target: File, keyBytes: ByteArray, password: String, check: () -> Unit) {
    if (keyBytes.size !in 1..(1024 * 1024) || document.signatureDictionaries.isNotEmpty())
        throw WatermarkFailure(SplitValidation.Issue.UnsupportedSecurity)
    val secret = password.toCharArray()
    try {
        val store = KeyStore.getInstance("PKCS12", cmsProvider).apply { load(keyBytes.inputStream(), secret) }
        val alias = store.aliases().toList().filter(store::isKeyEntry).singleOrNull()
            ?: throw WatermarkFailure(SplitValidation.Issue.CertificateRequired)
        val key = store.getKey(alias, secret) as? PrivateKey
            ?: throw WatermarkFailure(SplitValidation.Issue.CertificateRequired)
        val chain = store.getCertificateChain(alias)?.map { it as X509Certificate }.orEmpty()
        val cert = chain.firstOrNull() ?: throw WatermarkFailure(SplitValidation.Issue.CertificateRequired)
        cert.checkValidity()
        if (cert.keyUsage?.let { !it.getOrElse(0) { false } && !it.getOrElse(1) { false } } == true)
            throw WatermarkFailure(SplitValidation.Issue.CertificateRequired)
        val algorithm = when (key.algorithm.uppercase()) {
            "RSA" -> "SHA256withRSA"
            "EC", "ECDSA" -> "SHA256withECDSA"
            else -> throw WatermarkFailure(SplitValidation.Issue.UnsupportedSecurity)
        }
        check()
        val signature = PDSignature().apply {
            setFilter(PDSignature.FILTER_ADOBE_PPKLITE)
            setSubFilter(PDSignature.SUBFILTER_ADBE_PKCS7_DETACHED)
            signDate = Calendar.getInstance()
        }
        SignatureOptions().use { options ->
            options.preferredSignatureSize = 32768
            document.addSignature(signature, options)
            target.outputStream().use { stream ->
                val external = document.saveIncrementalForExternalSigning(stream)
                val bytes = external.content.use { it.readBytes() }
                check()
                val signer = JcaContentSignerBuilder(algorithm).setProvider(cmsProvider).build(key)
                val calculators = JcaDigestCalculatorProviderBuilder().setProvider(cmsProvider).build()
                val cms = CMSSignedDataGenerator().apply {
                    addSignerInfoGenerator(JcaSignerInfoGeneratorBuilder(calculators).build(signer, cert))
                    addCertificates(JcaCertStore(chain))
                }.generate(CMSProcessableByteArray(bytes), false).toASN1Structure().getEncoded(ASN1Encoding.DER)
                check()
                external.setSignature(cms)
            }
        }
    } catch (failure: WatermarkFailure) {
        throw failure
    } catch (canceled: java.util.concurrent.CancellationException) {
        throw canceled
    } catch (_: Exception) {
        throw WatermarkFailure(SplitValidation.Issue.CertificateRequired)
    } finally {
        secret.fill('\u0000')
    }
}

private data class SignatureCheck(val integrity: Boolean?, val coversFile: Boolean, val trust: String, val stamp: String)

private fun signatureCheck(signature: PDSignature, input: ByteArray, evaluateTrust: Boolean): SignatureCheck {
    fun unknown(trust: String = "Unknown") = SignatureCheck(null, false, trust, "Unknown")
    fun invalid() = SignatureCheck(false, false, "Unknown", "Unknown")
    if (signature.subFilter !in detachedFormats) return unknown("Unsupported signature format")
    val range = signature.byteRange ?: return invalid()
    if (range.size != 4 || range[0] != 0 || range[1] < 6 || range[2] <= range[1] || range[3] <= 0 ||
        range[2].toLong() + range[3] > input.size || range[2] - range[1] > 128 * 1024) return invalid()
    val end = range[2] + range[3]
    val footer = input.decodeToString(maxOf(range[2], end - 32), end).trimEnd('\u0000', ' ', '\t', '\r', '\n')
    if (!footer.endsWith("%%EOF")) return invalid()
    val hex = input.decodeToString(range[1], range[2])
    if (hex.firstOrNull() != '<' || hex.lastOrNull() != '>' || (hex.length - 2) % 2 != 0) return invalid()
    val value = hex.substring(1, hex.length - 1).chunked(2).map { it.toIntOrNull(16)?.toByte() ?: return invalid() }.toByteArray()
    val dictionary = signature.cosObject.getDictionaryObject(COSName.CONTENTS) as? COSString ?: return invalid()
    if (!value.contentEquals(dictionary.bytes)) return invalid()
    val prefix = input.decodeToString(maxOf(0, range[1] - 32), range[1]).trimEnd()
    if (!prefix.endsWith("/Contents")) return invalid()
    return try {
        val structure = ASN1InputStream(value).use { it.readObject()?.encoded } ?: return invalid()
        val data = ByteArray(range[1] + range[3])
        input.copyInto(data, 0, 0, range[1])
        input.copyInto(data, range[1], range[2], end)
        val cms = CMSSignedData(CMSProcessableByteArray(data), structure)
        if (!cms.isDetachedSignature) return invalid()
        val signer = cms.signerInfos.signers.singleOrNull() ?: return unknown("Unsupported signer count")
        @Suppress("UNCHECKED_CAST")
        val holder = cms.certificates.getMatches(signer.sid as Selector<X509CertificateHolder>).singleOrNull()
            ?: return unknown("Signer certificate missing")
        val converter = JcaX509CertificateConverter().setProvider(cmsProvider)
        val certificate = converter.getCertificate(holder)
        val verifier = JcaSimpleSignerInfoVerifierBuilder().setProvider(cmsProvider).build(certificate.publicKey)
        if (!signer.verify(verifier)) return invalid()
        val trust = if (evaluateTrust) {
            assessTrust(certificate, cms.certificates.getMatches(null).map(converter::getCertificate))
        } else "Not evaluated"
        val timestamp = if (signer.unsignedAttributes?.get(timestampOid) != null) "Token present, unverified"
            else "No trusted timestamp shown"
        SignatureCheck(true, end == input.size, trust, timestamp)
    } catch (_: org.bouncycastle.cms.CMSSignerDigestMismatchException) {
        invalid()
    } catch (_: Exception) {
        unknown("Certificate or algorithm could not be verified")
    }
}

private fun assessTrust(cert: X509Certificate, chain: List<X509Certificate>): String {
    try {
        cert.checkValidity()
    } catch (_: java.security.cert.CertificateExpiredException) {
        return "Signer certificate expired"
    } catch (_: java.security.cert.CertificateNotYetValidException) {
        return "Signer certificate is not yet valid"
    }
    return try {
        val system = KeyStore.getInstance("AndroidCAStore").apply { load(null) }
        val anchors = system.aliases().toList().mapNotNull { alias ->
            (system.getCertificate(alias) as? X509Certificate)?.let { TrustAnchor(it, null) }
        }.toSet()
        val params = PKIXBuilderParameters(anchors, X509CertSelector().apply { certificate = cert }).apply {
            isRevocationEnabled = false
            addCertStore(CertStore.getInstance("Collection", CollectionCertStoreParameters(chain)))
        }
        CertPathBuilder.getInstance("PKIX").build(params)
        "Chain recognized by device trust store. Revocation unknown"
    } catch (_: Exception) {
        "Unknown. No validated chain to the device trust store"
    }
}

internal fun verifyAndroidPdf(document: PDDocument, source: File, check: () -> Unit): SecurityReport {
    val signatures = document.signatureDictionaries
    if (signatures.isEmpty()) return SecurityReport(listOf("No digital signatures found."))
    val bytes = source.readBytes()
    val lines = signatures.take(10).mapIndexed { index, signature ->
        check()
        val result = signatureCheck(signature, bytes, evaluateTrust = true)
        val integrity = when (result.integrity) {
            true -> if (result.coversFile) "Valid for this file" else "Valid for an earlier revision. Later bytes are present"
            false -> "Failed"
            null -> "Unknown"
        }
        "Signature ${index + 1}\nIntegrity: $integrity\nTrust: ${result.trust}\nTimestamp: ${result.stamp}"
    }
    return SecurityReport(if (signatures.size > 10) lines + "Showing the first 10 signatures." else lines)
}

internal fun androidSignatureIntegrity(document: PDDocument, source: File, check: () -> Unit): Boolean {
    check()
    val signature = document.signatureDictionaries.singleOrNull() ?: return false
    val verified = signatureCheck(signature, source.readBytes(), evaluateTrust = false)
    return verified.integrity == true && verified.coversFile
}
