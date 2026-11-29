# StopmotionCamera — Project Overview & Build Guide

## 1. What This Project Does

**StopmotionCamera** is a lightweight Android camera application built specifically for **stop-motion animation**. It overlays semi-transparent copies of previously captured frames (known as **onion skinning**) directly on top of the live camera viewfinder so an animator can align objects accurately between shots.

### Key Features

- **Live Camera Viewfinder + Onion Skinning**:
  - Supports both **Portrait and Landscape** orientations (`onConfigurationChanged` updates display orientation, JPEG EXIF rotation, and aspect-fitted preview layout dynamically without losing in-memory onion skins).
  - Displays a fullscreen camera preview (`SurfaceView`) with a layered transparent overlay (`OnionSkinView`) showing the last $N$ captured frames (default: 3).
  - Older frames fade progressively while overall overlay opacity is configurable from `0` to `255`.
- **Camera & Multi-Lens Switching (Camera2 API)**:
  - Discovers all rear physical lenses (`0.6x` Ultra-Wide, `1x` Wide, `3x` Telephoto, etc.) and front camera via `CameraManager` (`getPhysicalCameraIds()` + `CONTROL_ZOOM_RATIO` fallback).
  - Tap the corner lens badge button (**`1x`** / **`0.6x`** / **`3x`** / **`Front`**) to pick any camera/lens, long-press it to cycle rear lenses, or choose from **`... -> Camera`**.
- **Touch & Constant Focus Controls**:
  - **Tap anywhere on the viewfinder**: Captures a JPEG frame, saves both the full-resolution image and a 480px-tall thumbnail, pushes the frame onto the onion skin stack, and keeps focus locked.
  - **AF Lock (Default)**: Uses single-shot autofocus (`CONTROL_AF_MODE_AUTO`) so focus **does not hunt** between frames when your hand enters the scene.
  - **`AF` button**: Tap to focus & lock; long-press to switch between **AF Lock**, **Manual Focus (`MF` slider)**, **Continuous AF**, **Macro**, and **Exposure Lock (`AE`)**.
  - **Manual Focus (`MF`) Slider**: Locks `CONTROL_AF_MODE_OFF` and lets you dial `LENS_FOCUS_DISTANCE` smoothly (from close-up macro to `∞`) so focus stays 100% constant across every shot.
  - **Long-press anywhere on the viewfinder**: Runs touch-to-focus & metering on that exact spot (with a yellow → green/red focus reticle) and locks focus there.
  - **Corner `...` button**: Opens a Material popup menu (positionable to Top-Left, Top-Right, Bottom-Left, or Bottom-Right, with `AF`, `▶N`, and lens badge buttons positioned beside it).
- **Quick Video Preview of Last Frames** (`▶N` button, long-press `▶N`, or `... -> Video Preview (Last)`):
  - Decodes the last $N$ captured thumbnails (`previewLastFrames`, default `12`, or `All`) from the current session and plays them in a continuous loop right over the viewfinder at the configured FPS (`1–30`, default `10`).
  - Long-press the `▶N` button or use `... -> Preview Frames (N)` to pick a preset (`3`, `5`, `8`, `12`, `15`, `20`, `30`, `50`, `All`) or enter a custom frame count.
  - Displays a frame/FPS HUD (`PREVIEW X/N • FPS (tap to stop)`). Tapping anywhere on the viewfinder or tapping `■` immediately stops playback and returns to the live camera + onion skins.
- **Resolution & Aspect Ratio Controls** (via Options Menu):
  - **Preview Size**: Choose from camera-supported preview resolutions.
  - **Picture Size**: Choose from camera-supported capture resolutions.
  - **Aspect Lock**: Filter preview and picture size menus to a specific aspect ratio (or `None`).
  - **Toggle**: Switch between native preview size and stretched/fit-to-screen preview.
