package org.example.project

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportAdSessionTest {
    @Test
    fun debugWithoutBillingCanTestAdsAndStillHonorsPaid() {
        assertEquals(AdEntitlement.Free, adEntitlementForBuild(AdEntitlement.Unknown, demoWithoutBilling = true))
        assertEquals(AdEntitlement.Paid, adEntitlementForBuild(AdEntitlement.Paid, demoWithoutBilling = true))
        assertEquals(AdEntitlement.Unknown, adEntitlementForBuild(AdEntitlement.Unknown, demoWithoutBilling = false))
    }

    @Test
    fun allowsOneOpportunityPerFreshReturnAndCapsActualDisplays() {
        val session = ExportAdSession()
        session.updateEntitlement(AdEntitlement.Free)
        assertFalse(session.takeOpportunity(100))
        repeat(2) {
            session.recordExport()
            assertFalse(session.takeOpportunity(100))
        }
        session.recordExport()
        assertTrue(session.takeOpportunity(100))
        assertFalse(session.takeOpportunity(100))
        session.recordDisplay(100)
        repeat(3) { session.recordExport() }
        assertFalse(session.takeOpportunity(300_099))
        assertFalse(session.takeOpportunity(300_100))
        session.recordExport()
        assertTrue(session.takeOpportunity(300_100))
    }

    @Test
    fun unavailableAdDoesNotChargeDisplayBudget() {
        val session = ExportAdSession()
        session.updateEntitlement(AdEntitlement.Free)
        repeat(3) { session.recordExport() }
        assertTrue(session.takeOpportunity(100))
        assertFalse(session.takeOpportunity(101))
        session.recordExport()
        assertTrue(session.takeOpportunity(102))
    }

    @Test
    fun paidAndUnknownSuppressAdsAndInvalidatePriorExports() {
        val session = ExportAdSession()
        session.updateEntitlement(AdEntitlement.Free)
        repeat(3) { session.recordExport() }
        for (entitlement in listOf(AdEntitlement.Paid, AdEntitlement.Unknown)) {
            session.updateEntitlement(entitlement)
            repeat(3) { session.recordExport() }
            assertFalse(session.takeOpportunity(100))
        }
        session.updateEntitlement(AdEntitlement.Free)
        session.recordExport()
        assertFalse(session.takeOpportunity(100))
    }
}
