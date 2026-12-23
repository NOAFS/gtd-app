#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Tests the assistant and the tasks in Nextcloud with the app on a virtual phone and a Nextcloud started here.
# Usage: nextcloud-phone-test.sh <api level>
set -euo pipefail
api=$1
docker run -d --name nextcloud-test -p 127.0.0.1:8088:80 -e SQLITE_DATABASE=nc -e NEXTCLOUD_ADMIN_USER=ana \
  -e NEXTCLOUD_ADMIN_PASSWORD=ana-prueba-123 -e NEXTCLOUD_TRUSTED_DOMAINS="localhost 127.0.0.1 10.0.2.2" nextcloud:apache
./gradlew :app:assembleRelease :assistant:installDist --console=plain
source tools/start-phone.sh

status=0
timeout 900 python3 -u tools/nextcloud-app-test.py app/build/outputs/apk/release/app-release.apk || status=$?
"$adb" logcat -d > build/phone/logcat.txt
[ "$status" = 0 ] || grep -E "gtd\.app|ActivityTaskManager" build/phone/logcat.txt | tail -40 || true
grep -E "gtd-sync| E AndroidRuntime" build/phone/logcat.txt || true
"$adb" emu kill || true
exit $status
