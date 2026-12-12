# Engineering notes — current build

Last updated: 2026-12-12

## Actually used in this prototype

- Android framework Java APIs only; no UI framework, image library, camera library, or audio library dependency.
- Native Android widgets (Button, Switch, SeekBar, TextView).
- WindowManager application overlay with a transparent custom View.
- Android Canvas for the temporary PNG/fallback avatar.
- Android Camera2 API: front camera, smallest available YUV stream closest to 320x240, ImageReader maxImages=2, acquireLatestImage(), immediate close, target FPS range capped at 15 where supported.
- AudioRecord: 16 kHz, mono, PCM 16-bit; one reusable sample buffer and RMS voice level.
- Custom SpringMotion: one damped spring, fixed maximum integration step, no external physics engine and no per-frame object allocation.
- Recursive model scan capped at depth 5 and 300 entries under /storage/emulated/0/vtuberdroid.
- Bitmap decode downsampled so the longest side is at most 512 px.
- Drawing is event-driven; the avatar view schedules another frame only while voice motion or spring settling is active.

## Deliberately not included

- No Flutter, Unity, Unreal, Jetpack Compose, OpenCV, or general-purpose physics framework.
- No VTube Studio code; its Android application is proprietary.
- No Live2D Cubism SDK binary in this repository.
- No external model or texture assets.

## Live2D runtime investigation

- Ricardo-Kaslana/l2d-viewer is MIT-licensed and includes a Rust/Mocari runtime with model motion and physics, but its current Android render path uses Flutter + wgpu/Vulkan and is not yet integrated into this native overlay. It is a candidate to study, not a dependency in this APK.
- SakuraMotion/PurismCore is MIT-licensed C99 and Android-capable, but it implements the Cubism Core-compatible model evaluation API, not a ready-made Android overlay renderer or a complete Physics3.json framework. It is a candidate for the next runtime integration.
- Official Cubism SDK supports Android/OpenGL, but Cubism Core is distributed under Live2D's proprietary SDK terms and is not checked into this repository.
- Do not mark any candidate as integrated until its source/binary is actually built and a real user model is rendered.

## Physics decision

The initial physics is a lightweight damped spring used for subtle avatar tilt/secondary motion. It is intentionally not claimed to implement Live2D's exported Physics3.json. The next physics milestone is to connect model physics outputs to the renderer or implement a compatible subset only after the renderer is selected.

## Known first-build limitations

- PNG avatars and a simple fallback avatar can be displayed.
- .model3.json files are discovered, but Cubism model rendering, masks, deformers, expressions, motions, and physics3.json are not yet implemented.
- Camera capture is functional but does not yet run face landmarks or drive Live2D parameters.
- Microphone RMS is functional and drives placeholder avatar mouth motion/tilt; final Live2D mouth parameter mapping remains pending.
- The overlay supports drag, scale, and touch-through. Android may block touch-through in some system/app combinations by design.
- Storage uses legacy external-storage compatibility (targetSdk 29) to access the requested shared root directory on older Android releases. Modern store-ready scoped-storage support is a separate task.

## Removal rule

When a dependency or feature is removed, delete its entry from this file in the same commit. Candidate projects stay under investigation until integration is verified.
