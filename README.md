# SignWave

[![Build and Release SignWave APK](https://github.com/shubhvish22/SignWave/actions/workflows/android-release.yml/badge.svg)](https://github.com/shubhvish22/SignWave/actions/workflows/android-release.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
![Platform](https://img.shields.io/badge/Android-API%2024%2B-3DDC84.svg)
![Tech](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF.svg)
![Privacy](https://img.shields.io/badge/Privacy-100%25%20Offline-0EA5E9.svg)

**SignWave** is a fast, **100% offline**, two-way Android sign language translator built with **Kotlin**, **Jetpack Compose**, **CameraX**, **MediaPipe Hand Landmarker**, **LiteRT**, **Room**, and **Android Text-to-Speech**.

It bridges face-to-face communication in both directions without an internet connection:
- **Sign → Voice & Text:** Tracks live hand landmarks, stabilizes signs across frames, formats natural sentences, speaks them aloud, and saves history locally.
- **Voice / Text → Sign (`To Sign`):** Converts spoken or typed English sentences into animated ASL sign cards and letter-by-letter fingerspelling playback.

---

## Features

- **Real-Time Camera Viewfinder:** Full-screen `CameraX` preview (`640x480` `RGBA_8888` / `YUV_420_888` analysis with `STRATEGY_KEEP_ONLY_LATEST`), quick **Front / Rear** lens switching, **Flash** mode cycle (**Off → On → Auto** using ambient luma hysteresis), and **Focus Peek** on long press.
- **Hold-to-Record AI Voice Orb:** Press and hold the center pulsing orb while signing to capture a sequence with a live timer and gloss preview; release to deduplicate (`1.5s` window), merge consecutive fingerspelled letters, format a natural sentence, speak it via `TextToSpeech`, and save it to Room.
- **Floating Glass HUD:**
  - Top `SignMeaningCapsule` displaying the recognized sign icon, gloss, and meaning (auto-dismissing after `2.5s` of inactivity) plus live two-hand tracking and lock-in progress.
  - Compact auto-sizing `TranslationMessageBubble` (`wrapContentSize`, max `300.dp`) with confidence pill, tap-to-copy, and horizontal swipe-to-clear.
- **Two-Way Reply (`Swipe Left → To Sign`):** Type or speak via `SpeechRecognizer` to translate English into **120+** ASL conversational signs and fingerspelled sequences, with interactive `AslSignStage`, play/pause at exact letter indices, and auto-scrolling letter chips.
- **Local Message Inbox (`Swipe Right → Inbox`):** Paginated Room database (`25` items per page, `200`-message retention, `30`-day expiry, `PRAGMA auto_vacuum = INCREMENTAL`) with one-tap TTS replay, clipboard copy, single-message delete, and clear-all.
- **Thermal, Lifecycle & Crash Resilience:** Adapts inference cadence under thermal/power-saver pressure, pauses camera/analysis cleanly on `ON_STOP` or overlay sheets, and includes an isolated `:recovery` crash recovery screen (`CrashRecoveryActivity`).

---

## Recognition Vocabulary

- **Live Camera Recognition (`signs_dictionary.json` & `sign_classifier.tflite`):** **40** ASL classes (`24` whole-word/conversational signs such as `HELLO`, `THANK YOU`, `PLEASE`, `SORRY`, `HELP`, `WATER`, `STOP`, `YES`, `NO`, `GOOD`, `BAD`, `OK`, `I LOVE YOU`, `MORE`, `PEACE`, `WELCOME`, `WAIT`, `FINISH`, `BATHROOM`, `EAT`, `COME`, `PHONE`, `ME`, `FRIEND` + `16` fingerspelling letters) plus an explicit `_background` rejection class (`41` outputs total).
- **Two-Way Reply (`SignLanguageTranslator`):** Translates **120+** conversational phrases, questions, pronouns, numbers, and fallback A–Z / 0–9 fingerspelling sequences.

---

## Architecture & Tech Stack

| Layer | Implementation | Details |
| --- | --- | --- |
| **UI & State** | Jetpack Compose (M3), `ViewModel`, `StateFlow` | Edge-to-edge glass HUD, `TopHudLayer` isolation, draw-phase `Canvas` / `graphicsLayer` animations, `BoxWithConstraints` landscape/tablet support |
| **Camera** | CameraX (`Preview`, `ImageAnalysis`) | `640x480` `ResolutionSelector`, `STRATEGY_KEEP_ONLY_LATEST`, thread-safe auto-flash luma sampling |
| **Hand & Sign ML** | MediaPipe Hand Landmarker + LiteRT + Kinematic Rules | Dedicated single-thread prioritized executor, zero-alloc primitive ring buffers (`TemporalStabilityFilter`, `LandmarkGestureClassifier`), wrist-centered `LandmarkNormalizer`, pre-load TFLite SHA-256 verification |
| **Audio & Speech** | Android `TextToSpeech` & `SpeechRecognizer` | Single `UtteranceProgressListener` driving `AiVoiceOrb`, pre-cached utterance pools, offline speech check with fallback |
| **Storage** | Room (`SignWaveDatabase`, `InboxDao`) | Parameterized SQL queries, `ConversationEntity` & `MessageEntity` (`ON DELETE CASCADE`), incremental vacuum |
| **Hardening** | `InputSanitizer`, `SecurityIntegrityGuard`, R8 | `allowBackup="false"`, `usesCleartextTraffic="false"`, stripped `INTERNET`/`ACCESS_NETWORK_STATE`, sanitized `Intent` extras, `isMinifyEnabled = true` + `isShrinkResources = true` |

---

## Permissions & Offline Privacy

SignWave enforces a **zero-network boundary**:

- `INTERNET` and `ACCESS_NETWORK_STATE` are explicitly stripped via `tools:node="remove"` in [`app/src/main/AndroidManifest.xml`](app/src/main/AndroidManifest.xml).
- **`CAMERA`:** Required for live hand landmark detection.
- **`RECORD_AUDIO`:** Requested **only on-demand** if you tap the microphone inside **To Sign** when system voice recognition falls back to `SpeechRecognizer` (typing always works without microphone access).

For the full security checklist and vulnerability reporting process, see [`SECURITY_HARDENING.md`](SECURITY_HARDENING.md) and [`SECURITY.md`](SECURITY.md).

---

## Project Structure

```text
SignWave/
├── app/
│   ├── build.gradle.kts                 # R8 release config, dependencies, FetchMediaPipeModelTask
│   ├── proguard-rules.pro               # Scoped MediaPipe, LiteRT, Room, CameraX & Log rules
│   └── src/
│       ├── main/
│       │   ├── assets/
│       │   │   ├── sign_classifier.tflite   # Pre-bundled 126-float -> 41-class LiteRT model
│       │   │   └── signs_dictionary.json    # ASL sign catalog & spoken phrases
│       │   └── java/com/example/
│       │       ├── audio/                   # SignVoiceSpeaker & SpeechToSignListener
│       │       ├── data/                    # SignDictionaryRepository & Room Inbox store
│       │       ├── ml/                      # HandLandmarkerEngine, LiteRT, filters, translator
│       │       ├── security/                # InputSanitizer & SecurityIntegrityGuard
│       │       └── ui/                      # Compose screens, HUD, CameraBackdropLayer, ViewModel
│       └── test/java/com/example/           # 84 JVM, Robolectric UI, stress & red-team tests
├── ml_training/
│   └── train_and_export_tflite.py           # Reproducible Python TFLite FlatBuffer trainer/exporter
├── .github/
│   ├── ISSUE_TEMPLATE/                      # Bug report & feature request forms
│   ├── PULL_REQUEST_TEMPLATE.md
│   └── workflows/android-release.yml        # Automated CI tests, APK build & GitHub Releases
├── QA_CHECKLIST.md
├── EXTREME_QA_PROTOCOL.md
└── SECURITY_HARDENING.md
```

---

## Getting Started

### Prerequisites

- **JDK 21** (Temurin recommended)
- **Android Studio** or Android SDK (`compileSdk = 36`, `minSdk = 24`)
- **Python 3** *(optional, only if retraining `sign_classifier.tflite`)*

### Clone, Test & Build

```bash
git clone https://github.com/shubhvish22/SignWave.git
cd SignWave

# Run all 84 unit, Compose UI, stress, and security tests
./gradlew :app:testDebugUnitTest

# Build Debug APK
./gradlew :app:assembleDebug
```

> During Gradle compilation, `FetchMediaPipeModelTask` in [`app/build.gradle.kts`](app/build.gradle.kts) automatically downloads MediaPipe's `hand_landmarker.task` into `app/build/generated/assets/`.
>
> Compiled debug APKs are written to `app/build/outputs/apk/debug/app-debug.apk`.

### Retraining the Sign Classifier (Optional)

```bash
python3 ml_training/train_and_export_tflite.py
```

The script regenerates `app/src/main/assets/sign_classifier.tflite` and prints its SHA-256 digest. Update `LiteRtSignClassifier.BUNDLED_MODEL_SHA256` in [`LiteRtSignClassifier.kt`](app/src/main/java/com/example/ml/LiteRtSignClassifier.kt) before building.

---

## GitHub Actions CI & Signed Releases

[`.github/workflows/android-release.yml`](.github/workflows/android-release.yml) runs on pushes to `main` / `master`, `v*` tags, pull requests, and manual workflow dispatches:

1. Runs `:app:testDebugUnitTest` and `:app:assembleDebug`.
2. Uploads `SignWave-APK` workflow artifacts.
3. Publishes a GitHub **Release** on pushes and tags.
4. *(Optional)* To also build and attach a **R8-minified signed Release APK** (`SignWave-release.apk`), add these repository secrets under **Settings → Secrets and variables → Actions**:
   - `KEYSTORE_BASE64` — Base64-encoded `.jks` upload keystore (`base64 -w 0 my-upload-key.jks`)
   - `STORE_PASSWORD` — Keystore password
   - `KEY_PASSWORD` — Key password (key alias: `upload`)

---

## Contributing & License

- Contributions are welcome—read [`CONTRIBUTING.md`](CONTRIBUTING.md) before opening a pull request.
- QA & red-team verification guides: [`QA_CHECKLIST.md`](QA_CHECKLIST.md) · [`EXTREME_QA_PROTOCOL.md`](EXTREME_QA_PROTOCOL.md).
- Licensed under the [MIT License](LICENSE) — Created by **Shubh Vishwakarma**.
