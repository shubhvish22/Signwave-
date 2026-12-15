# Contributing to SignWave

Thank you for helping improve **SignWave**!

## Development Setup

1. **Prerequisites:**
   - **JDK 21** (Temurin recommended)
   - **Android SDK** (`compileSdk = 36`, `minSdk = 24`)
   - **Python 3** (only required if retraining `sign_classifier.tflite`)
2. **Clone & Build:**
   ```bash
   git clone https://github.com/shubhvish22/SignWave.git
   cd SignWave
   ./gradlew :app:assembleDebug
   ```
   > Gradle's `FetchMediaPipeModelTask` automatically downloads `hand_landmarker.task` into `app/build/generated/assets/` during compilation.

## Running Tests

Run the full JVM + Robolectric + Compose UI + Security regression suite:

```bash
./gradlew :app:testDebugUnitTest
```

Run pure JVM unit tests without Robolectric:

```bash
./gradlew :app:testDebugUnitTest \
  --tests com.example.SignPipelineUnitTest \
  --tests com.example.ConsensusFilterTest \
  --tests com.example.LandmarkNormalizerTest \
  --tests com.example.SignDictionaryRepositoryTest \
  --tests com.example.SignLanguageTranslatorTest \
  --tests com.example.SignSessionAnalyzerTest
```

## Retraining the Bundled TFLite Model

If you update `app/src/main/assets/signs_dictionary.json` or tune training samples:

```bash
python3 ml_training/train_and_export_tflite.py
```

The script outputs `app/src/main/assets/sign_classifier.tflite` and prints its new SHA-256 digest. Update `LiteRtSignClassifier.BUNDLED_MODEL_SHA256` in `app/src/main/java/com/example/ml/LiteRtSignClassifier.kt` and verify `ProductionReadinessTest` passes.

## Pull Request Rules

- Preserve SignWave's **100% offline** design—do not add `INTERNET` or cloud SDK dependencies.
- Keep `CAMERA` and `RECORD_AUDIO` gated behind runtime permissions and clean teardown on `ON_STOP`.
- Never commit `.env`, `google-services.json`, `*.jks`, or private keystore credentials.
- Ensure `./gradlew :app:testDebugUnitTest` passes with zero failures.
