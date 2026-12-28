#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""The data that a released program left, opened with this one, which goes on where the other was.

Usage: desktop-upgrade-test.py <released program> <program> <folder of the server> <address> <user> <password>"""
import sys
import tempfile
from pathlib import Path

from desktop import Program

ENCRYPTION = "seis palabras para la prueba"
released, program, files, address, user, password = sys.argv[1:]
files = Path(files)


def uploaded():
    return {f.name for f in files.rglob("*.age")}


old = Program(released, Path(tempfile.mkdtemp()) / "home")
old.home.mkdir()
# It would tell that there is a later version, with buttons that move the places that the keys of the test go to.
(old.home / "updates").write_text("off")
old.start()
old.connect(address, user, password)
old.create(ENCRYPTION)
old.capture("Naranjas de antes")
old.close()
assert uploaded()
print("ok: the released program leaves its data, connected with the server")

new = Program(program, old.home)
new.start()
assert "Naranjas de antes" in new.captures(), "Something is missing"
before = uploaded()
new.capture("Peras de ahora")
new.wait("it goes on connected, without asking for anything", lambda: uploaded() - before, 40)
new.close()
assert all(name in new.captures() for name in ("Naranjas de antes", "Peras de ahora"))
print("ok: the data are there, and it goes on synchronising")
