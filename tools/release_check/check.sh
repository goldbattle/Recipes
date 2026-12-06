#!/bin/sh
# Release check: the exact release APK, on an emulator, used the way people use it. No instrumentation (test APKs
# don't survive R8), just intents, taps and the files the app writes. Run it before shipping changes to build
# config, proguard rules, dependencies, stored data or networking.
#
#   tools/release_check/check.sh [SERIAL]
#     BASE=<commit>   the previously shipped build to upgrade from (default: origin/main)
#     SKIP_BUILD=1    reuse build/release_check/new.apk
#     ADB=<path>      adb to use
#
# Needs a userdebug emulator (adb root: seeds a photo into the app and reads its files), Python 3, and
# port 8765 free on the computer. Exit code 0 = every step passed.
set -u
cd "$(dirname "$0")/../.."
export MSYS_NO_PATHCONV=1
[ -n "${1:-}" ] && export ANDROID_SERIAL="$1"
ADB="${ADB:-adb}"
PKG=com.aria.recipes
DATA=/data/data/$PKG
OUT=build/release_check
FIX=tools/release_check/fixtures
PORT=8765
BASE="${BASE:-origin/main}"
PY=$(command -v python3 >/dev/null && python3 -c "" 2>/dev/null && echo python3 || echo python)
mkdir -p "$OUT"
fails=0
ok() { echo "  ok    $*"; }
bad() { echo "  FAIL  $*"; fails=$((fails + 1)); }

# ---------- Builds: this commit, and the last shipped one in a throwaway worktree ----------
if [ -z "${SKIP_BUILD:-}" ]; then
  echo "Building release APKs"
  ./gradlew -q assembleRelease || { echo "release build failed"; exit 1; }
  cp app/build/outputs/apk/release/app-release.apk "$OUT/new.apk"
fi
base_sha=$(git rev-parse --short "$BASE") || exit 1
OLD="$OUT/old-$base_sha.apk"
if [ ! -f "$OLD" ]; then
  wt="$OUT/base"
  rm -rf "$wt"; git worktree prune # rm, not `git worktree remove`: Gradle's paths outgrow Windows' limit for git
  git worktree add -q --detach "$wt" "$base_sha" || exit 1
  cp local.properties "$wt/"
  (cd "$wt" && ./gradlew -q assembleRelease) && cp "$wt/app/build/outputs/apk/release/app-release.apk" "$OLD"
  rm -rf "$wt"; git worktree prune
  [ -f "$OLD" ] || { echo "couldn't build $BASE"; exit 1; }
fi

