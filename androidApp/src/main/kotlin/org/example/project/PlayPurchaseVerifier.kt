package org.example.project

import java.security.KeyFactory
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

internal class PlayPurchaseVerifier(encodedKey: String, private val decode: (String) -> ByteArray) {
    private val key: PublicKey? = if (encodedKey.isBlank()) null else runCatching {
        KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(decode(encodedKey)))
    }.getOrNull()

    val configured: Boolean get() = key != null

    fun verify(originalJson: String, signed: String): Boolean {
        val publicKey = key ?: return false
        return runCatching {
            Signature.getInstance("SHA1withRSA").run {
                initVerify(publicKey)
                update(originalJson.toByteArray(Charsets.UTF_8))
                verify(decode(signed))
            }
        }.getOrDefault(false)
    }
}
