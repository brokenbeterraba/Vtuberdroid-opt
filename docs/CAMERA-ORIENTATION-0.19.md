# Camera and FaceTrack rebuild — 0.19.0

## Goal

Keep the complete camera field of view and keep the FaceLandmarker input coordinate system tied to Android's logical display orientation. The change is deliberately isolated from Live2D rendering and does not reduce the 478-point mesh.

## Capture pipeline

1. Read Camera2 camera characteristics, active sensor array, supported real-time YUV output sizes and AE FPS ranges.
2. Select a normal real-time YUV stream. High-resolution still-capture sizes are not considered for continuous face tracking.
3. Prefer an output stream matching the active sensor array aspect ratio. The user's resolution is treated as a quality/pixel budget, not as an instruction to switch sensor aspect ratio.
4. Request the complete active sensor array through SCALER_CROP_REGION when the device accepts it.
5. Read Image.cropRect, convert its complete valid area to a memory-tier-limited bitmap and preserve aspect ratio. The conversion does not stretch or center-crop the image.
6. Feed ImageProcessingOptions.rotationDegrees using the camera sensor orientation, lens facing and Display.getRotation. Physical orientation remains diagnostic only; display rotation is the coordinate reference used by the Activity/overlay.
7. The MediaPipe output pose matrix is consumed without applying the same input-frame rotation again. This avoids mixing image-frame and avatar-frame rotations.

## Rotation model

Display.getRotation is counter-clockwise relative to the device's natural orientation. SENSOR_ORIENTATION describes the camera sensor's fixed mounting. These are not interchangeable values. The implementation uses the front/rear-lens sign convention in CameraOrientationMath.

MainActivity is declared fullSensor so the application window may use all supported device orientations, including reverse portrait and reverse landscape. Tablets with natural landscape are not assumed to have portrait as their baseline.

A device with system auto-rotate locked may keep its display rotation fixed; the current 0.19 implementation follows the display coordinate space rather than independently rotating the camera based on a second sensor. This case must be included in physical testing before claiming support.

## FPS and resolution changes

Camera configuration is keyed by lens facing, requested dimensions, requested FPS and tracking confidence values. ACTION_CONFIG compares the current key with the active session and tears down/reopens Camera2 when the key changes. A new session receives its selected YUV stream and AE FPS range before capture begins.

The requested FPS is constrained by the stream's reported minimum frame duration and the available AE target ranges. A fixed range matching the requested FPS is preferred when supported; otherwise the narrowest containing range is preferred. Camera hardware may still fail to sustain the requested rate in poor light or under thermal load; runtime diagnostics report actual camera and inference FPS separately.

## Resource policy

The complete face mesh is retained. Only input image pixels are limited; the 478-point mesh is retained. The tier considers both total and currently available RAM:
- up to 2.5 GB total RAM, Android low-memory status, or less than 512 MB available: 480 × 360 maximum;
- up to 4.5 GB total RAM or less than 1 GB available: 640 × 480 maximum;
- otherwise: 960 × 720 maximum.

Runtime diagnostics log PSS, native/Java heap, CPU, thread count, total/available RAM, Android low-memory status, memory class, input sizes, cropRect, frame drops, measured camera/inference FPS, YUV conversion time, inference time and active GPU/CPU delegate.

Default texture budget is reduced to 64 MB (maximum 100 MB) and blink sensitivity defaults to 100%.

## App appearance

The launcher icon is supplied as an adaptive Android icon. Light, dark and system-following themes are selectable through Advanced Settings. The explicit light/dark choices do not depend on the device exposing a system theme toggle.

## External implementation references

- Android Camera2 camera orientation guidance: https://developer.android.com/media/camera/camera2/camera-preview
- Android CameraX image analysis and rotation metadata: https://developer.android.com/media/camera/camerax/analyze
- MediaPipe Face Landmarker outputs and image rotation options: https://ai.google.dev/edge/mediapipe/solutions/vision/face_landmarker
- VTube Studio tracking controls and parameter mapping are used as product-behavior references, not as an embeddable SDK.
- VirtualFaceCapture-MNN (Apache-2.0) is recorded as a candidate for a separate tracker benchmark: https://github.com/Voine/VirtualFaceCapture-MNN. It is not linked into this branch yet. A native MNN model/runtime replacement should only be accepted after running the same camera frames through both engines on older and newer target devices.
- AndroidMoCap is used only as a conceptual reference. Its PolyForm Shield license contains a non-compete restriction and is not suitable for incorporation into this competing VTuber application.

## Required physical validation

Automated unit tests cover frame-size choice, crop-free aspect-preserving scaling and camera/display rotation math. They cannot prove device-camera HAL behavior.

Test on at least:
- Android 10 low-memory device (about 2 GB RAM);
- Android 12 Snapdragon device;
- tablet whose natural orientation is landscape.

For each device, test portrait, both landscape directions, reverse portrait, rotate while the camera is active, display auto-rotate enabled and disabled, camera resolution/FPS changes, front/rear camera, low-light operation and face reacquisition. Confirm that the camera image and avatar axes stay aligned and inspect RuntimeDiag logs.

## Known boundaries

The application currently targets API 28+ and packages arm64-v8a only. Devices limited to 32-bit ARM or Android 8 and earlier are not supported by this build. CI success confirms compilation and automated tests only; it is not a substitute for the physical orientation matrix above.
