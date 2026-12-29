# SPDX-License-Identifier: GPL-3.0-or-later
# Starts a virtual phone without Google services, and has what the tests use to touch it and look at
# it. To be sourced, with the API level in $api. What fails sets status=1.
image="system-images;android-$api;default;x86_64"
sdk="$ANDROID_HOME/cmdline-tools/latest/bin"
adb="$ANDROID_HOME/platform-tools/adb"
app=io.github.noafs.urdimbre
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
  "$adb" shell cat /sdcard/ui.xml > "build/phone/$1.xml" || true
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
# Just started, it can be too slow even to say what is on the screen.
for _ in $(seq 20); do
  look first
  ! grep -q "<node" build/phone/first.xml || break
  sleep 3
done
close_warning first

status=0
# As the home screen does, or with what another app sends. That goes without the name of a screen, because
# since Android 13 the entry of the icon does not take it.
start() { "$adb" shell am start -W $([ $# = 0 ] && echo "-n $app/gtd.app.MainActivity" || echo "-p $app") "$@" | grep -E 'Status|TotalTime|Error' || true; sleep 5; }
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
touch_text() { at_text "$1" "$2"; }
hold_text() { at_text "$1" "$2" hold; }
at_text() {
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
  if [ -n "${3:-}" ]; then "$adb" shell input swipe $place $place 1200; else "$adb" shell input tap $place; fi
  sleep 2
}
# Goes down until a text is on the screen.
goes_down_to() {
  for _ in 1 2 3 4 5; do
    look "$1"
    # What is further down can be in the list too, without a place.
    ! grep -oP "<node[^>]* text=\"[^\"]*$2[^>]*" "build/phone/$1.xml" | grep -qvF 'bounds="[0,0][0,0]"' || break
    "$adb" shell input swipe 500 1500 500 800 500
    sleep 1
  done
  shows "$1" "$2"
}
