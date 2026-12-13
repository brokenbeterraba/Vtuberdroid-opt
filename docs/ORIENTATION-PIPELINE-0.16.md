# FaceTrack orientation pipeline (0.16)

The camera pipeline distinguishes three coordinate spaces:

- Camera sensor orientation: fixed metadata reported by Camera2.
- Physical device orientation: stable cardinal orientation from OrientationEventListener, including reverse portrait and both landscape directions.
- Display rotation: the current Android display rotation, which can differ when auto-rotate is locked.

A stable physical-orientation change requests an orderly Camera2 + FaceLandmarker restart. A display-rotation change reported by the service configuration callback also requests a restart. Requests are coalesced by a 1.2 second debounce so sensor jitter and overlapping callbacks do not create restart loops.

The last stable physical orientation is retained during teardown. This avoids falling back to a different rotation source between stopping and reopening the camera.

Logs under the CameraOrientation tag include physical orientation, display rotation, Camera2 sensor orientation, and input rotation passed to MediaPipe. FaceTrack logs include selected matrix elements and the resulting yaw/pitch/roll values. Euler extraction uses the column-major matrix as yaw around Y, pitch around X, and roll around Z; roll is derived from r10/r11 so the shared cos(pitch) factor cancels instead of coupling roll to yaw.

## Required device validation

On a physical Android device, verify all four cardinal orientations (0°, 90°, 180°, 270°), including reverse portrait and reverse landscape where supported. In each orientation, verify that looking up/down changes only vertical head pose, looking left/right changes only horizontal head pose, and head roll remains independent. Confirm camera recovery time and inspect CameraOrientation/FaceTrack logs after each transition.

This documentation does not claim hardware validation; it describes the implemented behavior and the remaining test matrix.

## Camera frame ownership and teardown

The ImageReader callback owns each acquired Image only on the Camera2 handler thread. It copies the YUV planes into an independent Bitmap, closes the acquired Image, and then posts the Bitmap to the serialized MediaPipe worker. Teardown invalidates the camera generation and detaches the ImageReader listener, then joins the Camera2 worker. Only after that worker exits is ImageReader.close() called. This ordering prevents close() from invalidating Plane ByteBuffers while yuv420ToBitmap() is reading them.

All camera teardown callers are serialized by a dedicated stop lock. This prevents a second stop path from seeing detached worker references and closing FaceLandmarker while detectForVideo() is still executing on the first stop path.

The OrientationEventListener remains enabled during a requested camera restart so a second physical turn is not missed in the teardown gap. It is disabled when tracking is explicitly turned off or the service is destroyed. DisplayManager is also observed, with Configuration callbacks retained as a fallback.

## Regression tests

The app unit tests cover:
- 0/90/180/270 degree physical orientation quantization and front/rear camera input rotation.
- Display-rotation fallback, which intentionally uses the counter-clockwise convention.
- Independent yaw, pitch and roll extraction using synthetic Y-X-Z rotation matrices.
- Invalid MediaPipe pose matrices.


## Partial eye occlusion (fringe / hair)

When the Face Landmarker model exposes per-landmark visibility, FaceTrack averages visibility across the six eye-contour points on each side. If one eye is judged occluded while the other remains visible, the app partially borrows the visible eye's openness and gaze estimate. When both eyes are visible, independent winks are preserved. If the model does not emit visibility values, the feature is inert and the existing two-eye path is retained.

This is a conservative fallback, not a guarantee that a fully covered eye can be reconstructed. The MediaPipe Face Landmarker output may omit landmark visibility depending on the model bundle. Device tests should include side-swept bangs, straight fringe over one eye, glasses, hand-over-eye, and head turns in both directions. The diagnostic line reports eyeVisibility=(left,right); -1 means the model did not provide visibility.


## Partial facial occlusion and expression stability

The current tracker uses the official single-face MediaPipe Face Landmarker model with 478 landmarks, blendshape scores and the facial transformation matrix. It is not a hair/occlusion segmentation model and cannot guarantee correct recovery of a fully hidden eye or eyebrow. TikTok/Snapchat-grade behavior would require additional training data/model work; this implementation instead makes the existing signals fail more gracefully.

The 0.16 expression safeguards:
- Prefer a relaxed-face window for neutral blendshape calibration. Brow signals are deliberately excluded from the neutral-frame gate because bangs can make them unreliable.
- If the user never presents a relaxed frame, a bounded five-second fallback prevents expression tracking from remaining disabled indefinitely.
- Eye-aspect geometry is only a soft correction to blink blendshapes. It can no longer erase a blink entirely when eye landmarks are confidently but incorrectly inferred through hair/glasses.
- Left/right brow values borrow a small amount from the opposite side to damp isolated one-sided inference spikes while retaining asymmetric expression.

