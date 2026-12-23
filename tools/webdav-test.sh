#!/usr/bin/env bash
# Tests synchronisation against real servers, started here just for this: Nextcloud and WsgiDAV.
# Needs Docker and `pip install wsgidav cheroot`. It never uses anybody's server.
set -euo pipefail
cd "$(dirname "$0")/.."

files=$(mktemp -d)
wsgidav --host 127.0.0.1 --port 8089 --root "$files" --auth anonymous >/dev/null 2>&1 &
wsgidav=$!
nextcloud=$(docker run -d -p 127.0.0.1:8088:80 -e SQLITE_DATABASE=nc -e NEXTCLOUD_ADMIN_USER=ana \
    -e NEXTCLOUD_ADMIN_PASSWORD=ana-prueba-123 -e NEXTCLOUD_TRUSTED_DOMAINS=localhost "nextcloud:${NEXTCLOUD:-apache}")
trap 'kill $wsgidav; docker rm -f "$nextcloud" >/dev/null; rm -rf "$files"' EXIT

test_against() {
    ./gradlew :sync:jvmTest --console=plain --tests '*RealServerTest*' "-Pwebdav=$1"
}

test_against http://localhost:8089/,anonymous,none
for _ in $(seq 60); do
    curl -s localhost:8088/status.php | grep -q '"installed":true' && break
    sleep 2
done
test_against http://localhost:8088/remote.php/dav/files/ana/,ana,ana-prueba-123
