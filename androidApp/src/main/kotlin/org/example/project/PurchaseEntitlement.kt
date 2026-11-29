package org.example.project

internal enum class OwnedPurchase { None, Pending, Verified, Unverified }

internal fun resolveEntitlement(
    current: AdEntitlement,
    purchase: OwnedPurchase,
    authoritative: Boolean = true,
): AdEntitlement = when {
    purchase == OwnedPurchase.Verified -> AdEntitlement.Paid
    !authoritative && (purchase == OwnedPurchase.None || current == AdEntitlement.Paid) -> current
    purchase == OwnedPurchase.Unverified -> if (current == AdEntitlement.Paid) current else AdEntitlement.Unknown
    else -> AdEntitlement.Free
}
