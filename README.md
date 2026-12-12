# VtuberDroid Opt

A lightweight Android Live2D overlay with native Android controls, a transparent SurfaceView, a Rust/C++ model runtime and persistent crash diagnostics.

## Current implementation

- Native Android controls and WindowManager floating overlay.
- Mocari 0.4.3 (MIT) loads Cubism-compatible model3 JSON, MOC3 geometry, textures, motions, expressions and physics.
- wgpu 30 runs with the **OpenGL ES (GL) backend only** on Android. The engine explicitly requests GL and does not initialize Vulkan.
- Transparent overlay surface: clear alpha to zero, then draw model geometry.
- Mocari ModelAnimator evaluates model physics, starts an idle/first available motion, and provides eye-blink, breath and lip-sync controllers.
- Microphone RMS is passed to the model's LipSync controller.
- Camera2 supports front/back selection, configurable capture size and requested FPS; the Live2D render loop also has a configurable 10–30 FPS cap. The camera output is selected from the sizes actually advertised by the device.
- MediaPipe Face Landmarker runs locally on the phone and returns a 478-point face mesh, 52 facial blendshape coefficients and a 4x4 facial transformation matrix.
- FaceTrack maps head rotation, eye gaze, independent blinks, jaw opening, smile/frown, brow raise/lower, eye squint and cheek puff through JNI into cached Cubism parameter indices.
- Camera YUV frames are copied to an ARGB bitmap and the Camera2 image is closed before inference; video inference is serialized on the camera handler so the ImageReader does not retain camera buffers while the model executes.
- The model bundle is downloaded during Gradle preBuild and verified against a pinned SHA-256 before it can be packaged. It is stored in app assets at runtime; inference is on-device.
- Face tracking has independent head, gaze, blink, mouth, expression and smoothing controls, plus reference recalibration (fixed, 2 s, 5 s, 10 s or after face loss).
- The **Configurações avançadas** screen exposes camera, camera/render FPS, texture size and decoded texture memory limits. Defaults are 640x480 at 15 camera FPS, 24 render FPS, 512 px textures and a 24 MiB decoded texture budget. Captures above 640x480 are capped at 640x480 to keep inference bounded on mid-range phones.
- Camera callbacks are guarded against stale sessions; ML Kit frames are dropped while a previous detection is still running to bound memory and CPU use.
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

## Build

GitHub Actions compiles the Rust engine for arm64-v8a, then assembles the Android APK. Open Actions and download the artifact named `VtuberDroid-Opt-debug`.

The Face Landmarker emits facial action coefficients, not a semantic emotion label. The app maps brow-down, eye-squint and mouth-frown coefficients to standard Cubism parameters; the visible result depends on whether the selected Live2D model actually defines those parameters. Gaze similarly requires ParamEyeBallX/ParamEyeBallY. The model is not expected to infer every emotion reliably under all lighting and camera conditions.

The OpenGL ES backend needs a compatible GLES 3.0+ driver. Vulkan is not selected or used by the current Android engine. Android API 28 (Android 9) is the minimum for MediaPipe Tasks 1.2.3; arm64-v8a is the packaged ABI.

CI success verifies compilation and APK packaging, not runtime behavior on every device. Test overlay alpha and EGL/GL behavior on physical devices.

## Engineering notes

See [docs/ENGINEERING_NOTES.md](docs/ENGINEERING_NOTES.md) for the exact dependencies, memory limits, diagnostic paths and known gaps.
