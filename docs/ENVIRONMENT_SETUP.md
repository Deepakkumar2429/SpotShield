# Environment Setup & Feasibility Report (Phase 1)

## 1. Local Environment Inspection Results

Inspected on `2026-12-29` on the target development host:

| Component | Detected Value | Status |
|---|---|---|
| Operating System | Microsoft Windows 11 Home Single Language (10.0.26300, 64-bit) | Unsuitable for `brave-core`/Chromium Android |
| System RAM | 7.34 GB | Below 16 GB minimum (32+ GB recommended) |
| Disk Space (`C:`) | 13.2 GB free | Too small for Chromium/WSL |
| Disk Space (`D:`) | 256.46 GB free | Sufficient for Android SDK + project |
| JDK | OpenJDK Temurin 21.0.13 (`D:\tools\jdk-21`) | Ready |
| Git | Git 2.56.0 (`D:\PortableGit\Git\cmd\git.exe`) | Ready |
| Python | Python 3.10 | Ready |
| Node.js | Installed (`D:\nodejs\node.exe`) | Ready |
| WSL2 / Linux | Not installed | Blocker for Brave/Chromium source build |
| Android SDK (`ANDROID_HOME`) | Not installed | Blocker for Gradle APK build |
| Android NDK | Not installed | Blocker for Rust/C++ JNI build |
| Rust (`rustc`/`cargo`/`rustup`) | Not installed | Blocker for `adblock-rust` compilation |
| Gradle | Not installed | Needs Gradle wrapper or SDK setup |

## 2. Can `brave-browser` / `brave-core` Be Built Here?

**No.** Building Brave for Android (`brave/brave-browser` + `brave/brave-core` + Chromium) is **not possible** on this machine because:

1. **OS Requirement**: Brave/Chromium Android builds only support **64-bit Linux (Ubuntu 22.04/24.04)** (or WSL2 on Windows with high RAM).
2. **Memory Requirement**: Linking Chromium + `brave-core` + `adblock-rust` requires **16 GB RAM minimum + 16–32 GB swap** (32–64 GB RAM recommended). With **7.34 GB RAM**, the `lld` linker and parallel `clang++` jobs will OOM.
3. **Toolchain Requirement**: `depot_tools`, `pnpm`, `install-build-deps.sh --android`, and Linux NDK/SDK sysroots are required.

## 3. Setup Instructions

### Option A: Build SpotShield Android App (Gradle + WebView + `adblock-rust` JNI) on Windows

1. **Install Android Studio or Android Command-Line Tools**:
   - Install Android SDK to `D:\Android\Sdk` (using `D:` since `C:` only has 13.2 GB free).
   - Set environment variables:
     ```powershell
     setx ANDROID_HOME "D:\Android\Sdk"
     setx ANDROID_SDK_ROOT "D:\Android\Sdk"
     ```
   - Install required SDK packages via `sdkmanager`:
     ```powershell
     sdkmanager "platform-tools" "platforms;android-35" "build-tools;35.0.0" "ndk;27.2.12479018" "cmake;3.22.1"
     ```
2. **Install Rust & `cargo-ndk`** (for building `rust/adblock-jni`):
   ```powershell
   winget install Rustlang.Rustup
   rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
   cargo install cargo-ndk
   ```
3. **Build native Rust library**:
   ```powershell
   cd d:\SpotShield\rust\adblock-jni
   cargo ndk -t arm64-v8a -t armeabi-v7a -t x86_64 -o ..\..\app\src\main\jniLibs build --release
   ```
4. **Build Debug APK**:
   ```powershell
   cd d:\SpotShield
   .\gradlew assembleDebug
   ```

### Option B: Build Full `brave-core` + Chromium Android Fork (Linux Build Host)

Provision an **Ubuntu 22.04/24.04 x86_64** machine (or cloud VM) with **32+ GB RAM** and **200+ GB SSD**:

```bash
sudo apt-get update && sudo apt-get install -y git python3 python-is-python3 nodejs npm curl build-essential
npm install -g pnpm
git clone https://github.com/brave/brave-browser.git
cd brave-browser
pnpm install
pnpm run init -- --target_os=android --target_arch=arm64
./src/build/install-build-deps.sh --android
# Apply patches from d:\SpotShield\brave-core-patches\
export JAVA_OPTS="-Xmx10G -Xms1G"
pnpm run build --target_os=android --target_arch=arm64
```