These safeguards reduce instability; they do not make an occluded iris or eyebrow observable. The required real-device test set should include straight bangs, side-swept bangs, one eye covered, glasses, low light, face turning, and brief face loss/reacquisition. Validate both front and rear camera orientation separately.


## FaceTrack 0.17 rewrite notes

The 0.16 device logs showed that the camera was delivering frames but the full pipeline was not keeping up: the Moto E7 session reported approximately 10 camera FPS, 5 inference FPS, roughly 180–218% process CPU, and 100–137 ms for the most recent inference. More than half of incoming camera frames were dropped by the intentional single-frame-in-flight gate. The previous health status could still say OK while the effective tracker rate was low.

The 0.17 branch addresses the most visible causes and adds better observability:

- Face pose extraction now removes the camera/image-frame Z rotation from the MediaPipe canonical-to-observed matrix before Y-X-Z decomposition. The compensation is a matrix operation, not per-axis sign swapping. Unit tests cover 90°, 180° and 270° sensor rotations and verify that pure pitch remains pitch.
- The diagnostic log now prints the full 3x3 rotation block in row-readable order, the applied input rotation, physical/display orientation and active inference delegate. This lets device logs distinguish a camera-frame rotation from actual head roll.
- MediaPipe GPU delegate is attempted on the dedicated inference thread. If task creation or a real inference fails, the app disables GPU for the session and falls back to CPU on that same worker thread. This is a performance opportunity, not a promise that every GPU driver will accelerate the model.
- Pose calibration was shortened from 18 to 8 successful frames to reduce the period where the avatar appears unresponsive on slower phones.
- A brief face-detection dropout no longer destroys the calibrated head reference by default. The tracker holds its previous reference and resumes it immediately on reacquisition. Optional auto-recenter after face loss remains available, but now waits at least three seconds and defaults to off.
- Missing blendshape output no longer causes a valid landmark/pose result to be treated as a total face-detection failure. Head pose can continue while expression channels are temporarily unavailable.

The official VTube Studio mobile tracker is not an open-source component that can be copied or linked into this app. Its internal model and implementation are proprietary. This branch uses the same user-facing tracking principles—stable head axes, calibrated parameters, blink linking, loss recovery and sensitivity controls—on the open MediaPipe Face Landmarker pipeline.

Device validation remains required. In particular, verify the matrix correction on the Moto E7 and Moto g(60) with front and rear cameras, portrait, both landscape directions, and 180° rotation. Compare the new matrix3x3 diagnostic values at each orientation before tuning sensitivities.


## FaceTrack pipeline 0.18 test branch

The 0.18 test branch makes two deliberately isolated changes before considering a tracker/model replacement:

- A physical or display orientation change no longer closes and recreates the Camera2 session or the MediaPipe VIDEO task. The same tracker instance receives the current per-frame ImageProcessingOptions.rotationDegrees, and the existing neutral head reference is retained. This avoids deliberately resetting temporal tracking when the phone is rotated. It still needs physical validation on portrait, both landscape directions, and reverse portrait.
- Mouth opening is no longer dependent only on the jawOpen/mouthFunnel blendshapes. The 478-point mesh provides a fallback measurement from the upper/lower lip-center gap (landmarks 13/14) normalized by mouth-corner distance (61/291). The fallback is merged with the model score, so it can keep lip motion moving when the optional blendshape output is absent or weak. Its pixel-distance calculation accounts for oriented frame dimensions and has JVM tests for 90-degree rotation invariance.

The test branch intentionally keeps the official MediaPipe model and Camera2 capture for now. This isolates whether the failure comes from frame lifecycle/orientation handling and mouth-signal extraction before introducing a second camera framework or changing the inference model. The proprietary VTube Studio tracker is not embeddable. Some public Android MoCap projects also use MediaPipe; one current reference project uses a source-visible PolyForm Shield license that explicitly restricts competing products, so its code is not being incorporated into this app.

Required device checks:
1. Start in portrait, hold a neutral face for calibration, then open/close the mouth slowly and rapidly.
2. Rotate the phone to landscape while keeping the face centered; tracking should not stop or recalibrate.
3. Turn the head left/right and look up/down in both orientations, then rotate back to portrait.
4. Test with microphone lip-sync off first, because an active microphone intentionally takes exclusive control of the mouth channel.
5. Collect diagnostics showing inputRotation, physical/display orientation, jaw, mouthGeom, blendshapes presence, camera/inference FPS and dropped-frame percentage.