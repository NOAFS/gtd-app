#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""The data that a released program left without encryption, opened with this one, which encrypts them:
once until the end, and many times cut off halfway, as if the light went.

Usage: desktop-upgrade-test.py <released program, 0.3.21 or earlier> <program> <folder of the server> <address> <user> <password>"""
import os
import shutil
import signal
import sqlite3
import subprocess
import sys
import tempfile
import time
from pathlib import Path

from desktop import WINDOWS, Program

ENCRYPTION = "seis palabras para la prueba"
CAPTURES = 20_000
released, program, files, address, user, password = sys.argv[1:]
root = Path(tempfile.mkdtemp())
files = Path(files)


class Released(Program):
    """Its data are in another file, that anybody can read."""

    def start(self):
        # What the program of now waits for, which this one does not have.
        mark = self.home / "data/urdimbre.db"
        mark.parent.mkdir(parents=True, exist_ok=True)
        mark.touch()
        # It would tell that there is a later version, with buttons that move the places that the keys of the test go to.
        (self.home / "updates").write_text("off")
        super().start()
        mark.unlink()

    def captures(self):
        return "\n".join(readable(self.home))


def readable(home):
    db = sqlite3.connect(f"file:{(home / 'data/gtd.db').as_posix()}?mode=ro", uri=True)
    try:
        return [body for (body,) in db.execute("SELECT body FROM change WHERE kind = 'capture'")]
    finally:
        db.close()


def uploaded():
    return {f.name for f in files.rglob("*.age")}


def is_plain(file):
    with open(file, "rb") as opened:
        return opened.read(16) == b"SQLite format 3\0"


def check_nothing_readable(home, *words):
    for file in home.rglob("*"):
        if file.is_file() and file.name != "lock":
            content = file.read_bytes()
            assert not any(word.encode() in content for word in words), file


if WINDOWS:
    import ctypes
    from ctypes import wintypes
    kernel32 = ctypes.WinDLL("kernel32", use_last_error=True)
    kernel32.CreateJobObjectW.restype = wintypes.HANDLE
    kernel32.AssignProcessToJobObject.argtypes = [wintypes.HANDLE, wintypes.HANDLE]
    kernel32.TerminateJobObject.argtypes = [wintypes.HANDLE, wintypes.UINT]
    kernel32.CloseHandle.argtypes = [wintypes.HANDLE]


class Cut:
    """The program, to be killed at once with the process that it starts in turn."""

    def __init__(self, home):
        environment = {k: v for k, v in os.environ.items() if k not in ("JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS")}
        self.log = open(f"{home}.log", "ab")
        self.process = subprocess.Popen([program], env={**environment, "URDIMBRE_HOME": str(home)}, stdout=self.log, stderr=self.log, start_new_session=not WINDOWS)
        if WINDOWS:
            self.job = kernel32.CreateJobObjectW(None, None)
            assert kernel32.AssignProcessToJobObject(self.job, int(self.process._handle)), ctypes.get_last_error()

    def kill(self):
        if WINDOWS:
            assert kernel32.TerminateJobObject(self.job, 1), ctypes.get_last_error()
            kernel32.CloseHandle(self.job)
        else:
            os.killpg(self.process.pid, signal.SIGKILL)
        self.process.wait(20)
        self.log.close()


old = Released(released, root / "home")
old.start()
old.connect(address, user, password)
old.create(ENCRYPTION)
old.capture("Naranjas de antes")
old.close()
first = readable(old.home)
assert uploaded()
print("ok: the released program leaves its data, connected with the server")

# The same data, with many more, and with the copies that the program makes.
original = root / "original"
shutil.copytree(old.home, original)
db = sqlite3.connect(original / "data/gtd.db")
kind, entity, day, body = db.execute("SELECT kind, entity, day, body FROM change WHERE kind = 'capture' AND body LIKE '%Naranjas%'").fetchone()
db.executemany(
    "INSERT INTO change VALUES ('another', ?, ?, ?, ?, ?, ?)",
    ((n, n, kind, f"many{n}", day, body.replace(entity, f"many{n}").replace("Naranjas", f"Naranjas {n}")) for n in range(1, CAPTURES)),
)
db.commit()
db.execute("PRAGMA wal_checkpoint(TRUNCATE)")
db.close()
(original / "data/copies").mkdir(exist_ok=True)
for name in ("2026-12-20", "week-2026-12-14", "month-2026-12-01"):
    shutil.copy(original / "data/gtd.db", original / f"data/copies/{name}.db")
copies = len(list((original / "data/copies").glob("*.db")))
everything = set(readable(original))
assert len(everything) >= CAPTURES

new = Program(program, old.home)
new.start()
assert set(first) <= set(new.captures().splitlines()), "Something is missing"
before = uploaded()
new.capture("Peras de ahora")
new.wait("it goes on connected, without asking for anything", lambda: uploaded() - before, 40)
new.close()
check_nothing_readable(old.home, "Naranjas", "Peras", password)
print("ok: the data pass over, it goes on synchronising and nothing can be read")

late = Program(released, old.home)
late.process = subprocess.Popen([released], env={**os.environ, "URDIMBRE_HOME": str(old.home)}, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, start_new_session=not WINDOWS)
time.sleep(8)
if WINDOWS:
    subprocess.run(["taskkill", "/F", "/T", "/PID", str(late.process.pid)], capture_output=True)
else:
    os.killpg(late.process.pid, signal.SIGKILL)
new.start()
assert "Peras de ahora" in new.captures() and set(first) <= set(new.captures().splitlines())
new.close()
print("ok: opening the released one again harms nothing")

data = root / "cut/data"


def size(name):
    try:
        return (data / name).stat().st_size
    except OSError:
        return -1


def encrypted_copies():
    try:
        return sum(not is_plain(f) for f in (data / "copies").glob("*.db"))
    except OSError:
        return 0


stages = {
    "there is a key": lambda: (data.parent / "data.key").exists(),
    "writing the new file": lambda: size("unfinished.db") >= 0,
    "half of it written": lambda: max(size("unfinished.db"), size("unfinished.db-journal"), size("unfinished.db-wal")) > 1_000_000,
    "it has its name": lambda: size("urdimbre.db") >= 0,
    "the old one is empty": lambda: size("urdimbre.db") >= 0 and size("gtd.db") < 100_000,
    "encrypting the copies": lambda: size("urdimbre.db") >= 0 and size("gtd.db") < 100_000 and size("unfinished.db") >= 0,
    "one copy is ready": lambda: encrypted_copies() >= 1,
    "all the copies are ready": lambda: encrypted_copies() == copies,
}
for stage, is_reached in stages.items():
    for later in (0, 0.03, 0.12):
        shutil.rmtree(data.parent, ignore_errors=True)
        shutil.copytree(original, data.parent)
        cut = Cut(data.parent)
        end = time.time() + 40
        while not is_reached():
            assert time.time() < end and cut.process.poll() is None, f"It never gets to: {stage}"
        time.sleep(later)
        cut.kill()
        moment = f"{stage} + {later * 1000:.0f} ms, with {sorted(f.name for f in data.iterdir())}"
        again = Cut(data.parent)
        begun = quiet = time.time()
        # Without opening the copies to look: Windows would not let the program change them meanwhile.
        while time.time() < begun + 5 or time.time() < quiet + 4:
            if size("urdimbre.db") < 0 or size("gtd.db") > 100_000 or size("unfinished.db") >= 0:
                quiet = time.time()
            assert time.time() < begun + 60 and again.process.poll() is None, f"It does not open after: {moment}"
            time.sleep(0.1)
        there = set(Program(program, data.parent).captures().splitlines())
        again.kill()
        assert everything <= there, f"{len(everything - there)} missing after: {moment}"
        # The old file still had the data, and is the good one: the new one, just as encrypted, stays in replaced-*.
        assert not list(data.glob("damaged*")), moment
        said = [line for line in Path(f"{data.parent}.log").read_text(errors="replace").splitlines() if "could not" in line]
        try:
            check_nothing_readable(data.parent, "Naranjas", password)
        except AssertionError:
            print(f"cut at: {moment}", *said, sep="\n", flush=True)
            raise
        print(f"ok: cut at: {moment}", flush=True)
print("ok: cut off at any moment, nothing is lost and nothing stays readable", *said, sep="\n")
