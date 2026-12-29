package com.spotshield.browser.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.spotshield.browser.data.SpotShieldSettings
import com.spotshield.browser.shields.FilterListSpec
import com.spotshield.browser.ui.theme.SpotGreen
import com.spotshield.browser.ui.theme.SpotSurface
import com.spotshield.browser.ui.theme.SpotTextSecondary
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    settings: SpotShieldSettings,
    filterLists: List<FilterListSpec>,
    customRulesText: String,
    onUpdateSettings: ((SpotShieldSettings) -> SpotShieldSettings) -> Unit,
    onUpdateFilterLists: () -> Unit,
    onSaveCustomRules: (String) -> Unit,
    onClearLogs: () -> Unit
) {
    val context = LocalContext.current
    var customRulesDraft by remember(customRulesText) { mutableStateOf(customRulesText) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)

        Card(colors = CardDefaults.cardColors(containerColor = SpotSurface), shape = RoundedCornerShape(14.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingToggle("Enable Brave Shields", settings.shieldsEnabled) { enabled ->
                    onUpdateSettings { it.copy(shieldsEnabled = enabled) }
                }
                SettingToggle("Enable Background Playback", settings.backgroundPlaybackEnabled) { enabled ->
                    onUpdateSettings { it.copy(backgroundPlaybackEnabled = enabled) }
                }
                SettingToggle("Enable Playback Watchdog", settings.watchdogEnabled) { enabled ->
                    onUpdateSettings { it.copy(watchdogEnabled = enabled) }
                }
                SettingToggle("Enable Automatic Recovery", settings.autoRecoveryEnabled) { enabled ->
                    onUpdateSettings { it.copy(autoRecoveryEnabled = enabled) }
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = SpotSurface), shape = RoundedCornerShape(14.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Watchdog & Recovery Timings", style = MaterialTheme.typography.titleMedium, color = SpotGreen)

                SettingSlider("Playback Stall Detection", "${settings.stallDetectionSeconds}s", settings.stallDetectionSeconds.toFloat(), 5f..30f) { v ->
                    onUpdateSettings { it.copy(stallDetectionSeconds = v.roundToInt()) }
                }
                SettingSlider("Track Transition Grace", "${settings.transitionGraceSeconds}s", settings.transitionGraceSeconds.toFloat(), 2f..15f) { v ->
                    onUpdateSettings { it.copy(transitionGraceSeconds = v.roundToInt()) }
                }
                SettingSlider("Recovery Delay", "${settings.recoveryDelaySeconds}s", settings.recoveryDelaySeconds.toFloat(), 1f..10f) { v ->
                    onUpdateSettings { it.copy(recoveryDelaySeconds = v.roundToInt()) }
                }
                SettingSlider("Max Retry Attempts", "${settings.maxRecoveryAttempts}", settings.maxRecoveryAttempts.toFloat(), 1f..6f) { v ->
                    onUpdateSettings { it.copy(maxRecoveryAttempts = v.roundToInt()) }
                }
                SettingSlider("Recovery Cooldown", "${settings.recoveryCooldownSeconds}s", settings.recoveryCooldownSeconds.toFloat(), 10f..120f) { v ->
                    onUpdateSettings { it.copy(recoveryCooldownSeconds = v.roundToInt()) }
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = SpotSurface), shape = RoundedCornerShape(14.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Filter-List Management", style = MaterialTheme.typography.titleMedium, color = SpotGreen)
                filterLists.forEach { spec ->
                    Text(
                        text = "• ${spec.name} (${if (spec.enabled) "Enabled" else "Disabled"}, ${spec.ruleCount} rules)",
                        style = MaterialTheme.typography.bodySmall,
                        color = SpotTextSecondary
                    )
                }
                Button(
                    onClick = onUpdateFilterLists,
                    colors = ButtonDefaults.buttonColors(containerColor = SpotGreen, contentColor = Color.Black),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Update Filter Lists")
                }

                OutlinedTextField(
                    value = customRulesDraft,
                    onValueChange = { customRulesDraft = it },
                    label = { Text("Custom Filter Rules (ABP syntax)") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3
                )
                OutlinedButton(
                    onClick = { onSaveCustomRules(customRulesDraft) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Apply Custom Rules")
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = SpotSurface), shape = RoundedCornerShape(14.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Battery Optimization Guidance", style = MaterialTheme.typography.titleMedium, color = SpotGreen)
                Text(
                    text = "For uninterrupted screen-off playback, set SpotShield's battery usage to Unrestricted in Android Settings.",
                    style = MaterialTheme.typography.bodySmall,
                    color = SpotTextSecondary
                )
                OutlinedButton(
                    onClick = {
                        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.fromParts("package", context.packageName, null)
                        }
                        context.startActivity(intent)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Open App Battery Settings")
                }
            }
        }

        OutlinedButton(
            onClick = onClearLogs,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Clear Activity Logs")
        }
    }
}

@Composable
private fun SettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = SpotGreen)
        )
    }
}

@Composable
private fun SettingSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            Text(valueText, style = MaterialTheme.typography.bodySmall, color = SpotGreen, fontWeight = FontWeight.Bold)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(thumbColor = SpotGreen, activeTrackColor = SpotGreen)
        )
    }
}
