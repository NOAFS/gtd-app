# SPDX-License-Identifier: GPL-3.0-or-later
# Leaves the periodic copies of the release build in a folder of the phone, chosen in the screen of Android itself.
# To be sourced from phone-test.sh after game-test.sh, with the app installed, with data and in English.
echo "== Copies in a folder of the phone"
copies() { "$adb" shell 'ls /sdcard/Documents' | tr -d '\r' | grep '\.urdimbre$' || true; }
# The same button is written in capitals in some versions of Android.
touch_either() {
  shows "$1" "$2\|$3"
  if grep -q "text=\"$2\"" "build/phone/$1.xml"; then touch_text "$1" "$2"; else touch_text "$1" "$3"; fi
}
"$adb" shell mkdir -p /sdcard/Documents
"$adb" shell am force-stop $app
start
shows copies-today 'More options'
touch_text copies-today 'More options'
shows copies-menu 'Settings'
touch_text copies-menu 'Settings'
shows copies-settings 'Data and copies'
touch_text copies-settings 'Data and copies'
shows copies-data 'Periodic: off'
touch_text copies-data 'Backups'
shows copies-off 'How often'
touch_text copies-off 'Where'
shows copies-where 'A folder of this phone'
touch_text copies-where 'A folder of this phone'
shows copies-folders 'Documents'
touch_text copies-folders 'Documents'
shows copies-inside 'Files in Documents\|No items'
look copies-use
# Android 13 leaves the lowest strip of the screen out of what it says, so the button has no place there.
if grep -q 'text="USE THIS FOLDER"[^>]*bounds="\[0,0\]\[0,0\]"' build/phone/copies-use.xml; then
  "$adb" shell input tap 540 2200
  sleep 2
else
  touch_either copies-use 'Use this folder' 'USE THIS FOLDER'
fi
touch_either copies-allow 'Allow' 'ALLOW'
shows copies-chosen 'This phone: Documents'
goes_down_to copies-password 'I have written it on paper'
touch_text copies-password 'I have written it on paper'
goes_down_to copies-start 'Start making copies'
touch_text copies-start 'Start making copies'
shows copies-on 'Last copy: '
copy=$(copies)
if [ "$(echo "$copy" | grep -c .)" = 1 ]; then echo "copies-file: ok, $copy"; else status=1; echo "There should be one copy: $copy" >&2; fi
"$adb" pull "/sdcard/Documents/$copy" build/phone/copy.zip > /dev/null || true
if [ "$(unzip -Z1 build/phone/copy.zip | sort | tr '\n' ' ')" = "copy.age key.age " ] && [ "$(unzip -p build/phone/copy.zip key.age | head -1)" = age-encryption.org/v1 ]; then
  echo "copies-content: ok"
else
  status=1
  echo "The copy is not as it should be" >&2
fi
# The permission and what was chosen are still there after closing.
"$adb" shell am force-stop $app
start
"$adb" shell am start -W -n $app/gtd.app.MainActivity > /dev/null
look copies-back
if ! grep -q 'Make a copy now' build/phone/copies-back.xml; then
  touch_text copies-back 'More options'
  shows copies-menu 'Settings'
  touch_text copies-menu 'Settings'
  shows copies-settings 'Data and copies'
  touch_text copies-settings 'Data and copies'
  shows copies-data 'Periodic: on'
  touch_text copies-data 'Backups'
fi
shows copies-again 'Make a copy now'
touch_text copies-again 'Make a copy now'
sleep 3
if [ "$(copies | grep -c .)" = 2 ]; then echo "copies-second: ok"; else status=1; echo "There should be two copies: $(copies)" >&2; fi
# Without the folder it is said, and nothing is made up.
"$adb" shell 'mv /sdcard/Documents /sdcard/Elsewhere'
touch_text copies-again 'Make a copy now'
shows copies-gone 'not possible to write'
"$adb" shell 'rm -rf /sdcard/Elsewhere; mkdir -p /sdcard/Documents'
