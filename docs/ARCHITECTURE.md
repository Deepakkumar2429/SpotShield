# SpotShield Architecture & Root Cause Analysis

## 1. High-Level Architecture

```
+-------------------------------------------------------------------+
|                        Jetpack Compose UI                         |
|   HomeScreen  |  PlayerScreen  |  SettingsScreen  |  ActivityLogs |
+-------------------------------------------------------------------+
        |                 |
        v                 v
+----------------+  +-----------------------------------------------+
| SpotShieldApp  |  |         SpotShieldWebViewController           |
|  (StateFlows)  |  |  - Chromium WebView + Widevine DRM            |
+----------------+  |  - PlaybackJsBridge (MediaSession + <audio>)  |
        |           |  - shouldInterceptRequest -> BraveShields     |
        |           +-----------------------------------------------+
        v                                   |
+---------------------------------+         |
|  BackgroundPlaybackWatchdog     | <-------+
|  - 9-state classifier           |
|  - Stall & transition timers    |
|  - SequentialRecoveryManager    |
+---------------------------------+
        |
        v
+---------------------------------+     +---------------------------+
|    SpotShieldMediaService       |     |   BraveShieldsManager     |
|  - Foreground (mediaPlayback)   |     |  - rust/adblock-jni (.so) |
|  - MediaSessionCompat           |     |  - Kotlin ABP fallback    |
|  - AudioFocus / Net / BT Noisy  |     |  - EasyList / EasyPrivacy |
+---------------------------------+     +---------------------------+
```

## 2. Root Cause Analysis: Why Spotify Stops Between Songs When Screen Is Locked

In standard mobile Chromium/Brave builds, sequential web audio playback can stall at track boundaries when the screen is off or the app is minimized due to:

1. **WebView/Tab Lifecycle Pausing**: Calling `WebView.onPause()` or `pauseTimers()` in `Activity.onStop()` suspends the Spotify Web Player's JavaScript event loop, preventing the next-track fetch and `HTMLMediaElement.play()` call when `ended` fires.
   - **SpotShield Mitigation**: `MainActivity.onStop()` intentionally does **not** call `webView.onPause()` or `pauseTimers()`, and keeps `SpotShieldMediaService` running as a `mediaPlayback` foreground service with a partial wake lock.
2. **Chromium Intensive Wake-Up Throttling & Background Tab Freezing**: When a tab is backgrounded, Chromium throttles `setTimeout`/`setInterval` and may suspend the renderer if no active audio stream is detected during the brief gap between tracks.
   - **SpotShield Mitigation**: `brave-core-patches/0001-spotshield-background-playback-and-shields.patch` documents the `kBraveBackgroundVideoPlayback` and renderer exemption for full `brave-core` builds, while `BackgroundPlaybackWatchdog` monitors the 5-second `TRACK_TRANSITION` grace period and triggers `SequentialRecoveryManager` if the next track stalls.
3. **Aggressive Shields Rules Blocking Track/Telemetry Transitions**: Overly broad adblock rules can block Spotify `spclient` or `scdn.co` endpoints.
   - **SpotShield Mitigation**: `FilterRuleEngine` explicitly protects Spotify auth, Widevine DRM, and audio CDN hosts.
