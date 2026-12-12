# VtuberDroid Opt 0.10.0 — test candidate and integration plan

## Changes in this candidate

- The Shizuku/getevent reader is now owned by `OverlayService`, not `TouchDebugActivity`. Leaving or destroying the debug Activity must no longer stop touch tracking. The explicit stop button and full application shutdown still stop and unbind the remote user service.
- Touch coordinates continue to update the existing Live2D gaze channel through the service callback. The capture is opt-in and should not write raw coordinates to logs or files.
- Face pose roll now uses the correct column-major matrix entries (`atan2(R10, R00)`) from MediaPipe's 4x4 facial transformation matrix.
- Head neutral calibration averages 18 detected frames instead of adopting one noisy first frame. The main screen has a manual recenter/calibrate action.
- Eye blink scores can be checked against per-eye landmark geometry. A separate linked-blink option smoothly links the two eyes only when head yaw passes a configurable threshold, preserving independent winks while facing forward.
- MediaPipe detection, presence and tracking confidence thresholds are adjustable in Advanced settings.
- Camera health distinguishes a stopped camera stream, stalled inference, MediaPipe initialization failure, and a camera that is processing frames but has no visible face. It attempts up to two orderly recoveries and reports whether JNI, overlay and render thread are available.
- Camera/microphone enabled states are persisted. Starting the overlay rechecks the requested capture services.
- The model list has a per-model three-dot menu to inspect the `.model3.json` file references and choose a different model entry file.
- The engine applies a small damped body-angle follow only if a model has standard body-angle parameters and does not contain a successfully loaded `physics3.json`. Model-authored Cubism physics remains preferred.
- A full exit action waits for camera, microphone, touch reader and overlay cleanup before killing the app process.
- Runtime diagnostics periodically record PSS, native/Java heap, process CPU, thread count, camera/inference FPS, dropped frames and last inference duration. Test logs rotate at 8 MB.

## Device test sequence

1. Start the app, choose a model, turn on camera/FaceTrack, then start the overlay.
2. Keep a neutral face for about one second. Check the camera status for camera frames, MediaPipe inference, face detection, JNI and render thread.
3. Test yaw (turn left/right), pitch (look up/down), and roll (tilt the head toward each shoulder). Confirm the avatar follows each axis.
4. Test both eyes open, natural blinks, repeated blinks, one-eye winks, smiling/squinting, and head yaw. Confirm geometry correction does not suppress real blinks and linked blink only activates at the configured yaw.
5. Press manual calibration while facing forward. Confirm the model recenters without restarting the camera.
6. Enable touch-follow gaze, start Shizuku capture, return to the main screen, then open another app. Touch multiple screen areas and rotate the phone. Confirm the gaze continues and the debug Activity can be destroyed without stopping the reader.
7. Stop touch capture explicitly. Confirm the Shizuku user service unbinds and the touch status changes to STOPPED.
8. Toggle the camera off/on several times, change camera resolution, and start the overlay again. Confirm old Camera2/MediaPipe workers stop before a new generation starts.
9. Press **Sair e encerrar todos os processos**. Confirm camera, microphone, touch reader, overlay and service notification disappear.
10. Export `/vtuberdroid/logs/latest.log`, the session log and `logcat-latest.txt` after each run.

## Research notes and decisions

### Global touch observation

- Android games normally receive touch events in their own foreground process. This does not give unrelated applications a global touch-coordinate API.
- Android's `AccessibilityService.onMotionEvent` was added in API 34; it is not a solution for Android 10 or 12. Accessibility touch exploration also changes touch interaction semantics and must be explicitly enabled.
- ADB shell `getevent` remains the optional route for this app's older supported devices. It reads kernel input events and is separate from touch injection.
- PlayTranslate's public README says its core screen-translation path uses screen-recording permission and OCR. That is screen-content capture, not a global finger-coordinate feed. Repeated screenshots/OCR would add avoidable memory, bandwidth and inference cost and would not reliably reveal the exact touch point.
- Raw touch coordinates are sensitive. Keep capture off by default, show an active status, avoid persistent storage, and provide a one-tap stop.

### Face tracking references

- MediaPipe Face Landmarker provides face landmarks, blendshape scores and a 4x4 facial transformation matrix. Its Java reference states that the matrix is a flat column-major array and that Left/Right blendshapes refer to the subject, not the viewer.
- VTube Studio's Android app publicly documents ARCore as its mobile tracking requirement. Its documentation says Android does not provide eye/wink tracking through that ARCore path. VTube Studio's webcam tracker has a MediaPipe option, and its settings describe linked blinking when the face is rotated.
- AndroidMoCap is a useful public architecture reference for modern Android facial capture and adaptive device tiers, but its repository is under PolyForm Shield 1.0.0 with a non-compete restriction. Do not copy or adapt its code into this competing VTuber app. Use only independently implemented approaches and permissively licensed sources.

## Follow-up engineering plan (after functional testing)

1. Keep one explicit session owner for each subsystem: camera capture, face inference, touch input, microphone, renderer and model runtime. Give each a start/stop contract, generation/session ID, health state and cleanup acknowledgement.
2. Define a typed tracking snapshot between camera inference and JNI (timestamp, validity, confidence, pose, eyes, gaze, mouth and expressions). Reject stale frames and prevent camera, touch and microphone callbacks from overwriting unrelated channels.
3. Add per-model parameter discovery and a mapping UI. Do not assume every model uses the standard Cubism IDs; report missing IDs before tracking starts.
4. Extend model components UI so expressions and motions listed by `FileReferences` can be selected and sent to the Rust runtime. Keep physics, pose, textures and motions associated with their model package and relative paths.
5. Add model capability inspection: available face/body parameters, physics3, expressions, motions, texture dimensions and missing files. Use model-authored physics when present; only apply fallback movement to parameters the model actually exposes.
6. Profile before optimizing: camera conversion time, MediaPipe inference latency, dropped-frame rate, render frame time, JNI calls, Java heap, native heap, PSS, texture allocation and thread CPU time. Compare Moto E7 and Moto g(60).
7. Reduce allocations in the camera hot path, cap in-flight frames, reuse buffers only after inference completion, and avoid redundant JNI updates. Consider GPU delegate with a verified CPU fallback only after device tests.
8. Keep camera/inference, touch, audio and rendering on separate managed worker threads. Do not hard-pin fixed CPU core numbers: Android's scheduler and big.LITTLE topology vary by device, and affinity can make thermals and latency worse. Measure per-thread CPU first.
9. Add repeatable tests for matrix-to-Euler conversion, neutral calibration, blink geometry, linked-blink thresholds, touch coordinate rotation, Shizuku binder death, camera recovery and complete shutdown.
10. Keep the test logs private and local. Do not log camera frames, screenshots, raw facial landmarks or raw touch paths.

## Known limits for this candidate

- CI can verify compilation and package contents, not physical camera permissions, vendor camera behavior, Shizuku input-node access, or whether a particular model exposes body-angle parameters.
- A model without physics3 and without body-angle parameters cannot gain true hair/accessory physics from software alone; the fallback only drives standard body-angle parameters when present.
- Camera recovery cannot safely force-kill a native MediaPipe inference call mid-execution. It invalidates the old generation and waits for the worker to close before creating a replacement.