# ---------- Device helpers ----------
"$ADB" root >/dev/null 2>&1; "$ADB" wait-for-device
sh_() { "$ADB" shell "$@"; }
screen() { sh_ uiautomator dump /data/local/tmp/rc_ui.xml >/dev/null 2>&1; sh_ cat /data/local/tmp/rc_ui.xml 2>/dev/null; }
# Waits up to $2 seconds (default 60; the emulator can be slow) for text on screen.
wait_text() {
  i=0
  while [ $i -lt "${2:-60}" ]; do
    x=$(screen)
    echo "$x" | grep -qF "text=\"$1\"" && return 0
    # A slow emulator can put up "<some app> isn't responding" over everything: ours is a failure, others are closed.
    if echo "$x" | grep -q "isn.t responding"; then
      echo "$x" | grep -q 'text="Recipes isn.t responding"' && { echo "  (Recipes isn't responding)"; return 1; }
      tap "Close app"
    fi
    sleep 2; i=$((i + 2))
  done
  return 1
}
tap() {
  set -- $(screen | tr '>' '\n' | grep -F "text=\"$1\"" | head -1 | sed -n 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/p')
  [ $# -eq 4 ] && sh_ input tap $((($1 + $3) / 2)) $((($2 + $4) / 2))
}
launch() { sh_ am start -W -n $PKG/.MainActivity >/dev/null; }
share_text() { # file on the computer
  "$ADB" push "$1" /data/local/tmp/rc_share.txt >/dev/null
  sh_ 'am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "$(cat /data/local/tmp/rc_share.txt)" -n '$PKG'/.MainActivity' >/dev/null
}
share_photo() { # a photo the app can read: its own cache, as another app's FileProvider would hand it over
  "$ADB" push "$1" /data/local/tmp/rc_card.png >/dev/null
  sh_ "u=\$(stat -c %u $DATA); mkdir -p $DATA/cache; cp /data/local/tmp/rc_card.png $DATA/cache/rc_card.png; chown \$u:\$u $DATA/cache $DATA/cache/rc_card.png; restorecon -R $DATA/cache >/dev/null 2>&1"
  sh_ am start -a android.intent.action.SEND -t image/png --eu android.intent.extra.STREAM "file://$DATA/cache/rc_card.png" -n $PKG/.MainActivity >/dev/null
}
saved() { sh_ "grep -l '$1' $DATA/files/recipes/*/recipe.json" 2>/dev/null | head -1 | tr -d '\r'; }
# Review a draft, then keep it; true if it lands on disk.
save_draft() {
  if ! wait_text "$1" 120; then bad "$2: no draft named \"$1\" appeared"; return 1; fi
  # Tap Save until it's on disk: a system dialog can pop up over it on a slow emulator and take the tap.
  i=0
  while [ $i -lt 90 ] && [ -z "$(saved "$1")" ]; do
    x=$(screen)
    if echo "$x" | grep -q "isn.t responding"; then tap "Close app"; elif echo "$x" | grep -qF 'text="Save"'; then tap Save; fi
    sleep 3; i=$((i + 3))
  done
  if [ -n "$(saved "$1")" ]; then ok "$2"; else bad "$2: \"$1\" wasn't saved"; return 1; fi
}
no_crash() {
  c=$("$ADB" logcat -b crash -d 2>/dev/null | grep -F "$PKG")
  if [ -n "$c" ]; then bad "$1: crash"; "$ADB" logcat -b crash -d | head -40; "$ADB" logcat -b crash -c
  elif ! sh_ pidof $PKG >/dev/null; then bad "$1: app not running"
  else ok "$1: running, no crash"; fi
}
fresh() { sh_ am force-stop $PKG; "$ADB" uninstall $PKG >/dev/null 2>&1; "$ADB" install "$1" >/dev/null || { echo "install failed"; exit 1; }; "$ADB" logcat -b crash -c; }

# ---------- Local test server, reached from the phone as 127.0.0.1 ----------
"$PY" -m http.server $PORT --bind 127.0.0.1 --directory "$FIX" >"$OUT/server.log" 2>&1 &
server=$!
trap 'kill $server 2>/dev/null; "$ADB" reverse --remove tcp:$PORT >/dev/null 2>&1' EXIT
"$ADB" reverse tcp:$PORT tcp:$PORT >/dev/null
printf 'Release Check Soup\n2 cups water\n1 teaspoon salt\n1. Boil the water.\n2. Add the salt.\n' >"$OUT/soup.txt"
printf 'http://127.0.0.1:%s/stew.html\n' $PORT >"$OUT/link.txt"

echo "1. Fresh install of $OUT/new.apk"
fresh "$OUT/new.apk"
launch; sleep 5; no_crash "launch"
wait_text "No Recipes Yet" 60 && ok "start screen shows" || bad "start screen didn't show"

echo "2. Network + JSON-LD: a link to a page on the local server"
share_text "$OUT/link.txt"
if save_draft "Release Check Stew" "page fetched, read and saved"; then
  j=$(sh_ cat "$(saved "Release Check Stew")")
  echo "$j" | grep -qF '1 ½ cups broth' && ok "ingredients from JSON-LD (entities decoded)" || bad "ingredients missing from saved stew"
  echo "$j" | grep -q '"photo": *"[^"]' && ok "photo downloaded" || bad "photo not downloaded"
fi
grep -q 'GET /stew.html' "$OUT/server.log" && grep -q 'GET /stew.png' "$OUT/server.log" && ok "server saw page and photo requests" || bad "server didn't see the requests"
no_crash "after network import"

echo "3. Shared text and a photo of a typed card (on-device OCR)"
share_text "$OUT/soup.txt"
save_draft "Release Check Soup" "shared text parsed and saved"
share_photo "$FIX/card.png"
if save_draft "Release Check Bread" "photo read and saved"; then
  sh_ cat "$(saved "Release Check Bread")" | grep -qF '3 cups flour' && ok "OCR ingredients" || bad "OCR ingredients missing"
fi
no_crash "after imports"

echo "4. Saved recipes load back after a restart"
sh_ am force-stop $PKG; launch
wait_text "Release Check Stew" 60 && wait_text "Release Check Soup" 10 && ok "list reloaded from disk" || bad "recipes missing after restart"
no_crash "relaunch"

echo "5. Upgrade from $BASE ($base_sha) with data in it"
fresh "$OLD"
launch; sleep 5
share_text "$OUT/soup.txt"
save_draft "Release Check Soup" "seeded on the old build"
sh_ am force-stop $PKG
"$ADB" install -r "$OUT/new.apk" >/dev/null && ok "installed over it" || bad "upgrade install failed"
"$ADB" logcat -b crash -c; launch
wait_text "Release Check Soup" 60 && ok "seeded recipe survived the upgrade" || bad "seeded recipe lost in the upgrade"
no_crash "after upgrade"

echo
if [ $fails -eq 0 ]; then echo "RELEASE CHECK PASSED"; else echo "RELEASE CHECK FAILED: $fails problem(s)"; fi
exit $fails
