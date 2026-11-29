package org.example.project.pdf

import android.util.Base64
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import java.io.File
import java.io.IOException
import java.security.SecureRandom

internal fun writeProtectedPdf(
    document: PDDocument,
    password: String,
    target: File,
    canPrint: Boolean,
    canCopy: Boolean,
    scratch: () -> MemoryUsageSetting,
    checkCancellation: () -> Unit,
) {
    val pageCount = document.numberOfPages
    val owner = distinctPassword(setOf(password))
    val wrong = distinctPassword(setOf(password, owner))
    val permissions = AccessPermission().apply {
        setCanPrint(canPrint)
        setCanPrintDegraded(canPrint)
        setCanExtractContent(canCopy)
    }
    val policy = StandardProtectionPolicy(owner, password, permissions).apply {
        encryptionKeyLength = 256
        isPreferAES = true
    }
    checkCancellation()
    document.protect(policy)
    document.save(target)
    if (target.length() > 40L * 1024 * 1024) throw IOException("Protected output exceeds limit")
    for (attempt in listOf("", wrong)) {
        checkCancellation()
        try {
            PDDocument.load(target, attempt, scratch()).use {
                throw IOException("Protected output opened with an incorrect password")
            }
        } catch (_: InvalidPasswordException) {
            // The PDF correctly rejected this attempt.
        }
    }
    checkCancellation()
    PDDocument.load(target, password, scratch()).use { output ->
        if (!output.isEncrypted || output.encryption.length != 256 ||
            output.encryption.revision != 6 || output.numberOfPages != pageCount ||
            output.currentAccessPermission.canPrint() != canPrint ||
            output.currentAccessPermission.canPrintDegraded() != canPrint ||
            output.currentAccessPermission.canExtractContent() != canCopy
        ) {
            throw IOException("Unexpected output encryption or page count")
        }
    }
}

private fun distinctPassword(excluded: Set<String>): String {
    val random = SecureRandom()
    val bytes = ByteArray(32)
    try {
        while (true) {
            random.nextBytes(bytes)
            val value = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            if (value !in excluded) return value
        }
    } finally {
        bytes.fill(0)
    }
}
