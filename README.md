# SignWave

Offline-first Android sign language translator built with Jetpack Compose, CameraX, MediaPipe Hand Landmarker, LiteRT, and Android Text-to-Speech.

## Key Features
- **Frosted Camera Backdrop:** Full-screen `CameraX` preview (`PreviewView.ImplementationMode.COMPATIBLE`) with RenderEffect blur (API 31+), semi-opaque scrim fallback, radial vignette, and long-press **Focus Peek** for hand alignment.
- **Floating Sign + Meaning Capsule:** Smooth top glass pill displaying the recognized sign handshape, gloss, and semantic meaning with a 2.5s inactivity auto-dismiss.
- **Auto-Sizing Translation Bubble:** Compact glass message box (`wrapContentSize`, max `300.dp`) with confidence indicator, tap-to-copy, and horizontal swipe-to-clear gestures.
- **Interactive AI Voice Orb:** Single tap to replay speech, double tap to mute/unmute, and long press to switch front/back camera.
- **100% Offline Recognition:** Local `signs_dictionary.json` catalog with zero cloud dependency at runtime.

## Architecture
- **ML Pipeline (`com.example.ml`):** `CameraX` `ImageAnalysis` -> `HandLandmarkerEngine` (`LIVE_STREAM` mode on a single-thread executor) -> `LandmarkNormalizer` (wrist-centered, palm-scaled, front-camera X-mirrored) -> `LiteRtSignClassifier` / `LandmarkGestureClassifier` -> `TemporalStabilityFilter` (confidence >= 0.82, 6-frame static / 18-frame dynamic consensus, 2.0s cooldown) -> `PhraseAssembler`.
- **Audio Pipeline (`com.example.audio`):** `SignVoiceSpeaker` wraps `TextToSpeech` with synchronized lifecycle locking and `UtteranceProgressListener` callbacks driving the orb's speaking animation.
- **UI & State (`com.example.ui`):** `SignTranslatorViewModel` exposes reactive `StateFlow<SignTranslatorUiState>` to `SignTranslatorScreen` and its 4 spatial glassmorphic layers.

## Building & CI
```bash
./gradlew :app:testDebugUnitTest --tests com.example.SignPipelineUnitTest
./gradlew :app:assembleDebug
```
- The `FetchMediaPipeModelTask` in `app/build.gradle.kts` automatically downloads `hand_landmarker.task` into `app/build/generated/assets/` during compilation.
- The compiled APK is output to `app/build/outputs/apk/debug/app-debug.apk`.
- `.github/workflows/android-release.yml` automatically runs tests, builds `SignWave-debug.apk`, and publishes it to GitHub **Releases** on pushes to `main`/`master`, `v*` tags, or manual workflow dispatch.
