# SPDX-License-Identifier: GPL-3.0-or-later
"""Uses the program for the computer with the keyboard, as a person would, on Windows or Linux."""
import os
import signal
import subprocess
import sys
import time
from pathlib import Path

WINDOWS = sys.platform == "win32"
if WINDOWS:
    import ctypes
    from ctypes import wintypes
    user32 = ctypes.WinDLL("user32", use_last_error=True)
    user32.FindWindowW.restype = user32.GetForegroundWindow.restype = wintypes.HWND
    CODES = {"Tab": 9, "Return": 13, "Escape": 27, "space": 32, "ctrl": 17, "alt": 18, "shift": 16, "F4": 115}

    class Key(ctypes.Structure):
        _fields_ = [("vk", wintypes.WORD), ("scan", wintypes.WORD), ("flags", wintypes.DWORD), ("time", wintypes.DWORD), ("extra", ctypes.c_size_t)]

    class Input(ctypes.Structure):
        # The union is as big as its largest part, which is the one of the mouse.
        _fields_ = [("type", wintypes.DWORD), ("key", Key), ("rest", ctypes.c_byte * 8)]

    def send(vk=0, scan=0, flags=0):
        event = Input(1, Key(vk, scan, flags, 0, 0))
        assert user32.SendInput(1, ctypes.byref(event), ctypes.sizeof(Input)) == 1, ctypes.get_last_error()


