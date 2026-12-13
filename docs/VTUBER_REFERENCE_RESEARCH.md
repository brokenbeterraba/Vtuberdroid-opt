# VTuber architecture research notes

This document records reference architectures and implementation rules used to guide VtuberDroid. It does not copy proprietary code or model assets.

## Live2D Cubism runtime

Official Cubism documentation confirms that:
- A model package links the MOC3, texture PNGs, physics3.json, motions and expression files through model3 JSON.
- Physics is authored in the model's physics3.json and should be evaluated by the runtime rather than approximated with generic body-angle offsets.
- Expressions are expression motions, typically exp3.json, with parameter operations that can add, multiply or overwrite. The order in which motions, expressions, eye blink, physics, lip-sync and tracking write parameters materially changes the final face.
- A robust runtime should expose parameter values and mapping ranges rather than assume every artist uses identical parameter ranges.

References:
- https://docs.live2d.com/en/cubism-sdk-manual/physics/
- https://docs.live2d.com/en/cubism-sdk-manual/expression/
- https://docs.live2d.com/en/cubism-sdk-manual/parameters/
- https://docs.live2d.com/en/cubism-sdk-manual/model-param-updater/

## Face tracking

MediaPipe Face Landmarker provides 478 3D landmarks, 52 ARKit-style blendshape scores and a 4x4 facial transformation matrix. The current app already requests blendshapes and the matrix; its tracking pipeline therefore has the core signals required for yaw, pitch, roll, blink, gaze, mouth and asymmetrical expression mapping. Future improvements should focus on calibration, stable matrix-to-Euler conversion, confidence-aware smoothing, parameter mapping and visible diagnostics before replacing the detector.

OpenSeeFace is a useful alternative reference. It uses a MobileNetV3-based tracker, offers model speed/quality choices, and is designed around avatar-useful landmark stability. Its documentation reports good behavior in low light/noise and wide head poses, but also warns that tracking can consume a CPU core and that eye tracking can be less accurate than MediaPipe. It is not a drop-in Android library: its current architecture includes Python/ONNX Runtime and UDP transport. Benchmark an Android-native port or compatible model before considering replacement.

References:
- https://developers.google.com/edge/mediapipe/solutions/vision/face_landmarker
- https://github.com/emilianavt/OpenSeeFace

## VTuber application behavior

VTube Studio's public wiki is a useful behavior reference, not an implementation dependency:
- Tracking input parameters are mapped to arbitrary Live2D output parameters with editable input/output ranges and smoothing.
- Camera FPS is independent from application render FPS.
- It exposes tracking-loss behavior, recalibration, eye-blink linking, sensitivity and voice lip-sync.
- It supports model-specific parameter setup rather than relying only on a fixed standard parameter list.

This implies the next major product feature after the 0.11 runtime controls should be a per-model parameter inspector and mapping editor, followed by expression/motion selection and hotkey actions.

Reference:
- https://github.com/DenchiSoft/VTubeStudio/wiki/VTS-Model-Settings
- https://github.com/DenchiSoft/VTubeStudio/wiki/VTube-Studio-Settings

## Alternative 2D puppet architecture

Inochi2D separates its puppet format/SDK, rigging tool and runtime VTuber application. This is a strong architectural reference for separating model format, runtime, tracking adapters and user interface. It is not a drop-in replacement for Live2D: Inochi2D uses its own puppet format and deformation model. VtuberDroid should keep Live2D compatibility as its current target.

References:
- https://github.com/Inochi2D/inochi2d
- https://github.com/Inochi2D/inochi-session
- https://docs.inochi2d.com/en/latest/

## Android camera and memory

Android CameraX documents STRATEGY_KEEP_ONLY_LATEST as the preferred backpressure mode when inference may take longer than a camera frame interval: stale frames are dropped rather than queued, avoiding latency and memory growth. VtuberDroid currently uses Camera2 acquireLatestImage plus a single in-flight inference frame, which follows the same principle. Its YUV-to-bitmap conversion should stay bounded and avoid full-resolution intermediate ARGB images.

References:
- https://developer.android.com/media/camera/camerax/analyze
- https://developer.android.com/reference/androidx/camera/core/ImageAnalysis

## Architecture decisions

1. Keep the current native Android + Rust/Mocari runtime. Do not migrate the app to Unity, Flutter or a different puppet format.
2. Keep Camera2/FaceTrack, render, physics and microphone clocks independently configurable.
3. Prefer model-authored physics and expressions. Generic motion is only a fallback when the model has no authored rig.
4. Add a model capability inspector and arbitrary parameter mapping before assuming a fixed mapping will fit every creator's model.
5. Profile real devices (Moto E7 and Moto g(60)) before changing inference backend or adding more heavy ML models.
6. CI build success is necessary but never substitutes for device validation of face tracking, model physics, transparent overlay, memory and sustained thermal behavior.
