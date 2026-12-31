#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Tests on a virtual phone that the app for trying things and the real one do not touch each other. See docs/trial.md.
# Usage: trial-test.sh <api level>. Before: ./gradlew :app:assembleRelease :app:assembleTrial
set -euo pipefail
api=$1
apks=app/build/outputs/apk
# shellcheck source=tools/phone.sh
. tools/phone.sh

echo "== The app for trying things, beside the real one"
real=$app
"$adb" install -r "$apks/release/app-release.apk"
start
shows real-first 'Start'
touch_text real-first Start
start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT Plants
shows real-shared 'Plants'
touch_text real-shared Save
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
touch_text trial-kept Inbox
shows trial-inbox 'Nonsense'
if grep -q Plants build/phone/trial-inbox.xml; then
  status=1
  echo "What was noted in the real one is in the other" >&2
fi
# Each kind of link opens its own.
opens() { "$adb" shell cmd package resolve-activity --brief -a android.intent.action.VIEW -d "$1://today" | tail -1; }
[ "$(opens urdimbre)" = $real/gtd.app.AppActivity ] && [ "$(opens urdimbre-debug)" = $app/gtd.app.AppActivity ] ||
  { status=1; echo "The links are mixed: $(opens urdimbre), $(opens urdimbre-debug)" >&2; }
"$adb" shell pm list packages | grep $real
# With its icon, as the system draws it.
"$adb" shell am start -a android.settings.APPLICATION_DETAILS_SETTINGS -d package:$app
sleep 4
"$adb" exec-out screencap -p > build/phone/icon.png
echo "PICTURE icon $(base64 -w 0 build/phone/icon.png)"
# What the real one has is still there, and nothing of the other.
app=$real
start
shows real-still 'Next'
touch_text real-still Next
shows real-kept 'Inbox'
touch_text real-kept Inbox
shows real-inbox 'Plants'
if grep -q Nonsense build/phone/real-inbox.xml; then
  status=1
  echo "What was noted in one is in the other" >&2
fi
"$adb" uninstall $app.debug
start
shows real-alone 'Plants\|Inbox'

"$adb" logcat -d > build/phone/logcat.txt
"$adb" emu kill || true
exit $status
