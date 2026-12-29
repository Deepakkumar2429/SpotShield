# SpotShield Troubleshooting Guide

## 1. Spotify Web Player Shows "Playback Disabled" or DRM Error
- Ensure you are testing on a physical Android device (or Google Play emulator) with **Widevine L3/L1** support.
- Verify `PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID` is granted in `SpotShieldWebViewController`.
- Confirm Brave Shields is not blocking `spclient.wg.spotify.com` or `/widevine` paths.

## 2. Playback Stops After Locking Screen
- Open **Settings -> Battery Optimization Guidance -> Open App Battery Settings** and set SpotShield to **Unrestricted**.
- Verify `Start Monitoring` was tapped on the Home screen so `SpotShieldMediaService` is running as a foreground notification.
- Check the **Activity Logs** screen to see whether the interruption was `RENDERER_GONE`, `NETWORK_UNAVAILABLE`, or `SUSPENDED`.

## 3. Gradle / APK Build Fails on Windows
- Ensure `ANDROID_HOME` points to a valid Android SDK (e.g., `D:\Android\Sdk`) with `platforms;android-35` and `build-tools;35.0.0`.
- If `libspotshield_adblock.so` has not been built with `cargo-ndk`, SpotShield automatically falls back to `FilterRuleEngine` (Kotlin ABP engine) so the APK still builds and runs.
