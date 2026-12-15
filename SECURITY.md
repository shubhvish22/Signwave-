# Security Policy

## Offline & Privacy Guarantees

SignWave is engineered to keep all camera frames, hand landmarks, sign transcripts, and saved messages strictly on-device:

- **Zero Network Permissions:** `INTERNET` and `ACCESS_NETWORK_STATE` are explicitly stripped in `app/src/main/AndroidManifest.xml`, and `android:usesCleartextTraffic="false"` is enforced.
- **No Backup Extraction:** `android:allowBackup="false"` and scoped `backup_rules.xml` / `data_extraction_rules.xml` prevent `signwave_inbox.db` and SharedPreferences from being exported.
- **ML Asset Integrity:** `HandLandmarkerEngine` verifies the SHA-256 digest of `sign_classifier.tflite` before loading it into LiteRT.
- **Defense-in-Depth Input & Intent Validation:** Room queries are parameterized, and `InputSanitizer` strips NUL bytes, control characters, and Unicode BiDi overrides across transcripts, crash reports, dictionary entries, and URIs.

For full implementation details, see [`SECURITY_HARDENING.md`](SECURITY_HARDENING.md).

## Reporting a Vulnerability

Please **do not** open a public GitHub issue for security vulnerabilities.

Instead, report security issues privately using **GitHub Security Advisories** (**Security -> Advisories -> New draft security advisory**) on this repository, including:

1. A clear description of the issue and affected component/file.
2. Steps or proof-of-concept details to reproduce it locally.
3. Any suggested fix or mitigation if available.
