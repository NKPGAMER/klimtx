# KlimtX

Companion app and LSPosed module for Xiaomi 15T Pro (`klimt`, HyperOS).

## Features
- **Performance & Charging Controls**: CPU cluster caps, thermal limits, uclamp/GPU boost, custom profiles, per-game auto-profiles, charging limit, and bypass charging.
- **Grip-Aware Interaction** (`libgrip_core.so`, Rust + JNI): On-device motion/hand detection (`imu_hand_detect` + gyroscope/accelerometer fusion) with adaptive stability and pose training UI.
- **Camera Horizon Lock** (LSPosed hook for `com.android.camera`):
  - Single-input dual-output GLES 2.0 `SurfaceTexture` proxy with rolling-shutter 3×3 homography and AMD CAS-style adaptive sharpening.
  - Direct 400 Hz IMU (`lsm6dsvq_gyro` + `lsm6dsvq_acc`) SO(3) complementary quaternion fusion with online bias calibration and MTK SCP timestamp offset tuning (`gyroOffsetMs`, default `-26 ms`).
  - `360°`, `±45°`, `±30°` lock modes (strict portrait lock, fixed crop zoom), native TopBar button, HUD overlay, dynamic fast shutter with safe AF/AE restoration, and safe `updateVideoStabilization(false)` EIS bypass on non-UW lenses.

## Requirements
- Android SDK (`platforms/android-35`, `build-tools/35.0.0`)
- JDK 17+
- Rust (`aarch64-linux-android` target) + Android NDK (`aarch64-linux-android29-clang`)
- Python 3
- LSPosed / compatible Xposed framework (for Camera Horizon Lock hooks)

## Build
```bash
# Optional overrides (defaults to ~/.android/debug.keystore)
export ANDROID_SDK_ROOT=/path/to/Android/Sdk
export ANDROID_NDK_CLANG=/path/to/aarch64-linux-android29-clang
export KLIMTX_KEYSTORE=/path/to/release.keystore
export KLIMTX_KS_PASS=your_store_pass
export KLIMTX_KEY_PASS=your_key_pass
export KLIMTX_KEY_ALIAS=your_alias

python3 build.py
# Or build & install directly via ADB
python3 build.py --install -s <DEVICE_SERIAL>
```

> **Note**: Force-stop `com.android.camera` after installing an updated APK so LSPosed loads the new DEX.

## Project Structure
- `src/dev/apps/klimtx/` — Android app UI, core controllers, Grip-Aware engine, and LSPosed Camera Horizon Lock hook (`xposed/camera/`).
- `rust/grip_core/` — Native Rust core compiled to `lib/arm64-v8a/libgrip_core.so` (16 KB page-aligned).
- `res/`, `assets/`, `AndroidManifest.xml` — Android resources and Xposed metadata.
- `libs/api-82.jar` — Compile-only Xposed API jar.
- `tools/` — Offline dataset augmentation helper.
- `build.py` — Standalone Rust + Java/D8 + zipalign/apksigner build script.
