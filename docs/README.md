# Documentation

This directory contains the technical documentation for VtuberDroid Opt Alpha 0.1.

## Start here

- [Architecture](ARCHITECTURE.md): Android app, overlay service, FaceTrack pipeline, Rust engine, graphics backend, and compatibility boundaries.
- [Model compatibility](MODEL_COMPATIBILITY.md): model metadata, parts, parameters, and known limitations.
- [Engineering notes](ENGINEERING_NOTES.md): implementation notes and design constraints.
- [Runtime integration review](RUNTIME_INTEGRATION_REVIEW.md): integration review and outstanding risks.
- [Testing plan](TESTING-PLAN-0.10.0.md): automated and device validation plan.

## Documentation policy

Keep documentation factual and versioned with the code. Separate:
- implemented behavior;
- automated test coverage;
- behavior verified on physical devices;
- planned or experimental features.

Do not describe a target device specification as supported until it has been tested. Update the README and changelog whenever a user-visible feature or compatibility boundary changes.
