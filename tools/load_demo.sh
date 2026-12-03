#!/usr/bin/env bash
# Installs a debug build on an emulator and loads demo data into it, ready for screenshots.
# usage: tools/load_demo.sh "Recipes Backup.zip" [emulator-serial]
# Needs adb on PATH (or ADB=...). Debug builds only: it copies files in with run-as.
set -euo pipefail
export MSYS_NO_PATHCONV=1 # Git Bash on Windows: don't rewrite /data/... paths
ADB="${ADB:-adb}"
D=(-s "${2:-emulator-5554}")
out="$(mktemp -d)"
cd "$(dirname "$0")/.."

python tools/demo_data.py "$1" "$out"
./gradlew -q assembleDebug
"$ADB" "${D[@]}" install -r app/build/outputs/apk/debug/app-debug.apk
"$ADB" "${D[@]}" shell am force-stop com.aria.recipes
"$ADB" "${D[@]}" shell rm -rf /data/local/tmp/recipes
"$ADB" "${D[@]}" push "$out/recipes" /data/local/tmp/
"$ADB" "${D[@]}" shell "run-as com.aria.recipes sh -c 'rm -rf files/recipes && mkdir -p files && cp -r /data/local/tmp/recipes files/'"
rm -rf "$out"

# Clean status bar: 9:41, full battery and signal, no notifications.
"$ADB" "${D[@]}" shell settings put global sysui_demo_allowed 1
"$ADB" "${D[@]}" shell am broadcast -a com.android.systemui.demo -e command enter
"$ADB" "${D[@]}" shell am broadcast -a com.android.systemui.demo -e command clock -e hhmm 0941
"$ADB" "${D[@]}" shell am broadcast -a com.android.systemui.demo -e command battery -e level 100 -e plugged false
"$ADB" "${D[@]}" shell am broadcast -a com.android.systemui.demo -e command network -e wifi show -e level 4
"$ADB" "${D[@]}" shell am broadcast -a com.android.systemui.demo -e command notifications -e visible false
"$ADB" "${D[@]}" shell am start -n com.aria.recipes/.MainActivity
echo "Loaded. Take shots with: $ADB ${D[*]} exec-out screencap -p > docs/screenshots/<name>.png"
