#!/bin/sh
# APK size and memory after a cold start: tools/release_check/measure.sh APK [SERIAL]
# Fresh install, launch, settle 10 s, `dumpsys meminfo`; three runs, median of each figure (KB).
cd "$(dirname "$0")/../.."
export MSYS_NO_PATHCONV=1
APK="$1"; [ -n "${2:-}" ] && export ANDROID_SERIAL="$2"
ADB="${ADB:-adb}"; PKG=com.aria.recipes
echo "APK: $(wc -c < "$APK") bytes"
"$ADB" uninstall $PKG >/dev/null 2>&1
"$ADB" install "$APK" >/dev/null || exit 1
for i in 1 2 3; do
  "$ADB" shell am force-stop $PKG
  "$ADB" shell am start -W -n $PKG/.MainActivity >/dev/null
  sleep 10
  "$ADB" shell dumpsys meminfo $PKG | awk '/App Summary/{s=1} s&&/Java Heap:/{j=$3} s&&/^ *Code:/{c=$2} s&&/TOTAL PSS:/{p=$3} END{print p, j, c}'
done | sort -n | sed -n 2p | awk '{print "run with the median PSS of 3 - TOTAL PSS: " $1 " KB, Java Heap: " $2 " KB, Code: " $3 " KB"}'
