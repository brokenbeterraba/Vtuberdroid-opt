# Configurable runtime — 0.11.0

## Independent quality controls

The advanced settings page exposes independent controls for:
- Camera2 capture resolution (160x120 through 1920x1080) and requested AE FPS (10–60).
- Live2D render FPS (10–60).
- Cubism physics simulation frequency (10–120 fixed updates/s).
- SurfaceView render-buffer scale (50–200%) without changing the on-screen overlay dimensions.
- PNG texture maximum side (256–2048 px) and decoded RGBA memory budget (8–100 MiB).

Defaults are intended to provide a normal-quality starting point rather than forcing an economy mode: 640x480 camera at 30 FPS, 30 FPS rendering, 60 Hz physics, 100% render buffer, 1024 px textures and a 64 MiB decoded texture budget. Actual camera output and FPS remain limited by the capabilities advertised by the device.

## Scheduling

The render loop is capped independently. Physics uses a fixed timestep with a bounded accumulator; a render frame may run multiple physics substeps when physics FPS is higher than render FPS. The accumulator is capped and excess backlog is discarded after a long stall to prevent a spiral of death. Motion, expression, blink, breath and lip-sync controllers continue to update on the render clock; model-authored physics3.json is advanced on the physics clock.

## Camera memory

Camera2 still captures at the selected source resolution. Before MediaPipe inference, YUV_420_888 is sampled directly into an ARGB bitmap no larger than 640x480. This avoids allocating a full-resolution ARGB bitmap and then allocating another scaled copy. ImageReader maxImages is 2 and the inference path retains only one frame in flight. The camera's source resolution is configurable, while the current FaceTrack preprocessing ceiling remains 640x480.

## Texture memory

PNG files are resized during the model AssetSource read when either dimension exceeds the configured maximum. The decoded RGBA texture bytes are accounted against the configured model texture budget before GPU upload. PNG file-size compression and decoded GPU memory are different quantities: reducing PNG bytes alone does not reduce the GPU's RGBA allocation. The main RAM savings come from reducing decoded dimensions, bounding the total decoded texture set, and avoiding duplicate CPU image buffers.

## Known limitations to verify

- SurfaceView fixed buffer scaling is implemented as a render-resolution control; verify quality, alpha composition and GPU behavior on physical devices.
- The physics frequency is a fixed-step simulation clock evaluated on the render thread, not a separate parallel physics thread. It can perform multiple simulation substeps per visible frame.
- Camera resolution/FPS are requested from Camera2 and the device may select a supported size/range rather than the exact requested value.
- CI can prove compilation and APK packaging, not model-specific physical movement, facial expression fidelity, memory pressure or sustained thermal performance.
