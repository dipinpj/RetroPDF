package org.example.project

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import org.example.project.pdf.AndroidSplitWorkflow

class MainActivity : ComponentActivity() {
    private val adSession by viewModels<ExportAdSession>()
    private val billing by viewModels<BillingViewModel>()
    private lateinit var ads: AndroidExportAds

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        ads = AndroidExportAds(this, adSession)

        lifecycleScope.launch {
            billing.state.collect { state ->
                ads.updateEntitlement(
                    adEntitlementForBuild(state.entitlement, BuildConfig.DEBUG && BuildConfig.PLAY_BILLING_PUBLIC_KEY.isBlank()),
                )
                ads.setBillingSheetVisible(state.checkout)
            }
        }

        setContent {
            val billingState by billing.state.collectAsState()
            AndroidSplitWorkflow(
                systemBarAppearance = { dark ->
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = !dark
                        isAppearanceLightNavigationBars = !dark
                    }
                },
                onExportCompleted = adSession::recordExport,
                onCompletedExportHome = ads::afterExportReturn,
                openPrivacyOptions = if (ads.privacyOptionsRequired) ads::showPrivacyOptions else null,
                onHomeChanged = ads::onHomeChanged,
                homeSettings = {
                    BillingSettings(
                        billingState,
                        buy = {
                            if (ads.canOpenBillingSheet()) billing.buy(this)
                        },
                        restore = billing::restore,
                    )
                },
            )
        }
    }

    override fun onResume() {
        super.onResume()
        billing.refresh()
        ads.onForeground()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && ::ads.isInitialized) ads.onForeground()
    }

    override fun onDestroy() {
        ads.close()
        super.onDestroy()
    }
}
