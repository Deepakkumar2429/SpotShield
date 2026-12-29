package com.spotshield.browser.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.spotshield.browser.data.SpotShieldSettings
import com.spotshield.browser.shields.ShieldsStats
import com.spotshield.browser.ui.theme.SpotGreen
import com.spotshield.browser.ui.theme.SpotSurface
import com.spotshield.browser.ui.theme.SpotSurfaceVariant
import com.spotshield.browser.ui.theme.SpotTextSecondary
import com.spotshield.browser.watchdog.PlaybackSnapshot
import com.spotshield.browser.watchdog.WatchdogStats

@Composable
fun HomeScreen(
    settings: SpotShieldSettings,
    shieldsStats: ShieldsStats,
    watchdogStats: WatchdogStats,
    snapshot: PlaybackSnapshot,
    onOpenPlayer: () -> Unit,
    onStartMonitoring: () -> Unit,
    onStopMonitoring: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Logo & Title
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(SpotGreen.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Shield,
                    contentDescription = "SpotShield Logo",
                    tint = SpotGreen,
                    modifier = Modifier.size(28.dp)
                )
            }
            Column {
                Text(
                    text = "SpotShield",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Music Browser • Brave Shields • Watchdog",
                    style = MaterialTheme.typography.bodySmall,
                    color = SpotTextSecondary
                )
            }
        }

        // Open Spotify Web Player CTA
        Button(
            onClick = onOpenPlayer,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = SpotGreen, contentColor = Color.Black)
        ) {
            Icon(Icons.Default.PlayArrow, contentDescription = null)
            Spacer(Modifier.size(8.dp))
            Text("Open Spotify Web Player", fontWeight = FontWeight.Bold)
        }

        // Current Track Card
        Card(
            colors = CardDefaults.cardColors(containerColor = SpotSurface),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Now Playing", style = MaterialTheme.typography.labelMedium, color = SpotGreen)
                Text(
                    text = snapshot.trackTitle.ifBlank { "No active track" },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = snapshot.artistName.ifBlank { "Open Spotify Web Player to start music" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = SpotTextSecondary
                )
                Text(
                    text = "State: ${watchdogStats.state.name}",
                    style = MaterialTheme.typography.labelSmall,
                    color = SpotGreen
                )
            }
        }

        // Status Pills
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatusCard("Shields", if (shieldsStats.enabled) "ON" else "OFF", Modifier.weight(1f))
            StatusCard("Background", if (settings.backgroundPlaybackEnabled) "ON" else "OFF", Modifier.weight(1f))
            StatusCard("Watchdog", if (watchdogStats.monitoringActive) "ACTIVE" else "IDLE", Modifier.weight(1f))
        }

        // Start / Stop Monitoring
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onStartMonitoring,
                enabled = !watchdogStats.monitoringActive,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = SpotGreen, contentColor = Color.Black)
            ) {
                Text("Start Monitoring")
            }
            OutlinedButton(
                onClick = onStopMonitoring,
                enabled = watchdogStats.monitoringActive,
                modifier = Modifier.weight(1f)
            ) {
                Text("Stop Monitoring")
            }
        }

        // Metrics Grid
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MetricCard("Blocked Requests", shieldsStats.blockedCount.toString(), Modifier.weight(1f))
            MetricCard("Interruptions", watchdogStats.interruptionCount.toString(), Modifier.weight(1f))
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MetricCard("Recovered", watchdogStats.successfulRecoveryCount.toString(), Modifier.weight(1f))
            MetricCard("Failed Recoveries", watchdogStats.failedRecoveryCount.toString(), Modifier.weight(1f))
        }
    }
}

@Composable
private fun StatusCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = SpotSurfaceVariant),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = SpotTextSecondary)
            Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = SpotGreen)
        }
    }
}

@Composable
private fun MetricCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = SpotSurface),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = SpotGreen)
            Text(label, style = MaterialTheme.typography.bodySmall, color = SpotTextSecondary)
        }
    }
}
