package org.example.project

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

@Composable
internal fun BillingSettings(state: BillingState, buy: () -> Unit, restore: () -> Unit) {
    if (!state.configured) {
        Text("Google Play purchases are unavailable in this build.")
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            state.entitlement == AdEntitlement.Paid -> Text("Ads removed")
            state.pending -> Text("Payment pending")
            state.checkout -> Text("Waiting for Google Play…")
            state.refreshing -> Text("Checking Google Play…")
            state.price != null && state.title != null -> {
                Text(state.title)
                Button(onClick = buy) { Text("Remove ads · ${state.price}") }
            }
            else -> Text("Remove ads is currently unavailable.")
        }
        OutlinedButton(onClick = restore, enabled = !state.refreshing && !state.checkout) {
            Text("Restore purchases")
        }
        state.message?.let { Text(it) }
    }
}
