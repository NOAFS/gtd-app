#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""The app on a virtual phone and the program on the computer share their data, both as they get installed.

Usage: desktop-phone-test.py <apk> <program>, with a virtual phone running that allows `adb root`."""
import subprocess
import sys
import time

import phone
from desktop import Program
from phone import ADB, OUT, capture, fail, fill, find, open_tab, run, shell, start, tap, work

PORT = 8443
apk, program = sys.argv[1:]
files = work / "files"
files.mkdir()


def uploaded():
    return {f.name for f in files.rglob("*.age")}


phone.prepare()
phone.make_certificates()
phone.trust_the_server()
subprocess.run(["sudo", "cp", f"{work}/ca.pem", "/usr/local/share/ca-certificates/gtd-test.crt"], check=True)
subprocess.run(["sudo", "update-ca-certificates"], check=True, capture_output=True)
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
log = open(OUT / "webdav.log", "a")
server = subprocess.Popen(["wsgidav", "--config", str(work / "wsgidav.yaml")], stdout=log, stderr=log)
try:
    run(ADB, "install", apk)
    start()
    tap("I already use the app on another phone")
    find("Address of your Nextcloud")
    tap("Use another WebDAV server")
    find("Address of the WebDAV folder")
    fill([f"https://10.0.2.2:{PORT}/", "ana", "server-pass", None])
    tap("^Connect$")
    password = find(r"^[a-z]+( [a-z]+){5}$").get("text")
    tap("I have written it on paper")
    tap("^Start synchronising$")
    find("^Up to date", 60)
    before = uploaded()
    capture("Plants")
    shell("input keyevent HOME")
    end = time.time() + 120
    while uploaded() == before:
        if time.time() > end:
            fail("the phone did not upload")
        time.sleep(2)
    print("ok: the phone creates the folder and uploads", flush=True)

    computer = Program(program, work / "computer")
    computer.start()
    computer.connect(f"https://127.0.0.1:{PORT}/", "ana", "server-pass")
    computer.join(password)
    computer.wait("what the phone captured arrives", lambda: "Plants" in computer.captures())
    print("ok: the computer has what the phone captured", flush=True)
    computer.capture("Oranges")
    computer.close()

    start()
    open_tab("Next")
    tap("Inbox")
    words, seen = "^(Plants|Oranges)$", set()
    # The phone looks at the folder when it opens. The second one may arrive with this screen open.
    seen.add(find(words).get("text"))
    tap("Throw away")
    seen.add(find(words, 90).get("text"))
    if len(seen) != 2:
        fail(f"only {seen} on the phone")
    print("ok: the phone has what the computer captured", flush=True)
finally:
    server.terminate()
