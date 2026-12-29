package com.spotshield.browser.watchdog

import com.spotshield.browser.data.SpotShieldSettings
import com.spotshield.browser.logging.ActivityLogStore
import com.spotshield.browser.logging.LogCategory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Event-driven Background Playback Watchdog.
 *
 * Classifies playback into 9 states, distinguishes intentional user pauses from
 * unexpected interruptions, monitors track transitions & stalls, and invokes
 * [SequentialRecoveryManager] within configured limits.
 */
class BackgroundPlaybackWatchdog(
    private val logStore: ActivityLogStore,
    private val recoveryManager: SequentialRecoveryManager,
    private val settingsProvider: () -> SpotShieldSettings
) {
    private val _snapshot = MutableStateFlow(PlaybackSnapshot())
    val snapshot: StateFlow<PlaybackSnapshot> = _snapshot.asStateFlow()

    private val _stats = MutableStateFlow(WatchdogStats())
    val stats: StateFlow<WatchdogStats> = _stats.asStateFlow()

    private var monitorJob: Job? = null
    private var lastProgressAtMs: Long = 0L
    private var lastProgressPositionMs: Long = -1L
    private var trackTransitionStartedAtMs: Long? = null
    private var userPaused: Boolean = false
    private var recoveryInFlight: Boolean = false

    fun startMonitoring(scope: CoroutineScope) {
        if (_stats.value.monitoringActive) return
        _stats.update { it.copy(monitoringActive = true) }
        logStore.add(
            LogCategory.PLAYBACK_STATE,
            _stats.value.state.name,
            "Playback Watchdog started"
        )
        monitorJob = scope.launch {
            while (isActive) {
                delay(2_000L)
                onEvent(PlaybackEvent.Tick(System.currentTimeMillis()), scope)
            }
        }
    }

    fun stopMonitoring() {
        monitorJob?.cancel()
        monitorJob = null
        _stats.update { it.copy(monitoringActive = false) }
        logStore.add(
            LogCategory.PLAYBACK_STATE,
            _stats.value.state.name,
            "Playback Watchdog stopped"
        )
    }

    suspend fun onEvent(event: PlaybackEvent, scope: CoroutineScope? = null) {
        val settings = settingsProvider()
        when (event) {
            is PlaybackEvent.UserPause -> {
                userPaused = true
                trackTransitionStartedAtMs = null
                _snapshot.update { it.copy(isPlayerPlaying = false, updatedAtMs = event.timestampMs) }
                transitionState(WatchdogPlaybackState.PAUSED_BY_USER, "User paused playback", event.timestampMs)
                recoveryManager.resetAttempts()
            }

            is PlaybackEvent.UserPlay -> {
                userPaused = false
                trackTransitionStartedAtMs = null
                lastProgressAtMs = event.timestampMs
                _snapshot.update { it.copy(isPlayerPlaying = true, updatedAtMs = event.timestampMs) }
                transitionState(WatchdogPlaybackState.PLAYING, "User started/resumed playback", event.timestampMs)
            }

            is PlaybackEvent.TrackChanged -> {
                val previousTrack = _snapshot.value.trackTitle
                _snapshot.update {
                    it.copy(
                        trackTitle = event.title,
                        artistName = event.artist,
                        durationMs = event.durationMs,
                        albumArtUrl = event.albumArtUrl,
                        updatedAtMs = event.timestampMs
                    )
                }
                if (previousTrack.isNotBlank() && previousTrack != event.title) {
                    logStore.add(
                        LogCategory.TRACK_TRANSITION,
                        _stats.value.state.name,
                        "Track changed to ${event.title}",
                        trackName = event.title,
                        timestampMs = event.timestampMs
                    )
                }
                trackTransitionStartedAtMs = null
                lastProgressPositionMs = -1L
                lastProgressAtMs = event.timestampMs
            }

            is PlaybackEvent.TrackEnded -> {
                if (!userPaused) {
                    trackTransitionStartedAtMs = event.timestampMs
                    _snapshot.update { it.copy(isPlayerPlaying = false, updatedAtMs = event.timestampMs) }
                    transitionState(WatchdogPlaybackState.TRACK_TRANSITION, "Track ended; waiting for next track", event.timestampMs)
                }
            }

            is PlaybackEvent.ProgressUpdated -> {
                val prevPos = lastProgressPositionMs
                _snapshot.update {
                    it.copy(
                        positionMs = event.positionMs,
                        durationMs = event.durationMs,
                        isPlayerPlaying = event.isPlaying,
                        isBuffering = event.isBuffering,
                        updatedAtMs = event.timestampMs
                    )
                }

                if (event.isPlaying && !event.isBuffering) {
                    userPaused = false
                    trackTransitionStartedAtMs = null
                    if (event.positionMs != prevPos || prevPos < 0L) {
                        lastProgressPositionMs = event.positionMs
                        lastProgressAtMs = event.timestampMs
                    }
                    if (_stats.value.state != WatchdogPlaybackState.PLAYING) {
                        transitionState(WatchdogPlaybackState.PLAYING, "Playback active", event.timestampMs)
                    }
                } else if (event.isBuffering && !userPaused) {
                    transitionState(WatchdogPlaybackState.BUFFERING, "Player buffering", event.timestampMs)
                }
            }

            is PlaybackEvent.BufferingChanged -> {
                _snapshot.update { it.copy(isBuffering = event.buffering, updatedAtMs = event.timestampMs) }
                if (event.buffering && !userPaused) {
                    transitionState(WatchdogPlaybackState.BUFFERING, "Buffering started", event.timestampMs)
                }
            }

            is PlaybackEvent.MediaSessionStateChanged -> {
                _snapshot.update { it.copy(mediaSessionActive = event.active, updatedAtMs = event.timestampMs) }
            }

            is PlaybackEvent.AudioFocusChanged -> {
                _snapshot.update { it.copy(audioFocusState = event.focusState, updatedAtMs = event.timestampMs) }
                if (event.focusState == AudioFocusState.PERMANENT_LOSS) {
                    userPaused = true
                    transitionState(WatchdogPlaybackState.PAUSED_BY_USER, "Permanent audio focus loss", event.timestampMs)
                }
            }

            is PlaybackEvent.NetworkChanged -> {
                val wasOffline = !_snapshot.value.networkAvailable
                _snapshot.update { it.copy(networkAvailable = event.available, updatedAtMs = event.timestampMs) }
                if (!event.available) {
                    transitionState(WatchdogPlaybackState.NETWORK_UNAVAILABLE, "Network disconnected", event.timestampMs)
                } else if (wasOffline && !userPaused && _stats.value.state == WatchdogPlaybackState.NETWORK_UNAVAILABLE) {
                    logStore.add(
                        LogCategory.PLAYBACK_STATE,
                        WatchdogPlaybackState.UNEXPECTED_STOP.name,
                        "Network restored; checking playback",
                        trackName = _snapshot.value.trackTitle,
                        timestampMs = event.timestampMs
                    )
                    triggerUnexpectedStop("Network reconnected after outage", event.timestampMs, settings, scope)
                }
            }

            is PlaybackEvent.ScreenStateChanged -> {
                _snapshot.update { it.copy(screenOn = event.screenOn, updatedAtMs = event.timestampMs) }
                logStore.add(
                    LogCategory.BROWSER_LIFECYCLE,
                    _stats.value.state.name,
                    if (event.screenOn) "Screen turned ON" else "Screen turned OFF",
                    trackName = _snapshot.value.trackTitle,
                    timestampMs = event.timestampMs
                )
            }

            is PlaybackEvent.BrowserVisibilityChanged -> {
                _snapshot.update { it.copy(browserVisible = event.visible, updatedAtMs = event.timestampMs) }
                logStore.add(
                    LogCategory.BROWSER_LIFECYCLE,
                    _stats.value.state.name,
                    if (event.visible) "Browser foregrounded" else "Browser minimized/backgrounded",
                    trackName = _snapshot.value.trackTitle,
                    timestampMs = event.timestampMs
                )
            }

            is PlaybackEvent.TabLifecycleChanged -> {
                _snapshot.update { it.copy(tabLifecycle = event.lifecycle, updatedAtMs = event.timestampMs) }
                logStore.add(
                    LogCategory.BROWSER_LIFECYCLE,
                    _stats.value.state.name,
                    "Tab lifecycle -> ${event.lifecycle}",
                    trackName = _snapshot.value.trackTitle,
                    timestampMs = event.timestampMs
                )
            }

            is PlaybackEvent.PlaybackError -> {
                _snapshot.update { it.copy(lastError = event.message, updatedAtMs = event.timestampMs) }
                transitionState(WatchdogPlaybackState.ERROR, event.message, event.timestampMs)
            }

            is PlaybackEvent.Tick -> {
                evaluateTick(event.timestampMs, settings, scope)
            }
        }
    }

    private suspend fun evaluateTick(
        nowMs: Long,
        settings: SpotShieldSettings,
        scope: CoroutineScope?
    ) {
        if (!settings.watchdogEnabled || !_stats.value.monitoringActive) return
        if (userPaused || recoveryInFlight) return

        val snap = _snapshot.value
        val state = _stats.value.state

        if (!snap.networkAvailable) {
            if (state != WatchdogPlaybackState.NETWORK_UNAVAILABLE) {
                transitionState(WatchdogPlaybackState.NETWORK_UNAVAILABLE, "Waiting for network", nowMs)
            }
            return
        }

        if (state == WatchdogPlaybackState.BUFFERING || snap.isBuffering) {
            return
        }

        // Check track transition grace period
        val transitionStart = trackTransitionStartedAtMs
        if (state == WatchdogPlaybackState.TRACK_TRANSITION && transitionStart != null) {
            val elapsed = nowMs - transitionStart
            if (elapsed >= settings.transitionGraceSeconds * 1000L) {
                val reason = classifyStopReason(snap, "Next track did not start within ${settings.transitionGraceSeconds}s")
                triggerUnexpectedStop(reason, nowMs, settings, scope)
            }
            return
        }

        // Check playback stall while supposedly playing
        if (state == WatchdogPlaybackState.PLAYING && lastProgressAtMs > 0L) {
            val stallMs = nowMs - lastProgressAtMs
            if (stallMs >= settings.stallDetectionSeconds * 1000L) {
                val reason = classifyStopReason(snap, "Playback position stalled for ${settings.stallDetectionSeconds}s")
                triggerUnexpectedStop(reason, nowMs, settings, scope)
            }
        }
    }

    private fun classifyStopReason(snap: PlaybackSnapshot, defaultReason: String): String {
        return when {
            snap.tabLifecycle == BrowserTabLifecycle.SUSPENDED -> "Background tab suspended while screen=${if (snap.screenOn) "ON" else "OFF"}"
            snap.tabLifecycle == BrowserTabLifecycle.RENDERER_GONE -> "Browser renderer process terminated"
            !snap.screenOn && !snap.browserVisible -> "Playback stopped while screen off and app minimized ($defaultReason)"
            snap.audioFocusState == AudioFocusState.TRANSIENT_LOSS -> "Audio focus lost transiently"
            else -> defaultReason
        }
    }

    private suspend fun triggerUnexpectedStop(
        reason: String,
        nowMs: Long,
        settings: SpotShieldSettings,
        scope: CoroutineScope?
    ) {
        _stats.update {
            it.copy(
                state = WatchdogPlaybackState.UNEXPECTED_STOP,
                interruptionCount = it.interruptionCount + 1,
                lastInterruptionReason = reason
            )
        }
        logStore.add(
            LogCategory.INTERRUPTION,
            WatchdogPlaybackState.UNEXPECTED_STOP.name,
            "Unexpected playback interruption detected",
            trackName = _snapshot.value.trackTitle,
            reason = reason,
            timestampMs = nowMs
        )

        if (!settings.autoRecoveryEnabled) return

        val runRecovery: suspend () -> Unit = {
            recoveryInFlight = true
            _stats.update { it.copy(state = WatchdogPlaybackState.RECOVERING) }
            val outcome = recoveryManager.attemptRecovery(
                snapshot = _snapshot.value,
                currentState = WatchdogPlaybackState.UNEXPECTED_STOP,
                settings = settings,
                probableReason = reason,
                nowMs = nowMs
            )
            _stats.update { current ->
                current.copy(
                    state = if (outcome.succeeded) WatchdogPlaybackState.PLAYING else WatchdogPlaybackState.UNEXPECTED_STOP,
                    successfulRecoveryCount = current.successfulRecoveryCount + if (outcome.succeeded) 1 else 0,
                    failedRecoveryCount = current.failedRecoveryCount + if (outcome.attempted && !outcome.succeeded) 1 else 0,
                    currentRecoveryAttempt = recoveryManager.currentAttemptCount(),
                    cooldownUntilMs = recoveryManager.cooldownUntil()
                )
            }
            if (outcome.succeeded) {
                lastProgressAtMs = System.currentTimeMillis()
                trackTransitionStartedAtMs = null
            }
            recoveryInFlight = false
        }

        if (scope != null) {
            scope.launch { runRecovery() }
        } else {
            runRecovery()
        }
    }

    private fun transitionState(newState: WatchdogPlaybackState, message: String, timestampMs: Long) {
        val old = _stats.value.state
        if (old == newState) return
        _stats.update { it.copy(state = newState) }
        logStore.add(
            LogCategory.PLAYBACK_STATE,
            newState.name,
            message,
            trackName = _snapshot.value.trackTitle,
            timestampMs = timestampMs
        )
    }
}
