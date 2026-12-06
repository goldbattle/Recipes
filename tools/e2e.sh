#!/bin/sh
# Ground-truth import tests over the git-ignored e2e/ folder (see e2e/README.md).
#   tools/e2e.sh            score every case on the JVM (photos replay e2e/<case>/ocr.json)
#   tools/e2e.sh ocr [SERIAL]  first re-read the photos with ML Kit on a device/emulator and refresh the ocr.json files
cd "$(dirname "$0")/.."
export MSYS_NO_PATHCONV=1
if [ "$1" = ocr ]; then
  [ -n "$2" ] && export ANDROID_SERIAL="$2"
  ADB="${ADB:-adb}"
  ./gradlew -q assembleDebug assembleDebugAndroidTest || exit 1
  for a in app/build/outputs/apk/debug/app-debug.apk app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk; do
    "$ADB" install -r -t "$a" | tail -1
  done
  "$ADB" shell am instrument -w -e class com.aria.recipes.OcrDumpTest com.aria.recipes.test/androidx.test.runner.AndroidJUnitRunner | tail -3
  rm -rf build/ocr && mkdir -p build && "$ADB" pull /sdcard/Android/data/com.aria.recipes/files/ocr build/ocr >/dev/null || exit 1
  for f in build/ocr/*.json; do c=$(basename "$f" .json); cp "$f" "e2e/$c/ocr.json"; done
fi
./gradlew -q testDebugUnitTest --tests com.aria.recipes.GroundTruthTest --rerun && sed -n '1,/^Ingredients:/p' e2e/report.md
