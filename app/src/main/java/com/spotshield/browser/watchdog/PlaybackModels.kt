package com.spotshield.browser.watchdog

enum class WatchdogPlaybackState {
    IDLE,
    PLAYING,
    PAUSED_BY_USER,
    BUFFERING,
    TRACK_TRANSITION,
    UNEXPECTED_STOP,
    RECOVERING,
    NETWORK_UNAVAILABLE,
    ERROR
}

enum class AudioFocusState {
    GAINED,
    TRANSIENT_LOSS,
    DUCKED,
    PERMANENT_LOSS,
    NONE
}

enum class BrowserTabLifecycle {
    FOREGROUND_ACTIVE,
    BACKGROUND_ACTIVE,
    SUSPENDED,
    RENDERER_GONE,
    UNLOADED
}

data class PlaybackSnapshot(
    val trackTitle: String = "",
    val artistName: String = "",
    val albumArtUrl: String = "",
    val durationMs: Long = 0L,
    val positionMs: Long = 0L,
    val isPlayerPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val mediaSessionActive: Boolean = false,
    val audioFocusState: AudioFocusState = AudioFocusState.NONE,
    val browserVisible: Boolean = true,
    val tabLifecycle: BrowserTabLifecycle = BrowserTabLifecycle.FOREGROUND_ACTIVE,
    val screenOn: Boolean = true,
    val networkAvailable: Boolean = true,
    val lastError: String? = null,
    val updatedAtMs: Long = System.currentTimeMillis()
)

sealed class PlaybackEvent {
    data class TrackChanged(
        val title: String,
        val artist: String,
        val durationMs: Long,
        val albumArtUrl: String = "",
        val timestampMs: Long = System.currentTimeMillis()
    ) : PlaybackEvent()

    data class ProgressUpdated(
        val positionMs: Long,
        val durationMs: Long,
        val isPlaying: Boolean,
        val isBuffering: Boolean,
        val timestampMs: Long = System.currentTimeMillis()
    ) : PlaybackEvent()

    data class UserPause(val timestampMs: Long = System.currentTimeMillis()) : PlaybackEvent()
    data class UserPlay(val timestampMs: Long = System.currentTimeMillis()) : PlaybackEvent()
    data class TrackEnded(val timestampMs: Long = System.currentTimeMillis()) : PlaybackEvent()
    data class BufferingChanged(val buffering: Boolean, val timestampMs: Long = System.currentTimeMillis()) : PlaybackEvent()
    data class MediaSessionStateChanged(val active: Boolean, val timestampMs: Long = System.currentTimeMillis()) : PlaybackEvent()
    data class AudioFocusChanged(val focusState: AudioFocusState, val timestampMs: Long = System.currentTimeMillis()) : PlaybackEvent()
    data class NetworkChanged(val available: Boolean, val timestampMs: Long = System.currentTimeMillis()) : PlaybackEvent()
    data class ScreenStateChanged(val screenOn: Boolean, val timestampMs: Long = System.currentTimeMillis()) : PlaybackEvent()
    data class BrowserVisibilityChanged(val visible: Boolean, val timestampMs: Long = System.currentTimeMillis()) : PlaybackEvent()
    data class TabLifecycleChanged(val lifecycle: BrowserTabLifecycle, val timestampMs: Long = System.currentTimeMillis()) : PlaybackEvent()
    data class PlaybackError(val message: String, val timestampMs: Long = System.currentTimeMillis()) : PlaybackEvent()
    data class Tick(val timestampMs: Long = System.currentTimeMillis()) : PlaybackEvent()
}

data class WatchdogStats(
    val state: WatchdogPlaybackState = WatchdogPlaybackState.IDLE,
    val monitoringActive: Boolean = false,
    val interruptionCount: Int = 0,
    val successfulRecoveryCount: Int = 0,
    val failedRecoveryCount: Int = 0,
    val lastInterruptionReason: String? = null,
    val currentRecoveryAttempt: Int = 0,
    val cooldownUntilMs: Long = 0L
)