- **Settings Panel** (`Settings` menu item):
  - Adjust onion skin **Opacity** (`SeekBar`).
  - Toggle **Auto-focus before each shot** or **Lock exposure (AE Lock)** (`CheckBox`) to prevent focus or brightness flicker across frames.
  - Adjust **Number of Skins** (`Skin+` / `Skin-`), **Clear** current skins, or **Load Skins...** from any existing session.
  - Adjust **Video Preview Frames** (`All` or `1–60`) and **Preview FPS** (`1–30`).
  - Customize the **Session Folder Date Format** (`SimpleDateFormat`, e.g., `yyyy-MM-dd` or `yyyy-MM-dd-Scene-001`) to organize scenes into separate folders.
  - Choose the **Button Alignment** (`TL`, `TR`, `BL`, `BR`).
- **Load Last Frames as Onion Skin (Cross-Session Continuity)** (`... -> Load Onion Skins...` or Settings `Load Skins...`):
  - Lists all captured `Stopmotion-*` session folders sorted newest-first with frame counts.
  - Selecting a session decodes its last $N$ (`numSkins`) frames (oriented correctly) and loads them chronologically into `OnionSkinView` so you can immediately continue animating seamlessly in a new session folder.
- **Frame Selection & Share / Export** (`... -> Export / Share Frames...` or inside `Preview`):
  - **Export Grid** (`FrameExportDialog`): Browse any session's frames in a scrollable thumbnail grid, tap to multi-select (or use `All` / `None`), and tap `Share (K)` to open the Android Share sheet with full-resolution `.jpg` files served safely via `ShareFileProvider` (`content://robin.stopmotion.fileprovider/...`).
  - **Rushes Preview (`Preview` menu item)**:
    - Scrub through frames with a seek bar or `<` / `>` step buttons, switch between sessions (`Session`), and **Play / Pause** at `1–30` FPS.
    - Tap the frame or `Sel` to mark/unmark frames for export or onion skinning, then tap `Share` to share selected frames (or choose current frame / grid selector / all frames).
    - **SetSkn**: Load the selected frames (or the last $N$ frames up to the current scrub position) back onto the live onion skin overlay.
    - **Delete (`x`) / Delete All (`X`)**: Remove the current frame (automatically renumbering remaining frames) or clear the entire session.
    - **Enc.**: Copies a ready-to-run `ffmpeg` command to the clipboard so frames can be encoded into an MP4 video externally (e.g., via Termux or desktop).

---

## 2. How the Application Is Structured

The project uses a traditional Android `Activity` + custom `View` architecture written in **Java**, with no external third-party runtime dependencies—only standard Android SDK APIs (`android.app.Activity`, `android.hardware.camera2.*`, `android.view.*`, `android.widget.*`).

### Source Files (`src/robin/stopmotion/`)

