# VtuberDroid Opt

A lightweight Android Live2D overlay. The app uses native Android controls and a transparent SurfaceView; the model runtime and GPU renderer are native Rust/C++.

## Current implementation

- Native Android control interface (no Compose, Flutter, Unity, or WebView).
- Floating SurfaceView overlay with drag, scaling, and touch-through mode.
- Mocari 0.4.3 (MIT) loads Cubism-compatible model3 JSON, MOC3 geometry, textures, motions, physics and pose sidecars.
- Vulkan/wgpu renders model geometry, clipping masks and blend modes. The overlay surface is cleared to transparent before model drawing.
- Mocari ModelAnimator evaluates the model's physics, starts an idle/first available motion, and provides eye-blink, breath and lip-sync controllers.
- Microphone RMS is passed to the model's LipSync controller.
- Camera capture uses a small YUV stream and discards stale frames. Facial landmark tracking is not connected yet.
- PNG textures are downsampled to at most 1024 px per side, with an aggregate decoded texture memory budget of 32 MiB.
- The library lists model3 JSON entry points only; textures, motions and physics files stay grouped inside their model directory.

## Model folder

Create:

```
/storage/emulated/0/vtuberdroid/
```

Place each model folder beneath this directory. The model3 JSON is the library entry point, and its referenced MOC3, texture, physics, pose, motion and expression files must remain at the relative paths declared by that JSON.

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

The scanner displays one item for each model3 JSON. It does not display texture PNGs as separate characters.

On Android, grant storage read/write permission to access this shared folder. No model assets are bundled with the project; use only models you are licensed to use.

## Build

GitHub Actions compiles the Rust engine for arm64-v8a, then builds the Android APK. Open the Actions tab and download the artifact named VtuberDroid-Opt-debug.

The native renderer currently requires Vulkan and Android API 24 or later. The CI result proves successful compilation and APK packaging, not real-device rendering for every model/GPU.

## Engineering notes

See [docs/ENGINEERING_NOTES.md](docs/ENGINEERING_NOTES.md) for the exact integrated dependencies, memory limits and known gaps.
