package org.example.project

import android.app.Application
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.AtomicFile
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import java.io.File
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

internal data class BillingState(
    val entitlement: AdEntitlement,
    val configured: Boolean,
    val connected: Boolean = false,
    val refreshing: Boolean = true,
    val title: String? = null,
    val price: String? = null,
    val pending: Boolean = false,
    val checkout: Boolean = false,
    val message: String? = null,
)

internal interface BillingRepository : AutoCloseable {
    val state: StateFlow<BillingState>
    fun refresh(restore: Boolean = false)
    fun buy(activity: ComponentActivity)
}

internal class PlayBillingRepository(private val context: Application) : BillingRepository {
    private companion object {
        const val PRODUCT = "remove_ads"
        val acknowledgeDelays = listOf(10_000L, 30_000L, 90_000L)
    }

    private val verifier = PlayPurchaseVerifier(BuildConfig.PLAY_BILLING_PUBLIC_KEY) {
        Base64.decode(it, Base64.DEFAULT)
    }
    private val cache = AtomicFile(File(context.noBackupFilesDir, "play-verified-paid"))
    private val stateFlow = MutableStateFlow(
        BillingState(
            if (verifier.configured && readPaidCache()) AdEntitlement.Paid
            else AdEntitlement.Unknown,
            configured = verifier.configured,
        ),
    )
    override val state: StateFlow<BillingState> = stateFlow
    private val main = Handler(Looper.getMainLooper())
    private val client = BillingClient.newBuilder(context)
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .setListener { result, purchases -> onMain { purchaseUpdated(result, purchases.orEmpty()) } }
        .build()

    private var closed = false
    private var connecting = false
    private var querying = false
    private var restoring = false
    private var refreshAgain = false
    private var purchaseRevision = 0
    private var catalogRevision = 0
    private var offer: BillingFlowParams.ProductDetailsParams? = null
    private val acknowledged = mutableSetOf<String>()
    private val acknowledging = mutableSetOf<String>()
    private var ownedTokens = emptySet<String>()

