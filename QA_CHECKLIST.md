# SignWave — Real-Device Stress & Hardware QA Checklist

> **Automated Test Note:** Pure JVM logic, ViewModel, Dictionary, and TTS tests (`ConsensusFilterTest`, `LandmarkNormalizerTest`, `TranslatorViewModelTest`, `SignDictionaryRepositoryTest`, `TtsControllerTest`) plus Robolectric Compose UI & Gesture tests (`TranslatorScreenTest`) live under `app/src/test/java/com/example/` so the entire automated suite runs fast without requiring an Android Emulator or ADB. Run pure JVM tests via `./gradlew :app:testDebugUnitTest --tests com.example.SignPipelineUnitTest --tests com.example.ConsensusFilterTest --tests com.example.LandmarkNormalizerTest --tests com.example.TranslatorViewModelTest --tests com.example.SignDictionaryRepositoryTest --tests com.example.TtsControllerTest`, and full Robolectric UI tests in CI/networked hosts via `./gradlew :app:testDebugUnitTest`.

---

## 1. OS Compatibility & Backdrop Rendering Matrix

| API Level / OS | Backdrop Rendering Path | Expected Visual & Gesture Behavior | Pass Criteria |
|---|---|---|---|
| **Android 12–16 (API 31–36+)** | `PreviewView (COMPATIBLE)` + `Modifier.blur(20.dp)` | Front camera renders smooth frosted-glass blur (`20.dp`); Rear camera switches to crisp `0.dp` viewfinder; Focus Peek clears blur to `0.dp` while held. | No clipped edges (`Unbounded`), zero black frames during Front ↔ Rear flip. |
| **Android 10–11 (API 29–30)** | `ObsidianScrimFallback` (`#B3090D16`) | No `RenderEffect` crash; translucent dark scrim (`70%` alpha) fades smoothly to `14%` alpha during Focus Peek or Rear camera mode. | Glass capsule, message bubble, and orb remain legible against bright backgrounds. |
| **Android 7–9 (API 24–28)** | `ObsidianScrimFallback` (`#B3090D16`) | CameraX `Preview` + `ImageAnalysis` bind within `minSdk = 24`; `YUV_420_888` fallback engages cleanly if `RGBA_8888` is unsupported. | No `UnsupportedOperationException` or `CameraUnavailableException`. |

---

## 2. Camera Dual-Lens, Framing & Lighting Stress Tests

- [ ] **Front Camera Self-Signing (Default):**
  - Open app with `CAMERA` permission granted.
  - Verify pill displays **Front** (indigo dot) and `LandmarkNormalizer` mirrors X (`1f - x`) for selfie orientation.
  - Verify static signs (`WATER`, `GOOD`, `I LOVE YOU`, `OK`) lock in within ~`200–350ms` (`6` frames) and dynamic signs (`HELLO`, `THANK YOU`, `HELP`) within `18` frames.
- [ ] **Rear Camera Signer-Facing Mode:**
  - Tap the **Front / Rear** pill (or long-press the AI Voice Orb).
  - Verify toast announces `"Rear camera — Point at signer"`, frosted blur clears smoothly so the signer's hands are easy to frame, and `isFrontCamera = false` disables X mirroring.
  - Stand `1.0m – 2.0m` away from a test signer; confirm MediaPipe (`0.45f` confidence threshold) tracks both hands (`HELP`, `MORE`) without dropping frames.
- [ ] **Rapid Camera Flip Stress (20x Back-to-Back):**
  - Toggle Front ↔ Rear rapidly 20 times in 30 seconds.
  - Verify Camera2 closes cleanly between binds, `ImageAnalysis` never throws `RejectedExecutionException`, and `PreviewView` never freezes on a stale frame.
- [ ] **Single-Camera / Missing Rear Hardware Fallback:**
  - Test on a Chromebook/device without a rear lens.
  - Verify app falls back to the available lens and displays `"Rear camera unavailable on this device"` instead of silently failing.
- [ ] **Lighting & Occlusion Conditions:**
  - **Harsh Backlighting:** Sign in front of a sunlit window; verify radial vignette (`VignetteEdge` / `VignetteCenter`) keeps top capsule and bottom bubble readable.
  - **Low-Light Indoor (< 50 lux):** Confirm no crash or false-positive spam; single-frame noise is rejected by `TemporalStabilityFilter` (`< 6` frames or `< 0.82` confidence).
  - **Fast Motion Blur & Two-Hand Occlusion:** Wave rapidly across frame; confirm incomplete bursts reset cleanly and `2.0s` cooldown prevents repeated TTS speech.

---

## 3. Lifecycle, Audio Collisions & Interruptions

- [ ] **Mid-Speech Backgrounding:**
  - Trigger a long phrase replay (`replayImmediately`), press Home mid-utterance, wait 5s, and resume app.
  - Verify `ProcessCameraProvider` rebinds on `ON_RESUME` without leaking surfaces and TTS audio state stays accurate.
- [ ] **Incoming Phone Call / Audio Focus Loss:**
  - Receive an incoming call while `VoiceOrbState.Speaking` is active.
  - Verify `UtteranceProgressListener.onStop` / mute resets orb from `Speaking` back to `Listening` or `Muted` without hanging.
- [ ] **Mid-Utterance Double-Tap Mute:**
  - Double-tap the AI Voice Orb while speaking; confirm audio stops immediately (`tts.stop()`), orb transitions to desaturated slate (`Muted`), and TalkBack announces muted state.
- [ ] **Missing Offline TTS Voice Data:**
  - Disable/uninstall local English TTS voice pack in Android Settings.
  - Launch SignWave and confirm it enters visual-only mode (`SignMeaningCapsule` + `TranslationMessageBubble` continue updating cleanly with zero crashes).
- [ ] **Screen Rotation, Split-Screen & Foldable Resize:**
  - Rotate portrait ↔ landscape and resize multi-window down to `320dp`–`360dp` width.
  - Verify `SignMeaningCapsule` (`widthIn(max = 360.dp)`), `TranslationMessageBubble` (`widthIn(max = 300.dp)`), and symmetric `Row` around `AiVoiceOrb` + `CameraFacingTogglePill` never clip or overlap.

---

## 4. 15-Minute Continuous Inference Thermal & Battery Soak Test

- [ ] **Setup:** Fully charged physical device (mid-tier Snapdragon / Tensor / Dimensity, battery saver off), Rear & Front sessions alternating 7.5 min each.
- [ ] **Frame Latency & Memory:**
  - Monitor Android Studio Profiler / Perfetto over 15 minutes.
  - Verify `STRATEGY_KEEP_ONLY_LATEST` prevents frame queue backlog; Java/Native heap stays flat (no `ImageProxy` leak or `Bitmap` OOM).
- [ ] **Thermal State (`PowerManager.ThermalStatus`):**
  - Confirm device stays below `THERMAL_STATUS_SEVERE` (`< 43°C` skin temp) using `640x480` `ImageAnalysis` and single-thread `mlExecutor`.
  - Confirm `TextToSpeech` and `CameraX` still respond within `< 500ms` at minute 15, and battery drain remains `< 8%` over the 15-minute continuous session.
