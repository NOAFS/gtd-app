#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Runs the phone tests on a virtual phone without Google services. Usage: phone-test.sh <api level>
set -euo pipefail
api=$1
image="system-images;android-$api;default;x86_64"
sdk="$ANDROID_HOME/cmdline-tools/latest/bin"
adb="$ANDROID_HOME/platform-tools/adb"
# Both tools must agree on where the virtual phone is, and by default they may not.
export ANDROID_AVD_HOME="$HOME/.android/avd"
mkdir -p build/phone "$ANDROID_AVD_HOME"

sudo chmod 666 /dev/kvm
yes | "$sdk/sdkmanager" --licenses > /dev/null || true
"$sdk/sdkmanager" emulator platform-tools "$image" > /dev/null
echo no | "$sdk/avdmanager" create avd --force --name phone --package "$image" --device pixel_6

./gradlew :app:assembleRelease :app:assembleDebug :app:assembleDebugAndroidTest --console=plain

"$ANDROID_HOME/emulator/emulator" -avd phone -no-window -no-audio -no-boot-anim -no-snapshot \
  -gpu swiftshader_indirect > build/phone/emulator.log 2>&1 &
timeout 180 "$adb" wait-for-device || { cat build/phone/emulator.log >&2; exit 1; }
timeout 300 "$adb" shell 'while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 2; done'
for s in window_animation_scale transition_animation_scale animator_duration_scale; do
  "$adb" shell settings put global "$s" 0
done
if "$adb" shell pm list packages | grep -q com.google.android.gms; then
  echo "This phone has Google services" >&2
  exit 1
fi

status=0
./gradlew :app:connectedDebugAndroidTest --console=plain || status=$?
"$adb" logcat -d > build/phone/logcat.txt

# The release build is shrunk, so check that it opens, saves a touch and keeps it after an update.
app=gtd.app.prototipo
apk=app/build/outputs/apk/release/app-release.apk
"$adb" install -r "$apk"
start() { "$adb" shell am start -W -n $app/gtd.app.MainActivity "$@"; sleep 4; }
shows() {
  "$adb" shell uiautomator dump /sdcard/ui.xml > /dev/null
  "$adb" shell cat /sdcard/ui.xml > "build/phone/$1.xml"
  "$adb" exec-out screencap -p > "build/phone/$1.png"
  grep -q "$2" "build/phone/$1.xml" || { echo "$1: \"$2\" is not on screen" >&2; status=1; }
}
# Touches what the last screen shown has with that text.
touch_text() {
  local b
  b=$(grep -oP "text=\"$2\"[^>]*bounds=\"\K[^\"]+" "build/phone/$1.xml" | head -1 | tr '[],' '   ')
  # shellcheck disable=SC2086
  set -- $b
  [ $# = 4 ] || { status=1; return; }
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
shows kept 'Plants'
"$adb" emu kill || true
exit $status
