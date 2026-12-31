#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Tests the app on a virtual phone without Google services. Usage: phone-test.sh <api level>
# Before: ./gradlew :app:assembleRelease :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleTrial
set -euo pipefail
api=$1
apks=app/build/outputs/apk
# shellcheck source=tools/phone.sh
. tools/phone.sh

echo "== The main flows, with the debug build"
"$adb" install -r "$apks/debug/app-debug.apk"
"$adb" install -r "$apks/androidTest/debug/app-debug-androidTest.apk"
# These tests cannot close a warning of the system, and with one on top the app never has the focus.
for _ in 1 2 3; do
  look before
  close_warning before
done
"$adb" shell am instrument -w $app.test/androidx.test.runner.AndroidJUnitRunner | tee build/phone/tests.txt
"$adb" pull /sdcard/Download/widget.png build/phone/widget.png || true
grep -q '^OK (' build/phone/tests.txt || status=1
"$adb" uninstall $app.test
"$adb" uninstall $app

# The release build is shrunk, so check that it opens, saves something and keeps it after an update.
echo "== The release build"
apk=$apks/release/app-release.apk
"$adb" install -r "$apk"
start
shows opened 'Start'
# The language is chosen there, by its own name.
touch_text opened Español
shows opened-spanish 'Empezar'
touch_text opened-spanish English
shows opened-english 'Start'
touch_text opened-english Start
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

echo "== Touching the widget, which the shrinking has broken before"
for task in Swim Walk; do
  start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT $task
  shows dated "$task"
  touch_text dated Today
  touch_text dated Save
done
"$adb" install -r "$apks/androidTest/debug/app-debug-androidTest.apk"
"$adb" shell appwidget grantbind --package $app.test --user 0
"$adb" shell am start -W -n $app.test/gtd.app.WidgetHost | grep -E 'Status|Error' || true
shows widget 'Complete Walk'
# The name of each one opens it, and behind there is only Today, not the one opened before.
for task in Swim Walk; do
  touch_text widget $task
  shows opened-$task 'Repeats'
  shows opened-$task "text=\"$task\""
  [ $task = Walk ] || { "$adb" shell am start -W -n $app.test/gtd.app.WidgetHost | grep -E 'Status|Error' || true; shows widget 'Complete Walk'; }
done
"$adb" shell input keyevent KEYCODE_BACK
sleep 1
shows opened-back 'Review'
"$adb" shell am start -W -n $app.test/gtd.app.WidgetHost | grep -E 'Status|Error' || true
shows widget 'Complete Walk'
touch_text widget 'Complete Walk'
shows widget-done 'Done, closed'
if grep -q 'Walk' build/phone/widget-done.xml; then
  status=1
  echo "What was completed does not go away" >&2
fi
# Another touch, which opens the group.
touch_text widget-done 'Done, closed'
shows widget-open 'Done: Walk'
# From there it can be taken back, and completing it again leaves it marked in its place for a moment.
# Both touches go without looking in between, because the moment is shorter than a look.
touch_text widget-open 'Done: Walk. Undo'
shows widget-back 'Complete Walk'
place=$(tools/place-of.py build/phone/widget-back.xml 'Complete Walk')
# What is seen in the meantime goes in the log, to look at it without downloading anything.
"$adb" shell "cd /data/local/tmp; screencap -p touch-0.png; input tap $place; sleep 0.1; screencap -p touch-1.png; sleep 0.9; screencap -p touch-2.png; input tap $place; sleep 1; screencap -p touch-3.png"
for picture in 0 1 2 3; do
  "$adb" pull /data/local/tmp/touch-$picture.png build/phone/ > /dev/null
  echo "PICTURE touch-$picture $(base64 -w 0 build/phone/touch-$picture.png)"
done
sleep 6
shows widget-taken 'Complete Walk'
touch_text widget-taken 'Complete Walk'
shows widget-gone 'Done: Walk'
start
shows walked 'Today'
if grep -q 'text="Walk"' build/phone/walked.xml && ! grep -q 'text="Done"' build/phone/walked.xml; then
  status=1
  echo "What was completed in the widget is not done in the app" >&2
