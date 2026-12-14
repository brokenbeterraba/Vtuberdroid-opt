# Engineering notes — Alpha 0.1

Last updated: 2026-12-14

## Scope

This document records implementation details verified in the current source tree. It does not claim that every feature works on every handset.

## Runtime components

- Native Android Java UI and services.
- Android `WindowManager` overlay containing a `SurfaceView`.
- Camera2 and `ImageReader` for camera frames.
- MediaPipe Tasks Vision Face Landmarker 1.2.3 for on-device facial inference.
- C++ JNI bridge in `app/src/main/cpp/native_engine_jni.cpp`.
- Rust engine in `engine/src/lib.rs`, using Mocari 0.4.3 at pinned git revision `5037e7182c66f3717deedc81f0202c759110218c`.
- wgpu 30 with the GL backend explicitly requested. No Vulkan backend is selected.
- Shizuku API/provider 13.1.5 are dependencies; the touch-input integration is experimental and requires rework/validation.

## Android and ABI

- `minSdk 28` (Android 9), `targetSdk 29`, `compileSdk 35`.
- Only `arm64-v8a` is packaged.
- Android 5.x compatibility is not implemented or verified. Do not describe API 21 as supported.
- The goal of testing on 2 GB RAM and quad-core devices is a project target, not a measured guarantee.

## FaceTrack source and data path

The app uses Google MediaPipe Tasks Vision Face Landmarker. Gradle downloads the official task model from Google Cloud Storage during `preBuild` and checks the expected byte size and SHA-256 before packaging. Inference is local to the device.

Camera2 delivers YUV frames through ImageReader. The service copies a frame for inference and releases the camera image; camera and face-inference work are handled on separate serialized workers. The Face Landmarker returns facial landmarks, blendshape categories and a facial transformation matrix. Java converts those outputs into head, gaze, eyelid, mouth and expression values and passes scalar values to Rust through JNI.

The inference mesh remains 478 points. A setting that limits diagnostic-preview points does not reduce MediaPipe's internal inference work. FaceTrack uses a neutral reference calibration at the beginning of a camera session. Cubism response depends on the parameter IDs supported by each model.

## Live2D-compatible engine source

The Rust engine uses the third-party open-source Mocari project, pinned in `engine/Cargo.toml` to commit `5037e7182c66f3717deedc81f0202c759110218c`. The dependency declaration identifies MIT licensing. This is not the official Live2D Cubism SDK.

Mocari loads the model3 entry point and referenced assets and supplies runtime components for model animation, motions, expressions, eye blink, breath, lip sync and Physics3. The first Idle motion is preferred; otherwise the first available motion may be selected. Listed expressions are not automatically enabled as a default.

The engine renders through wgpu 30 configured with `wgpu::Backends::GL`. The Android NDK window is passed through JNI. Alpha composition depends on surface/driver capabilities; the engine logs the alpha modes it can use.

## Texture memory controls

The Rust `MobileAssets` implementation serializes PNG decoding, validates source dimensions, resizes textures exceeding the configured maximum side and optionally caches resized outputs. The texture budget is only a budget for decoded model textures; it is not a total-process RAM cap. Camera, MediaPipe, Java, model runtime, GPU and Android system memory are additional costs.

## Camera, frame rates and audio

Camera resolution and FPS are negotiated against the sizes/ranges advertised by Camera2. Render FPS and physics FPS are configured separately. Physics uses a fixed-step accumulator with a cap on catch-up steps.

Microphone lip sync uses AudioRecord mono PCM at 16 kHz and an RMS amplitude value. It is volume-based rather than phoneme recognition, and the model must expose compatible mouth parameters.

## Shizuku status

The repository contains Shizuku API/provider dependencies, a UserService and AIDL callback path for optional touch-event reading. It is not considered production-ready in Alpha 0.1 and must be reworked and tested across Android versions/manufacturers. Do not advertise it as stable support.

## FaceTrack timing and smoothing review — 2026-12-14

The Android inference worker may complete fewer frames per second than the Rust renderer presents. These are separate clocks. The JNI seqlock now exposes its committed sequence to the renderer, allowing the engine to distinguish a newly validated FaceTrack sample from another draw of a held sample.

The adaptive filter estimates signal velocity only when that sequence changes and divides by elapsed monotonic time between inference samples. Render-frame delta is used only for interpolation. This avoids interpreting a low inference rate as an extreme facial-expression velocity. The filter uses channel-specific responses: head pose remains more responsive, while brows, smile and cheek transitions receive stronger damping. Mouth and eyelids retain a quicker response so lip movement and blinks are not excessively delayed.

Eyelid handling was also made more conservative. Visibility fallback may only borrow a bounded fraction from the opposite eye; optional turned-head linking moves toward the pair's average rather than copying the most-open eye. The turned-head link is disabled by default and remains available in Advanced settings. A transient invalid facial transformation matrix now retains the last valid head pose while current blendshape results continue to update.

MediaPipe Face Landmarker is already configured for one face; Google documents temporal smoothing for numFaces=1. This does not replace the application's render-side filter because model inference and Live2D rendering run at different rates.

Automated tests cover inference-sample timing independent of 30/60 FPS rendering, held-sample velocity history, stronger expression damping, and the bounded eye fallback. These tests do not replace physical-device checks of phone rotation, low-light tracking, rapid blinks, or expression latency.

## Diagnostics

The app writes persistent logs and can capture Android logcat buffers. Periodic diagnostics include PSS, native/Java heap, CPU, thread count, camera/inference FPS and dropped-frame information. These measurements should be collected on target devices before making performance claims.

## Build verification

The Android Actions workflow runs Rust library tests, builds the Rust cdylib for arm64-v8a, runs Android unit tests, assembles the APK and checks the native library SONAME/DT_NEEDED relationship. CI success proves build/package checks, not runtime performance or compatibility on all hardware.
