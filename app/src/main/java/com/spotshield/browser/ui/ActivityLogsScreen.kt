package com.spotshield.browser.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.spotshield.browser.logging.ActivityLogEntry
import com.spotshield.browser.ui.theme.SpotGreen
import com.spotshield.browser.ui.theme.SpotSurface
import com.spotshield.browser.ui.theme.SpotTextSecondary

@Composable
fun ActivityLogsScreen(logs: List<ActivityLogEntry>) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Activity Logs", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(
            text = "Local diagnostics only. Passwords, tokens, and cookies are never logged.",
            style = MaterialTheme.typography.bodySmall,
            color = SpotTextSecondary
        )

        if (logs.isEmpty()) {
            Text(
                text = "No activity recorded yet.",
                style = MaterialTheme.typography.bodyMedium,
                color = SpotTextSecondary,
                modifier = Modifier.padding(top = 24.dp)
            )
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(logs, key = { it.id }) { entry ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = SpotSurface),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(
                                    text = "${entry.category.name} • ${entry.playbackState}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SpotGreen,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = entry.formattedTime(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SpotTextSecondary
                                )
                            }
                            if (!entry.trackName.isNullOrBlank()) {
                                Text(
                                    text = "Track: ${entry.trackName}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            Text(entry.message, style = MaterialTheme.typography.bodySmall)
                            if (!entry.reason.isNullOrBlank()) {
                                Text(
                                    text = "Reason: ${entry.reason}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SpotTextSecondary
                                )
                            }
                            if (entry.recoveryAttempt != null) {
                                Text(
                                    text = "Recovery Attempt #${entry.recoveryAttempt} • Result: ${
                                        when (entry.recoverySuccess) {
                                            true -> "Succeeded"
                                            false -> "Failed"
                                            null -> "In Progress"
                                        }
                                    }",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SpotGreen
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
