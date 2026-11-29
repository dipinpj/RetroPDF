package org.example.project

import androidx.lifecycle.ViewModel

internal enum class AdEntitlement { Unknown, Free, Paid }

internal fun adEntitlementForBuild(entitlement: AdEntitlement, demoWithoutBilling: Boolean): AdEntitlement =
    if (demoWithoutBilling && entitlement == AdEntitlement.Unknown) AdEntitlement.Free else entitlement

/** Kept across activity recreation. Times are elapsed realtime milliseconds. */
internal class ExportAdSession : ViewModel() {
    var entitlement = AdEntitlement.Unknown
        private set
    private var successfulExports = 0
    private var freshExport = false
    private var lastDisplay: Long? = null

    fun updateEntitlement(value: AdEntitlement) {
        if (entitlement == value) return
        entitlement = value
        successfulExports = 0
        freshExport = false
    }

    fun recordExport() {
        if (entitlement != AdEntitlement.Free) return
        successfulExports = (successfulExports + 1).coerceAtMost(3)
        freshExport = true
    }

    fun takeOpportunity(now: Long): Boolean {
        val eligible = freshExport && entitlement == AdEntitlement.Free && successfulExports >= 3 &&
            (lastDisplay?.let { now - it >= 5 * 60_000 } ?: true)
        freshExport = false
        return eligible
    }

    fun recordDisplay(now: Long) {
        successfulExports = 0
        lastDisplay = now
    }
}