    override fun refresh(restore: Boolean) {
        if (closed) return
        restoring = restoring || restore
        if (querying) {
            refreshAgain = true
            return
        }
        if (connecting) return
        if (!online()) {
            unavailable()
            return
        }
        clearOffer()
        update { copy(refreshing = true) }
        if (!client.isReady) {
            connecting = true
            client.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) = onMain {
                    connecting = false
                    if (result.responseCode == BillingClient.BillingResponseCode.OK) queryOwnership()
                    else unavailable()
                }

                override fun onBillingServiceDisconnected() = onMain {
                    clearOffer()
                    // Invalidating the catalog also discards its callback, so end that wait here.
                    update { copy(connected = false, refreshing = connecting || querying) }
                }
            })
        } else queryOwnership()
    }

    private fun queryOwnership() {
        querying = true
        val revision = purchaseRevision
        update { copy(connected = true) }
        client.queryPurchasesAsync(
            QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build(),
        ) { result, purchases ->
            onMain {
                querying = false
                if (refreshAgain || revision != purchaseRevision) {
                    refreshAgain = false
                    queryOwnership()
                } else if (result.responseCode == BillingClient.BillingResponseCode.OK && online()) {
                    val wasRestoring = restoring
                    restoring = false
                    applyOwnership(purchases, wasRestoring)
                    if (state.value.entitlement == AdEntitlement.Free && !state.value.pending && verifier.configured) {
                        queryOffer()
                    } else update { copy(refreshing = false) }
                } else unavailable()
            }
        }
    }

    private fun queryOffer() {
        val revision = ++catalogRevision
        val product = QueryProductDetailsParams.Product.newBuilder()
            .setProductId(PRODUCT).setProductType(BillingClient.ProductType.INAPP).build()
        val query = QueryProductDetailsParams.newBuilder().setProductList(listOf(product)).build()
        client.queryProductDetailsAsync(query) { result, details ->
            onMain {
                if (revision != catalogRevision) return@onMain
                val available = if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    details.productDetailsList.firstOrNull { it.productId == PRODUCT }
                } else null
                val purchaseOption = available?.oneTimePurchaseOfferDetailsList?.firstOrNull {
                    it.offerId == null && it.rentalDetails == null && it.preorderDetails == null &&
                        !it.offerToken.isNullOrBlank()
                }
                val token = purchaseOption?.offerToken
                if (available != null && purchaseOption != null && token != null) {
                    offer = BillingFlowParams.ProductDetailsParams.newBuilder()
                        .setProductDetails(available).setOfferToken(token).build()
                    update { copy(title = available.title, price = purchaseOption.formattedPrice, refreshing = false) }
                } else update { copy(refreshing = false) }
            }
        }
    }

    override fun buy(activity: ComponentActivity) {
        val details = offer ?: return
        val current = state.value
        if (current.refreshing || current.checkout || current.pending || current.entitlement != AdEntitlement.Free ||
            activity.isFinishing || !activity.hasWindowFocus() ||
            !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        ) return
        if (!client.isReady || !online()) {
            refresh()
            return
        }
        update { copy(checkout = true, message = null) }
        val result = try {
            client.launchBillingFlow(
                activity, BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(details)).build(),
            )
        } catch (_: RuntimeException) {
            clearOffer()
            update { copy(checkout = false, message = "Google Play could not open the purchase screen.") }
            return
        }
        if (result.responseCode != BillingClient.BillingResponseCode.OK) purchaseUpdated(result, emptyList())
    }

    private fun purchaseUpdated(result: BillingResult, purchases: List<Purchase>) {
        update { copy(checkout = false) }
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                purchaseRevision++
                if (purchases.any(::isMatching)) applyOwnership(purchases, authoritative = false)
                refresh()
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> update { copy(message = "Purchase canceled.") }
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                update { copy(message = "Google Play reports that you already own this product. Checking your purchase…") }
                refresh(restore = true)
            }
            else -> {
                clearOffer()
                update { copy(message = "Purchase unavailable. Try again or restore purchases.") }
            }
        }
    }

    private fun isMatching(purchase: Purchase) =
        purchase.packageName == context.packageName && PRODUCT in purchase.products && purchase.purchaseToken.isNotBlank()

    private fun applyOwnership(purchases: List<Purchase>, wasRestoring: Boolean = false, authoritative: Boolean = true) {
        val matching = purchases.filter(::isMatching)
        val purchased = matching.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }
        val verified = purchased.filter { verifier.verify(it.originalJson, it.signature) }
        val evidence = when {
            verified.isNotEmpty() -> OwnedPurchase.Verified
            purchased.isNotEmpty() -> OwnedPurchase.Unverified
            matching.any { it.purchaseState == Purchase.PurchaseState.PENDING } -> OwnedPurchase.Pending
            else -> OwnedPurchase.None
        }
        val current = state.value.entitlement
        val resolved = resolveEntitlement(current, evidence, authoritative)
        if (evidence == OwnedPurchase.Verified || authoritative && resolved == AdEntitlement.Free) {
            writePaidCache(resolved == AdEntitlement.Paid)
            ownedTokens = verified.map { it.purchaseToken }.toSet()
        }
        val message = when (evidence) {
            OwnedPurchase.Verified -> if (wasRestoring) "Purchase restored. Ads are removed." else "Purchase verified. Ads are removed."
            OwnedPurchase.Pending -> "Payment pending. Google Play will update the purchase when payment clears."
            OwnedPurchase.Unverified -> "Purchase could not be verified. Try restoring purchases later."
            OwnedPurchase.None -> when {
                wasRestoring -> "No purchase found for the current Google Play account."
                state.value.pending -> "The pending purchase is no longer active."
                current == AdEntitlement.Paid -> "Google Play no longer reports an active purchase for this account."
                else -> state.value.message
            }
        }
        update { copy(entitlement = resolved, pending = evidence == OwnedPurchase.Pending, message = message) }
        verified.forEach { purchase ->
            if (purchase.isAcknowledged) acknowledged.add(purchase.purchaseToken)
            else acknowledge(purchase.purchaseToken)
        }
    }

    private fun acknowledge(token: String, attempt: Int = 0) {
        if (closed || token !in ownedTokens || token in acknowledged || !acknowledging.add(token)) return
        client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(token).build()) { result ->
            onMain {
                if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    acknowledged.add(token)
                    acknowledging.remove(token)
                } else if (attempt < acknowledgeDelays.size && result.responseCode in setOf(
                    BillingClient.BillingResponseCode.NETWORK_ERROR, BillingClient.BillingResponseCode.SERVICE_DISCONNECTED,
                    BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE, BillingClient.BillingResponseCode.ERROR,
                )) {
                    main.postDelayed({
                        acknowledging.remove(token)
                        acknowledge(token, attempt + 1)
                    }, acknowledgeDelays[attempt])
                } else acknowledging.remove(token)
            }
        }
    }

    private fun readPaidCache(): Boolean = try {
        cache.readFully().contentEquals(byteArrayOf(1))
    } catch (_: IOException) {
        false
    }

    private fun writePaidCache(paid: Boolean) {
        if (readPaidCache() == paid) return
        val output = try {
            cache.startWrite()
        } catch (_: IOException) {
            return
        }
        try {
            output.write(if (paid) 1 else 0)
            cache.finishWrite(output)
        } catch (_: IOException) {
            cache.failWrite(output)
        }
    }

    private fun online(): Boolean {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        return connectivity?.getNetworkCapabilities(connectivity.activeNetwork)
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    }

    private fun unavailable() {
        restoring = false
        clearOffer()
        update { copy(connected = false, refreshing = false, message = "Google Play is unavailable. Restore purchases to try again.") }
    }

    private fun clearOffer() {
        ++catalogRevision
        offer = null
        update { copy(title = null, price = null) }
    }

    private inline fun update(transform: BillingState.() -> BillingState) {
        stateFlow.value = stateFlow.value.transform()
    }

    private fun onMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            if (!closed) action()
        } else main.post { if (!closed) action() }
    }

    override fun close() {
        closed = true
        main.removeCallbacksAndMessages(null)
        client.endConnection()
    }
}
