#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Tests the app on a virtual phone without Google services. Usage: phone-test.sh <api level>
# Before: ./gradlew :app:assembleRelease :app:assembleDebug :app:assembleDebugAndroidTest
set -euo pipefail
api=$1
image="system-images;android-$api;default;x86_64"
sdk="$ANDROID_HOME/cmdline-tools/latest/bin"
adb="$ANDROID_HOME/platform-tools/adb"
apks=app/build/outputs/apk
app=gtd.app.prototipo
# Both tools must agree on where the virtual phone is, and by default they may not.
export ANDROID_AVD_HOME="$HOME/.android/avd"
mkdir -p build/phone "$ANDROID_AVD_HOME"

sudo chmod 666 /dev/kvm
yes | "$sdk/sdkmanager" --licenses > /dev/null || true
"$sdk/sdkmanager" emulator platform-tools "$image" > /dev/null
echo no | "$sdk/avdmanager" create avd --force --name phone --package "$image" --device pixel_6
sed -i '/^disk.dataPartition.size/d' "$ANDROID_AVD_HOME/phone.avd/config.ini"
echo "disk.dataPartition.size=2G" >> "$ANDROID_AVD_HOME/phone.avd/config.ini"

"$ANDROID_HOME/emulator/emulator" -avd phone -no-window -no-audio -no-boot-anim -no-snapshot -no-metrics \
  -partition-size 2048 -gpu swiftshader_indirect > build/phone/emulator.log 2>&1 &
timeout 180 "$adb" wait-for-device || { cat build/phone/emulator.log >&2; exit 1; }
timeout 300 "$adb" shell 'while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 2; done'
for s in window_animation_scale transition_animation_scale animator_duration_scale; do
  "$adb" shell settings put global "$s" 0
done
if "$adb" shell pm list packages | grep -q com.google.android.gms; then
  echo "This phone has Google services" >&2
  exit 1
fi

# A slow phone says that some app of the system does not respond, on top of ours.
"$adb" shell settings put global hide_error_dialogs 1

status=0
echo "== The main flows, with the debug build"
"$adb" install -r "$apks/debug/app-debug.apk"
"$adb" install -r "$apks/androidTest/debug/app-debug-androidTest.apk"
"$adb" shell am instrument -w $app.test/androidx.test.runner.AndroidJUnitRunner | tee build/phone/tests.txt
grep -q '^OK (' build/phone/tests.txt || status=1
"$adb" uninstall $app.test
"$adb" uninstall $app

# The release build is shrunk, so check that it opens, saves something and keeps it after an update.
echo "== The release build"
apk=$apks/release/app-release.apk
"$adb" install -r "$apk"
start() { "$adb" shell am start -W -n $app/gtd.app.MainActivity "$@" | grep -E 'Status|TotalTime|Error' || true; sleep 5; }
look() {
  "$adb" shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1 || true
  "$adb" shell cat /sdcard/ui.xml > "build/phone/$1.xml"
}
# Waits for a text, because these phones are slow.
shows() {
  local n
  set -- "$1" "$2" "${3:-}" "${4:-}"
  for n in 1 2 3 4 5 6; do
    look "$1"
    if grep -q "$2" "build/phone/$1.xml"; then echo "$1: ok"; return; fi
    # A touch can get lost while a slow phone is still drawing.
    if [ "$n" = 3 ] && [ -n "$4" ]; then echo "$1: touching again"; touch_text "$3" "$4"; fi
    sleep 2
  done
  status=1
  echo "$1: \"$2\" is not on screen. What there is:" >&2
  { grep -oP '(text|content-desc|package)="\K[^"]+' "build/phone/$1.xml" || true; } | sort -u | head -30 >&2
  # Where things are, and what is above that could take the touches.
  { grep -oP "<node[^>]*package=\"$app\"[^>]*>" "build/phone/$1.xml" || true; } | cut -c1-400 >&2
  "$adb" shell dumpsys window windows | grep -E 'Window #|mFrame|touchable region|mCurrentFocus' | head -60 >&2 || true
  "$adb" shell dumpsys input | grep -E "name='|touchableRegion" | head -60 >&2 || true
}
# Touches what has that text. Something just drawn may not have a place yet, so it looks until it does.
touch_text() {
  local place n
  for n in 1 2 3 4 5; do
    look "$1"
    place=$({ grep -oP "text=\"$2\"[^>]*bounds=\"\K[^\"]+" "build/phone/$1.xml" || true; } | sed '/^\[0,0\]\[0,0\]$/d;q' | tr '[],' '   ')
    [ -z "$place" ] || break
    sleep 1
  done
  # shellcheck disable=SC2086
  set -- $place
  [ $# = 4 ] || { status=1; echo "There is nowhere to touch" >&2; return; }
  "$adb" shell input tap $((($1 + $3) / 2)) $((($2 + $4) / 2))
  sleep 2
}
start
shows opened 'Start'
touch_text opened Start
shows today 'Today'
start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT Plants
shows shared 'Plants'
touch_text shared Save
"$adb" shell am force-stop $app
"$adb" install -r "$apk"
start
shows updated 'Next'
touch_text updated Next
shows kept 'Inbox' updated Next

"$adb" logcat -d > build/phone/logcat.txt
if [ $status != 0 ]; then
  echo "== Errors of the app"
  grep -E 'E AndroidRuntime|[EW] gtd|ANR in' build/phone/logcat.txt | head -80 || true
fi
"$adb" emu kill || true
exit $status
