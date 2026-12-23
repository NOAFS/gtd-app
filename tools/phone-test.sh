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
look() {
  "$adb" shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1 || true
  "$adb" shell cat /sdcard/ui.xml > "build/phone/$1.xml"
}
# It may have said so before that, and then it stays there, taking every touch.
close_warning() {
  local place
  grep -q "responding" "build/phone/$1.xml" || return 0
  place=$(tools/place-of.py "build/phone/$1.xml" Wait)
  echo "$1: the system was slow, and waits"
  # shellcheck disable=SC2086
  [ -z "$place" ] || "$adb" shell input tap $place
  sleep 3
}
look first
close_warning first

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
# Waits for a text, because these phones are slow.
shows() {
  local n
  set -- "$1" "$2" "${3:-}" "${4:-}"
  for n in 1 2 3 4 5 6; do
    look "$1"
    if grep -q "$2" "build/phone/$1.xml"; then echo "$1: ok"; return; fi
    close_warning "$1"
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
    place=$(tools/place-of.py "build/phone/$1.xml" "$2")
    [ -z "$place" ] || break
    close_warning "$1"
    sleep 1
  done
  [ -n "$place" ] || { status=1; echo "There is nowhere to touch" >&2; return; }
  # shellcheck disable=SC2086
  "$adb" shell input tap $place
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

echo "== What Android would take to another phone"
"$adb" root > /dev/null
"$adb" wait-for-device
"$adb" shell bmgr enable true
"$adb" shell bmgr transport com.android.localtransport/.LocalTransport
"$adb" shell settings put secure backup_local_transport_parameters is_device_transfer=true
"$adb" shell bmgr backupnow $app | tee build/phone/transfer.txt
# A test transport of Android itself, which leaves in a file what it would send.
taken=$("$adb" shell "find /data/data/com.android.localtransport /data/user_de/0/com.android.localtransport -type f -name $app 2>/dev/null" | head -1)
if [ -n "$taken" ]; then "$adb" shell tar -tf "$taken" 2>/dev/null | tee build/phone/transfer-files.txt || true; fi
if grep -qE "apps/$app/[^_]" build/phone/transfer-files.txt 2>/dev/null; then
  status=1
  echo "Android would take data of the app" >&2
elif ! grep -qE "$app with result: (Success|Transport rejected)" build/phone/transfer.txt; then
  # The test transport rejects what has nothing to send. Anything else says nothing about the app.
  status=1
  echo "The transfer did not get to ask the app" >&2
fi
"$adb" logcat -d | grep -E "LocalTransport|$app.*[Bb]ackup|[Bb]ackup.*$app" | tail -20 || true
"$adb" shell "ls -l /data/data/$app/files /data/data/$app/databases /data/data/$app/no_backup" 2>&1 | head -20 || true

echo "== Coming back from the list of recent apps"
"$adb" uninstall $app
"$adb" install -r "$apk"
start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT Plants
shows shared-first 'Plants'
# Once it is saved, the app gives way to the one that shared.
touch_text shared-first Save
sleep 3
"$adb" shell input keyevent KEYCODE_APP_SWITCH
sleep 5
look recents
{ grep -oP '(text|content-desc)="\K[^"]+' build/phone/recents.xml || true; } | head -10
# The last app is in the middle.
"$adb" shell input tap $("$adb" shell wm size | tail -1 | grep -oE '[0-9]+x[0-9]+' | awk -Fx '{ print int($1 / 2), int($2 * 0.45) }')
sleep 5
"$adb" exec-out screencap -p > build/phone/back.png || true
shows back 'Start'
if grep -q 'text="Plants"' build/phone/back.xml; then
  status=1
  echo "What had been shared is there again" >&2
fi

"$adb" logcat -d > build/phone/logcat.txt
if [ $status != 0 ]; then
  echo "== Errors of the app"
  grep -E 'E AndroidRuntime|[EW] gtd|ANR in' build/phone/logcat.txt | head -80 || true
fi
"$adb" emu kill || true
exit $status