class Program:
    def __init__(self, program, home):
        self.program, self.home = str(program), Path(home).resolve()
        self.process = None
        # The one that is asked for on opening, if there is one.
        self.password = None

    def start(self):
        environment = {k: v for k, v in os.environ.items() if k not in ("JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS")}
        self.log = open(f"{self.home}.log", "ab")
        # As narrow as a phone. In a wide window the menu is always there, and the keys would go through it.
        self.home.mkdir(exist_ok=True)
        if not (self.home / "window").exists():
            (self.home / "window").write_text("480 820")
        begun = time.time()
        self.process = subprocess.Popen([self.program], env={**environment, "URDIMBRE_HOME": str(self.home)}, stdout=self.log, stderr=self.log)
        self.wait("the window opens", self.window, 60)
        print(f"ok: the window opens in {time.time() - begun:.1f} s", flush=True)
        self.wait("the data are ready", lambda: (self.home / "data/urdimbre.db").exists(), 30)
        time.sleep(4)
        self.focus()

    def open_lock(self):
        """Just opened, in Today: the menu, Settings, Data and copies, Password or PIN on opening."""
        self.tab(1)
        self.key("Return")
        time.sleep(1)
        # From Areas to the end: Search, Rest and Settings. Here there are no areas.
        self.tab(3)
        self.key("Return")
        time.sleep(1)
        for tabs in (5, 4):
            self.tab(tabs)
            self.key("Return")
            time.sleep(1)

    def set_password(self, password):
        self.open_lock()
        self.tab(2)
        self.key("Return")
        time.sleep(1)
        self.type(password)
        is_set = lambda: "salt" in (self.home / "data.key").read_text()
        self.key("Return")
        time.sleep(5)
        if not is_set():
            # With a busy computer, the key can come before the window has seen the last letter, and then it does nothing.
            print("the first Return did nothing", flush=True)
            self.key("Return")
        self.wait("the key asks for the password", is_set, 30)
        self.password = password

    def turn_off(self, tabs, *typed):
        """One of the switches in the screen of the password, after what it says that is lost."""
        self.open_lock()
        self.tab(tabs)
        self.key("space")
        time.sleep(1)
        self.tab(1)
        self.key("Return")
        for text in typed:
            time.sleep(2)
            self.type(text)
            self.key("Return")

    def unlock(self, password):
        """The question is already waiting for it."""
        self.type(password)
        self.key("Return")
        time.sleep(4)

    def window(self):
        if WINDOWS:
            return user32.FindWindowW(None, "Urdimbre")
        return subprocess.run(["xdotool", "search", "--name", "^Urdimbre$"], capture_output=True, text=True).stdout.split()

    def focus(self):
        if WINDOWS:
            if user32.GetForegroundWindow() != self.window():
                # Windows only lets a program come to the front after a key.
                self.key("alt")
                user32.SetForegroundWindow(self.window())
            time.sleep(1)
            assert user32.GetForegroundWindow() == self.window(), "The window is not in front"
        else:
            subprocess.run(["xdotool", "windowactivate", "--sync", self.window()[-1]], check=True, timeout=10)

    def key(self, *keys):
        """Each one can be a combination, such as ctrl+n."""
        for key in keys:
            if WINDOWS:
                codes = [CODES.get(k) or ord(k.upper()) for k in key.split("+")]
                for code in codes:
                    send(code)
                for code in reversed(codes):
                    send(code, flags=2)
            else:
                subprocess.run(["xdotool", "key", key], check=True)
            time.sleep(0.35)

    def type(self, text):
        if WINDOWS:
            for letter in text:
                send(scan=ord(letter), flags=4)
                send(scan=ord(letter), flags=4 | 2)
                time.sleep(0.02)
        else:
            subprocess.run(["xdotool", "type", "--delay", "20", text], check=True)
        time.sleep(0.5)

    def tab(self, times):
        self.key(*["Tab"] * times)

    def capture(self, text):
        self.key("ctrl+n")
        time.sleep(1)
        self.type(text)
        self.key("ctrl+Return")
        self.wait(f"«{text}» is saved", lambda: text in self.captures())
        print(f"ok: «{text}» is saved on the computer", flush=True)

    def captures(self):
        """What has ever been captured, read from outside while the program is open."""
        folder = Path(self.program).resolve().parent
        jars = folder / "app" if WINDOWS else folder.parent / "lib/app"
        command = ["java", "-cp", str(jars / "*"), str(Path(__file__).with_name("DesktopData.java")), str(self.home), *([self.password] if self.password else [])]
        # They are encrypted, so the program itself is what reads them. Another one of these may be writing.
        result = subprocess.run(command, capture_output=True, encoding="utf-8", timeout=60)
        if result.returncode:
            print(result.stderr[-1500:], flush=True)
        return result.stdout

    def wait(self, what, until, seconds=20):
        end = time.time() + seconds
        while time.time() < end:
            if self.process and self.process.poll() is not None:
                self.fail(f"the program ended by itself with {self.process.returncode}")
            if until():
                return
            time.sleep(0.3)
        self.fail(what)

    def fail(self, why):
        log = Path(f"{self.home}.log")
        print(log.read_text(errors="replace")[-3000:] if log.exists() else "no log")
        self.picture("failed.png")
        self.process.kill()
        sys.exit(f"FAILED: {why}")

    def picture(self, name):
        from PIL import ImageGrab
        try:
            ImageGrab.grab().save(name)
        except OSError as e:
            print(f"no picture: {e}")

    def close(self):
        self.focus()
        begun = time.time()
        self.key("alt+F4")
        try:
            code = self.process.wait(20)
        except subprocess.TimeoutExpired:
            self.fail("it does not close")
        # On Linux it can also be the alarm of endWithin, in Main.kt.
        assert code == 0 or not WINDOWS and code == -signal.SIGALRM, code
        print(f"ok: it closes in {time.time() - begun:.1f} s", flush=True)

    def connect(self, address, user, password):
        """From the first screen: «I already use the app», another server, and its four fields."""
        # Two languages, seven parts of life, another one, «Start» and «I already have data».
        self.tab(12)
        self.key("Return")
        time.sleep(1.5)
        self.tab(3)
        self.key("Return")
        time.sleep(0.5)
        self.key(*["shift+Tab"] * 5)
        self.type(address)
        self.tab(1)
        self.type(user)
        self.tab(1)
        self.type(password)
        self.tab(3)
        self.key("Return")
        time.sleep(5)

    def is_connected(self):
        return (self.home / "sync.secret").exists()

    def join(self, password):
        """The folder already has data. Its password is asked for."""
        self.tab(3)
        self.type(password)
        self.tab(2)
        self.key("Return")
        self.wait("the program joins the folder", self.is_connected, 30)

    def create(self, password):
        """The folder is empty. One writes a password, and says that it is on paper too."""
        self.tab(5)
        self.key("space", "shift+Tab", "shift+Tab")
        self.type(password)
        self.tab(3)
        self.key("space")
        self.tab(1)
        self.key("Return")
        self.wait("the program creates the folder", self.is_connected, 30)

    def move(self):
        """From the screen of synchronisation, to the first folder that the server has."""
        self.tab(3)
        self.key("Return")
        time.sleep(1.5)
        self.tab(1)
        self.key("Return")
        time.sleep(1.5)
        self.tab(2)
        self.key("Return")
        time.sleep(1)
        self.tab(1)
        self.key("Return")