| File | Role |
|---|---|
| `StopmotionCamera.java` | Main fullscreen `Activity` (Portrait & Landscape). Manages Camera2 lifecycle (`CameraDevice`, `CameraCaptureSession`, `ImageReader`), multi-lens switching, display/JPEG orientation, AF Lock / Manual Focus (`LENS_FOCUS_DISTANCE`) / AE Lock / touch-to-focus, runtime `CAMERA` permission, `SurfaceHolder.Callback`, Material popup options menu, settings dialog, `SharedPreferences` persistence, background JPEG/thumbnail saving, and `OnionSkinView` sizing/layout. |
| `CameraLensInfo.java` | Discovers all standalone and logical/physical lenses via `CameraManager`, computes 35mm-equivalent focal lengths, apertures, zoom ratios, minimum focus distances, and supported AF/stream sizes. |
| `OnionSkinView.java` | Custom `View` layered over the camera `SurfaceView`. Holds a rolling array of recent frame bitmaps (`_onionSkins`), draws them with decreasing alpha values, renders loop video preview HUDs, and displays touch-to-focus reticles. |
| `RushesDialog.java` | Fullscreen `Dialog` for reviewing captured frames ("rushes"). Coordinates `SquashedPreview`, frame stepping, frame multi-selection, session switching, sharing, FPS slider, `PlaybackThread`, frame deletion, onion skin restoration, and `ffmpeg` command clipboard export. |
| `SquashedPreview.java` | Custom `View` inside `RushesDialog` that loads sorted `.thumb.jpg` thumbnails from the current session's `thumb/` folder, renders the active frame aspect-fitted with a selection HUD, tracks selected frame indices, and handles frame deletion + sequential renumbering. |
| `FrameExportDialog.java` | Multi-select thumbnail grid `Dialog` with a session switcher `Spinner`, `All`/`None` controls, and `Share (K)` action for exporting selected full-resolution frames. |
| `SessionFramesHelper.java` | Helper utilities for listing `Stopmotion-*` sessions, sorting frames, decoding thumbnails/EXIF-oriented images, and loading the last $N$ frames of any session into `OnionSkinView`. |
| `ShareFileProvider.java` | Custom zero-dependency `ContentProvider` (`robin.stopmotion.fileprovider`) that exposes read-only `content://` URIs for captured `.jpg` files under `getExternalFilesDir(Environment.DIRECTORY_PICTURES)` and launches `ACTION_SEND` / `ACTION_SEND_MULTIPLE` share sheets. |
| `PlaybackThread.java` | Background `Thread` that advances the preview `SeekBar` at the selected FPS interval while playing in `RushesDialog`. |
| `SquashedImagePanel.java` | Legacy/unused grid-thumbnail `View` (renders up to a 3×4 grid of scaled `.jpg` frames from a directory). |
| `MakeTask.java` | Legacy/unused `TimerTask` helper for advancing a `SeekBar` (superseded by `PlaybackThread`). |

### Layouts & Resources (`res/`)

| File | Purpose |
|---|---|
| `res/layout/main_camera_activity.xml` | Root `RelativeLayout` containing the camera `SurfaceView`, the `...` menu `Button`, and the `layoutOnionSkin` container. |
| `res/layout/stopmotion_settings_panel.xml` | Layout for the Settings dialog (opacity slider, date format controls, skin count buttons, and corner alignment radio grid). |
| `res/layout/stopmotion_rushes_panel.xml` | Layout for `RushesDialog` (`SquashedPreview`, frame scrub bar, step buttons, delete buttons, `SetSkn`, `Enc.`, FPS slider, and play/pause button). |
| `res/layout/camera_control_screen.xml` | Unused legacy overlay layout. |
| `res/drawable/custom_radio_button.xml` | Selector drawable styling the corner alignment radio buttons. |
| `res/values/strings.xml` | UI labels and button strings. |
| `res/mipmap-*/ic_launcher.png` | Launcher icons across screen densities. |

---

## 3. Data Flow & Storage Layout

### Frame Capture & Preview Flow

```text
User taps OnionSkinView
   │
   ▼
Camera.takePicture(..., myPictureCallback_JPG)
   │
   ▼ (Background Worker Thread)
   ├─► Save full-res JPEG ──► <AppPicturesDir>/Stopmotion-<date>/000000N.jpg
   └─► Compress 480p thumb ─► <AppPicturesDir>/Stopmotion-<date>/thumb/000000N.thumb.jpg
   │
   ▼ (UI Thread)
   ├─► Push scaled bitmap into OnionSkinView
   └─► Restart camera preview
```

### Persistence

- **Captured Frames**: Stored under the app's external Pictures directory (`Context.getExternalFilesDir(Environment.DIRECTORY_PICTURES)`), organized by `Stopmotion-<SimpleDateFormat>` with sequential 7-digit filenames (`0000000.jpg`, `0000001.jpg`, ...) and corresponding thumbnails in `thumb/0000000.thumb.jpg`.
- **Preferences**: Stored in `SharedPreferences` (`"StopmotionCameraPreferences"`), saving `stretch`, `opacity`, `buttonlignment`, `previewSizeWhich`, `pictureSizeWhich`, `dateFormat`, `numSkins`, and `playbackSpeed`.

