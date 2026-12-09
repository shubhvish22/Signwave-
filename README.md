# SignWave

Offline-first Android sign language translator built with Jetpack Compose, CameraX, MediaPipe Hand Landmarker, LiteRT, and Android Text-to-Speech.

## Key Features
- **Frosted Camera Backdrop:** Full-screen `CameraX` preview with RenderEffect blur (API 31+) and long-press **Focus Peek** for hand alignment.
- **Floating Sign + Meaning Capsule:** Smooth top glass pill displaying the recognized sign handshape, gloss, and semantic meaning.
- **Auto-Sizing Translation Bubble:** Compact glass message box with confidence indicator, tap-to-copy, and swipe-to-clear gestures.
- **Interactive AI Voice Orb:** Single tap to replay speech, double tap to mute/unmute, and long press to switch front/back camera.
- **100% Offline Recognition:** Real-time 21-keypoint hand landmark normalization, sliding-window temporal stability filter, smart fingerspelling/word spacing, and local `signs_dictionary.json`.

## Building
```bash
./gradlew :app:assembleDebug
```
The compiled APK is output to `app/build/outputs/apk/debug/app-debug.apk`.
