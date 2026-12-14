# Contributing

Thanks for helping improve VtuberDroid Opt.

## Before opening a change

1. Check the README and architecture notes.
2. Keep Android 9 (API 28) compatibility unless a change explicitly updates the minimum version.
3. Preserve the arm64-v8a build path and verify native library packaging.
4. Avoid adding work to camera, inference, or render hot paths without measuring its cost.
5. Do not claim device compatibility or performance gains without physical-device measurements.

## Validation

Run the Rust unit tests and Android unit tests, then build the debug APK using the steps in `.github/workflows/android-build.yml`.

For camera, overlay, audio, and model changes, include a manual test report with:
- device model and Android version;
- model package tested;
- camera resolution and FPS;
- observed render FPS;
- memory usage and any crashes;
- relevant exported logs.

## Pull requests

- Keep each pull request focused.
- Explain the problem and the chosen implementation.
- List tests performed and tests not performed.
- Update the README, architecture notes, or changelog when behavior or limitations change.
