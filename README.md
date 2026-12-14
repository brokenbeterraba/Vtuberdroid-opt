# VtuberDroid Opt

> **Alpha 0.1 — experimental Android Live2D overlay**

VtuberDroid Opt is an experimental project exploring a lightweight Live2D VTuber runtime for older Android devices. The goal is to make a floating avatar and local face tracking usable on phones with limited memory and processing power.

The application was created using a VibeCode-assisted workflow. It is an independent project and is **not** the official Live2D Cubism SDK.

## Project status

- **Release:** Alpha 0.1
- **Minimum Android version:** Android 9 (API 28)
- **Packaged ABI:** arm64-v8a
- **Graphics backend:** wgpu GL / OpenGL
- **Face tracking:** MediaPipe Face Landmarker, on-device
- **Live2D runtime:** Mocari (third-party Rust runtime)
- **Shizuku / ADB touch gaze:** experimental and requires rework

Alpha means that features and device compatibility are still being tested. A successful CI build does not guarantee runtime compatibility, stable FPS, or a specific RAM footprint on every phone.

## Main features

- Floating Live2D avatar rendered over other apps.
- Model discovery and selection for Cubism 3+ `.model3.json` packages.
- Camera-based face tracking with head, eye, gaze, mouth, and expression mapping.
- Microphone volume-based lip sync.
- Separate camera, renderer, and physics frame-rate controls.
- Battery saver, performance, and quality profiles.
- Texture size and texture-memory budget controls.
- Per-model visibility and parameter controls where model metadata supports them.
- FaceTrack diagnostics and log export.
- English, French, Spanish, and Portuguese locale selection; translated coverage is partial and some screens still need translation.

## Device targets

The long-term target is Android phones with **2 GB RAM and quad-core CPUs**, starting at Android 9. This is a development target, not a verified minimum specification. The current build is arm64-v8a only.

The Face Landmarker input is capped at 640×480. Selecting a camera mode above that limit does not improve inference detail; larger frames would be reduced and consume additional resources.

## Install and test

1. Download the `VtuberDroid-Opt-debug` artifact from a successful [GitHub Actions build](../../actions/workflows/android-build.yml).
2. Install the APK on an arm64-v8a device running Android 9 or later.
3. Grant camera, microphone, overlay, and file access only when using the corresponding features.
4. Place user-owned Live2D model folders under `/storage/emulated/0/vtuberdroid/`, preserving each model's relative file structure.
5. Start with the **Performance** profile on older devices.

## Build from source

The automated workflow is defined in [android-build.yml](.github/workflows/android-build.yml). It sets up JDK 17, Android SDK/NDK, Rust and cargo-ndk, then:

1. Runs the Rust engine unit tests.
2. Builds the native Rust engine for arm64-v8a.
3. Runs Android unit tests.
4. Builds the debug APK.
5. Checks that the expected native libraries are packaged.

The workflow is the canonical build recipe. See [Architecture](docs/ARCHITECTURE.md) for the component map and execution flow.

## Configuration

| Area | Purpose |
|---|---|
| Profile | Battery saver, performance, or quality presets |
| Camera | Facing, supported input size, and capture FPS |
| Graphics | Live2D renderer FPS |
| Physics | Live2D physics update FPS |
| Model and memory | Texture dimensions and memory budget |
| FaceTrack | Sensitivity, smoothing, calibration, and detector confidence |
| Diagnostics | Preview, logs, and runtime status |

Manual camera choices are preserved. The automatic profile chooses a conservative input size to reduce work on low-memory devices.

## Known limitations

- The 2 GB RAM / quad-core target has not been certified through a device test matrix.
- Shizuku and ADB touch-gaze integration must be reworked and tested before being considered supported.
- Model controls depend on the model's own parts, parameters, and metadata. A clothing element baked into the same mesh cannot be hidden as an independent part.
- Face Landmarker still computes its full landmark model; reducing diagnostic preview points does not reduce inference cost.
- Only arm64-v8a is packaged at this stage.
- Vulkan is not selected by the current renderer configuration.
- Performance and camera behavior vary by Android version, vendor camera implementation, GPU driver, and Live2D model.

## Documentation

- [Architecture and runtime flow](docs/ARCHITECTURE.md)
- [Model compatibility](docs/MODEL_COMPATIBILITY.md)
- [Engineering notes](docs/ENGINEERING_NOTES.md)
- [Testing plan](docs/TESTING-PLAN-0.10.0.md)
- [Documentation index](docs/README.md)
- [Changelog](CHANGELOG.md)
- [Contributing](CONTRIBUTING.md)

## Privacy

Face tracking is processed locally on the device. The application does not need to upload camera frames to a server for its FaceTrack pipeline. Microphone access is used only when volume-based lip sync is enabled.

## Credits

- [MediaPipe Tasks Vision](https://developers.google.com/mediapipe)
- [Mocari](https://github.com/Eatgrapes/Mocari)
- [wgpu](https://github.com/gfx-rs/wgpu)
- [Shizuku](https://github.com/RikkaApps/Shizuku) — optional integration, currently experimental

Check the licenses of all third-party components and only use Live2D models that you are authorized to use. The repository does not include third-party avatar models.
