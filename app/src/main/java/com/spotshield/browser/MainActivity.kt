package com.spotshield.browser

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.spotshield.browser.media.SpotShieldMediaService
import com.spotshield.browser.ui.ActivityLogsScreen
import com.spotshield.browser.ui.HomeScreen
import com.spotshield.browser.ui.PlayerScreen
import com.spotshield.browser.ui.SettingsScreen
import com.spotshield.browser.ui.theme.SpotShieldTheme
import com.spotshield.browser.ui.theme.SpotSurface
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private var mediaService: SpotShieldMediaService? = null
    private var serviceBound = false

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as SpotShieldMediaService.LocalBinder
            mediaService = binder.getService()
            serviceBound = true
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            mediaService = null
            serviceBound = false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        val app = application as SpotShieldApplication
        if (app.settings.value.backgroundPlaybackEnabled) {
            startPlaybackServiceAndWatchdog()
        }

        setContent {
            SpotShieldTheme {
                val navController = rememberNavController()
                val backStackEntry by navController.currentBackStackEntryAsState()
                val currentRoute = backStackEntry?.destination?.route ?: "player"

                val settings by app.settings.collectAsState()
                val shieldsStats by app.shieldsManager.stats.collectAsState()
                val watchdogStats by app.watchdog.stats.collectAsState()
                val snapshot by app.watchdog.snapshot.collectAsState()
                val logs by app.logStore.logs.collectAsState()
                val pageLoading by app.pageLoading.collectAsState()

                Scaffold(
                    bottomBar = {
                        NavigationBar(containerColor = SpotSurface) {
                            NavigationBarItem(
                                selected = currentRoute == "home",
                                onClick = { navController.navigate("home") { launchSingleTop = true } },
                                icon = { Icon(Icons.Default.Home, contentDescription = "Home") },
                                label = { Text("Home") }
                            )
                            NavigationBarItem(
                                selected = currentRoute == "player",
                                onClick = { navController.navigate("player") { launchSingleTop = true } },
                                icon = { Icon(Icons.Default.PlayArrow, contentDescription = "Player") },
                                label = { Text("Player") }
                            )
                            NavigationBarItem(
                                selected = currentRoute == "logs",
                                onClick = { navController.navigate("logs") { launchSingleTop = true } },
                                icon = { Icon(Icons.AutoMirrored.Filled.List, contentDescription = "Logs") },
                                label = { Text("Logs") }
                            )
                            NavigationBarItem(
                                selected = currentRoute == "settings",
                                onClick = { navController.navigate("settings") { launchSingleTop = true } },
                                icon = { Icon(Icons.Default.Settings, contentDescription = "Settings") },
                                label = { Text("Settings") }
                            )
                        }
                    }
                ) { innerPadding ->
                    NavHost(
                        navController = navController,
                        startDestination = "player",
                        modifier = Modifier.padding(innerPadding)
                    ) {
                        composable("home") {
                            HomeScreen(
                                settings = settings,
                                shieldsStats = shieldsStats,
                                watchdogStats = watchdogStats,
                                snapshot = snapshot,
                                onOpenPlayer = { navController.navigate("player") { launchSingleTop = true } },
                                onStartMonitoring = { startPlaybackServiceAndWatchdog() },
                                onStopMonitoring = { stopPlaybackServiceAndWatchdog() }
                            )
                        }
                        composable("player") {
                            PlayerScreen(
                                webViewController = app.webViewController,
                                isLoading = pageLoading,
                                shieldsEnabled = shieldsStats.enabled,
                                backgroundEnabled = settings.backgroundPlaybackEnabled,
                                watchdogActive = watchdogStats.monitoringActive,
                                onToggleShields = { enabled ->
                                    app.updateSettings { it.copy(shieldsEnabled = enabled) }
                                },
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable("logs") {
                            ActivityLogsScreen(logs = logs)
                        }
                        composable("settings") {
                            SettingsScreen(
                                settings = settings,
                                filterLists = app.filterListManager.lists,
                                customRulesText = app.filterListManager.getCustomRulesText(),
                                onUpdateSettings = { app.updateSettings(it) },
                                onUpdateFilterLists = {
                                    lifecycleScope.launch {
                                        app.filterListManager.updateRemoteLists()
                                        app.shieldsManager.initialize()
                                    }
                                },
                                onSaveCustomRules = { rulesText ->
                                    app.filterListManager.setCustomRules(rulesText)
                                    app.shieldsManager.initialize()
                                },
                                onClearLogs = { app.logStore.clear() }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        (application as SpotShieldApplication).webViewController.onForeground()
    }

    override fun onStop() {
        super.onStop()
        (application as SpotShieldApplication).webViewController.onBackground()
    }

    private fun startPlaybackServiceAndWatchdog() {
        val intent = Intent(this, SpotShieldMediaService::class.java)
        ContextCompat.startForegroundService(this, intent)
        bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
    }

    private fun stopPlaybackServiceAndWatchdog() {
        val app = application as SpotShieldApplication
        app.watchdog.stopMonitoring()
        if (serviceBound) {
            unbindService(serviceConnection)
            serviceBound = false
        }
        stopService(Intent(this, SpotShieldMediaService::class.java))
    }

    override fun onDestroy() {
        super.onDestroy()
        if (serviceBound) {
            unbindService(serviceConnection)
            serviceBound = false
        }
    }
}
