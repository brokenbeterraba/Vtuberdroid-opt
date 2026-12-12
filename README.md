# VtuberDroid Opt

A lightweight Android VTuber overlay prototype. The first milestone focuses on a native Android control screen, a floating overlay, a low-allocation spring motion helper, optional microphone/camera capture, and model discovery from `/storage/emulated/0/vtuberdroid`.

## Current prototype boundary

- Native Android widgets; no Compose, Unity, Flutter, or bundled UI framework.
- Overlay window supports edit/drag/scale and touch-through mode.
- PNG images can be shown as lightweight placeholder avatars.
- `.model3.json` files are discovered and listed, but Cubism-compatible model rendering is **not yet integrated** in this first prototype.
- Microphone and front-camera capture are independent switches and are stopped when disabled.
- Camera capture is capped to a small analysis stream; frames are discarded as soon as possible.
- No user model assets are bundled.

## Build

The GitHub Actions workflow builds a debug APK and uploads it as an artifact. Open the Actions tab and select the latest `Android debug APK` workflow run.

## Device model folder

Create:

```
/storage/emulated/0/vtuberdroid/
```

Put PNG test avatars or Live2D model folders there. The app scans recursively for PNGs and `*.model3.json`. On Android 11+, grant the app the Android “All files access” permission so it can read this exact root folder.

## Engineering notes

See [docs/ENGINEERING_NOTES.md](docs/ENGINEERING_NOTES.md) for the exact dependencies and features actually used. Candidate runtimes are not recorded as integrated until they are present in the build and verified.