fi
echo "== What has something to note is asked for over the home screen"
# Its group begins closed.
touch_text walked Important
shows important 'Swim'
hold_text important Swim
shows held 'See details'
touch_text held 'See details'
shows detail 'More options'
touch_text detail 'More options'
for _ in 1 2 3 4 5; do
  look asking
  ! grep -q 'Add something to note' build/phone/asking.xml || break
  "$adb" shell input swipe 500 1300 500 700 500
  sleep 1
done
touch_text asking 'Add something to note'
"$adb" shell input text Energy
"$adb" shell input keyevent KEYCODE_ENTER
sleep 2
# From 1 to 5, as it is offered.
shows kind 'A scale'
touch_text kind Save
sleep 1
# The keyboard, and then back to Today.
"$adb" shell input keyevent KEYCODE_BACK
sleep 1
"$adb" shell input keyevent KEYCODE_BACK
sleep 1
"$adb" shell am start -W -n $app.test/gtd.app.WidgetHost | grep -E 'Status|Error' || true
shows asks 'Complete Swim'
touch_text asks 'Complete Swim'
shows questions 'Energy: 4'
# Behind it is the home screen, not the rest of the app.
"$adb" exec-out screencap -p > build/phone/questions.png
echo "PICTURE questions $(base64 -w 0 build/phone/questions.png)"
touch_text questions Cancel
shows unanswered 'Complete Swim'
touch_text unanswered 'Complete Swim'
shows questions-again 'Energy: 4'
touch_text questions-again 'Energy: 4'
touch_text questions-again Done
sleep 6
# The group of what is done is still open from before.
shows answered 'Done: Swim. Change what was noted'
touch_text answered 'Done: Swim. Change what was noted'
shows noted 'It is not done'
touch_text noted 'It is not done'
shows not-done 'Complete Swim'
start
echo "== A rest, and what it pauses in the widget"
shows walked 'More options'
touch_text walked 'More options'
shows rest-menu 'text="Rest"'
touch_text rest-menu Rest
shows rest 'Choose when you come back'
touch_text rest 'All but the essential'
shows rest-what 'Everything'
touch_text rest-what 'Everything'
shows rest-all 'Choose when you come back'
touch_text rest-all 'Choose when you come back'
# The calendar opens in the month of the first day that can be chosen, so the day after tomorrow may not be in it.
back=$("$adb" shell date +%s)
back=$(LC_ALL=C date -u -d "@$((back + 86400))" '+%B %-d, %Y')
shows rest-back "$back"
# With the day of the week, and maybe something more.
back=$({ grep -oP "text=\"\K[^\"]*$back[^\"]*" build/phone/rest-back.xml || true; } | head -1)
touch_text rest-back "$back"
touch_text rest-back OK
shows resting 'Everything paused'
"$adb" shell am start -W -n $app.test/gtd.app.WidgetHost | grep -E 'Status|Error' || true
shows paused 'Paused, closed'
if grep -q 'Complete Swim' build/phone/paused.xml; then
  status=1
  echo "What is paused begins open" >&2
fi
touch_text paused 'Paused, closed'
shows paused-open 'Complete Swim'
touch_text paused-open 'Complete Swim'
# It has something to note.
shows paused-questions 'Energy: 4'
touch_text paused-questions 'Energy: 4'
touch_text paused-questions Done
# It stays marked for a moment, and then it goes with what is done.
sleep 6
shows paused-done 'Done, '
if grep -q 'Complete Swim' build/phone/paused-done.xml; then
  status=1
  echo "What was paused is not completed" >&2
fi
start
shows rested 'Come back now'
touch_text rested 'Come back now'
"$adb" uninstall $app.test

if [ "$api" -ge 33 ]; then
  echo "== Another language only for the app, also after closing it"
  "$adb" shell cmd locale set-app-locales $app --locales es
  "$adb" shell am force-stop $app
  start
  shows spanish 'Siguientes'
  # Several times, because what the system says can come in another order.
  for _ in 1 2 3 4; do
    "$adb" shell cmd locale set-app-locales $app --locales en
    shows english 'Next'
    "$adb" shell cmd locale set-app-locales $app --locales es
    shows spanish 'Siguientes'
  done
  "$adb" shell cmd locale set-app-locales $app --locales en
  shows english 'Next'
fi

