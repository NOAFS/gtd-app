#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Tests synchronisation on a virtual phone, its parts and the whole app, with a WebDAV server on this computer.
# Usage: sync-phone-test.sh <api level>
set -euo pipefail
api=$1
mkdir -p build/phone

pip install --quiet wsgidav cheroot
files=$(mktemp -d)
wsgidav --host 127.0.0.1 --port 8089 --root "$files" --auth anonymous > build/phone/webdav.log 2>&1 &

./gradlew :sync-android:assembleDebugAndroidTest :app:assembleRelease --console=plain
source tools/start-phone.sh

status=0
# The phone sees this computer as 10.0.2.2.
./gradlew :sync-android:connectedDebugAndroidTest --console=plain \
  -Pandroid.testInstrumentationRunnerArguments.webdav=http://10.0.2.2:8089/ || status=$?
timeout 1500 python3 -u tools/sync-app-test.py app/build/outputs/apk/release/app-release.apk || status=$?
"$adb" logcat -d > build/phone/logcat.txt
grep -E "gtd-sync| E AndroidRuntime" build/phone/logcat.txt || true
"$adb" emu kill || true
exit $status
