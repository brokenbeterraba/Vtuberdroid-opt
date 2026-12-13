# VtuberDroid Opt

A lightweight Android Live2D overlay with native Android controls, a transparent SurfaceView, a Rust/C++ model runtime and persistent crash diagnostics.

## Current implementation

- Native Android controls and WindowManager floating overlay.
- Mocari 0.4.3 (MIT) loads Cubism-compatible model3 JSON, MOC3 geometry, textures, motions, expressions and physics.
- wgpu 30 runs with the **OpenGL ES (GL) backend only** on Android. The engine explicitly requests GL and does not initialize Vulkan.
- Transparent overlay surface: clear alpha to zero, then draw model geometry.
- Mocari ModelAnimator evaluates model physics, starts an idle/first available motion, and provides eye-blink, breath and lip-sync controllers.
- Microphone RMS is passed to the model's LipSync controller.
- Camera2 supports front/back selection, configurable capture size and requested FPS; the Live2D render loop also has a configurable 10–60 FPS cap. The camera output is selected from the sizes actually advertised by the device.
- MediaPipe Face Landmarker runs locally on the phone and returns a 478-point face mesh, 52 facial blendshape coefficients and a 4x4 facial transformation matrix.
- FaceTrack maps head rotation, eye gaze, independent blinks, jaw opening, smile/frown, mouth press/pucker, left/right brow movement, left/right eye squint and cheek movement through JNI into cached Cubism parameter indices.
- Camera2 capture and Face Landmarker inference run on separate serialized workers. The YUV camera buffer is copied and released before inference; only one copied frame can be queued at a time, and shutdown waits for capture to stop before closing the model task.
- The model bundle is downloaded during Gradle preBuild and verified against a pinned SHA-256 before it can be packaged. It is stored in app assets at runtime; inference is on-device.
- Face tracking has independent head, gaze, blink, mouth, expression and smoothing controls, plus reference recalibration (fixed, 2 s, 5 s, 10 s or after face loss).
- The **Configurações avançadas** screen exposes camera capture size/FPS, render FPS, physics FPS, internal render-buffer scale, texture side and decoded texture memory budget. Defaults are 640x480 at 30 camera FPS, 30 render FPS, 60 physics updates/s, 100% render scale, 1024 px texture side and a 64 MiB decoded texture budget. Camera capture can be selected up to 1920x1080; YUV frames are downsampled directly to at most 640x480 before ARGB bitmap allocation, avoiding a full-resolution temporary bitmap. Camera and tracking setting changes do not restart the Live2D renderer unless texture allocation settings change.
- Camera callbacks are guarded by a session generation token. A stale frame is discarded before inference; turning FaceTrack off, changing settings, and turning it back on performs an orderly worker/task shutdown and fresh initialization.
- Every camera session calibrates an 18-frame neutral blendshape baseline. Enable FaceTrack while looking at the camera with a relaxed, neutral face for about one second; expression values are then measured relative to that baseline.
- The render loop maps left and right brow and eye-squint channels independently and logs missing standard Cubism parameter IDs when a model is loaded.
- Render lifecycle uses a generation counter so an old native render session cannot be restarted accidentally by a new session.
- PNG textures are downsampled to a configurable maximum side (default 512 px), with a configurable decoded RGBA memory budget (default 24 MiB).
- The library displays one item per model3 JSON; texture/motion/physics sidecars are not listed as separate avatars.

## Crash and diagnostic logs

The app writes diagnostics to:

```
/storage/emulated/0/vtuberdroid/logs/
  latest.log
  session-YYYYMMDD-HHMMSS.log
  logcat-latest.txt
```

The main screen includes **Salvar diagnóstico / logs**. It captures recent Android `main` and `crash` logcat buffers, while Java exceptions, service lifecycle, camera callbacks, JNI, OpenGL adapter/surface information and Rust errors are logged. A Java uncaught-exception handler records Java crashes. Native SIGSEGV cannot be caught by that handler, so the app captures Android's crash log buffer at the next startup.

If shared storage is not yet writable, logs temporarily fall back to the app-specific files directory. The logger retries the shared path after storage permission is granted.

## Model folder

Create:

```
/storage/emulated/0/vtuberdroid/
```

Keep each model folder intact. The model3 JSON is the entry point and its referenced MOC3, texture, physics, pose, motion and expression files must remain at the relative paths declared by that JSON.

Example:

```
vtuberdroid/
  Hiyori/
    Hiyori.model3.json
    Hiyori.moc3
    Hiyori.physics3.json
    textures/
      texture_00.png
    motions/
      idle.motion3.json
```

No model assets are bundled with this repository. Use models you are licensed to use.

## Optional touch-follow gaze (Shizuku / ADB)

The main screen has an opt-in **Olhar acompanha onde toco na tela** switch and a separate **Depuração Wi-Fi / olhar por toque** screen. The feature is off by default and does not start reading input until the user explicitly starts capture.

- Android 11+: enable Developer options → Wireless debugging, then start and pair Shizuku. Return to VtuberDroid Opt, grant its Shizuku permission, and start ADB capture.
- Android 10: Wireless debugging pairing is not available in Android itself. Start Shizuku through ADB from a computer/USB (or another Shizuku-supported method), then start capture in the app.
- The Shizuku UserService runs with the ADB shell identity (UID 2000) and uses `getevent -lp` to identify the touch device and `getevent -lt` to read its live coordinates.
- The bridge observes input only; it does not inject or remap touches. Coordinates are normalized, rotated for the current display orientation, passed to the existing Live2D gaze parameters and kept in memory only. They are not written to logs or files.
- Stop capture in the debug screen to close the ADB reader. Turn the main-screen switch off to restore FaceTrack's facial gaze.

This requires the Shizuku app/server (API 13 or newer) and explicit permission. Some manufacturers restrict access to input event devices even for ADB shell; in that case the debug screen reports the capture error instead of silently pretending it works. The feature cannot be considered device-verified until tested on the target phone.

## Build

GitHub Actions compiles the Rust engine for arm64-v8a, then assembles the Android APK. Open Actions and download the artifact named `VtuberDroid-Opt-debug`.

The Face Landmarker emits facial action coefficients, not semantic emotion labels. The app maps brow-down, eye-squint, mouth-frown, mouth-press and related coefficients to standard Cubism parameters; the visible result depends on whether the selected Live2D model actually defines those parameters. Gaze similarly requires ParamEyeBallX/ParamEyeBallY. The model is not expected to infer every emotion reliably under all lighting and camera conditions. Keep a neutral face for the first second after enabling camera tracking so the per-session baseline is not calibrated from a smile or frown.

The OpenGL ES backend needs a compatible GLES 3.0+ driver. Vulkan is not selected or used by the current Android engine. Android API 28 (Android 9) is the minimum for MediaPipe Tasks 1.2.3; arm64-v8a is the packaged ABI.

CI success verifies compilation and APK packaging, not runtime behavior on every device. Test overlay alpha and EGL/GL behavior on physical devices.

## Engineering notes

See [docs/ENGINEERING_NOTES.md](docs/ENGINEERING_NOTES.md) for the exact dependencies, memory limits, diagnostic paths and known gaps.
