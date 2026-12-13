# FaceTrack stable restoration — 0.20.0

## Why this branch exists

The 0.19 camera pipeline was not accepted as stable. The supplied device log showed repeated tracker watchdog recoveries before FaceLandmarker initialized, a later inference rate around 3 FPS, 76–81% dropped frames, and no detected face. The same log explicitly selected the rear camera.

## Decisions in 0.20

1. Restore the complete camera selection, frame conversion, orientation calculation and FacePoseMath call from the previously built 0.18.0 baseline. In particular:
   - Keep the established 480 × 360 FaceLandmarker input cap.
   - Restore the prior physical-orientation-aware input rotation path.
   - Restore the prior image/pose coordinate conversion rather than carrying the 0.19 display-only rotation change.
   - Do not include the new 0.19 stream-size scoring, active-array crop request, or 640 × 480 / 960 × 720 dynamic input tier in this restoration.
2. Fix the startup watchdog race. The earlier health check treated an unset first-inference timestamp as an immediate infinite stall. It could tear down the camera while the GPU delegate and FaceLandmarker graph were still loading. The new FaceTrackStartupGate gives first model load/first inference a bounded 30-second startup window. If no first inference arrives after that window, normal recovery is allowed.
3. On the first launch of 0.20 after upgrade, default the selected camera to front and blink sensitivity to 100%. This avoids carrying the rear-camera selection seen in the supplied log into a selfie FaceTrack session. The user can still change to the rear camera later in Advanced Settings.
4. Keep the 0.18 camera/FaceLandmarker and expression math unchanged. Do not change the blendshape model, thresholds or parameter mappings in this stabilization release.
5. Add the adaptive launcher icon supplied by the user and manual System/Light/Dark app themes. Reduce the default texture budget to 64 MB with a 100 MB cap.

## Test coverage

FaceTrackStartupGateTest checks that the watchdog waits during model initialization/first inference and resumes recovery after the grace interval. The existing camera orientation, pose and expression tests from the 0.18 baseline remain in place.

## Validation limits

CI can validate code, unit tests, native library linkage and packaging. Only physical tests can validate camera HAL orientation and actual face recognition. The first test after install should use the front camera. Confirm the log says facing=front, then check inferenceFPS, droppedFrames, convert and inference in RuntimeDiag.

Current platform targets remain Android API 28+ and arm64-v8a.
