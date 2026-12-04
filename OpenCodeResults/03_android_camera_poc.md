# Visora AI — Milestone 3A: Android 16 Screen-Off Camera Proof of Concept

**Date:** Thu Dec 03 2026  
**Project:** D:\Projects\MyOwn\visora-ai  
**Target Device:** Samsung Galaxy M34 5G (Android 16 / API 36)  
**Budget:** ₹0  

---

## ⚠️ Build Environment Status: TOOLCHAIN NOT INSTALLED

**No Android development tools are present on this system.** The following are missing and required to build the APK:

| Tool | Status | How to Install |
|------|--------|----------------|
| Java JDK (17+) | ❌ Not installed | Download from https://adoptium.net/ or https://www.oracle.com/java/technologies/downloads/ |
| Android SDK | ❌ Not installed | Install Android Studio from https://developer.android.com/studio, then install SDK Platform 36 via SDK Manager |
| Gradle | ❌ Not installed | Comes with Android Studio, or install via `winget install Gradle.Gradle` |
| ANDROID_HOME env var | ❌ Not set | Set to your Android SDK path (e.g., `%LOCALAPPDATA%\Android\Sdk`) |

**No APK was generated.** The Android project source code is complete and ready to build once the toolchain is installed. Nothing was committed or pushed.

---

## Files Created (under `android/`)

| File | Purpose |
|------|---------|
| `build.gradle.kts` | Project-level Gradle build config (AGP 8.5.0, Kotlin 2.0.0) |
| `settings.gradle.kts` | Project settings, includes `:app` module |
| `gradle.properties` | Gradle JVM args, AndroidX flags |
| `gradle/wrapper/gradle-wrapper.properties` | Gradle 8.5 wrapper configuration |
| `app/build.gradle.kts` | App module: compileSdk 36, minSdk 24, targetSdk 36, CameraX 1.4.0 deps |
| `app/proguard-rules.pro` | ProGuard rules for CameraX |
| `app/src/main/AndroidManifest.xml` | Permissions, foreground service declaration, CameraForegroundService |
| `app/src/main/java/com/visora/ai/MainActivity.kt` | UI: branding, permission status, start/stop buttons, frame counter, last capture time, error display, PreviewView |
| `app/src/main/java/com/visora/ai/CameraForegroundService.kt` | Foreground service, CameraX ImageAnalysis, ~1 FPS throttling, frame counting, notification |
| `app/src/main/java/com/visora/ai/CameraHolder.kt` | Singleton sharing Preview surface between MainActivity and service |
| `app/src/main/res/layout/activity_main.xml` | Dashboard layout with branding, status cards, PreviewView, action buttons |
| `app/src/main/res/values/strings.xml` | All user-facing strings |
| `app/src/main/res/values/colors.xml` | Visora AI brand colors |
| `app/src/main/res/values/themes.xml` | Material3 theme |
| `app/src/main/res/drawable/ic_launcher_foreground.xml` | Launcher icon (vector) |
| `app/src/main/res/drawable/ic_launcher_foreground_round.xml` | Round launcher icon (vector) |
| `app/src/main/res/drawable/ic_notification.xml` | Notification icon (vector) |

No existing backend or frontend files were modified.

---

## Architecture & Implementation Details

### Components

1. **MainActivity** — App UI. Requests CAMERA + POST_NOTIFICATIONS permissions. Shows permission status, camera status, frame counter, last capture time. Start/Stop buttons launch/stop the foreground service. Provides a PreviewView surface for camera preview while the screen is on.

2. **CameraForegroundService** (extends `LifecycleService`) — Runs CameraX in a foreground service with `foregroundServiceType="camera"`. Binds Preview + ImageAnalysis to its own lifecycle so capture continues while the screen is off.

3. **CameraHolder** — Singleton sharing the `Preview.SurfaceProvider` between MainActivity (provides surface when screen is on) and CameraForegroundService (binds Preview to its lifecycle).

### CameraX Configuration

- **Use case:** `ImageAnalysis` with `STRATEGY_KEEP_ONLY_LATEST` backpressure strategy (prevents stale frame buildup)
- **Frame rate:** ~1 FPS via timestamp-based throttling (skips frames arriving faster than 1 second apart)
- **ImageProxy:** Every `ImageProxy` is closed after processing to release the image buffer
- **Frame counting:** Successfully processed frames are counted and persisted to `SharedPreferences` (key: `frame_count`), along with `last_capture_time`
- **Camera:** `CameraSelector.DEFAULT_BACK_CAMERA`

### Foreground Service

- Declared in `AndroidManifest.xml` with `android:foregroundServiceType="camera"`
- Uses `ServiceCompat.startForeground()` with `FOREGROUND_SERVICE_TYPE_CAMERA` (API 34+)
- Persistent notification with `PRIORITY_LOW`, `CATEGORY_SERVICE`, `setOngoing(true)`
- Notification includes a "Stop Capture" action
- Notification can **not** be dismissed by the user (ongoing)
- Camera indicator is **not** hidden

---

## Android Permissions & Service Configuration

### Permissions Declared

| Permission | Purpose |
|------------|---------|
| `android.permission.CAMERA` | Access the camera |
| `android.permission.FOREGROUND_SERVICE` | Run as foreground service |
| `android.permission.FOREGROUND_SERVICE_CAMERA` | Camera access in foreground service (API 34+) |
| `android.permission.POST_NOTIFICATIONS` | Show the persistent notification (API 33+) |
| `android.permission.WAKE_LOCK` | Keep CPU awake for capture |

### Features Declared

| Feature | Required |
|---------|----------|
| `android.hardware.camera` | Yes |
| `android.hardware.camera.any` | Yes |

### Service Declaration

