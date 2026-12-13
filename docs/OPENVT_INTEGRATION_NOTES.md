# OpenVT integration notes — VtuberDroid Opt

## Scope

OpenVT (https://github.com/erodozer/open-vt) is a Godot/GDScript VTuber application.
VtuberDroid Opt is an Android-native Java/Rust application. The projects do not share
a runtime or rendering stack, so importing the OpenVT application wholesale would add
a second engine and duplicate camera/model/rendering systems.

This project uses OpenVT as an architectural reference for:
- separating tracking input from parameter mapping and model output;
- adaptive smoothing/interpolation for irregular camera frame timing;
- keeping optional tracking providers inactive until selected;
- treating expressions and model parameters as composable, model-specific inputs.

## What is actually integrated

No OpenVT source files are copied into this repository. The 0.12.0 candidate implements
an independently written One Euro filter in Rust, with tests for cutoff and frame-time
behavior. The existing Camera2 + MediaPipe tracker, JNI, Mocari runtime, and Android
overlay remain the only active pipeline.

The tracker now reads physical device orientation while camera tracking is enabled,
rather than relying exclusively on display rotation. This is important when the device
is physically rotated while Android keeps the display orientation locked.

## Licensing

OpenVT is distributed under the MIT license. Its third-party dependencies and bundled
assets may have separate licenses. Since this project does not copy OpenVT code or
bundle its dependencies, this change does not import those third-party components.
Any future direct source reuse must preserve the applicable copyright and license
notices and be reviewed dependency-by-dependency.

## Remaining device validation

CI can verify compilation and automated tests but cannot prove camera tracking on a
physical device. Test at least:
1. Portrait and landscape while keeping the face in view.
2. Small yaw/pitch turns and a larger head turn.
3. Moderate and dim lighting.
4. Camera disable/enable and overlay stop/start cycles.
5. Microphone lip-sync on/off while the face remains visible.
6. Face lost/reacquired; eyes should remain half-open during the loss.
