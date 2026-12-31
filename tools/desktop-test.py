#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Uses the packaged program for the computer, with a WebDAV server on this computer whose
certificate only the system trusts, as with a server at home.

Usage: desktop-test.py <program> <folder of the server> <address> <user> <password>"""
import os
import sys
import tempfile
import time
from pathlib import Path

from desktop import WINDOWS, Program

ENCRYPTION = "seis palabras para la prueba"
program, files, address, user, password = sys.argv[1:]
home = Path(tempfile.mkdtemp()) / "home"
files = Path(files)
one = Program(program, home)


def uploaded():
    return {f.name for f in files.rglob("*.age")}


one.start()
one.connect(address, user, password)
one.create(ENCRYPTION)
one.wait("the folder has its key", uploaded)
print("ok: the certificate of the system is trusted, and the folder is created")
key = home / "data-system.key"
if WINDOWS:
    assert key.stat().st_size > 32, "Windows does not protect the key"
    print("ok: Windows protects the key")
for secret in [*home.glob("*.*"), *home.glob("data/**/*.db*")]:
    assert password.encode() not in secret.read_bytes(), secret

before = uploaded()
one.capture("Naranjas, peras y piñas")
one.wait("the change goes up by itself", lambda: uploaded() - before, 40)
print("ok: a change goes up by itself")
one.picture("desktop.png")

before = uploaded()
one.capture("Manzanas")
one.close()
assert uploaded() - before, "The last change did not go up on closing"
print("ok: the last change goes up on closing")
for file in files.rglob("*.age"):
    content = file.read_bytes()
    assert content.startswith(b"age-encryption.org/v1\n") and b"Manzanas" not in content, file

before = uploaded()
one.start()
one.capture("Uvas")
one.close()
assert uploaded() - before, "After opening again it does not synchronise"
print("ok: after closing and opening it is still connected")

two = Program(program, home.parent / "other")
two.start()
two.connect(address, user, password)
two.join(ENCRYPTION)
two.wait("the other computer gets everything", lambda: all(w in two.captures() for w in ("Naranjas, peras y piñas", "Manzanas", "Uvas")))
print("ok: another computer joins with the password and gets everything")

usual, moved = files / "Urdimbre", files / "Datos/Urdimbre"
moved.parent.mkdir()
two.move()
two.wait("the data are in the other folder", lambda: list(moved.rglob("key.age")) and list(usual.rglob("moved.age")), 40)
two.close()
one.start()
one.capture("Kiwis")
one.wait("the first computer follows to the other folder, and the old one is deleted", lambda: not usual.exists(), 60)
one.close()
three = Program(program, home.parent / "third")
three.start()
three.connect(address, user, password)
three.picture("moved.png")
three.join(ENCRYPTION)
three.wait("a new computer finds the other folder by itself", lambda: all(w in three.captures() for w in ("Naranjas, peras y piñas", "Kiwis")))
three.close()
assert not usual.exists(), "Something wrote in the old folder"
print("ok: the folder is moved, one computer follows it and a new one finds it")

one.start()
one.set_password("4821")
one.close()
one.start()
one.unlock("4822")
one.picture("wrong.png")
before = uploaded()
one.unlock("4821")
one.capture("Fresas")
one.close()
assert uploaded() - before, "With a PIN it does not synchronise"
print("ok: with a PIN it only opens with it, and it goes on synchronising")

# Without a keyring in Linux, the first switch is not there.
LONG = "cuatro palabras bien largas"
present = "4821"
has_system = WINDOWS or not key.exists()
if has_system:
    one.start()
    one.unlock(present)
    one.turn_off(5, present, LONG)
    one.wait("the password is enough", lambda: '"version":"2"' in (home / "data.key").read_text())
    present = one.password = LONG
    one.close()
    assert not key.exists(), "The system still keeps its key"
    print("ok: with a long password, the system keeps nothing")
one.start()
one.unlock(present)
old_key = (home / "data.key").read_bytes()
one.turn_off(6 if has_system else 5, present)
one.wait("there is no recovery key", lambda: b'"paper"' in (home / "data.key").read_bytes() and not (home / "renewing").exists(), 30)
time.sleep(4)
one.picture("renewed.png")
one.key("Tab", "Return")
before = uploaded()
one.capture("Moras")
assert "Manzanas" in one.captures(), "Something is missing"
one.close()
assert uploaded() - before, "With the new key it does not synchronise"
one.start()
one.unlock(present)
one.capture("Higos")
one.close()
new_key = (home / "data.key").read_bytes()
(home / "data.key").write_bytes(old_key)
assert not one.captures(), "The old key still opens the data"
(home / "data.key").write_bytes(new_key)
assert "Higos" in one.captures()
print("ok: without a recovery key, the old one opens nothing, and it goes on synchronising")

for place in (home, home.parent / "other", home.parent / "third"):
    for file in place.rglob("*"):
        if file.is_file() and file.name != "lock":
            content = file.read_bytes()
            assert not any(word.encode() in content for word in ("Manzanas", "Kiwis", "Fresas", "Moras", password)), file
print("ok: nothing on the disk of the computer can be read")
