# SpotShield Testing Plan

## 1. Automated Unit Tests (JVM)

Located under `app/src/test/java/com/spotshield/browser/`:

- `BackgroundPlaybackWatchdogTest.kt`:
  - User pause never triggers automatic recovery.
  - Buffering does not trigger unnecessary recovery.
  - Track transition stall past grace period triggers recovery and verifies resumption.
  - Max recovery attempts (3) triggers cooldown (30s) and prevents infinite loops.
  - Network disconnect transitions to `NETWORK_UNAVAILABLE` and reconnect triggers recovery.
- `BraveShieldsManagerTest.kt`:
  - Blocks EasyList/EasyPrivacy ad/tracker URLs.
  - Protects Spotify auth, Widevine DRM license, and audio stream URLs.
  - Shields enable/disable toggle works.
  - Cosmetic CSS generation for Spotify ad slots.
- `ActivityLogStoreTest.kt`:
  - Sensitive tokens, passwords, and cookies are redacted.

Run via:
```powershell
.\gradlew testDebugUnitTest
```

## 2. Physical Android Device Test Plan (25 Scenarios)

| # | Scenario | Expected Result | Status |
|---|---|---|---|
| 1 | Application launches successfully | Home screen renders with dark-green theme | Pending Device |
| 2 | Spotify Web Player loads successfully | `https://open.spotify.com` loads in Player tab | Pending Device |
| 3 | Spotify login works | Official Spotify login succeeds and persists session | Pending Device |
| 4 | Normal music playback works | Track plays audio with Widevine DRM | Pending Device |
| 5 | Music continues when app is minimized | Audio continues in background; notification visible | Pending Device |
| 6 | Music continues when screen is locked | Audio continues with screen off | Pending Device |
| 7 | Next song starts automatically with screen locked | Track 2 starts without opening app | Pending Device |
| 8 | 20 consecutive songs play without reopening app | All 20 tracks play continuously | Pending Device |
| 9 | Watchdog detects unexpected stoppage | State moves to `UNEXPECTED_STOP` after stall | Pending Device |
| 10 | Automatic playback recovery works | Watchdog resumes playback via MediaSession/JS | Pending Device |
| 11 | Manual pause does not trigger recovery | State stays `PAUSED_BY_USER` | Pending Device |
| 12 | Buffering does not trigger unnecessary recovery | State stays `BUFFERING` without recovery | Pending Device |
| 13 | Network disconnection is handled | State moves to `NETWORK_UNAVAILABLE` | Pending Device |
| 14 | Playback recovery after network reconnection | Watchdog detects restore and resumes | Pending Device |
| 15 | Incoming phone call interrupts playback | Audio focus loss pauses playback cleanly | Pending Device |
| 16 | Bluetooth headphone controls work | Play/Pause/Next/Prev and `BECOMING_NOISY` work | Pending Device |
| 17 | Lock screen media controls work | Track metadata & buttons respond on lock screen | Pending Device |
| 18 | Maximum recovery retry limit works | Stops after 3 failed attempts | Pending Device |
| 19 | Cooldown prevents repeated recovery loops | 30s cooldown enforced | Pending Device |
| 20 | Matching ad requests are blocked | Blocked counter increments on ad domains | Pending Device |
| 21 | Legitimate music requests are not blocked | Auth, DRM, and `scdn.co` streams succeed | Pending Device |
| 22 | Shields enable/disable toggle works | Toggling updates interception immediately | Pending Device |
| 23 | App survives background execution conditions | Foreground service stays alive | Pending Device |
| 24 | Battery consumption is measured | Record mAh / % per hour via Battery Historian | Pending Device |
| 25 | No crashes during extended playback | Zero crashes / ANRs over 2+ hours | Pending Device |
