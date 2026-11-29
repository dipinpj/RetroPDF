package org.example.project

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import com.google.android.libraries.ads.mobile.sdk.MobileAds
import com.google.android.libraries.ads.mobile.sdk.common.AdLoadCallback
import com.google.android.libraries.ads.mobile.sdk.common.AdRequest
import com.google.android.libraries.ads.mobile.sdk.common.FullScreenContentError
import com.google.android.libraries.ads.mobile.sdk.common.LoadAdError
import com.google.android.libraries.ads.mobile.sdk.initialization.InitializationConfig
import com.google.android.libraries.ads.mobile.sdk.interstitial.InterstitialAd
import com.google.android.libraries.ads.mobile.sdk.interstitial.InterstitialAdEventCallback
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform

internal class AndroidExportAds(
    private val activity: ComponentActivity,
    private val session: ExportAdSession,
) {
    private companion object {
        val sdkInitializationLock = Any()
    }

    private val appId = BuildConfig.ADMOB_APP_ID
    private val unitId = BuildConfig.ADMOB_INTERSTITIAL_ID
    private val consent by lazy { UserMessagingPlatform.getConsentInformation(activity.applicationContext) }
    private var destroyed = false
    private var home = false
    private var consentStarted = false
    private var formPending = false
    private var formShowing = false
    private var consentChecked = false
    private var initializing = false
    private var loading = false
    private var showing = false
    private var billingSheet = false
    private var generation = 0
    private var loaded: InterstitialAd? = null
    private var loadedAt = 0L

    var privacyOptionsRequired by mutableStateOf(false)
        private set

    fun onForeground() {
        if (destroyed || appId.isEmpty() || !foreground()) return
        if (!consentStarted) {
            consentStarted = true
            consent.requestConsentInfoUpdate(
                activity,
                ConsentRequestParameters.Builder().build(),
                {
                    if (!destroyed) {
                        updatePrivacyOptions()
                        formPending = true
                        presentRequiredForm()
                    }
                },
                { finishConsentCheck() },
            )
        }
        presentRequiredForm()
        preload()
    }

    fun onHomeChanged(visible: Boolean) {
        home = visible
        if (visible) presentRequiredForm()
    }

    fun showPrivacyOptions() {
        if (!privacyOptionsRequired || !foreground() || showing || formShowing || billingSheet) return
        discardPreload()
        formShowing = true
        UserMessagingPlatform.showPrivacyOptionsForm(activity) {
            formShowing = false
            finishConsentCheck()
        }
    }

    fun updateEntitlement(entitlement: AdEntitlement) {
        if (session.entitlement != entitlement) {
            session.updateEntitlement(entitlement)
            discardPreload()
        }
        preload()
    }

    fun canOpenBillingSheet() = foreground() && !showing && !formShowing && !billingSheet

    fun setBillingSheetVisible(visible: Boolean) {
        if (visible == billingSheet) return
        billingSheet = visible
        if (!visible) {
            presentRequiredForm()
            preload()
        }
    }

    fun afterExportReturn() {
        val now = SystemClock.elapsedRealtime()
        val opportunity = session.takeOpportunity(now)
        if (loaded != null && now - loadedAt >= 55 * 60_000) discardPreload()
        val ad = loaded
        if (!opportunity || ad == null || !foreground() || !online() || !canRequestAds() || billingSheet) {
            preload()
            return
        }
        loaded = null
        showing = true
        ad.adEventCallback = object : InterstitialAdEventCallback {
            override fun onAdShowedFullScreenContent() = onMain {
                session.recordDisplay(SystemClock.elapsedRealtime())
            }

            override fun onAdDismissedFullScreenContent() = onMain { endDisplay() }

            override fun onAdFailedToShowFullScreenContent(fullScreenContentError: FullScreenContentError) =
                onMain { endDisplay() }
        }
        try {
            ad.show(activity)
        } catch (_: RuntimeException) {
            endDisplay()
        }
    }

    fun close() {
        destroyed = true
        discardPreload()
    }

    private fun endDisplay() {
        showing = false
        preload()
    }

    private fun presentRequiredForm() {
        if (!formPending || !home || !foreground() || formShowing || showing || billingSheet) return
        formPending = false
        formShowing = true
        UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) {
            formShowing = false
            finishConsentCheck()
        }
    }

    private fun finishConsentCheck() {
        if (destroyed) return
        consentChecked = true
        updatePrivacyOptions()
        preload()
    }

    private fun updatePrivacyOptions() {
        privacyOptionsRequired =
            consent.privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
    }

    private fun preload() {
        if (!canRequestAds() || !foreground() || !online() || loaded != null || loading || initializing) return
        if (!MobileAds.isInitialized) {
            initializing = true
            val context = activity.applicationContext
            Thread {
                val initialized = runCatching {
                    synchronized(sdkInitializationLock) {
                        if (!MobileAds.isInitialized) {
                            MobileAds.initialize(context, InitializationConfig.Builder(appId).build())
                        }
                    }
                }.isSuccess
                onMain {
                    initializing = false
                    if (initialized && MobileAds.isInitialized) preload()
                }
            }.start()
            return
        }
        val request = ++generation
        loading = true
        try {
            InterstitialAd.load(AdRequest.Builder(unitId).build(), object : AdLoadCallback<InterstitialAd> {
                override fun onAdLoaded(ad: InterstitialAd) = onMain {
                    if (request == generation) {
                        loading = false
                        if (canRequestAds()) {
                            loaded = ad
                            loadedAt = SystemClock.elapsedRealtime()
                        }
                    }
                }

                override fun onAdFailedToLoad(adError: LoadAdError) = onMain {
                    if (request == generation) loading = false
                }
            })
        } catch (_: RuntimeException) {
            loading = false
        }
    }

    private fun discardPreload() {
        generation++
        loading = false
        loaded = null
    }

    private fun canRequestAds(): Boolean = !destroyed && appId.isNotEmpty() && unitId.isNotEmpty() &&
        consentChecked && !formPending && !formShowing && !showing && !billingSheet &&
        session.entitlement == AdEntitlement.Free && consent.canRequestAds()

    private fun foreground(): Boolean = !destroyed && !activity.isFinishing && activity.hasWindowFocus() &&
        activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)

    private fun online(): Boolean {
        val connectivity = activity.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        return connectivity.getNetworkCapabilities(connectivity.activeNetwork)
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    }

    private fun onMain(action: () -> Unit) {
        activity.runOnUiThread { if (!destroyed) action() }
    }
}
