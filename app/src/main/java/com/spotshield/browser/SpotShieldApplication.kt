package com.spotshield.browser

import android.app.Application
import com.spotshield.browser.browser.SpotShieldWebViewController
import com.spotshield.browser.data.SpotShieldSettings
import com.spotshield.browser.logging.ActivityLogStore
import com.spotshield.browser.shields.BraveShieldsManager
import com.spotshield.browser.shields.FilterListManager
import com.spotshield.browser.watchdog.BackgroundPlaybackWatchdog
import com.spotshield.browser.watchdog.SequentialRecoveryManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class SpotShieldApplication : Application() {

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _settings = MutableStateFlow(SpotShieldSettings())
    val settings: StateFlow<SpotShieldSettings> = _settings.asStateFlow()

    val logStore = ActivityLogStore()
    lateinit var filterListManager: FilterListManager
        private set
    lateinit var shieldsManager: BraveShieldsManager
        private set
    lateinit var watchdog: BackgroundPlaybackWatchdog
        private set
    lateinit var webViewController: SpotShieldWebViewController
        private set

    private val _pageLoading = MutableStateFlow(false)
    val pageLoading: StateFlow<Boolean> = _pageLoading.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        filterListManager = FilterListManager(this)
        shieldsManager = BraveShieldsManager(filterListManager).apply {
            initialize()
        }

        // Automatically fetch EasyList & EasyPrivacy on first launch if not cached yet
        appScope.launch(Dispatchers.IO) {
            val cacheDir = java.io.File(filesDir, "filter_lists")
            val hasEasyList = java.io.File(cacheDir, "easylist.txt").exists()
            val hasEasyPrivacy = java.io.File(cacheDir, "easyprivacy.txt").exists()
            if (!hasEasyList || !hasEasyPrivacy) {
                filterListManager.updateRemoteLists().onSuccess { updated ->
                    if (updated > 0) {
                        shieldsManager.initialize()
                    }
                }
            }
        }

        // RecoveryManager uses a late-bound WebViewController via a delegate
        lateinit var recoveryManager: SequentialRecoveryManager
        lateinit var controller: SpotShieldWebViewController

        recoveryManager = SequentialRecoveryManager(
            logStore = logStore,
            executor = object : com.spotshield.browser.watchdog.RecoveryActionExecutor {
                override suspend fun attemptMediaSessionResume() = controller.attemptMediaSessionResume()
                override suspend fun attemptBrowserLevelResume() = controller.attemptBrowserLevelResume()
                override fun currentPlaybackPositionMs() = controller.currentPlaybackPositionMs()
                override fun isCurrentlyPlaying() = controller.isCurrentlyPlaying()
            }
        )

        watchdog = BackgroundPlaybackWatchdog(
            logStore = logStore,
            recoveryManager = recoveryManager,
            settingsProvider = { _settings.value }
        )

        controller = SpotShieldWebViewController(
            shieldsManager = shieldsManager,
            watchdog = watchdog,
            logStore = logStore,
            scope = appScope,
            onLoadingChanged = { loading -> _pageLoading.value = loading }
        )
        webViewController = controller
    }

    fun updateSettings(transform: (SpotShieldSettings) -> SpotShieldSettings) {
        _settings.update(transform)
        shieldsManager.setEnabled(_settings.value.shieldsEnabled)
    }
}
