# Sterling Offline — Android Studio source project

This is a source-level redesign of the uploaded Sterling APK. It changes the product flow so the chat is the home screen and phone/task execution is not the default interaction.

## What is included

- Native Android / Jetpack Compose chat UI with a restrained futuristic visual system.
- Persistent on-device conversation history (SharedPreferences; no account or network required for history).
- JNI bridge to the exact `libsterling_needle.so` ARM64 library extracted from the uploaded APK.
- The exact `needle3.cact` asset extracted from the uploaded APK.
- Model initialisation and generation are run off the UI thread; model errors are shown rather than silently pretending a reply was generated.

## Important model compatibility finding

The uploaded package contains a 35 MB `needle3.cact` file and `libsterling_needle.so`. The native library includes an explicit diagnostic stating that it reads `.cact` format v2 and rejects format-v1 checkpoints. The included checkpoint must be tested on-device; if it reports that format mismatch, the existing asset cannot power genuine local conversation with this native engine. A compatible v2 checkpoint (or the matching v1 engine) is required. This project intentionally does **not** substitute scripted replies and label them AI.

## Build

1. Open this folder in Android Studio (current stable; Android SDK 35 installed).
2. Allow Gradle sync to download the AndroidX / Compose dependencies.
3. Connect an ARM64 Android device (the uploaded native library only contains `arm64-v8a`).
4. Select **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
5. The debug APK will be at `app/build/outputs/apk/debug/app-debug.apk`.

The current execution environment has no Android SDK or Gradle installation, so a rebuilt, installable APK could not be compiled here. The uploaded APK is preserved as `original-app-debug.apk` for reference and is not falsely presented as the redesigned build.

## Package / device

- Application ID: `com.sterling.app`
- Minimum Android: 8.0 (API 26)
- Native ABI: ARM64 only
- App label: Sterling

## Next engineering step

Verify the model format on the target device. If incompatible, replace the bundled checkpoint with a v2 `.cact` model supported by this engine, then validate conversational quality, context retention, memory use and thermal performance on the target tablet before distributing an APK.

## Build automatically with GitHub Actions

This repository includes `.github/workflows/android.yml`. After pushing the project to GitHub:

1. Open the repository's **Actions** tab.
2. Select **Build Sterling Android APK**.
3. Select **Run workflow** (or push a commit to `main`).
4. Open the completed workflow run.
5. Under **Artifacts**, download `sterling-debug-apk` and extract `app-debug.apk`.
6. Transfer the APK to an ARM64 Android device and install it. Android may ask you to allow installation from the app used to open the APK.

The workflow compiles the Android project and publishes the APK as a short-lived GitHub Actions artifact. A successful compile does not prove the bundled native model can initialise or generate good conversational replies; that must still be tested on the tablet. The workflow does not upload signing keys or create a Play Store release.

## Put this project on GitHub

Create a new **private** repository if you want to keep the bundled APK and model private. Upload the contents of this folder (including the hidden `.github` folder) to the repository root. Do not upload passwords, API keys, signing keystores, or other secrets.