echo "== Another icon, without losing the widget"
opener() { "$adb" shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER $app | tail -1 | tr -d '\r'; }
# Whatever the home screen would open.
open_from_home() { "$adb" shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n "$(opener)" | grep -E 'Status|Error' || true; sleep 5; }
opens_with() { if [ "$(opener)" = "$app/gtd.app.$1" ]; then echo "$1: ok"; else status=1; echo "It opens with $(opener), not $1" >&2; fi; }
"$adb" install -r "$apks/androidTest/debug/app-debug-androidTest.apk"
"$adb" shell appwidget grantbind --package $app.test --user 0
"$adb" shell am start -W -n $app.test/gtd.app.WidgetHost | grep -E 'Status|Error' || true
shows icon-widget 'Today'
opens_with MainActivity
# Android takes the app away from the screen when it changes, so each time it is opened again from the start.
change_icon() {
  "$adb" shell am force-stop $app
  open_from_home
  shows icon-today 'More options'
  touch_text icon-today 'More options'
  shows icon-menu 'Settings'
  touch_text icon-menu 'Settings'
  shows icon-settings 'Look and language'
  touch_text icon-settings 'Look and language (Idioma)'
  goes_down_to icons "$1"
  touch_text icons "$1"
  shows icon-asks 'Change the icon'
  "$adb" exec-out screencap -p > "build/phone/icon-$2.png"
  touch_text icon-asks Change
  sleep 5
  opens_with "$2"
}
change_icon 'Stained glass' GlassIcon
change_icon Night NightIcon
echo "PICTURE icons $(base64 -w 0 build/phone/icon-NightIcon.png)"
"$adb" shell am start -W -n $app.test/gtd.app.WidgetHost | grep -E 'Status|Error' || true
shows icon-widget-after 'Today'
"$adb" shell am force-stop $app
open_from_home
shows icon-opened 'More options'
# It is still the chosen one after an update.
"$adb" install -r "$apk"
opens_with NightIcon
open_from_home
shows icon-updated 'More options'
change_icon Constellation MainActivity
"$adb" uninstall $app.test

echo "== What the home screen opens when a widget is placed"
"$adb" install -r "$apks/androidTest/debug/app-debug-androidTest.apk"
"$adb" shell am start -W -n $app.test/gtd.app.WidgetHost | grep -E 'Status|Error' || true
shows placed 'Today'
# The last one that was placed. What is chosen is kept, so it is seen when opening it again.
widget=$("$adb" shell dumpsys appwidget | grep -oE '\] id=[0-9]+' | grep -oE '[0-9]+' | sort -n | tail -1)
configure() { "$adb" shell am start -W -a android.appwidget.action.APPWIDGET_CONFIGURE -n $app/gtd.app.WidgetActivity --ei appWidgetId "$widget" | grep -E 'Status|Error' || true; }
configure
shows look 'Look of the widget'
goes_down_to look-shadow 'Strong'
touch_text look-shadow Strong
"$adb" exec-out screencap -p > build/phone/look.png
echo "PICTURE look $(base64 -w 0 build/phone/look.png)"
touch_text look-shadow Done
look look-closed
if grep -q 'Look of the widget' build/phone/look-closed.xml; then
  status=1
  echo "The look of the widget does not close" >&2
fi
if ! "$adb" logcat -d | grep -E 'AndroidRuntime.*(gtd|urdimbre)' | grep -q FATAL; then echo "look: ok"; else status=1; echo "It closed by itself" >&2; fi
"$adb" uninstall $app.test

# shellcheck source=tools/game-test.sh
. tools/game-test.sh

# shellcheck source=tools/copies-test.sh
. tools/copies-test.sh

echo "== What Android would take to another phone"
# Changing to root restarts what adb talks to, and the answer can get lost on the way.
for _ in 1 2 3 4 5; do
  "$adb" root > /dev/null 2>&1 || true
  sleep 2
  timeout 60 "$adb" wait-for-device
  [ "$("$adb" shell id -u || true)" != 0 ] || break
done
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

