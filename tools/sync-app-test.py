#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Uses the app that gets installed as a person would, with a WebDAV server on this computer: it
connects the folder, deletes the app, installs it again and gets everything back.

Usage: sync-app-test.py <apk>, with a virtual phone running that allows `adb root`."""
import subprocess
import sys
import time

import phone
from phone import ADB, APP, OUT, fail, fill, find, open_tab, run, shell, scroll_to, start, capture, tap, work

PORT = 8443
apk = sys.argv[1]
files = work / "files"
files.mkdir()


# The server

def start_server():
    (work / "wsgidav.yaml").write_text(f"""
host: 127.0.0.1
port: {PORT}
ssl_certificate: {work}/server.pem
ssl_private_key: {work}/server.key
provider_mapping:
  /: {files}
http_authenticator:
  domain_controller: null
  accept_basic: true
  accept_digest: false
simple_dc:
  user_mapping:
    "*":
      ana: {{password: server-pass}}
""")
    log = open(OUT / "webdav-https.log", "a")
    return subprocess.Popen(["wsgidav", "--config", str(work / "wsgidav.yaml")], stdout=log, stderr=log)


def uploaded():
    return {str(f.relative_to(files)) for f in files.rglob("*.age")}


def wait_for_upload(before, seconds, why):
    end = time.time() + seconds
    while time.time() < end:
        if uploaded() - before:
            print(f"ok: {why}")
            return
        time.sleep(2)
    fail(f"nothing was uploaded: {why}")


def connect():
    find("Address of your Nextcloud")
    tap("Use another WebDAV server")
    find("Address of the WebDAV folder")
    fill([f"https://10.0.2.2:{PORT}/", "ana", "server-pass", None])
    tap("^Connect$")


def install():
    run(ADB, "install", apk)
    start()
    tap("I already use the app on another phone")


phone.more_about_a_failure = lambda: f"\nIn the folder: {sorted(uploaded())}"
phone.prepare()
phone.make_certificates()
server = start_server()
try:
    install()
    connect()
    find("does not trust the server's certificate")
    print("ok: an unknown certificate is refused")
    assert not uploaded()

    phone.trust_the_server()
    shell(f"am force-stop {APP}")
    capture("Plants")
    start("-a android.intent.action.MAIN")
    open_tab("Today")
    tap("^More options$")
    tap("^Settings$")
    scroll_to("Synchronisation and copies")
    tap("Synchronisation and copies")
    connect()
    password = find(r"^[a-z]+( [a-z]+){5}$").get("text")
    tap("I have written it on paper")
    tap("^Start synchronising$")
    find("^Up to date", 60)
    print("ok: the folder was created")

    before = uploaded()
    capture("Oranges")
    shell("input keyevent HOME")
    wait_for_upload(before, 120, "a change goes up on its own, with the app closed")

    server.terminate()
    server.wait()
    before = uploaded()
    capture("Pears")
    shell("input keyevent HOME")
    time.sleep(40)
    server = start_server()
    wait_for_upload(before, 300, "without a server it waits and tries again on its own")

    for file in files.rglob("*"):
        if file.is_file():
            content = file.read_bytes()
            assert content.startswith(b"age-encryption.org/v1\n") and b"Plants" not in content, file
    print("ok: only encrypted files are on the server")

    run(ADB, "uninstall", APP)
    install()
    connect()
    find("The folder already has data")
    fill(["this is not the one"])
    tap("^Join this phone$")
    find("That password does not open the data", 60)
    fill([password])
    tap("^Join this phone$")
    find("^Up to date", 60)
    shell(f"am force-stop {APP}")
    start()
    open_tab("Next")
    tap("Inbox")
    words, seen = "^(Plants|Oranges|Pears)$", set()
    for _ in range(3):
        seen.add(find(words).get("text"))
        tap("Throw away")
    if len(seen) != 3:
        fail(f"only {seen} came back")
    print("ok: everything is back after installing again")
finally:
    server.terminate()
