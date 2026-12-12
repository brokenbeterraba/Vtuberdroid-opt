# VtuberDroid Opt

A lightweight Android Live2D overlay with native Android controls, a transparent SurfaceView, a Rust/C++ model runtime and persistent crash diagnostics.

## Current implementation

- Native Android controls and WindowManager floating overlay.
- Mocari 0.4.3 (MIT) loads Cubism-compatible model3 JSON, MOC3 geometry, textures, motions, expressions and physics.
- wgpu 30 runs with the **OpenGL ES (GL) backend only** on Android. The engine explicitly requests GL and does not initialize Vulkan.
- Transparent overlay surface: clear alpha to zero, then draw model geometry.
- Mocari ModelAnimator evaluates model physics, starts an idle/first available motion, and provides eye-blink, breath and lip-sync controllers.
- Microphone RMS is passed to the model's LipSync controller.
- Camera2 uses a low-resolution YUV stream and drops stale frames. Camera callbacks are guarded against stale sessions.
- Render lifecycle uses a generation counter so an old native render session cannot be restarted accidentally by a new session.
- PNG textures are downsampled to at most 1024 px per side, with a total decoded texture memory budget of 32 MiB.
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

The OpenGL ES backend needs a compatible GLES 3.0+ driver. Vulkan is not selected or used by the current Android engine. Android API 24 is the minimum; arm64-v8a is the packaged ABI.

CI success verifies compilation and APK packaging, not runtime behavior on every device. Test overlay alpha and EGL/GL behavior on physical devices.

## Engineering notes

See [docs/ENGINEERING_NOTES.md](docs/ENGINEERING_NOTES.md) for the exact dependencies, memory limits, diagnostic paths and known gaps.
