# Changelog

All notable user-facing changes are documented here.

## [Alpha 0.1] — 2026-12-14

Release packaging is automated from this verified release branch; the APK is attached to the GitHub pre-release.

### Added
- Floating Live2D avatar and local camera-based FaceTrack pipeline.
- Battery saver, performance, and quality tracking profiles.
- Advanced controls for camera, renderer, physics, textures, memory, sensitivity, and calibration.
- Model part and parameter controls when supported by model metadata.
- Runtime diagnostics and log export.
- Initial English, Spanish, and Portuguese localization support; French selection and translations are being introduced.

### Changed
- Advanced settings are grouped into clearer categories.
- The initial profile chooser uses a taller dialog so all profiles remain reachable on small screens.
- Foreground notification includes a **Stop** action intended to stop camera, microphone, touch capture, overlay, service, and app process.

### Experimental / not yet verified
- French and other locale coverage must be checked screen by screen.
- Full process shutdown from the notification requires physical-device verification.
- Shizuku / ADB touch-gaze integration is not considered stable.
- Compatibility with 2 GB RAM / quad-core devices remains a project goal, not a certification.
