# SpotShield APK Build Guide

## Prerequisites

1. **JDK 17 or 21** (`JAVA_HOME` configured)
2. **Android SDK** (`ANDROID_HOME` configured) with:
   - `platforms;android-35`
   - `build-tools;35.0.0`
   - `platform-tools`
   - `ndk;27.2.12479018` and `cmake;3.22.1` (for C++ `spotshield_native`)
3. *(Optional for native Rust adblock engine)* **Rust + `cargo-ndk`**:
   ```powershell
   rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
   cargo install cargo-ndk
   ```

## Step 1: Build Native `adblock-rust` JNI Library (Optional)

```powershell
cd d:\SpotShield\rust\adblock-jni
cargo ndk -t arm64-v8a -t armeabi-v7a -t x86_64 -o ..\..\app\src\main\jniLibs build --release
```

## Step 2: Run Unit Tests

```powershell
cd d:\SpotShield
.\gradlew testDebugUnitTest
```

## Step 3: Build Debug APK

```powershell
cd d:\SpotShield
.\gradlew assembleDebug
```

Output APK path:
`d:\SpotShield\app\build\outputs\apk\debug\app-debug.apk`

## Step 4: Install on Physical Device

```powershell
adb install -r app\build\outputs\apk\debug\app-debug.apk
```
