#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Uses the app that gets installed as a person would, with a WebDAV server on this computer: it
connects the folder, deletes the app, installs it again and gets everything back. Then it does the
same as with Nextcloud, through the browser and with the app closed halfway, and moves the folder.

Usage: sync-app-test.py <apk>, with a virtual phone running that allows `adb root`."""
import http.client
import json
import ssl
import subprocess
import sys
import threading
import time
import zipfile
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

import phone
from phone import ADB, APP, OUT, fail, fill, find, open_tab, run, shell, scroll_to, start, capture, tap, tap_to_see, work

PORT = 8443
NEXTCLOUD = 8444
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


class FakeNextcloud(BaseHTTPRequestHandler):
    """What Nextcloud has and WebDAV does not: giving an account through the browser. The rest goes to the server."""
    protocol_version = "HTTP/1.1"
    is_accepted = False
    pages = 0

    def log_message(self, *_):
        pass

    def reply(self, code, body, kind="application/json"):
        data = body.encode()
        self.send_response(code)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def handle_any(self):
        body = self.rfile.read(int(self.headers.get("Content-Length") or 0))
        here = f"https://10.0.2.2:{NEXTCLOUD}"
        if self.path == "/index.php/login/v2":
            return self.reply(200, json.dumps({"poll": {"token": "t", "endpoint": f"{here}/login/v2/poll"}, "login": f"{here}/login/v2/flow/x"}))
        if self.path.startswith("/login/v2/flow"):
            FakeNextcloud.pages += 1
            return self.reply(200, "<h1>Grant access</h1>", "text/html")
        if self.path == "/login/v2/poll":
            if not FakeNextcloud.is_accepted:
                return self.reply(404, "[]")
            # As the real one, it says it only once.
            FakeNextcloud.is_accepted = False
            return self.reply(200, json.dumps({"server": here, "loginName": "ana", "appPassword": "server-pass"}))
        server = http.client.HTTPSConnection("127.0.0.1", PORT, context=ssl._create_unverified_context(), timeout=60)
        server.request(self.command, self.path, body, {k: v for k, v in self.headers.items() if k.lower() != "connection"})
        answer = server.getresponse()
        data = answer.read()
        self.send_response(answer.status)
        for name, value in answer.getheaders():
            if name.lower() not in ("transfer-encoding", "connection", "content-length", "date", "server"):
                self.send_header(name, value)
        self.send_header("Content-Length", str(len(data) if self.command != "HEAD" else 0))
        self.end_headers()
        self.wfile.write(data)

    do_GET = do_PUT = do_POST = do_DELETE = do_PROPFIND = do_MKCOL = do_MOVE = do_HEAD = do_OPTIONS = handle_any


def start_nextcloud():
    server = ThreadingHTTPServer(("127.0.0.1", NEXTCLOUD), FakeNextcloud)
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.load_cert_chain(f"{work}/server.pem", f"{work}/server.key")
    server.socket = context.wrap_socket(server.socket, server_side=True)
    threading.Thread(target=server.serve_forever, daemon=True).start()


def wait(what, check, seconds=60):
    end = time.time() + seconds
    while not check():
        if time.time() > end:
            fail(f"it did not happen: {what}")
        time.sleep(1)
    print(f"ok: {what}")


def through_the_browser():
    """As a person would: the app is closed while they are in the browser, and again before the password."""
    home = files / "remote.php/dav/files/ana"
    (home / "Data").mkdir(parents=True)
    start_nextcloud()
    run(ADB, "uninstall", APP)
    run(ADB, "install", apk)
    start()
    tap("I already have Urdimbre data")
    find("Address of your Nextcloud")
    fill([f"10.0.2.2:{NEXTCLOUD}"])
    tap("^Connect$")
    # With the certificate of the test, the browser may stop at its own warning: having opened it is enough.
    wait("the browser opens", lambda: APP not in shell("dumpsys window | grep mCurrentFocus"))
    shell("input keyevent HOME")
    time.sleep(2)
    wait("the system closes the app", lambda: not shell(f"am kill {APP}; sleep 1; pidof {APP} || true").strip())
    FakeNextcloud.is_accepted = True
    start()
    find("^Step 2 of 2", 60)
    print("ok: it goes on where it was, with the app closed meanwhile")
    tap("^Folder$")
    find("Data", 60)
    tap("^Data$")
    find("It will be in: Data / Urdimbre")
    tap("^Choose this one$")
    find("^Data / Urdimbre$", 60)
    shell(f"am force-stop {APP}")
    start()
    tap("^One more step to start synchronising$")
    find("^Data / Urdimbre$", 60)
    find(r"^[a-z]+( [a-z]+){5}$")
    scroll_to("I have written it on paper")
    tap("I have written it on paper")
    scroll_to("^Start synchronising$")
    tap("^Start synchronising$")
    find("^Up to date", 60)
    assert list((home / "Data/Urdimbre").rglob("key.age")), uploaded()
    print("ok: the data are in the folder that was chosen")

    tap("^Folder$")
    find("Up one level", 60)
    tap("Up one level")
    find("^It will be in: Urdimbre$", 60)
    time.sleep(3)
    tap("^Choose this one$")
    tap("^Take them$")
    find("Your data are in the new folder", 90)
    assert list((home / "Urdimbre").rglob("key.age")), uploaded()
    assert not (home / "Data/Urdimbre").exists(), uploaded()
    print("ok: the data go to another folder and nothing stays behind")
    capture("Lemons")
    before = uploaded()
    shell("input keyevent HOME")
    wait_for_upload(before, 120, "it goes on synchronising in the new folder")
    if "gtd.app" in shell("logcat -d -b crash"):
        fail("the app has closed by itself")


def connect(folder=None):
    find("Address of your Nextcloud")
    tap("Use another WebDAV server")
    find("Address of the WebDAV folder")
    fill([f"https://10.0.2.2:{PORT}/", "ana", "server-pass", folder])
    tap("^Connect$")


def install():
    run(ADB, "install", apk)
    start()
    tap("I already have Urdimbre data")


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
    tap("^Data and copies$")
    tap("^Synchronisation$")
    connect()
    password = find(r"^[a-z]+( [a-z]+){5}$").get("text")
    scroll_to("I have written it on paper")
    tap("I have written it on paper")
    scroll_to("^Start synchronising$")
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

    # The record for other programs, which leaves only if asked, encrypted with its own key.
    days = files / "Urdimbre-days"
    assert not days.exists()
    shell(f"am force-stop {APP}")
    start()
    open_tab("Today")
    tap("^More options$")
    tap("^Settings$")
    tap("^Data and copies$")
    scroll_to("^Record for other programs$")
    tap("^Record for other programs$")
    scroll_to("^Share encrypted$")
    tap("^Share encrypted$")
    key = find("^AGE-SECRET-KEY-PQ-1").get("text")
    tap("^I have kept it$")
    scroll_to("^Stop sharing and delete the files$")
    written = sorted(days.iterdir())
    if len(written) != 8 or not all(f.name.endswith(".json.age") and f.read_bytes().startswith(b"age-encryption.org/v1\n") for f in written):
        fail(f"the files of the days are {written}")
    if not key.removeprefix("AGE-SECRET-KEY-PQ-1").isalnum():
        fail("the key of the days is not whole")
    tap("^Stop sharing and delete the files$")
    for _ in range(30):
        if not days.exists():
            break
        time.sleep(1)
    else:
        fail("the files of the days are still there")
    print("ok: a file for each day, and none after turning it off")

    # The periodic copies can go to the server too, beside the synchronised data.
    shell("input keyevent BACK")
    find("^Record for other programs$")
    tap_to_see("^Backups$", "^How often$")
    tap("^Where$")
    tap("^Your server$")
    find("^It will be in: Urdimbre-backups$")
    tap("^Choose this one$")
    find("^Your server: Urdimbre-backups$")
    scroll_to("I have written it on paper")
    tap("I have written it on paper")
    scroll_to("^Start making copies$")
    tap("^Start making copies$")
    find("^Last copy: ", 60)
    copies = list((files / "Urdimbre-backups").iterdir())
    if len(copies) != 1 or zipfile.ZipFile(copies[0]).namelist() != ["key.age", "copy.age"] or b"Plants" in copies[0].read_bytes():
        fail(f"the copies are {copies}")
    print("ok: an encrypted copy in another folder of the server")

    run(ADB, "uninstall", APP)
    # As after taking the data to another place: the phone looks for them by itself.
    (files / "Private").mkdir()
    (files / "Urdimbre").rename(files / "Private/Urdimbre")
    install()
    connect()
    find("^Private / Urdimbre$", 60)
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
    tap("Clarify them one after another")
    words, seen = "^(Plants|Oranges|Pears)$", set()
    for _ in range(3):
        seen.add(find(words).get("text"))
        tap("Throw away")
    if len(seen) != 3:
        fail(f"only {seen} came back")
    print("ok: everything is back after installing again")
    through_the_browser()
finally:
    server.terminate()
