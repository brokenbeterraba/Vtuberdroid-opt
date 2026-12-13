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
