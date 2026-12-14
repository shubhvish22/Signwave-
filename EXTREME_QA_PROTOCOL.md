# SignWave Extreme Field-Test & Red-Team QA Protocol

End-to-end stress, recognition accuracy, latency, and security verification protocol for SignWave.

---

## 1. Automated Stress & Security Regression Gate
Every code or model change must pass the automated JVM + Robolectric test suites before release:
```bash
./gradlew :app:testDebugUnitTest
```
Covered suites include:
- `ExtremeStressAndAccuracyTest`: 50-cycle `0ms–200ms` Record ON/OFF toggle bursts, 1,500-frame sustained stream throughput, rapid orb/camera/flash/reply/lifecycle interleaving, 600-frame chaotic non-sign rejection, rapid sign-to-sign switches within cooldown, out-of-range/NaN model logits, heavy duplicate jitter collapse, and poisoned JSON dictionary recovery.
- `ProductionReadinessTest`: Bundled `sign_classifier.tflite` SHA-256 verification, FlatBuffer forward-pass accuracy (`sign_good` vs. blank `_background`), score-margin gating, static/kinematic ensemble fusion, pipeline fallback HUD dismissal, and wide-landscape layout checks.
- `SecurityAndRedTeamTest`: Manifest `allowBackup=false`, zero `INTERNET` permission, exported Activity/Service/Receiver/Provider isolation, Room in-memory SQL injection + BiDi/NUL + 12k-char DoS persistence tests, Compose layout bounding for both `TranslationMessageBubble` and `InboxSheet`, `javascript:`/`intent://` URI rejection, and `SecurityIntegrityGuard` tamper states.

---

## 2. Speed & Low-Latency Field Benchmarks (Physical Devices)
Test on both a mid-range Snapdragon/Dimensity device (Android 10–12) and a flagship device (Android 14+):

| Metric | Protocol | Pass Criteria |
| --- | --- | --- |
| **Frame-to-Capsule Latency** | Hold static sign (`WATER`) in front of camera; trace `HandLandmarkerEngine.analyzeImageProxy` -> `SignMeaningCapsule` draw in Perfetto / CPU Profiler | P95 frame analysis `< 33 ms`; zero `ImageAnalysis` backlog (`STRATEGY_KEEP_ONLY_LATEST`) |
| **Record OFF -> TTS Audio Start** | Sign 3 words (`HELLO`, `WATER`, `PLEASE`) while holding center orb, release finger, measure release-to-`UtteranceProgressListener.onStart()` | Speech starts `< 180 ms` after release; zero stale events from previous session |
| **UI Thread Jank** | Run 60s continuous signing + top HUD lock-in bar updates; inspect `adb shell dumpsys gfxinfo <pkg> framestats` | `< 1%` janky frames (`> 16.6 ms`); `CameraBackdropLayer` skips recomposition during HUD updates |
| **Memory & Leak Stability** | Run 5-minute capture loop + 10 screen rotations + 5 background/foreground transitions (`ON_STOP` -> `ON_START`), inspect Android Studio Memory Profiler heap dump | Flat native + JVM heap after warmup; `0` retained `HandLandmarker`, `CompiledModel`, `CameraProvider`, or `TextToSpeech` instances |
| **Thermal Throttling Guardrail** | Trigger sustained load or simulate thermal state (`THERMAL_STATUS_SEVERE` -> `SHUTDOWN`) | Cadence steps down (`65 ms` -> `120 ms`), analysis halts at `EMERGENCY`/`SHUTDOWN`, app never ANRs |

---

## 3. Extreme Accuracy & Adversarial Signing Scenarios
Run 3 trials per condition under live camera:

1. **False-Positive Resistance (Negative Control — 60s each):**
   - Natural fidgeting: scratching face, adjusting glasses, hair brushing, open-hand waving across lens, someone walking behind signer.
   - **Pass Criteria:** `0` committed sign popups and `0` unintended TTS utterances per 60s trial.
2. **Harsh Lighting & Flash Auto Mode:**
   - Dim indoor room (`< 20 lux`), bright window backlight, sudden overhead glare; cycle `FlashMode`: `OFF -> ON -> AUTO -> OFF`.
   - **Pass Criteria:** Rear `AUTO` mode turns torch ON cleanly in dim scenes without oscillating (`>= 2.0s` cooldown hysteresis) and turns OFF on camera switch or backgrounding (`ON_STOP`).
3. **Rapid Record ON/OFF Fuzzing:**
   - Rapidly tap/hold and release `AiVoiceOrb` 30 times in 15 seconds (including `0`-sign accidental taps).
   - **Pass Criteria:** `0`-sign captures never enter Room inbox and never speak bogus sentences; valid captures stay isolated to their own session.
4. **Long Fingerspelling Reply Playback ("To Sign"):**
   - Submit long out-of-dictionary word (e.g., `"Hippopotamus"`) and mixed sentences (`"I love you Amy"`), press Play, pause mid-word, resume, swipe to jump letters.
   - **Pass Criteria:** Every letter chip scrolls into view cleanly without cutting off early, pause/resume retains exact letter index, and full sequence completes deterministically.

---

## 4. Red-Team Security Audit Checklist (Release Build)
Run on compiled `release` APK (`./gradlew :app:assembleRelease`):

1. **Backup Extraction Test:**
   ```bash
   adb backup -f backup.ab com.aistudio.signvoice.kqvzmt
   ```
   - **Pass Criteria:** Fails / produces empty archive (`android:allowBackup="false"` enforced).
2. **Exported Attack Surface Probe:**
   ```bash
   aapt2 dump badging app-release.apk
   adb shell am start -n com.aistudio.signvoice.kqvzmt/com.example.ui.CrashRecoveryActivity
   ```
   - **Pass Criteria:** `am start` from shell/external app is rejected (`SecurityException` — `exported="false"`); zero `INTERNET` permission listed in `badging`.
3. **Reverse-Engineering & R8 Obfuscation Inspection:**
   - Open `app-release.apk` in `jadx` / APK Analyzer.
   - **Pass Criteria:** `com.example.*` UI/ML classes obfuscated by R8, `DebugProbesKt.bin` absent, unused MediaPipe tasks/locales stripped, zero hardcoded secrets or API keys anywhere in `BuildConfig` or DEX strings.
4. **Runtime Tamper Simulation:**
   - Attach debugger or Frida gadget on a test device and evaluate `SecurityIntegrityGuard.evaluateContext(context, pinnedCertSha256)`.
   - **Pass Criteria:** Reports `SecurityRiskLevel.COMPROMISED` (`hasTracerPid=true` / `hasInstrumentationIndicators=true` / cert mismatch) cleanly without unhandled native crash.