---

## 4. How the Project Is Built

### Build System Overview

This project originally began as an **Ant / Eclipse ADT** Android project (evidenced by legacy `build.xml`, `project.properties`, `ant.properties`, and `gen/` files) and was later wrapped with **Gradle** using a **custom `sourceSets` mapping** instead of the modern `app/src/main/...` directory structure.

In `build.gradle`, the `main` source set points directly to the legacy root folders:
- Manifest: `AndroidManifest.xml`
- Java sources: `src/`
- Resources: `res/`
- Assets: `assets/`

### Toolchain Configuration

- **Gradle Wrapper**: `9.6.0` (`gradle/wrapper/gradle-wrapper.properties`)
- **Android Gradle Plugin (AGP)**: `9.5.2` (`build.gradle`)
- **Namespace / Application ID**: `robin.stopmotion`
- **SDK Levels**:
  - `compileSdk`: `36`
  - `targetSdk`: `36`
  - `minSdk`: `26`
- **Java Compatibility**: Java 11 (`JavaVersion.VERSION_11`)
- **Dependencies**: Pure Android Framework SDK (no external AAR/JAR dependencies required).

### Building & Running

#### From Android Studio
1. Open `/home/itaibh/Projects/StopmotionCamera` in Android Studio.
2. Let Gradle sync finish.
3. Connect an Android device (USB debugging enabled) or start an emulator.
4. Click **Run** (`StopmotionCamera` configuration) and grant the **Camera** permission when prompted.

#### From the Command Line
```bash
# Build the debug APK
./gradlew assembleDebug

# Install onto a connected device via ADB
adb install -r build/outputs/apk/debug/StopmotionCamera-debug.apk
```
The compiled debug APK is output to `build/outputs/apk/debug/StopmotionCamera-debug.apk`.

---

## 5. Summary of Modernization & Bug Fixes Applied

To build and run reliably on modern Android devices (including Android 17 / API 37) and current Android Studio / JDK 25 toolchains, the following updates were applied:

1. **Gradle & AGP Upgrade**: Updated Gradle wrapper (`4.6` → `9.6.0`), AGP (`3.2.0` → `9.5.2`), removed defunct `jcenter()`, moved `package` to `namespace = 'robin.stopmotion'`, configured `compileSdk = 36`, `targetSdk = 36`, `minSdk = 26`, and added `android:exported="true"` in `AndroidManifest.xml`.
2. **Non-final `R.id` Compatibility**: Converted `switch (alignment)` on `R.id.*` constants in `StopmotionCamera.java` to `if / else if` statements for AGP 9's non-final R class compilation.
3. **Runtime Camera Permission**: Added `CAMERA` runtime permission checking and `requestPermissions` / `onRequestPermissionsResult` handling before opening `Camera`.
4. **Scoped Storage Compatibility**: Switched frame/thumbnail and logcat output paths from legacy public external storage (`Environment.getExternalStoragePublicDirectory` / `Uri.fromFile`) to `getExternalFilesDir(...)` and direct `FileOutputStream` writes so saving and deleting frames works under Android Scoped Storage.
5. **Startup & UI Crash Fixes**:
   - Fixed shadowed `testButton` field in `StopmotionCamera.onCreate()` that caused an immediate `NullPointerException` in `onResume()`.
   - Fixed `NullPointerException` when `currentPreviewSize` / `currentPictureSize` had no saved match on first launch.
   - Fixed `OnionSkinView.initSkins()` creating `0×0` bitmaps before layout and fixed `setOnionSkins()` resizing logic + large bitmap downscaling.
   - Fixed `SquashedPreview` null directory arrays, frame sorting, `RushesDialog` skin/playback bounds, `PlaybackThread` negative sleep guard, and background-thread JPEG/thumbnail encoding.
