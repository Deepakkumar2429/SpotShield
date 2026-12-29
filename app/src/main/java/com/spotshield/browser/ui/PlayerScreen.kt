package com.spotshield.browser.ui

import android.view.ViewGroup
import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.spotshield.browser.browser.SpotShieldWebViewController
import com.spotshield.browser.ui.theme.SpotGreen
import com.spotshield.browser.ui.theme.SpotSurface
import com.spotshield.browser.ui.theme.SpotTextSecondary

@Composable
fun PlayerScreen(
    webViewController: SpotShieldWebViewController,
    isLoading: Boolean,
    shieldsEnabled: Boolean,
    backgroundEnabled: Boolean,
    watchdogActive: Boolean,
    onToggleShields: (Boolean) -> Unit,
    onBack: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        // Top Browser Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SpotSurface)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Column {
                    Text("Spotify Web Player", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "BG: ${if (backgroundEnabled) "ON" else "OFF"} • WD: ${if (watchdogActive) "ON" else "OFF"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = SpotTextSecondary
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Shield,
                    contentDescription = "Shields",
                    tint = if (shieldsEnabled) SpotGreen else SpotTextSecondary
                )
                Switch(
                    checked = shieldsEnabled,
                    onCheckedChange = onToggleShields,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.Black,
                        checkedTrackColor = SpotGreen
                    )
                )
                IconButton(onClick = { webViewController.reload() }) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                }
            }
        }

        if (isLoading) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = SpotGreen
            )
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    WebView(context).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        webViewController.attach(this)
                    }
                }
            )
        }
    }
}
