# SPDX-License-Identifier: GPL-3.0-or-later
# Connects the release build with a game of another package, FakeGameActivity, and checks that who is
# not connected reads nothing. To be sourced from phone-test.sh, with the app installed and in English.
echo "== The connection with a game"
# Any other app. This one is the shell of Android, which can call the providers of the others.
asks_unknown() {
  local answer
  answer=$("$adb" shell content call --uri content://$app.game --method "$1" 2>&1 || true)
  if echo "$answer" | grep -q "$2" && ! echo "$answer" | grep -qE 'data=|key='; then echo "unknown, $1: ok"; else
    status=1
    echo "An app that is not connected gets: $answer" >&2
  fi
}
# FLAG_ACTIVITY_CLEAR_TASK and NEW_TASK, so that it does it again each time.
game() { "$adb" shell am start -W -f 0x10008000 -n $app.test/gtd.app.FakeGameActivity --es do "$1" | grep -E 'Status|Error' || true; sleep 2; }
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

"$adb" install -r "$apks/androidTest/debug/app-debug-androidTest.apk"
echo "Off, there is nobody to call"
asks_unknown days 'Could not find provider\|Unknown authority\|Error while accessing provider'
game pair
shows game-off 'no door'

"$adb" shell am force-stop $app
start
shows game-today 'More options'
touch_text game-today 'More options'
shows game-menu 'Settings'
touch_text game-menu 'Settings'
shows game-settings 'Features'
touch_text game-settings 'Data and copies'
goes_down_to game-data 'Tags'
touch_text game-data 'Tags'
shows game-tags 'New tag'
for tag in reading secret; do
  touch_text game-tags 'New tag'
  "$adb" shell input text $tag
  "$adb" shell input keyevent KEYCODE_ENTER
  sleep 2
done
# The keyboard, and then back to the settings.
"$adb" shell input keyevent KEYCODE_BACK
sleep 1
look game-back
! grep -q 'Hold it to delete it' build/phone/game-back.xml || "$adb" shell input keyevent KEYCODE_BACK
sleep 1
look game-back
! grep -q 'Synchronisation and copies' build/phone/game-back.xml || "$adb" shell input keyevent KEYCODE_BACK
shows game-settings 'Features'
touch_text game-settings 'Features'
goes_down_to game-features 'Connection with a game'
touch_text game-features 'Connection with a game'
goes_down_to game-start 'Connect a game'
touch_text game-start 'Connect a game'
shows game-waiting 'Waiting for the game'
echo "While it waits, nothing can be read"
asks_unknown days not_paired
asks_unknown pair_status not_pairing
game read
shows game-early 'not_pairing: not_paired'
game pair
shows game-code 'Code [0-9]'
code=$(grep -oP 'Code \K[0-9]{6}' build/phone/game-code.xml | head -1 || true)
start
shows game-compare "${code:0:3} ${code:3}"
"$adb" exec-out screencap -p > build/phone/game-compare.png
echo "PICTURE game-compare $(base64 -w 0 build/phone/game-compare.png)"
echo "With the code on the screen but not accepted, neither"
game read
shows game-not-yet 'waiting: not_paired'
start
touch_text game-compare 'It is the same, connect'
shows game-on 'Hero: Ana · level 3'
echo "Connected, the game reads and nobody else does"
game read
shows game-read 'accepted: .*urdimbre game days 1'
if grep -qE 'tags|tagCounts|reading|secret' build/phone/game-read.xml; then
  status=1
  echo "Tags go out before choosing any" >&2
fi
start
goes_down_to game-choose 'secret'
touch_text game-choose reading
game read
shows game-tagged 'tags.*reading.*tagCounts'
if grep -q secret build/phone/game-tagged.xml; then
  status=1
  echo "A tag that is not shared goes out" >&2
fi
asks_unknown days not_paired
asks_unknown pair_start not_pairing
asks_unknown other not_paired
"$adb" shell content query --uri content://$app.game 2>&1 | head -2 | tee build/phone/game-query.txt
! grep -q '^Row' build/phone/game-query.txt || { status=1; echo "Something can be queried" >&2; }
echo "Also with the app closed"
# Not by force: that way Android would not let anybody start it until the person does.
"$adb" shell input keyevent KEYCODE_HOME
sleep 1
"$adb" shell am kill $app
game read
shows game-woken 'accepted: .*urdimbre game days 1'

echo "A game that closes while it answers does not take the app with it"
game close
# The one that the game has just started, with the screen as it was left: that of the connection.
before=$("$adb" shell pidof $app || true)
start
# What went wrong is said at the top.
"$adb" shell input swipe 500 800 500 1900 500
shows game-failed 'did not answer well'
[ -n "$before" ] && [ "$before" = "$("$adb" shell pidof $app || true)" ] || { status=1; echo "The app closed with the game" >&2; }
echo "Disconnected, the game reads nothing"
goes_down_to game-end 'Disconnect'
touch_text game-end 'Disconnect'
shows game-sure 'Disconnect the game?'
# The button is the last one with that text.
place=$(grep -oP '<node[^>]*text="Disconnect"[^>]*' build/phone/game-sure.xml | tail -1 | grep -oP 'bounds="\K[^"]+' | tr -c '0-9\n' ' ' | awk '{ print int(($1 + $3) / 2), int(($2 + $4) / 2) }')
# shellcheck disable=SC2086
"$adb" shell input tap $place
sleep 2
game read
shows game-gone 'no door: no door'
asks_unknown days 'Could not find provider\|Unknown authority\|Error while accessing provider'
"$adb" uninstall $app.test
