# Engineering notes — OpenGL ES overlay and diagnostics

Last updated: 2026-12-12

## Components used

- Native Android widgets: Button, Switch, SeekBar and TextView. No Flutter, Compose, Unity or WebView.
- Android WindowManager application overlay containing a transparent SurfaceView.
- C++ JNI bridge obtains an ANativeWindow from SurfaceView and calls the Rust engine.
- Rust engine uses Mocari 0.4.3 (MIT, pinned in engine/Cargo.toml) for Cubism-compatible model parsing, meshes, motions, expressions, pose and Physics3 evaluation.
- Mocari's wgpu renderer is used with the **GL backend only** on Android. The engine explicitly requests `wgpu::Backends::GL`; it does not request or initialize Vulkan. On Android this backend uses OpenGL ES through the platform EGL implementation.
- wgpu surface is configured with the available alpha mode; each frame is cleared to transparent before the Live2D renderer draws the model.
- Model textures are decoded through a serial, memory-limited AssetSource. PNG inputs are accepted up to 4096 px; output side and decoded RGBA memory budget are configurable in Advanced Settings (defaults: 4096 px and 256 MiB).
- The render loop advances Mocari motion, expression, eye-blink, breath and LipSync controllers explicitly, then applies FaceTrack, fixed-step Physics3 and pose in order. The first available motion is used as the idle/fallback motion.
- AudioRecord: 16 kHz, mono, PCM 16-bit; normalized RMS level is sent to LipSync.
- Camera2: front/back selection, configurable YUV_420_888 resolution and target FPS, ImageReader maxImages=2, acquireLatestImage(). Actual resolution/FPS are chosen from device-advertised capabilities.
- MediaPipe Face Landmarker: on-device video mode, facial landmarks, blendshape coefficients and facial transformation matrix, one inference task in flight, input bitmap released on completion. Head Euler angles are baseline-relative; blendshapes and eye geometry drive Cubism parameters.
- The render loop has a configurable 10–60 FPS cap (default 30 FPS), while model physics runs at an independent configurable 10–60 fixed-step FPS (default 30 FPS). Physics catches up to six simulation steps per rendered frame so 60 FPS physics remains reachable at the minimum 10 FPS render setting. Camera FPS ranges prefer an exact fixed range when the device advertises one.
- Fourteen face parameters, a tracking-enabled flag and smoothing cross JNI as scalar values. Rust applies them on the render thread, with configurable exponential smoothing, so camera image buffers never enter the GPU renderer.
- Recalibration profiles: fixed, every 2/5/10 seconds, or after face loss. The checkbox controls recentering after face loss. Advanced sliders adjust head, blink and mouth sensitivity.
- The model library scans only model3 JSON entry points; referenced textures/motions/physics remain sidecar assets.

## Native engine loading / SONAME

- The previous device log proved that `libvtuberdroid_bridge.so` tried to load the Rust engine from the GitHub runner's absolute build path. The floating window and Camera2 worked, but `System.loadLibrary("vtuberdroid_bridge")` failed before JNI or model loading; therefore the blank overlay was not a model-rendering or alpha-composition failure in that test.
- The Rust engine build now receives `-Wl,-soname,libvtuberdroid_engine.so`; CMake declares the same `IMPORTED_SONAME` for its imported shared library.
- Java loads `vtuberdroid_engine` first and then `vtuberdroid_bridge`.
- CI verifies the engine SONAME, checks that the bridge DT_NEEDED entry is the basename `libvtuberdroid_engine.so`, checks that both libraries are present in the APK under `lib/arm64-v8a/`, and rejects runner absolute paths in the bridge dynamic section.
- Overlay creation is refused with an explicit message if either native library cannot load, rather than showing a blank floating window.

## Crash diagnostics

Persistent logs are written to:

- `/storage/emulated/0/vtuberdroid/logs/latest.log`
- `/storage/emulated/0/vtuberdroid/logs/session-YYYYMMDD-HHMMSS.log`
- `/storage/emulated/0/vtuberdroid/logs/logcat-latest.txt`

If the shared folder is temporarily inaccessible, the logger falls back to the app's external-files directory, then internal app files. After storage permission is granted, the logger retries the shared directory.

The main screen has a “Salvar diagnóstico / logs” button. It snapshots recent `main` and `crash` logcat buffers. Startup also captures the previous logcat buffer. A Java uncaught-exception handler appends stack traces. Native Rust and JNI diagnostics are emitted to logcat; the next app launch captures the crash buffer because Java cannot intercept a native SIGSEGV.

Important: Android tombstones may contain additional native crash details that an ordinary app cannot read. The logcat snapshot is the app-accessible record, not a guarantee that every tombstone is copied.

## Lifecycle hardening

- Camera session callbacks use a generation token and capture local references to their own HandlerThread and ImageReader. Late callbacks are ignored after stop/restart; callbacks and image acquisition are guarded and logged.
- Render sessions use an atomic generation counter. A stopped renderer cannot be accidentally revived by a new session setting a process-wide boolean back to true.
- JNI loading is performed inside service creation and failures are logged, rather than failing in a static class initializer before the diagnostics logger is ready.
- Renderer startup, ANativeWindow size, surface lifecycle, adapter choice, surface alpha capabilities, camera callbacks and shutdown are logged.

These are code-level race-condition fixes, not proof of the handset-specific crash's original cause. The device log from the next reproduction is still required to confirm whether the remaining issue is EGL/driver, window composition, camera service, or model-specific data.

## OpenGL ES and device requirements

- wgpu 30 GL backend is requested exclusively. Android GL support is best-effort and needs a compatible OpenGL ES 3.0+ driver; a device without Vulkan can still use this path.
- Android API 28 (Android 9) is the app minimum and the native engine is compiled for arm64-v8a only.
- If the EGL/GL driver fails to expose a compatible adapter or a transparent surface, the engine logs the adapter/surface error and stops the renderer. It does not silently switch to Vulkan.
- Physical-device verification is required for the actual GPU/driver and transparent overlay composition.

## Model folder

The model root is:

`/storage/emulated/0/vtuberdroid/`

A model3 JSON file is the library entry point. Mocari resolves the referenced MOC3, PNG textures, physics, pose, motion and expression files relative to the JSON file. Keep the original model folder structure intact. Models are not bundled with the app.

## Known gaps

- Optional touch-to-look is implemented as a separate input source. When enabled, it replaces only gaze coordinates; head pose, eyelids, mouth and expressions continue to use FaceTrack.
- Live expression and motion selection are exposed through the model context menu. Automatic tap hit-area motion triggering is not implemented.
- LipSync uses RMS level and depends on the model exposing compatible mouth parameters.
- Only arm64-v8a is packaged. No Vulkan fallback is included by design.
- A successful CI build verifies compilation and packaging, not runtime behavior on every Android GPU.

## Licenses and dependencies

- Mocari is MIT-licensed and pinned by git revision in engine/Cargo.toml.
- wgpu 30, raw-window-handle 0.6, pollster 0.4, image 0.25, log and android_logger are Rust dependencies.
- Android Camera2, AudioRecord, SurfaceView, WindowManager and native widgets are Android framework APIs. MediaPipe Tasks Vision Face Landmarker is used for on-device facial tracking.
- VTube Studio is not copied or linked; the official Cubism Core binary is not included.

## Removal rule

When a dependency or feature is removed, delete its entry from this file in the same commit. Record candidates as investigations until integration is verified.
