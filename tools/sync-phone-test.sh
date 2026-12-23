#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Tests synchronisation on a virtual phone, with a WebDAV server on this computer.
# Usage: sync-phone-test.sh <api level>
set -euo pipefail
api=$1
image="system-images;android-$api;default;x86_64"
sdk="$ANDROID_HOME/cmdline-tools/latest/bin"
adb="$ANDROID_HOME/platform-tools/adb"
mkdir -p build/phone

pip install --quiet wsgidav cheroot
files=$(mktemp -d)
wsgidav --host 127.0.0.1 --port 8089 --root "$files" --auth anonymous > build/phone/webdav.log 2>&1 &

sudo chmod 666 /dev/kvm
yes | "$sdk/sdkmanager" --licenses > /dev/null || true
"$sdk/sdkmanager" emulator platform-tools "$image" > /dev/null
echo no | "$sdk/avdmanager" create avd --force --name phone --package "$image" --device pixel_6
./gradlew :sync-android:assembleDebugAndroidTest --console=plain

"$ANDROID_HOME/emulator/emulator" -avd phone -no-window -no-audio -no-boot-anim -no-snapshot \
  -gpu swiftshader_indirect > build/phone/emulator.log 2>&1 &
"$adb" wait-for-device
timeout 300 "$adb" shell 'while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 2; done'

status=0
# The phone sees this computer as 10.0.2.2.
./gradlew :sync-android:connectedDebugAndroidTest --console=plain \
  -Pandroid.testInstrumentationRunnerArguments.webdav=http://10.0.2.2:8089/ || status=$?
"$adb" logcat -d > build/phone/logcat.txt
grep gtd-sync build/phone/logcat.txt || true
"$adb" emu kill || true
exit $status
