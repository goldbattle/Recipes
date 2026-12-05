#!/bin/sh
# Runs the ground-truth cases in e2e/ (git-ignored: photos, saved pages, descriptions, expected.json) through the
# app on a connected phone or emulator and writes e2e/report.md. Usage: tools/e2e.sh [adb serial]
cd "$(dirname "$0")/.."
[ -n "$1" ] && export ANDROID_SERIAL="$1"
ADB="${ADB:-adb}"
export MSYS_NO_PATHCONV=1
./gradlew -q assembleDebug assembleDebugAndroidTest || exit 1
for a in app/build/outputs/apk/debug/app-debug.apk app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk; do
  "$ADB" install -r -t "$a" | tail -1
done
"$ADB" shell am instrument -w -e class com.aria.recipes.GroundTruthTest com.aria.recipes.test/androidx.test.runner.AndroidJUnitRunner | tail -5
"$ADB" pull /sdcard/Android/data/com.aria.recipes/files/e2e-report.md e2e/report.md >/dev/null && head -45 e2e/report.md
