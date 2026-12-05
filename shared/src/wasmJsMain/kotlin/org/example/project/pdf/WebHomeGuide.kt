@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package org.example.project.pdf

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@JsFun("() => ['localhost', '127.0.0.1', '[::1]'].includes(location.hostname) && new URLSearchParams(location.search).get('test-ads') === '1'")
private external fun showLocalTestAd(): Boolean

@Composable
internal fun WebHomeGuide(wide: Boolean) {
    val showAd = remember { showLocalTestAd() }
    if (showAd) TestAdvertisement(if (wide) Modifier.widthIn(max = 728.dp).fillMaxWidth() else Modifier.fillMaxWidth())
}

@Composable
private fun TestAdvertisement(modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier.heightIn(min = 132.dp),
        color = colors.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text("Advertisements", style = MaterialTheme.typography.labelMedium)
            Text("Test ad placement", style = MaterialTheme.typography.titleMedium)
        }
    }
}
