# SpotShield – Android Music Browser

SpotShield is an open-source Android music browser built around Chromium-backed WebView, Brave Shields (`brave/adblock-rust`), Android `MediaSessionCompat`, a Foreground `mediaPlayback` service, and an event-driven **Background Playback Watchdog** with sequential playback recovery.

> **Disclaimer:** SpotShield is an independent open-source project and is not affiliated with, endorsed by, or sponsored by Brave Software or Spotify AB.

## Supported Android Versions

- **Minimum SDK**: Android 8.0 (API 26)
- **Target / Compile SDK**: Android 15 (API 35)

## Key Features

- **Spotify Web Player (`https://open.spotify.com`)**: Official login page, Widevine EME DRM support (`RESOURCE_PROTECTED_MEDIA_ID`), and desktop-compatible media controls.
- **Brave Shields Integration**:
  - Rust `adblock-rust` JNI crate (`rust/adblock-jni`) + C++ native bridge (`app/src/main/cpp`) + Kotlin ABP fallback engine.
  - EasyList, EasyPrivacy, and custom ABP filter rules.
  - Resource-type filtering, cosmetic CSS hiding, script redirect stubs, and strict allowlisting for Spotify auth, Widevine DRM, and audio streams.
- **Background Playback Watchdog & Sequential Recovery**:
  - Classifies playback into 9 states (`IDLE`, `PLAYING`, `PAUSED_BY_USER`, `BUFFERING`, `TRACK_TRANSITION`, `UNEXPECTED_STOP`, `RECOVERING`, `NETWORK_UNAVAILABLE`, `ERROR`).
  - Distinguishes intentional user pauses from unexpected stalls/stops.
  - 12-step sequential recovery with configurable stall detection (10s), transition grace (5s), recovery delay (2s), max retries (3), and cooldown (30s).
- **Android Media & Background Service**:
  - `SpotShieldMediaService` (`foregroundServiceType="mediaPlayback"`), `MediaSessionCompat` lock-screen/notification/Bluetooth controls, `AudioManager` focus handling, `ConnectivityManager` network callbacks, and `ACTION_AUDIO_BECOMING_NOISY` handling.
- **Dark-Themed Compose UI**: Home Dashboard, Embedded Player, Settings, and Sanitized Activity Logs.

## Documentation

- [Development Status](DEVELOPMENT_STATUS.md)
- [Environment Setup & Feasibility (Phase 1)](docs/ENVIRONMENT_SETUP.md)
- [Architecture & Root Cause Analysis](docs/ARCHITECTURE.md)
- [Testing Plan (25 Scenarios + Automated Tests)](docs/TESTING_PLAN.md)
- [APK Build Guide](docs/APK_BUILD_GUIDE.md)
- [Troubleshooting Guide](docs/TROUBLESHOOTING.md)

## Open-Source Licenses

- `brave/adblock-rust`: MPL-2.0
- Chromium / AndroidX: BSD-3-Clause / Apache-2.0
