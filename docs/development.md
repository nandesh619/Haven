# Development guide

## Requirements

- JDK 17
- Android SDK Platform 35
- Gradle 8.11.1 or compatible local Gradle installation

The project currently uses Android Gradle Plugin 8.9.2 and Kotlin 2.0.21. CI is the first reproducible-build check.

## Build and test

Run these commands from the repository root:

    gradle testDebugUnitTest
    gradle assembleDebug

Install the debug APK on a connected device:

    adb install -r app/build/outputs/apk/debug/app-debug.apk

Parser tests are JVM tests and do not require a connected Android device.

## Engineering rules

- Keep domain logic independent of Android classes.
- Add tests before expanding parsing or decision rules.
- Record purpose, version and license for each dependency.
- Do not add root, boot persistence or network listeners without a documented requirement and lifecycle/security review.
- Never commit tracker credentials, tokens, personal media paths or device identifiers.
- Test background behaviour on the Realme Pad; emulator success is not sufficient.
