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
key = home / "sync.key"
if WINDOWS:
    assert key.stat().st_size > 32, "Windows does not protect the key"
    print("ok: Windows protects the key")
for secret in home.glob("sync.*"):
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
two.close()
