# Engineering notes — native Live2D overlay

Last updated: 2026-12-12

## Components actually wired into this build

- Native Android widgets: Button, Switch, SeekBar and TextView. No Flutter, Compose, Unity or WebView.
- Android WindowManager application overlay containing a transparent SurfaceView. The holder requests PixelFormat.TRANSLUCENT and places the model surface above the overlay window content.
- C++ JNI bridge obtains an ANativeWindow from the SurfaceView and calls the Rust engine.
- Rust engine uses Mocari 0.4.3 (MIT, pinned to commit 5037e7182c66f3717deedc81f0202c759110218c) for Cubism-compatible model parsing, model runtime, mesh generation, motions, pose, and Physics3 evaluation.
- Mocari wgpu renderer uses Vulkan on Android and supports drawable order, clipping masks, inverted masks, offscreen groups and supported blend modes.
- Overlay framebuffer is cleared with RGBA transparent; the model renderer is called with no solid background clear.
- Model textures are decoded through a serial, memory-limited AssetSource. PNG input side is capped at 4096 px, downsampled to a maximum side of 1024 px, and total decoded RGBA textures are capped at 32 MiB.
- Animation update uses Mocari ModelAnimator: first idle motion (or first available model motion), eye blink, breath, model physics and an audio-fed LipSync controller.
- AudioRecord: 16 kHz, mono, PCM 16-bit, one reusable sample buffer; normalized RMS level is sent to the model LipSync controller.
- Camera2: front camera, smallest available YUV stream closest to 320x240, ImageReader maxImages=2, acquireLatestImage(), immediate close, target FPS range capped to 15 where supported.
- Model library scans only model3 JSON entry points. A directory with a model entry point is treated as a model package; its texture/motion/physics files are not shown as separate avatars.
- Release profile for Rust uses optimization level 3, thin LTO, one codegen unit and stripped symbols. Android ABI currently builds arm64-v8a only.

## Transparent rendering contract

- WindowManager layout uses PixelFormat.TRANSLUCENT.
- SurfaceView holder uses PixelFormat.TRANSLUCENT and is placed on top of the overlay window.
- Vulkan surface chooses a supported premultiplied, postmultiplied or inherited alpha mode when available; the renderer clears each frame to transparent and draws only the model.
- If a device exposes only an opaque Vulkan surface mode, true alpha composition may not be supported by that GPU/driver. This must be verified on physical devices; do not claim transparency is universal without testing.

## Physics and animation

The old hand-written spring used by the placeholder Canvas avatar was removed. Mocari's model runtime now evaluates the physics data referenced by the model3 JSON as part of ModelAnimator.update(). This is the model-authored Cubism physics path, not a generic screen-space spring approximation.

## Model folder

The user-selected root is:

/storage/emulated/0/vtuberdroid/

A model3 JSON file is the library entry point. Mocari resolves its referenced MOC3, PNG texture, physics, pose, motion and other sidecar files relative to that JSON file's directory. The app does not copy or redistribute model assets.

## Explicitly not integrated / current limits

- Face landmark tracking is not wired yet. The camera switch currently opens a low-resolution YUV capture stream and discards each latest frame to avoid a queue; it does not drive head/eye parameters yet.
- Live expression selection and tap hit-area motions are not exposed in the Android UI yet.
- Microphone lip sync drives Mocari's LipSync controller. It depends on the model exposing the expected LipSync parameter group; each model may need parameter mapping.
- No Vulkan-to-OpenGL fallback is currently included. Android API 24 is the minimum and the native engine is compiled for arm64-v8a only.
- No bundled model assets. Test with models the user is licensed to use.
- A successful CI build proves compilation and APK packaging, not that a particular model renders correctly or that the surface alpha path works on every phone.

## License and dependencies

- Mocari is MIT-licensed and pinned by git revision in engine/Cargo.toml.
- wgpu 30, raw-window-handle 0.6, pollster 0.4, image 0.25, log and android_logger are Rust dependencies.
- Android Camera2, AudioRecord, SurfaceView, WindowManager and native widgets are Android framework APIs.
- VTube Studio is not copied or linked. The official Live2D Cubism Core binary is not included.

## Removal rule

When a dependency or feature is removed, delete its entry from this file in the same commit. Candidate projects stay under investigation until integration is verified.