if [ "$api" -ge 31 ]; then
  echo "== A failure of a part that is not Kotlin, explained afterwards"
  start
  "$adb" shell 'kill -SEGV $(pidof '$app')'
  sleep 8
  start
  shows after 'Today'
  touch_text after 'More options'
  shows menu 'Settings'
  touch_text menu 'Settings'
  shows settings 'About'
  touch_text settings 'About'
  shows about 'Unexpected closings'
  touch_text about 'Unexpected closings'
  shows closings 'SIGSEGV'
  { grep -oP 'text="\K[^"]+' build/phone/closings.xml || true; } | head -20
fi

echo "== A PIN on opening"
"$adb" shell am force-stop $app
start
shows open 'More options'
touch_text open 'More options'
shows pin-menu 'Settings'
touch_text pin-menu 'Settings'
shows pin-settings 'Data and copies'
touch_text pin-settings 'Data and copies'
shows pin-data 'Password or PIN on opening'
touch_text pin-data 'Password or PIN on opening'
shows pin-off 'Set a password or a PIN'
touch_text pin-off 'Set a password or a PIN'
shows pin-new 'New password or PIN'
"$adb" shell input text 2468
sleep 1
"$adb" shell input keyevent KEYCODE_ENTER
shows pin-on 'Take away'
"$adb" shell am force-stop $app
start
shows locked 'I have forgotten it'
"$adb" shell input text 1357
"$adb" shell input keyevent KEYCODE_ENTER
shows not-it 'That is not it'
"$adb" shell input text 2468
"$adb" shell input keyevent KEYCODE_ENTER
shows unlocked 'More options'
# What another app shares does not get around it.
"$adb" shell am force-stop $app
start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT Secret
shows shared-locked 'I have forgotten it'
# Nor is it lost if Android makes the screen again meanwhile, as when the dark mode comes on.
"$adb" shell cmd uimode night yes
sleep 3
shows shared-again 'I have forgotten it'
"$adb" shell input text 2468
"$adb" shell input keyevent KEYCODE_ENTER
shows shared-unlocked 'Secret'
"$adb" shell cmd uimode night no
sleep 2
# With a lock on the phone, that one serves too, for whoever forgot the PIN.
"$adb" shell locksettings set-pin 1111
"$adb" shell am force-stop $app
start
"$adb" shell input text 1111
"$adb" shell input keyevent KEYCODE_ENTER
sleep 3
shows by-phone 'More options'
"$adb" shell locksettings clear --old 1111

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
shows back 'Start'
if grep -qE 'text="(Plants|Capture)"' build/phone/back.xml; then
  status=1
  echo "What had been shared is there again" >&2
fi

echo "== The app for trying things, beside the real one"
real=$app
"$adb" install -r "$apks/trial/app-trial.apk"
app=$real.debug
start
shows trial-first 'Start'
touch_text trial-first Start
start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT Nonsense
shows trial-shared 'Nonsense'
touch_text trial-shared Save
start
touch_text trial-first Next
shows trial-kept 'Inbox'
# Each kind of link opens its own.
opens() { "$adb" shell cmd package resolve-activity --brief -a android.intent.action.VIEW -d "$1://today" | tail -1; }
[ "$(opens urdimbre)" = $real/gtd.app.AppActivity ] && [ "$(opens urdimbre-debug)" = $app/gtd.app.AppActivity ] ||
  { status=1; echo "The links are mixed: $(opens urdimbre), $(opens urdimbre-debug)" >&2; }
"$adb" shell pm list packages | grep $real
"$adb" shell input keyevent KEYCODE_HOME
"$adb" shell input swipe 540 1800 540 400 300
sleep 4
"$adb" exec-out screencap -p > build/phone/both.png
echo "PICTURE both $(base64 -w 0 build/phone/both.png)"
# What the real one has is still there, and nothing of the other.
app=$real
start
shows real-still 'Next'
touch_text real-still Next
shows real-kept 'Inbox'
if grep -q Nonsense build/phone/real-kept.xml; then
  status=1
  echo "What was noted in one is in the other" >&2
fi
"$adb" uninstall $app.debug
start
shows real-alone 'Inbox'

"$adb" logcat -d > build/phone/logcat.txt
if [ $status != 0 ]; then
  echo "== Errors of the app"
  grep -E 'E AndroidRuntime|[EW] gtd|ANR in' build/phone/logcat.txt | head -80 || true
fi
"$adb" emu kill || true
exit $status
