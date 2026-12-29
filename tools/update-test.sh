#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Uses an old version on a virtual phone, installs the new one on top and checks that nothing is lost.
# Usage: update-test.sh <api level> <old.apk> <new.apk>
set -euo pipefail
api=$1
# shellcheck source=tools/phone.sh
. tools/phone.sh

# Android only updates an app signed with the same key, and each machine that builds has its own.
signer=$(find "$ANDROID_HOME/build-tools" -name apksigner | sort -V | tail -1)
keytool -genkeypair -keystore build/phone/key -storepass android -alias key -keyalg RSA -dname CN=test 2> /dev/null
"$signer" -J-enable-native-access=ALL-UNNAMED sign --ks build/phone/key --ks-pass pass:android --out build/phone/old.apk "$2"
"$signer" -J-enable-native-access=ALL-UNNAMED sign --ks build/phone/key --ks-pass pass:android --out build/phone/new.apk "$3"

version() { "$adb" shell dumpsys package $app | grep -m1 versionName | tr -d ' \r'; }
# Everything written on a screen of the app.
texts() { grep -oP "text=\"\K[^\"]+(?=\"[^>]*package=\"$app\")" "build/phone/$1.xml" | sort -u; }
# They were a tab until 0.3.31, and from then on they are in the menu.
areas() {
  look areas
  grep -q 'text="Areas"' build/phone/areas.xml || { touch_text areas 'More options'; shows areas 'Areas'; }
  touch_text areas Areas
  sleep 2
}
note() {
  start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "$1"
  shows "noted-$1" "$1"
  touch_text "noted-$1" Save
}

echo "== The old one"
"$adb" install build/phone/old.apk
version
start
shows opened Start
touch_text opened Start
for text in Walk Plants Seeds Tulips; do note $text; done
start
touch_text next Next
shows next Inbox
touch_text next Inbox
shows inbox "Clarify them one after another"
touch_text inbox "Clarify them one after another"
for text in Walk Plants Seeds; do
  shows "inbox-$text" "$text"
  touch_text "inbox-$text" "One action"
done
shows left Tulips
# To the list of what is in the inbox, and from there to Next.
for _ in 1 2; do
  "$adb" shell input keyevent KEYCODE_BACK
  sleep 2
done
shows walk Walk
touch_text walk Walk
sleep 5
look next-before
areas
look areas-before

echo "== The new one on top"
"$adb" logcat -c
"$adb" install -r build/phone/new.apk
version
start
shows today-after Today
touch_text today-after Next
sleep 2
look next-after
areas
look areas-after
# What this version shows and the last one did not. To be changed with each version.
added=''
tabs='Today|Calendar|Next|Areas|Review'
for screen in next areas; do
  # The notice that offers to undo goes away by itself.
  if diff <(texts $screen-before | grep -vE 'Undo|, done' | grep -vxE "$tabs") <(texts $screen-after | grep -vxE "$added|$tabs"); then
    echo "$screen: the same ($(texts $screen-after | wc -l) texts)"
  else
    status=1
    echo "$screen: it has changed" >&2
  fi
done
texts next-after | grep -qx Plants || { status=1; echo "The action is lost" >&2; }
if texts next-after | grep -qx Walk; then status=1; echo "What was done is to be done again" >&2; fi
# The areas are a screen of their own, without the tabs.
"$adb" shell input keyevent KEYCODE_BACK
sleep 2
start
touch_text next Next
touch_text next Inbox
shows inbox-after Tulips

echo "== Moving at once what the old one left without a place"
"$adb" shell input keyevent KEYCODE_BACK
sleep 2
areas
touch_text loose "No place"
touch_text loose "Move several at once"
touch_text loose "All (2)"
touch_text loose "Move 2"
touch_text loose Health
sleep 2
"$adb" shell input keyevent KEYCODE_BACK
sleep 2
touch_text health Health
for text in Plants Seeds; do shows health "$text"; done

"$adb" logcat -d > build/phone/logcat.txt
if grep -E 'E AndroidRuntime|E gtd' build/phone/logcat.txt; then status=1; fi
"$adb" emu kill || true
exit $status