```xml
<service
    android:name=".CameraForegroundService"
    android:foregroundServiceType="camera"
    android:exported="false"
    android:enabled="true" />
```

---

## Build Result

**Status: NOT TESTED** — The APK could not be built because Java JDK, Android SDK, and Gradle are not installed on this system.

### Exact Build Commands (to be run by user after installing toolchain)

```bash
# 1. Install Java JDK 17+ (e.g., from https://adoptium.net/)
# 2. Install Android Studio, then install SDK Platform 36 via SDK Manager
# 3. Set ANDROID_HOME environment variable:
setx ANDROID_HOME "%LOCALAPPDATA%\Android\Sdk"

# 4. Navigate to the android directory and build:
cd D:\Projects\MyOwn\visora-ai\android

# 5. Generate Gradle wrapper (if not already present):
gradle wrapper

# 6. Build debug APK:
.\gradlew assembleDebug

# 7. The APK will be at:
android\app\build\outputs\apk\debug\app-debug.apk
```

### Expected APK Path (after successful build)

`D:\Projects\MyOwn\visora-ai\android\app\build\outputs\apk\debug\app-debug.apk`

---

## Errors / Unresolved Issues

1. **Build environment missing** — Java JDK, Android SDK, and Gradle are not installed. The APK cannot be built or tested on an emulator without them.

2. **Samsung background restrictions** — Samsung Galaxy M34 5G has aggressive battery optimization that may stop the foreground service when the screen is off. This cannot be detected without testing on the physical device.

3. **Camera access while screen off** — Android 16 and Samsung may block camera access when the display is off, even with a foreground service. The code implements all supported mechanisms (foreground service with camera type, wake lock permission), but actual behavior depends on device enforcement.

4. **No emulator testing** — Without Android SDK, no emulator is available for testing.

---

## Testing Instructions (Samsung Galaxy M34 5G)

### Installation

1. Copy `app-debug.apk` to the phone (via USB, ADB, or file transfer)
2. On the phone: Settings → Biometrics and security → Install unknown apps → Allow for your file manager/browser
3. Open the APK to install

### Screen-Off Camera Test

1. **Install and open** the Visora AI app
2. **Grant camera permission** when prompted
3. **Tap "Start Camera"** — confirm the notification appears
4. **Confirm the notification** shows "Visora AI Camera Active" with ongoing status
5. **Lock the phone** and leave the display off for **at least 2 minutes**
6. **Unlock the phone** and check the frame counter
7. **Record** whether the counter continued increasing while the screen was off
8. **Repeat the test for 5–10 minutes** to check stability
9. **Stop capture** (tap "Stop Camera" or use the notification action) and confirm the service stops

### Samsung Battery/Background Settings to Check

If frames stop increasing when the screen is off, check these Samsung settings manually (do NOT automatically request unrestricted battery access):

- **Settings → Battery and device care → Battery → Background usage limits** → Check if Visora AI is in "Deep sleep" or "Never sleeping apps"
- **Settings → Battery and device care → Battery → More battery settings → Adaptive battery** — may restrict background activity
- **Settings → Apps → Visora AI → Battery** — check if set to "Unrestricted" (only change manually if needed after testing)

These settings require manual user interaction. The app does not automatically request unrestricted battery access.

---

## Checklist: Completed vs. Requires Physical Phone

| Test | Status | Notes |
|------|--------|-------|
| Project structure created | ✅ Complete | All source files under `android/` |
| Kotlin syntax reviewed | ✅ Complete | Manually verified |
| Manifest permissions declared | ✅ Complete | CAMERA, FOREGROUND_SERVICE, FOREGROUND_SERVICE_CAMERA, POST_NOTIFICATIONS, WAKE_LOCK |
| Foreground service type configured | ✅ Complete | `foregroundServiceType="camera"` |
| CameraX ImageAnalysis + STRATEGY_KEEP_ONLY_LATEST | ✅ Complete | In CameraForegroundService.kt |
| ~1 FPS throttling | ✅ Complete | Timestamp-based in processFrame() |
| ImageProxy close() on every frame | ✅ Complete | No image buffer leaks |
| Frame counter via SharedPreferences | ✅ Complete | MainActivity reads from prefs |
| Persistent notification | ✅ Complete | Ongoing, with stop action |
| Camera preview while screen on | ✅ Complete | PreviewView in MainActivity |
| Stop from app or notification | ✅ Complete | Both actions implemented |
| No automatic boot activation | ✅ Complete | No BOOT_COMPLETED receiver |
| No video recording | ✅ Complete | ImageAnalysis only, no MediaRecorder |
| No external upload | ✅ Complete | No network code |
| APK build | ❌ Cannot test | No Java JDK / Android SDK / Gradle |
| Emulator test | ❌ Cannot test | No Android SDK |
| Physical phone screen-off test | ❌ Cannot test | Requires Samsung Galaxy M34 5G |
| Samsung battery restriction handling | ❌ Cannot test | Requires physical device |

---

## Git Status

**Changes not committed or pushed.** Per instructions, nothing was committed or pushed to GitHub.

Current untracked/modified files:
- `frontend/` (React dashboard from milestone 2)
- `OpenCodeResults/` (this report and milestone 2 report)
- `backend/app/main.py` (modified — CORS middleware added in milestone 2)
- `android/` (new — this milestone's source code)

---

## Next Steps

1. Install Java JDK 17+, Android SDK (API 36), and Gradle
2. Set `ANDROID_HOME` environment variable
3. Run `.\gradlew assembleDebug` in `D:\Projects\MyOwn\visora-ai\android\`
4. Install the APK on the Samsung Galaxy M34 5G
5. Perform the screen-off camera test as described above
6. Report whether frames continued increasing while the screen was off
