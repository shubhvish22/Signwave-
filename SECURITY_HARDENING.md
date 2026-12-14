# SignWave Security & Anti-Tamper Hardening Checklist

Concrete, verifiable controls for protecting offline local transcripts, hardening the Android attack surface, and increasing resistance to reverse-engineering and runtime tampering.

---

## 1. AndroidManifest & Backup Extraction Controls
- [x] **Disable ADB / Cloud Backups (`AndroidManifest.xml`):**
  - `android:allowBackup="false"` on `<application>` blocks `adb backup` extraction of `signwave_inbox.db` and app SharedPreferences.
- [x] **Scoped Backup & Extraction Rules (`res/xml/backup_rules.xml`, `res/xml/data_extraction_rules.xml`):**
  - Explicitly exclude `<exclude domain="database" path="." />` and `<exclude domain="sharedpref" path="." />` across both legacy cloud backup and Android 12+ device-to-device transfers.
- [x] **Minimal Exported Component Surface (`AndroidManifest.xml`):**
  - Only `.MainActivity` is `android:exported="true"` (restricted to `android.intent.action.MAIN` + `LAUNCHER`).
  - `.ui.CrashRecoveryActivity` runs isolated (`android:process=":recovery"`) with `android:exported="false"`.
  - Zero custom exported `Service`, `BroadcastReceiver`, or `ContentProvider` components.
  - Verify merged release manifest contains zero unintended exported components (`./gradlew :app:processReleaseMainManifest`).
- [x] **Offline-Only Permission Boundary:**
  - `android.permission.INTERNET` and `android.permission.ACCESS_NETWORK_STATE` are explicitly stripped from merged transitive libraries via `tools:node="remove"` in `AndroidManifest.xml`—zero background telemetry, cloud uploads, or remote sockets can open at runtime.
  - Only `CAMERA` and `RECORD_AUDIO` (on-demand for Voice -> Sign) are declared, each gated behind runtime permission launchers.
- [x] **Release Debuggable Flag:**
  - `debuggable` remains disabled in `buildTypes.release` (verified via release manifest / `ApplicationInfo.FLAG_DEBUGGABLE`).

---

## 2. Room Database & Input Sanitization
- [x] **Parameterized SQLite Queries (`InboxDao.kt`):**
  - Every `@Query` and `@Insert` binds Kotlin arguments via SQLite placeholders (`:limit`, `:messageId`, `:cutoffMs`, `:cutoff`), preventing SQL injection even when message payloads contain quotes or SQL syntax.
- [x] **Adversarial Text, Control-Char & Layout DoS Protection (`InputSanitizer.kt`):**
  - Strips NUL (`\u0000`), ISO control characters, and Unicode BiDi override spoofing characters (`U+202A–U+202E`, `U+2066–U+2069`) across dictionary metadata, `SignSessionAnalyzer`, `SignLanguageTranslator`, and `RoomMessageInboxRepository`.
  - Enforces bounded string and sequence lengths (`MAX_TRANSCRIPT_LENGTH = 1000`, `MAX_GLOSS_LENGTH = 512`, `MAX_EVENTS_PER_SESSION = 500`, `MAX_TRANSLATION_WORDS = 120`) and finite `confidence in 0f..1f`.
  - `TranslationMessageBubble` (`widthIn(max = 300.dp)`) and `InboxSheet` (`BoxWithConstraints` + clamped lines) prevent oversized or crafted transcripts from causing layout DoS.
- [x] **Element-Wise Dictionary JSON Hardening (`SignDictionary.kt`):**
  - `SignDictionaryRepository.fromJson` parses `JsonArray` elements individually so malformed or missing entries are safely skipped instead of crashing, rejects blank/duplicate IDs, and falls back to `ic_sign_default` for unknown drawable names.
- [x] **Strict External URI Validation (`CreatorCreditSection.kt`):**
  - Rejects `javascript:`, `file://`, `content://`, `intent://`, and whitespace/control-injected URIs before rendering or launching `Intent.ACTION_VIEW`.

---

## 3. R8 Shrinking, Obfuscation & Packaging Hygiene
- [x] **Release Minification & Resource Shrinking (`app/build.gradle.kts`):**
  - `isMinifyEnabled = true` and `isShrinkResources = true` active in `release`.
- [x] **Scoped Keep Rules (`app/proguard-rules.pro`):**
  - Keep rules restricted to `com.google.mediapipe.framework.**`, `com.google.mediapipe.tasks.core.**`, `com.google.mediapipe.tasks.vision.core.**`, `com.google.mediapipe.tasks.vision.handlandmarker.**`, `com.google.ai.edge.litert.**`, Room entities/DAOs, and `kotlinx.serialization` serializers so unused classes and names are obfuscated and pruned.
- [x] **Packaging & Asset Stripping:**
  - Strips `DebugProbesKt.bin`, `kotlin-tooling-metadata.json`, `META-INF/proguard/*`, and filters unused locale resources (`localeFilters += listOf("en")`).

---

## 4. Runtime Tamper & ML Model Integrity Verification (`SecurityIntegrityGuard.kt`, `HandLandmarkerEngine.kt`)
- [x] **Pre-Load TFLite SHA-256 Enforcement:**
  - `HandLandmarkerEngine` calls `SecurityIntegrityGuard.verifyAssetDigest(context, "sign_classifier.tflite", BUNDLED_MODEL_SHA256)` before initializing `LiteRtSignClassifier`, refusing tampered/corrupted model files and falling back safely to kinematic rules.
  - `LiteRtSignClassifier.selectBestPrediction` validates finite inputs and bounds out-of-range logits (`>= classLabels.size`), NaN/Inf logits, and `_background` predictions.
- [x] **Debugger & Tracer Detection:**
  - Inspects `Debug.isDebuggerConnected()`, `Debug.waitingForDebugger()`, `FLAG_DEBUGGABLE`, and `/proc/self/status` `TracerPid`.
- [x] **Hooking & Environment Awareness:**
  - Scans `/proc/self/maps` for runtime instrumentation signatures (`frida`, `xposed`, `substrate`) and checks `Build.TAGS` / common `su` binary paths, surfacing `SecurityRiskLevel` (`CLEAN`, `ELEVATED`, `COMPROMISED`) for graceful degradation without breaking legitimate accessibility workflows.
- [x] **APK Signature Pinning Support:**
  - Computes signing certificate SHA-256 (`GET_SIGNING_CERTIFICATES` on API 28+); pin your production upload certificate SHA-256 when enabling strict tamper enforcement in release builds.

---

## 5. Automated Verification Command
Run the complete unit, stress, Compose UI, model-integrity, and red-team test suite:
```bash
./gradlew :app:testDebugUnitTest
```
