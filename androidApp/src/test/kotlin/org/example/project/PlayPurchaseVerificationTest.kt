package org.example.project

import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayPurchaseVerificationTest {
    @Test
    fun onlyAcceptsAnIntactSignatureMadeByTheConfiguredKey() {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val encoder = Base64.getEncoder()
        val verifier = PlayPurchaseVerifier(encoder.encodeToString(pair.public.encoded), Base64.getDecoder()::decode)
        val payload = """{"productId":"remove_ads","purchaseToken":"fixture"}"""
        val signature = Signature.getInstance("SHA1withRSA").run {
            initSign(pair.private)
            update(payload.toByteArray())
            encoder.encodeToString(sign())
        }
        assertTrue(verifier.verify(payload, signature))
        assertFalse(verifier.verify(payload.replace("remove_ads", "another_product"), signature))
        assertFalse(verifier.verify(payload, "invalid"))
        assertFalse(PlayPurchaseVerifier("", Base64.getDecoder()::decode).verify(payload, signature))
    }

    @Test
    fun paidRequiresVerificationAndAuthoritativeAbsenceRevokesIt() {
        assertEquals(AdEntitlement.Paid, resolveEntitlement(AdEntitlement.Unknown, OwnedPurchase.Verified))
        assertEquals(AdEntitlement.Free, resolveEntitlement(AdEntitlement.Unknown, OwnedPurchase.Pending))
        assertEquals(AdEntitlement.Unknown, resolveEntitlement(AdEntitlement.Free, OwnedPurchase.Unverified))
        assertEquals(AdEntitlement.Paid, resolveEntitlement(AdEntitlement.Paid, OwnedPurchase.Unverified))
        assertEquals(AdEntitlement.Free, resolveEntitlement(AdEntitlement.Paid, OwnedPurchase.None))
    }

    @Test
    fun incompleteCallbacksCannotRevokeAConfirmedPurchase() {
        assertEquals(AdEntitlement.Paid, resolveEntitlement(AdEntitlement.Paid, OwnedPurchase.None, authoritative = false))
        assertEquals(AdEntitlement.Paid, resolveEntitlement(AdEntitlement.Paid, OwnedPurchase.Pending, authoritative = false))
        assertEquals(AdEntitlement.Unknown, resolveEntitlement(AdEntitlement.Unknown, OwnedPurchase.None, authoritative = false))
    }

}
