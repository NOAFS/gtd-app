#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""The whole way around: the assistant on this computer suggests an action, it is accepted on the
phone, it appears in Nextcloud, it is ticked there and the assistant sees that it is done.

Usage: nextcloud-app-test.py <apk>, with a virtual phone running that allows `adb root` and a
Nextcloud on port 8088 with the user ana."""
import base64
import json
import os
import pty
import re
import socket
import ssl
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.request
from pathlib import Path

import phone
from phone import APP, fail, fill, find, open_tab, run, scroll_to, shell, start, tap, tap_to_see, wake, work

PORT = 8443
NEXTCLOUD = 8088
PASSWORD = "ana-prueba-123"
FILES = "/remote.php/dav/files/ana/"
LIST = "/remote.php/dav/calendars/ana/urdimbre-tasks/"
PROGRAM = Path(__file__).parent.parent / "assistant/build/install/urdimbre-assistant/bin/urdimbre-assistant"


# The server

def copy(source, target):
    try:
        while data := source.recv(65536):
            target.sendall(data)
    except OSError:
        pass
    finally:
        for s in (source, target):
            try:
                s.shutdown(socket.SHUT_RDWR)
            except OSError:
                pass


def start_https():
    """The app only accepts https, and that Nextcloud does not have it."""
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.load_cert_chain(f"{work}/server.pem", f"{work}/server.key")
    listener = socket.create_server(("127.0.0.1", PORT))

    def serve(client):
        try:
            secure = context.wrap_socket(client, server_side=True)
        except OSError:
            return
        server = socket.create_connection(("127.0.0.1", NEXTCLOUD))
        threading.Thread(target=copy, args=(server, secure), daemon=True).start()
        copy(secure, server)

    def accept():
        while True:
            threading.Thread(target=serve, args=(listener.accept()[0],), daemon=True).start()

    threading.Thread(target=accept, daemon=True).start()


def nextcloud(method, path, body=None, headers=None):
    login = base64.b64encode(f"ana:{PASSWORD}".encode()).decode()
    request = urllib.request.Request(f"http://127.0.0.1:{NEXTCLOUD}{path}", body and body.encode(), method=method,
                                     headers={"Authorization": f"Basic {login}", **(headers or {})})
    with urllib.request.urlopen(request, timeout=60) as answer:
        return answer.read().decode()


def tasks():
    """The tasks in the list, by their address. None if there is no list."""
    try:
        found = nextcloud("PROPFIND", LIST, headers={"Depth": "1"})
    except urllib.error.HTTPError as e:
        if e.code == 404:
            return None
        raise
    return {path: nextcloud("GET", path) for path in re.findall(r"<d:href>([^<]+\.ics)</d:href>", found)}


def wait(what, check, seconds=120):
    end = time.time() + seconds
    while time.time() < end:
        if result := check():
            print(f"ok: {what}")
            return result
        time.sleep(3)
    fail(f"it did not happen: {what}")


# The assistant

def environment():
    store = work / "trusted.p12"
    if not store.exists():
        run("keytool", "-importcert", "-noprompt", "-file", f"{work}/ca.pem", "-keystore", str(store), "-storetype", "PKCS12", "-storepass", "changeit")
    return {**os.environ, "URDIMBRE_ASSISTANT_HOME": f"{work}/assistant",
            "JAVA_OPTS": f"-Djavax.net.ssl.trustStore={store} -Djavax.net.ssl.trustStorePassword=changeit"}


def connect_assistant(encryption):
    """It asks for the passwords in a terminal, so it is given one. Returns what it says."""
    ours, its = pty.openpty()
    process = subprocess.Popen([PROGRAM, "connect", "--webdav", f"https://127.0.0.1:{PORT}{FILES}", "ana"],
                               stdin=its, stdout=its, stderr=its, env=environment(), start_new_session=True)
    os.close(its)
    said = ""
    answers = [("Password of the server: ", PASSWORD), ("Encryption password, the one of the app: ", encryption)]
    while True:
        try:
            piece = os.read(ours, 4096).decode(errors="replace")
        except OSError:
            break
        if not piece:
            break
        said += piece
        if answers and said.endswith(answers[0][0]):
            os.write(ours, (answers.pop(0)[1] + "\n").encode())
    process.wait(60)
    return said


class Assistant:
    """Its local API."""
    def __init__(self):
        self.process = subprocess.Popen([PROGRAM, "api", "8765"], stdout=subprocess.PIPE, text=True, env=environment())
        self.process.stdout.readline()
        self.token = self.process.stdout.readline().strip().removeprefix("Authorization: Bearer ")

    def __call__(self, tool, **arguments):
        request = urllib.request.Request(f"http://127.0.0.1:8765/v1/{tool}", json.dumps(arguments).encode(), headers={
            "Authorization": f"Bearer {self.token}", "X-Client-Name": "Test helper"})
        with urllib.request.urlopen(request, timeout=120) as answer:
            result = json.load(answer)
        assert "warning" not in result, result
        return result


def open_app():
    """From the beginning. Opening it synchronises."""
    shell(f"am force-stop {APP}")
    wake()
    start("-a android.intent.action.MAIN")


def open_tasks_screen():
    open_tab("Today")
    tap_to_see("^More options$", "^Settings$")
    tap("^Settings$")
    tap("^Data and copies$")
    tap_to_see("Tasks in Nextcloud", "This list is not encrypted")


def main(apk):
    wait("Nextcloud is ready", lambda: '"installed":true' in nextcloud("GET", "/status.php"), 180)
    phone.prepare()
    phone.make_certificates()
    phone.trust_the_server()
    start_https()

    run(phone.ADB, "install", apk)
    start()
    # Android still settles after starting, opens the app again and can lose the first tap.
    tap_to_see("I already have Urdimbre data", "Address of your Nextcloud")
    tap_to_see("Use another WebDAV server", "Address of the WebDAV folder")
    fill([f"https://10.0.2.2:{PORT}{FILES}", "ana", PASSWORD, None])
    tap("^Connect$")
    encryption = find(r"^[a-z]+( [a-z]+){5}$", 60).get("text")
    scroll_to("I have written it on paper")
    tap("I have written it on paper")
    scroll_to("^Start synchronising$")
    tap("^Start synchronising$")
    find("^Up to date", 60)

    said = connect_assistant(encryption)
    if "Connected." not in said:
        fail(f"the assistant did not connect: {said}")
    assistant = Assistant()
    try:
        assert assistant("list_actions", status="all")["actions"] == []
        assistant("propose_action", name="Water the plants", reason="They are dry", minutes=5)
        assert assistant("list_actions", status="all")["actions"] == [], "It has to wait for the person"
        open_app()
        open_tab("Next")
        # It arrives when the app, just opened, has synchronised.
        find("^Inbox", 90)
        tap("^Inbox")
        find("Suggested by “Test helper”", 60)
        find("New action: Water the plants")
        tap("^Accept$")
        print("ok: a suggestion of the assistant is accepted on the phone")
        assert tasks() is None, "Nothing leaves without encryption until it is turned on"

        open_app()
        open_tasks_screen()
        # They go unless the person says otherwise.
        scroll_to("^The notes$")
        tap("^The notes$")
        scroll_to("^Share without encryption$")
        tap("^Share without encryption$")
        find("Stop sharing and delete the list", 60)
        path, text = wait("the action is in Nextcloud", tasks).popitem()
        assert "SUMMARY:Water the plants" in text and "dry" not in text, text

        nextcloud("PUT", path, text.replace("STATUS:NEEDS-ACTION", "STATUS:COMPLETED"), {"Content-Type": "text/calendar"})
        open_app()

        def is_done():
            time.sleep(10)
            open_app()
            # The assistant asks the server again when a minute has passed.
            return any(d["name"] == "Water the plants" for d in assistant("get_history")["done"])
        wait("ticking it in Nextcloud ticks it on the phone, and the assistant sees it", is_done, 240)

        open_tasks_screen()
        scroll_to("Stop sharing and delete the list")
        tap("Stop sharing and delete the list")
        find("Share without encryption", 60)
        assert tasks() is None, "The list is still there"
        print("ok: turning it off removes the list")
    finally:
        assistant.process.terminate()


if __name__ == "__main__":
    main(sys.argv[1])
