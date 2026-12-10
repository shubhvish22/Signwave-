# SignWave

Offline-first, two-way Android sign language translator built with **Kotlin**, **Jetpack Compose**, **CameraX**, **MediaPipe Hand Landmarker**, **LiteRT**, **Room**, and **Android Text-to-Speech**.

## Key Features
- **Crisp Live Camera Viewfinder:** Full-screen `CameraX` preview (`PreviewView.ImplementationMode.COMPATIBLE`) with sharp front and rear views by default, quick Front/Rear camera switch, radial lighting vignette, and automatic pause on background/overlay states.
- **Single Center Hold-to-Record Voice Orb:** Press and hold the pulsing AI orb to capture a live sign sequence with an active recording timer and gloss preview; release to analyze the sequence via `SignSessionAnalyzer` (1.5s duplicate collapse + fingerspelling merge + natural sentence formatting), speak it aloud, and save it to your inbox.
- **Gesture-First Swipe Navigation:**
  - **Swipe Left → `To Sign` (Two-Way Reply):** Type or speak English and convert it into ASL sign cards plus fingerspelled sequences (`120+` everyday conversational signs), complete with an animated `AslSignStage`, letter-by-letter playback for long words with pause/resume at the active letter, and auto-scrolling letter chips.
  - **Swipe Right → `Inbox`:** Browse past translated messages stored locally in Room, replay speech on tap, copy text, or delete/clear history.
- **Floating Sign Capsule & Two-Hand Tracking HUD:** Top glass pill showing the recognized handshape, gloss, and meaning (auto-dismissing after 2.5s of inactivity) alongside real-time two-hand detection and lock-in progress feedback.
- **Auto-Sizing Translation Bubble:** Compact glass message box (`wrapContentSize`, max `300.dp`) with confidence indicator, tap-to-copy, and horizontal swipe-to-clear.
- **100% Offline Recognition & Storage:** Bundled sign catalog and Room SQLite database with zero cloud dependency at runtime.

## Architecture
- **ML Pipeline (`com.example.ml`):** `CameraX` `ImageAnalysis` (`640x480`, `STRATEGY_KEEP_ONLY_LATEST`) → `HandLandmarkerEngine` (dedicated prioritized worker thread with pre-allocated `126`-float buffers and thermal/power-saver cadence adaptation) → `LandmarkNormalizer` (wrist-centered, palm-scaled, front-camera mirrored) → `LiteRtSignClassifier` / `LandmarkGestureClassifier` → `TemporalStabilityFilter` (`confidence >= 0.78`, 3-frame static / 8-frame dynamic consensus, 1.0s cooldown) → `SignSessionAnalyzer`, `PhraseAssembler`, and `SignLanguageTranslator`.
- **Audio & Speech (`com.example.audio`):** `SignVoiceSpeaker` wraps `TextToSpeech` for low-latency utterance playback driving the orb animation, paired with `SpeechToSignListener` for spoken replies.
- **Local Storage (`com.example.data.local`):** Room `SignWaveDatabase` (`ConversationEntity`, `MessageEntity`) using indexed bounded queries, 200-message retention, and `PRAGMA auto_vacuum = INCREMENTAL`.
- **UI & State (`com.example.ui`):** `SignTranslatorViewModel` exposes reactive `StateFlow<SignTranslatorUiState>` to `SignTranslatorScreen`, `AiVoiceOrb`, `AslSignStage`, `SignReplySheet`, and `InboxSheet`.

## Building & CI
```bash
./gradlew :app:testDebugUnitTest --tests com.example.SignPipelineUnitTest
./gradlew :app:assembleDebug
```
- Release builds enable R8 minification (`isMinifyEnabled = true`) and resource shrinking (`isShrinkResources = true`).
- `FetchMediaPipeModelTask` in `app/build.gradle.kts` automatically fetches `hand_landmarker.task` into `app/build/generated/assets/` during compilation.
- The compiled debug APK is output to `app/build/outputs/apk/debug/app-debug.apk`.
- `.github/workflows/android-release.yml` automatically runs unit tests, builds `SignWave-debug.apk`, and publishes it to GitHub **Releases** on pushes to `main`/`master`, `v*` tags, or manual workflow dispatch.
