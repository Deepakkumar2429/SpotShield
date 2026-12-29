package com.spotshield.browser.watchdog

import com.spotshield.browser.data.SpotShieldSettings
import com.spotshield.browser.logging.ActivityLogStore
import com.spotshield.browser.logging.LogCategory
import kotlinx.coroutines.delay

interface RecoveryActionExecutor {
    suspend fun attemptMediaSessionResume(): Boolean
    suspend fun attemptBrowserLevelResume(): Boolean
    fun currentPlaybackPositionMs(): Long
    fun isCurrentlyPlaying(): Boolean
}

data class RecoveryOutcome(
    val attempted: Boolean,
    val succeeded: Boolean,
    val reason: String,
    val attemptNumber: Int
)

/**
 * Executes the 12-step sequential playback recovery workflow within configured limits.
 */
class SequentialRecoveryManager(
    private val logStore: ActivityLogStore,
    private val executor: RecoveryActionExecutor,
    private val delayFn: suspend (Long) -> Unit = { delay(it) }
) {
    private var consecutiveAttempts = 0
    private var cooldownUntilMs = 0L

    fun resetAttempts() {
        consecutiveAttempts = 0
    }

    fun currentAttemptCount(): Int = consecutiveAttempts
    fun cooldownUntil(): Long = cooldownUntilMs

    suspend fun attemptRecovery(
        snapshot: PlaybackSnapshot,
        currentState: WatchdogPlaybackState,
        settings: SpotShieldSettings,
        probableReason: String,
        nowMs: Long = System.currentTimeMillis()
    ): RecoveryOutcome {
        // Step 1: Verify user has not manually paused playback
        if (currentState == WatchdogPlaybackState.PAUSED_BY_USER) {
            return RecoveryOutcome(false, false, "User manually paused playback", consecutiveAttempts)
        }

        // Step 2: Verify network connectivity is available
        if (!snapshot.networkAvailable) {
            return RecoveryOutcome(false, false, "Network unavailable", consecutiveAttempts)
        }

        // Step 3: Check whether the player is buffering
        if (snapshot.isBuffering || currentState == WatchdogPlaybackState.BUFFERING) {
            return RecoveryOutcome(false, false, "Player is buffering", consecutiveAttempts)
        }

        // Step 4: Check whether a track transition is in progress
        if (currentState == WatchdogPlaybackState.TRACK_TRANSITION) {
            return RecoveryOutcome(false, false, "Track transition in progress", consecutiveAttempts)
        }

        // Step 5: Check browser tab lifecycle state
        if (snapshot.tabLifecycle == BrowserTabLifecycle.RENDERER_GONE ||
            snapshot.tabLifecycle == BrowserTabLifecycle.UNLOADED
        ) {
            logStore.add(
                LogCategory.BROWSER_LIFECYCLE,
                currentState.name,
                "Renderer unavailable (${snapshot.tabLifecycle}); cannot resume in-place",
                trackName = snapshot.trackTitle,
                reason = probableReason,
                timestampMs = nowMs
            )
            return RecoveryOutcome(false, false, "Browser renderer gone/unloaded", consecutiveAttempts)
        }

        // Step 11 & 12: Cooldown and max retry limits
        if (nowMs < cooldownUntilMs) {
            return RecoveryOutcome(false, false, "Recovery in cooldown", consecutiveAttempts)
        }

        if (consecutiveAttempts >= settings.maxRecoveryAttempts) {
            cooldownUntilMs = nowMs + settings.recoveryCooldownSeconds * 1000L
            logStore.add(
                LogCategory.RECOVERY,
                currentState.name,
                "Max recovery attempts (${settings.maxRecoveryAttempts}) reached; entering ${settings.recoveryCooldownSeconds}s cooldown",
                trackName = snapshot.trackTitle,
                reason = probableReason,
                recoveryAttempt = consecutiveAttempts,
                recoverySuccess = false,
                timestampMs = nowMs
            )
            consecutiveAttempts = 0
            return RecoveryOutcome(false, false, "Max recovery attempts reached; cooldown started", settings.maxRecoveryAttempts)
        }

        consecutiveAttempts++
        val attemptNo = consecutiveAttempts

        logStore.add(
            LogCategory.RECOVERY,
            WatchdogPlaybackState.RECOVERING.name,
            "Starting recovery attempt $attemptNo/${settings.maxRecoveryAttempts}",
            trackName = snapshot.trackTitle,
            reason = probableReason,
            recoveryAttempt = attemptNo,
            timestampMs = nowMs
        )

        delayFn(settings.recoveryDelaySeconds * 1000L)

        val positionBefore = executor.currentPlaybackPositionMs()

        // Step 6 & 7: Check active media session and attempt resumption using supported media controls
        var resumed = false
        if (snapshot.mediaSessionActive) {
            resumed = executor.attemptMediaSessionResume()
        }

        // Step 8: If unsuccessful, attempt supported browser-level playback recovery
        if (!resumed) {
            resumed = executor.attemptBrowserLevelResume()
        }

        // Step 9: Verify playback position is progressing (or player transitioned to playing)
        delayFn(1_200L)
        val positionAfter = executor.currentPlaybackPositionMs()
        val verifiedPlaying = executor.isCurrentlyPlaying() || positionAfter > positionBefore

        // Step 10: Record the recovery result
        logStore.add(
            LogCategory.RECOVERY,
            if (verifiedPlaying) WatchdogPlaybackState.PLAYING.name else WatchdogPlaybackState.UNEXPECTED_STOP.name,
            if (verifiedPlaying) "Recovery attempt $attemptNo succeeded" else "Recovery attempt $attemptNo failed",
            trackName = snapshot.trackTitle,
            reason = probableReason,
            recoveryAttempt = attemptNo,
            recoverySuccess = verifiedPlaying,
            timestampMs = nowMs + settings.recoveryDelaySeconds * 1000L + 1_200L
        )

        if (verifiedPlaying) {
            consecutiveAttempts = 0
            cooldownUntilMs = 0L
        } else if (consecutiveAttempts >= settings.maxRecoveryAttempts) {
            cooldownUntilMs = nowMs + settings.recoveryCooldownSeconds * 1000L
            consecutiveAttempts = 0
        }

        return RecoveryOutcome(
            attempted = true,
            succeeded = verifiedPlaying,
            reason = if (verifiedPlaying) "Playback resumed" else "Playback did not progress",
            attemptNumber = attemptNo
        )
    }
}
