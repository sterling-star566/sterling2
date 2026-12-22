# Sterling Offline — Android

Sterling is a native Android chat app with a futuristic Compose interface, persistent on-device conversation history, and a local inference runtime. Conversation generation does not use a cloud API.

## Offline model and runtime

- Runtime: llama.cpp, pinned to commit `7b923e60af99239b876f33c192b736623ab573cf` (release `v1.2.0`).
- Model: `Qwen/Qwen2.5-0.5B-Instruct-GGUF`, file `qwen2.5-0.5b-instruct-q4_k_m.gguf`.
- Model revision: `9217f5db79a29953eb74d5343926648285ec7e67`.
- License: Apache-2.0 for the model; MIT for llama.cpp.
- Expected model size: 491,400,032 bytes (about 469 MiB); pinned SHA-256: `74a4da8c9fdbcd15bd1f6d01d621410d31c6fc00986f5eb687824e7b93d7a9db`.
- The model is not packaged in the APK. Sterling offers a first-run download or local GGUF import, stores it in app-private no-backup storage, then validates exact size and SHA-256 before loading.
- The Android app requests Internet access only to download the optional model file. Importing the model and all inference work offline.
- The Android native build targets `arm64-v8a`, NDK `29.0.13113456`, CMake `3.31.6`, and Android API 26+. The initial inference context is 2,048 tokens; actual device RAM use and performance must be measured on target hardware.
- Chat history is retained locally and included with the model's native chat template to support multi-turn conversation. Older complete turns are removed from the prompt when needed to fit the context window; the saved history is preserved.

The former CACT model and native library are still present as legacy artifacts, but Sterling's conversation path no longer calls them. They should only be removed after the replacement has been validated on Android.

## Validation

Running **Actions → Build Sterling Android APK → Run workflow** performs the pinned Hugging Face metadata/license check, downloads the exact model into the temporary CI runner, verifies its size and SHA-256, builds the shared inference engine for the host, and runs a genuine two-turn conversation test. The model weights are not uploaded as an artifact. The same workflow then builds the ARM64 debug APK.

The current CI run passed the real two-turn host test: the model generated a first response and then answered `Nora` when asked for the name from conversation history. Host peak RSS was 601,336 KiB; this is not a measurement of Android memory use.

A passing host inference test and APK build do not prove operation or RAM use on a Samsung phone. No Samsung-device or Airplane Mode test is claimed until run on that hardware.

## Build locally

Open the project in Android Studio with Android SDK 35, NDK `29.0.13113456`, and CMake `3.31.6` installed. Gradle builds the pinned llama.cpp dependency through CMake. The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

The APK includes the native runtime, not the 491 MB model. Install the app, then download the model while online or import a verified copy. Once installed, turn off connectivity and use the chat normally; inference itself has no network dependency.

## Package

- Application ID: `com.sterling.app`
- Minimum Android: 8.0 (API 26)
- Native ABI: ARM64 (`arm64-v8a`)
- App label: Sterling
