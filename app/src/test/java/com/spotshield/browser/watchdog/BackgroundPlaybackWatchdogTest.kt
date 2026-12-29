package com.spotshield.browser.watchdog

import com.spotshield.browser.data.SpotShieldSettings
import com.spotshield.browser.logging.ActivityLogStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundPlaybackWatchdogTest {

    private class FakeRecoveryExecutor(
        var resumeResult: Boolean = true,
        var posMs: Long = 10_000L,
        var playing: Boolean = false
    ) : RecoveryActionExecutor {
        var mediaResumeCalls = 0
        var browserResumeCalls = 0

        override suspend fun attemptMediaSessionResume(): Boolean {
            mediaResumeCalls++
            if (resumeResult) {
                playing = true
                posMs += 2_000L
            }
            return resumeResult
        }

        override suspend fun attemptBrowserLevelResume(): Boolean {
            browserResumeCalls++
            if (resumeResult) {
                playing = true
                posMs += 2_000L
            }
            return resumeResult
        }

        override fun currentPlaybackPositionMs(): Long = posMs
        override fun isCurrentlyPlaying(): Boolean = playing
    }

    @Test
    fun `user pause never triggers automatic recovery`() = runTest {
        val logStore = ActivityLogStore()
        val executor = FakeRecoveryExecutor(resumeResult = true)
        val recovery = SequentialRecoveryManager(logStore, executor) { }
        val settings = SpotShieldSettings(stallDetectionSeconds = 10)
        val watchdog = BackgroundPlaybackWatchdog(logStore, recovery) { settings }

        watchdog.startMonitoring(this)
        watchdog.onEvent(PlaybackEvent.ProgressUpdated(5_000L, 180_000L, isPlaying = true, isBuffering = false, timestampMs = 1_000L))
        watchdog.onEvent(PlaybackEvent.UserPause(timestampMs = 2_000L))
        watchdog.onEvent(PlaybackEvent.Tick(timestampMs = 25_000L))

        assertEquals(WatchdogPlaybackState.PAUSED_BY_USER, watchdog.stats.value.state)
        assertEquals(0, executor.mediaResumeCalls)
        assertEquals(0, executor.browserResumeCalls)
        assertEquals(0, watchdog.stats.value.interruptionCount)
        watchdog.stopMonitoring()
    }

    @Test
    fun `buffering does not trigger unnecessary recovery`() = runTest {
        val logStore = ActivityLogStore()
        val executor = FakeRecoveryExecutor(resumeResult = true)
        val recovery = SequentialRecoveryManager(logStore, executor) { }
        val settings = SpotShieldSettings(stallDetectionSeconds = 10)
        val watchdog = BackgroundPlaybackWatchdog(logStore, recovery) { settings }

        watchdog.startMonitoring(this)
        watchdog.onEvent(PlaybackEvent.ProgressUpdated(5_000L, 180_000L, isPlaying = true, isBuffering = true, timestampMs = 1_000L))
        watchdog.onEvent(PlaybackEvent.Tick(timestampMs = 20_000L))

        assertEquals(WatchdogPlaybackState.BUFFERING, watchdog.stats.value.state)
        assertEquals(0, executor.mediaResumeCalls)
        watchdog.stopMonitoring()
    }

    @Test
    fun `track transition stall after grace period triggers recovery`() = runTest {
        val logStore = ActivityLogStore()
        val executor = FakeRecoveryExecutor(resumeResult = true)
        val recovery = SequentialRecoveryManager(logStore, executor) { }
        val settings = SpotShieldSettings(transitionGraceSeconds = 5)
        val watchdog = BackgroundPlaybackWatchdog(logStore, recovery) { settings }

        watchdog.startMonitoring(this)
        watchdog.onEvent(PlaybackEvent.MediaSessionStateChanged(true, timestampMs = 1_000L))
        watchdog.onEvent(PlaybackEvent.ProgressUpdated(180_000L, 180_000L, isPlaying = true, isBuffering = false, timestampMs = 1_000L))
        watchdog.onEvent(PlaybackEvent.TrackEnded(timestampMs = 2_000L))
        assertEquals(WatchdogPlaybackState.TRACK_TRANSITION, watchdog.stats.value.state)

        // Within grace period -> no recovery yet
        watchdog.onEvent(PlaybackEvent.Tick(timestampMs = 5_000L))
        assertEquals(0, executor.mediaResumeCalls)

        // Past 5s grace period -> recovery triggered & succeeds
        watchdog.onEvent(PlaybackEvent.Tick(timestampMs = 8_000L))
        assertEquals(1, executor.mediaResumeCalls)
        assertEquals(1, watchdog.stats.value.successfulRecoveryCount)
        assertEquals(WatchdogPlaybackState.PLAYING, watchdog.stats.value.state)
        watchdog.stopMonitoring()
    }

    @Test
    fun `max recovery attempts triggers cooldown and stops retry loop`() = runTest {
        val logStore = ActivityLogStore()
        val executor = FakeRecoveryExecutor(resumeResult = false, playing = false)
        val recovery = SequentialRecoveryManager(logStore, executor) { }
        val settings = SpotShieldSettings(
            maxRecoveryAttempts = 3,
            recoveryCooldownSeconds = 30
        )
        val snapshot = PlaybackSnapshot(
            trackTitle = "Test Song",
            networkAvailable = true,
            mediaSessionActive = true,
            tabLifecycle = BrowserTabLifecycle.BACKGROUND_ACTIVE
        )

        val r1 = recovery.attemptRecovery(snapshot, WatchdogPlaybackState.UNEXPECTED_STOP, settings, "Stall", nowMs = 1_000L)
        val r2 = recovery.attemptRecovery(snapshot, WatchdogPlaybackState.UNEXPECTED_STOP, settings, "Stall", nowMs = 2_000L)
        val r3 = recovery.attemptRecovery(snapshot, WatchdogPlaybackState.UNEXPECTED_STOP, settings, "Stall", nowMs = 3_000L)
        val r4 = recovery.attemptRecovery(snapshot, WatchdogPlaybackState.UNEXPECTED_STOP, settings, "Stall", nowMs = 5_000L)

        assertTrue(r1.attempted && !r1.succeeded)
        assertTrue(r2.attempted && !r2.succeeded)
        assertTrue(r3.attempted && !r3.succeeded)
        assertFalse(r4.attempted)
        assertEquals("Recovery in cooldown", r4.reason)
    }

    @Test
    fun `network disconnect and reconnect triggers recovery`() = runTest {
        val logStore = ActivityLogStore()
        val executor = FakeRecoveryExecutor(resumeResult = true)
        val recovery = SequentialRecoveryManager(logStore, executor) { }
        val settings = SpotShieldSettings()
        val watchdog = BackgroundPlaybackWatchdog(logStore, recovery) { settings }

        watchdog.startMonitoring(this)
        watchdog.onEvent(PlaybackEvent.MediaSessionStateChanged(true, timestampMs = 1_000L))
        watchdog.onEvent(PlaybackEvent.ProgressUpdated(10_000L, 180_000L, isPlaying = true, isBuffering = false, timestampMs = 1_000L))
        watchdog.onEvent(PlaybackEvent.NetworkChanged(false, timestampMs = 2_000L))
        assertEquals(WatchdogPlaybackState.NETWORK_UNAVAILABLE, watchdog.stats.value.state)

        watchdog.onEvent(PlaybackEvent.NetworkChanged(true, timestampMs = 5_000L))
        assertEquals(1, watchdog.stats.value.successfulRecoveryCount)
        assertEquals(WatchdogPlaybackState.PLAYING, watchdog.stats.value.state)
        watchdog.stopMonitoring()
    }
}
