# Runtime integration review

## Scope

This change deliberately preserves the existing Android-native UI, overlay layout/positioning, model textures, model image dimensions, renderer quality settings, and existing performance configuration. It does not add image compression, PNG/JPG resizing, bone reduction, render-resolution caps, or a new UI framework.

## Verified integration problems in the previous render loop

The app called `ModelAnimator::update` and then applied FaceTrack values and called `ModelRuntime::apply_physics` again. Mocari's `ModelAnimator::update` already resets parameters, advances motions/blinks/expressions/breath/lip sync, applies parameter overrides, advances physics, applies pose, and rebuilds meshes. As a result, the previous path advanced physics twice per rendered frame: once before the current frame's face parameters, and again after FaceTrack. The explicit frame sequence now advances motions/controllers, applies current FaceTrack parameters, advances model-authored physics once, advances pose once, and rebuilds meshes once.

## Newly connected model controls

The existing model popup now exposes expression and motion selection without replacing the Android-native UI. The Android service passes the selected asset path through JNI to the Rust render thread. The engine validates that the path is inside the active model directory and that it is declared by that model's `.model3.json` before loading it. Expressions use Cubism fade blending; motions use the model's motion reference and declared `Loop` metadata. Stop commands fade active expressions/motions out through their managers.

## Face parameter compatibility

The engine still prefers standard Cubism parameter IDs. It now also recognizes a small, explicit list of common artist naming variants (e.g. HeadAngleX/HeadAngleY/HeadAngleZ and EyeLeftOpen/EyeRightOpen). It deliberately does not guess arbitrary parameter semantics. Models using completely custom IDs still need an explicit per-model mapping editor; missing channels are logged instead of silently mapped to an unrelated parameter.

## ADB touch input

The Shizuku/ADB touch reader now tracks Android multitouch slots and follows a stable primary contact instead of allowing whichever finger emitted the last coordinate to take over the gaze position. Down/up transitions are not dropped by the 30 Hz Binder update throttle. Restart waits briefly for the previous getevent reader to release its stream before launching another.

## Important model limitations

- Live2D hair/clothing/accessory physics comes from the model's authored `physics3.json` and parameter rig. The runtime can execute configured physics, but it cannot invent missing physics groups or bone/parameter rigging.
- A model that omits a physics file receives only the existing body-angle fallback. That fallback is not hair/cloth simulation.
- Face tracking quality depends on camera image, lighting, occlusion, face pose, and the quality of the model's parameter rig. A CI build cannot prove perfect facial fidelity on a physical phone.
- This change keeps the existing MediaPipe model and capture pipeline. It does not replace the tracker or alter the model texture pipeline.

## CI gate

The Android workflow now runs the Rust engine unit tests before compiling the ARM64 Android shared library and APK. It verifies the shared-library SONAME and the APK's `DT_NEEDED` dependency so the bridge cannot accidentally depend on a CI machine's absolute build path.
