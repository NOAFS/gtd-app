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
# The button is also in the folder before, where it does nothing, so the touch can come too early.
sleep 5; look dbg; grep -oE '<node[^>]*>' build/phone/dbg.xml | grep -oE '(text|class|enabled|clickable|bounds|resource-id)="[^"]*"' | paste -sd' ' | sed 's/text=/\n&/g'
for p in "$(tools/place-of.py build/phone/dbg.xml 'USE THIS FOLDER')" "540 2200" "540 2230" "540 2150" "540 2330"; do
  echo "TOUCH $p"; "$adb" shell input tap $p; sleep 4; look dbg; grep -oE 'text="[^"]+"' build/phone/dbg.xml | paste -sd' '
  "$adb" shell dumpsys window | grep mCurrentFocus
  ! grep -qi 'text="allow"' build/phone/dbg.xml || break
done
button=$(false && grep -oi 'text="use this folder"' build/phone/copies-use.xml | head -1 | cut -d'"' -f2 || true)
shows copies-allow 'Allow\|ALLOW' copies-use "${button:-Use this folder}"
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
