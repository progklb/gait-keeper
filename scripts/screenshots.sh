#!/bin/bash
# Captures the README / release-notes screenshots into docs/screenshots/.
# Uses a separate trial copy of the app on a running emulator and only the invented demo patient
# (Bella), so no real patient data ever appears. The trial copy is removed afterwards.
#
#   ANDROID_SERIAL=emulator-5560 scripts/screenshots.sh
set -euo pipefail
cd "$(dirname "$0")/.."
ADB="${ADB:-$HOME/Library/Android/sdk/platform-tools/adb}"
PKG=com.erl.gaitkeeper.trial
OUT=docs/screenshots
mkdir -p "$OUT"

./gradlew -q -Ptrial assembleDebug
"$ADB" uninstall "$PKG" >/dev/null 2>&1 || true
"$ADB" install -r app/build/outputs/apk/debug/app-debug.apk >/dev/null
"$ADB" shell am start -n "$PKG/com.erl.gaitkeeper.MainActivity" >/dev/null
sleep 4

# tap the centre of the first element whose text matches $1 exactly
tap() {
  "$ADB" shell uiautomator dump /sdcard/ui.xml >/dev/null
  local b
  b=$("$ADB" shell cat /sdcard/ui.xml | grep -o "text=\"$1\"[^>]*bounds=\"[^\"]*\"" | head -1 | grep -o 'bounds="[^"]*"' | grep -o '[0-9]\+' | tr '\n' ' ') || true
  [ -n "$b" ] || { echo "Could not find \"$1\" on screen" >&2; exit 1; }
  set -- $b
  "$ADB" shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
  sleep 2
}
shot() { "$ADB" exec-out screencap -p > "$OUT/$1.png"; echo "saved $OUT/$1.png"; }

tap "Open demo patient (Bella)"
tap "Gait"; shot gait
tap "Palpation"; shot palpation
tap "Report"; shot report

"$ADB" uninstall "$PKG" >/dev/null
