#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Uses the app that gets installed as a person would, with a WebDAV server on this computer: it
connects the folder, deletes the app, installs it again and gets everything back.

Usage: sync-app-test.py <apk>, with a virtual phone running that allows `adb root`."""
import os
import re
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ET
from pathlib import Path

APP = "gtd.app.prototipo"
ADB = os.path.join(os.environ["ANDROID_HOME"], "platform-tools", "adb")
OUT = Path("build/phone")
PORT = 8443
apk = sys.argv[1]
work = Path(tempfile.mkdtemp())
files = work / "files"
files.mkdir()


def run(*command):
    return subprocess.run(command, check=True, capture_output=True, text=True, timeout=180).stdout


def shell(command):
    return run(ADB, "shell", command)


# The server

def make_certificates():
    run("openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", "30", "-subj", "/CN=Test CA",
        "-keyout", f"{work}/ca.key", "-out", f"{work}/ca.pem")
    run("openssl", "req", "-newkey", "rsa:2048", "-nodes", "-subj", "/CN=10.0.2.2",
        "-keyout", f"{work}/server.key", "-out", f"{work}/server.csr")
    (work / "san").write_text("subjectAltName=IP:10.0.2.2\n")
    run("openssl", "x509", "-req", "-in", f"{work}/server.csr", "-CA", f"{work}/ca.pem", "-CAkey", f"{work}/ca.key",
        "-CAcreateserial", "-days", "30", "-extfile", f"{work}/san", "-out", f"{work}/server.pem")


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


def trust_the_server():
    """What installing the certificate in the settings of the phone does."""
    name = run("openssl", "x509", "-subject_hash_old", "-noout", "-in", f"{work}/ca.pem").strip() + ".0"
    folder = "/data/misc/user/0/cacerts-added"
    run(ADB, "push", f"{work}/ca.pem", f"/data/local/tmp/{name}")
    shell(f"mkdir -p {folder} && cp /data/local/tmp/{name} {folder}/ && chown -R system:system {folder} "
          f"&& chmod 755 {folder} && chmod 644 {folder}/{name} && restorecon -R {folder}")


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


# The screen

def fail(why):
    look()
    (OUT / "failed.png").write_bytes(subprocess.run([ADB, "exec-out", "screencap", "-p"], capture_output=True).stdout)
    seen = [n.get("text") for n in look() if n.get("text")]
    sys.exit(f"FAILED: {why}\nOn screen: {seen}\nIn the folder: {sorted(uploaded())}")


def look():
    """What is on screen. It cannot be read while something moves, so that counts as nothing."""
    shell("uiautomator dump /sdcard/ui.xml > /dev/null 2>&1 || rm -f /sdcard/ui.xml")
    text = shell("cat /sdcard/ui.xml 2> /dev/null || true")
    try:
        return list(ET.fromstring(text).iter("node"))
    except ET.ParseError:
        return []


def find(pattern, seconds=40):
    end = time.time() + seconds
    while True:
        nodes = look()
        # A virtual phone without a graphics card is slow, and its system complains about itself.
        for node in nodes:
            if node.get("text") == "Wait" and any("isn't responding" in (n.get("text") or "") for n in nodes):
                tap_node(node)
        for node in nodes:
            if re.search(pattern, node.get("text") or "") or re.search(pattern, node.get("content-desc") or ""):
                return node
        if time.time() > end:
            fail(f"\"{pattern}\" is not on screen")
        time.sleep(1)


def tap_node(node):
    left, top, right, bottom = map(int, re.findall(r"\d+", node.get("bounds")))
    shell(f"input tap {(left + right) // 2} {(top + bottom) // 2}")
    time.sleep(1)


def tap(pattern):
    tap_node(find(pattern))


def scroll_to(pattern):
    """For what may be further down in a long screen."""
    for _ in range(8):
        if any(re.search(pattern, n.get("text") or "") for n in look()):
            return
        shell("input swipe 500 1500 500 700 400")
        time.sleep(1)


def hide_keyboard():
    if "mInputShown=true" in shell("dumpsys input_method"):
        shell("input keyevent BACK")
        time.sleep(1)


def fill(values):
    """Writes in the fields on screen, from top to bottom. None leaves one as it is."""
    for i, value in enumerate(values):
        if value is None:
            continue
        fields = [n for n in look() if n.get("class") == "android.widget.EditText"]
        if len(fields) < len(values):
            fail(f"there are {len(fields)} fields instead of {len(values)}")
        tap_node(fields[i])
        shell("input keyevent MOVE_END")
        length = len(fields[i].get("text") or "")
        if length:
            shell("input keyevent " + " ".join(["DEL"] * length))
        shell("input text '" + value.replace(" ", "%s") + "'")
        hide_keyboard()


def start(arguments=""):
    shell(f"am start -W -n {APP}/gtd.app.MainActivity {arguments}")
    time.sleep(2)


def capture(text):
    start(f"-a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT {text}")
    find(text)
    tap("^Save$")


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


run(ADB, "root")
time.sleep(3)
run(ADB, "wait-for-device")
# A slow phone says that some app of the system does not respond, on top of ours.
shell("settings put global hide_error_dialogs 1")
make_certificates()
server = start_server()
subprocess.run([ADB, "uninstall", APP], capture_output=True)
try:
    install()
    connect()
    find("does not trust the server's certificate")
    print("ok: an unknown certificate is refused")
    assert not uploaded()

    trust_the_server()
    shell(f"am force-stop {APP}")
    capture("Plants")
    start("-a android.intent.action.MAIN")
    tap("^Today$")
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
    tap("^Next$")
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
