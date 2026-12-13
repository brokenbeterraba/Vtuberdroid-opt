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
