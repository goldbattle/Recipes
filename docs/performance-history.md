# Performance history

Release APK size and memory after a cold start, from `tools/release_check/measure.sh <apk> <serial>`: fresh
install, launch, settle 10 s, `dumpsys meminfo com.aria.recipes`, three launches; the figures are from the launch
with the median total PSS. Device: the `recipes` AVD (Android 16 / API 36, x86_64 Google APIs userdebug, 2.5 GB
RAM), no recipes saved. Memory moves a few MB between runs on the emulator, so read small changes as noise.

| Date | Build | APK | Total PSS | Java heap | Code |
|---|---|---|---|---|---|
| 2026-12-05 | 2.9 (20) without R8: `isMinifyEnabled`/`isShrinkResources` off, for comparison only | 71.6 MB (71,637,807 B) | 41.0 MB | 5.4 MB | 20.4 MB |
| 2026-12-05 | 2.9 (20) as shipped: R8 + resource shrinking | 28.2 MB (28,180,227 B) | 29.8 MB | 3.1 MB | 8.2 MB |

Notes

- R8 and resource shrinking were already on in the release build (they came in with the release OCR fix); the
  first row is a one-off build with them switched off to show what they save: 61% of the APK, about 11 MB of
  memory at start, most of it code.
- Most of what's left in the APK is ML Kit's on-device text recognition model and native library (x86_64 and
  arm64), which R8 doesn't touch.
