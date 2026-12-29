# SPDX-License-Identifier: GPL-3.0-or-later
"""What the tests that use the app on a virtual phone share: its screen and a server it can trust."""
import os
import re
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ET
from pathlib import Path

APP = "io.github.noafs.urdimbre"
ADB = os.path.join(os.environ["ANDROID_HOME"], "platform-tools", "adb")
OUT = Path("build/phone")
NOWHERE = "[0,0][0,0]"
work = Path(tempfile.mkdtemp())


def run(*command):
    return subprocess.run(command, check=True, capture_output=True, text=True, timeout=180).stdout


def shell(command):
    return run(ADB, "shell", command)


def prepare():
    # It restarts what adb talks to, and the answer can get lost on the way.
    for _ in range(5):
        subprocess.run([ADB, "root"], capture_output=True, timeout=60)
        time.sleep(3)
        run(ADB, "wait-for-device")
        if subprocess.run([ADB, "shell", "id", "-u"], capture_output=True, text=True, timeout=60).stdout.strip() == "0":
            break
    run(ADB, "wait-for-device")
    # A slow phone says that some app of the system does not respond, on top of ours.
    shell("settings put global hide_error_dialogs 1")
    wake()
    subprocess.run([ADB, "uninstall", APP], capture_output=True)


def wake():
    """With the screen off, what is behind can still be read, but no tap reaches it."""
    shell("svc power stayon true; settings put system screen_off_timeout 1800000; input keyevent WAKEUP; wm dismiss-keyguard")


# The server

def make_certificates():
    run("openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", "30", "-subj", "/CN=Test CA",
        "-keyout", f"{work}/ca.key", "-out", f"{work}/ca.pem")
    run("openssl", "req", "-newkey", "rsa:2048", "-nodes", "-subj", "/CN=10.0.2.2",
        "-keyout", f"{work}/server.key", "-out", f"{work}/server.csr")
    (work / "san").write_text("subjectAltName=IP:10.0.2.2,IP:127.0.0.1\n")
    run("openssl", "x509", "-req", "-in", f"{work}/server.csr", "-CA", f"{work}/ca.pem", "-CAkey", f"{work}/ca.key",
        "-CAcreateserial", "-days", "30", "-extfile", f"{work}/san", "-out", f"{work}/server.pem")


def trust_the_server():
    """What installing the certificate in the settings of the phone does."""
    name = run("openssl", "x509", "-subject_hash_old", "-noout", "-in", f"{work}/ca.pem").strip() + ".0"
    folder = "/data/misc/user/0/cacerts-added"
    run(ADB, "push", f"{work}/ca.pem", f"/data/local/tmp/{name}")
    shell(f"mkdir -p {folder} && cp /data/local/tmp/{name} {folder}/ && chown -R system:system {folder} "
          f"&& chmod 755 {folder} && chmod 644 {folder}/{name} && restorecon -R {folder}")


# The screen

def more_about_a_failure():
    """Each test can put another one in its place."""
    return ""


def fail(why):
    look()
    (OUT / "failed.png").write_bytes(subprocess.run([ADB, "exec-out", "screencap", "-p"], capture_output=True).stdout)
    seen = [n.get("text") for n in look() if n.get("text")]
    print(shell("dumpsys power | grep -E 'mWakefulness=|mStayOn='; dumpsys window | grep -E 'mCurrentFocus|mFocusedApp|isKeyguardShowing'; "
                "dumpsys input | grep -A12 'RecentQueue' || true"))
    sys.exit(f"FAILED: {why}\nOn screen: {seen}{more_about_a_failure()}")


def look():
    """What is on screen. It cannot be read while something moves, so that counts as nothing."""
    shell("uiautomator dump /sdcard/ui.xml > /dev/null 2>&1 || rm -f /sdcard/ui.xml")
    text = shell("cat /sdcard/ui.xml 2> /dev/null || true")
    try:
        nodes = list(ET.fromstring(text).iter("node"))
    except ET.ParseError:
        return []
    # Android 13 leaves the lowest strip of the screen out. A text there has no place of its own, but
    # whatever contains it does.
    for node in nodes:
        place = node.get("bounds") if node.get("bounds") != NOWHERE else node.get("container", NOWHERE)
        node.set("place", place)
        for child in node:
            child.set("container", place)
    return nodes


def bounds(node, name="bounds"):
    return list(map(int, re.findall(r"\d+", node.get(name))))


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
    left, top, right, bottom = bounds(node, "place")
    shell(f"input tap {(left + right) // 2} {(top + bottom) // 2}")
    time.sleep(1)


def tap(pattern):
    tap_node(find(pattern))


def tap_to_see(pattern, result):
    """A slow phone can lose a tap just after opening something."""
    for _ in range(3):
        tap(pattern)
        for _ in range(5):
            if any(re.search(result, n.get("text") or "") for n in look()):
                return
            time.sleep(1)
    fail(f"\"{pattern}\" does not lead to \"{result}\"")


def open_tab(name):
    """The bar is below everything else, and the screen that opens has the same name as title."""
    find(f"^{name}$")
    for _ in range(4):
        found = [n for n in look() if n.get("text") == name]
        if len(found) > 1:
            return
        if found:
            tap_node(found[-1])
        time.sleep(2)
    fail(f"the tab {name} does not open")


def scroll_to(pattern):
    """For what may be further down in a long screen. Not at its very end, where the buttons of the system are."""
    for _ in range(12):
        nodes = look()
        height = bounds(nodes[1])[3] if len(nodes) > 1 else 0
        if any(re.search(pattern, n.get("text") or "") and 0 < bounds(n)[3] < height * 0.88 for n in nodes):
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
    # Since Android 13 the entry of the icon does not take what another app sends, so that goes without its name.
    to = f"-p {APP}" if "SEND" in arguments else f"-n {APP}/gtd.app.MainActivity"
    shell(f"am start -W {to} {arguments}")
    time.sleep(2)


def capture(text):
    start(f"-a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT {text}")
    find(text)
    tap("^Save$")
