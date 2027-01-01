# The program for the computer

The same app in a window, for Windows and Linux. It uses the rules, the screens, the database and the
synchronisation of the phone (`core`, `ui`, `data` and `sync`), and joins the encrypted folder as one more device.

## Why not a web page

Checked on 2026-12-24 with Nextcloud 35.0.4:

| Problem | Detail |
| --- | --- |
| A page from another address cannot reach the folder | Nextcloud answers the browser's question before WebDAV (`OPTIONS`) with a 401 and without `Access-Control-Allow-Origin`, so every browser refuses to go on. It would take the app WebAppPassword, which an administrator has to install, or a proxy that would see the server's password |
| The code would come from the server | Served by the same Nextcloud there is no such problem, but then whoever runs the server delivers the program that asks for the encryption password, and could change it |
| The key would live in the browser | The site's storage is lost when its data are cleared, and any script of the same address can use it. In a Nextcloud that includes its other apps |
| Two parts would have to be written again | `kage`, which encrypts, only exists for Java, and the SQLite library in use has no version for the web |

## Where the secrets are

| | Password of the server and key of the folder | Tasks, and the copies that the program makes |
| --- | --- | --- |
| Windows | `sync.secret`, encrypted with a key that comes from the one of the tasks | `data/urdimbre.db` and `copies`, encrypted (ChaCha20-Poly1305, by SQLite3 Multiple Ciphers) with a random key. That one is in `data.key`, wrapped with another that Windows (DPAPI) ties to the user's account, in `data-system.key` |
| Linux, with a keyring | The same | The same, with the second key in the keyring (GNOME, KDE and others, through libsecret) |
| Linux, without one | The same | The second key is in `data-system.key`, that only the user can read: the disk is where the key is, so only a password on opening protects them. The settings say so |

If a keyring comes later, the second key goes to it by itself the next time the data are opened, and its file is deleted once the
keyring has given the key back. That waits until the keyring has been made and is open, so that no question comes up
unexpectedly. The key is the same, so a copy of the folder made before still opens the data. The assistant does the same with its own.

They are in `%LOCALAPPDATA%\urdimbre` and `~/.local/share/urdimbre`, or where `URDIMBRE_HOME` says. The encryption
password itself is never kept. If a computer is lost, change the encryption password from a phone
and remove the device in Nextcloud, in Security.

### A password or a PIN on opening

It is optional, and off. It is not only a door: `data.key` is then wrapped with what comes from the system **and** from
the password (scrypt, 64 MB), so without both nothing opens.

| Who | Without a password | With one |
| --- | --- | --- |
| Whoever takes the disk, or copies the folder | Nothing can be read, except in a Linux without a keyring | Nothing can be read. In a Linux without a keyring they can try passwords, so a short PIN does not last |
| Whoever sits at the computer with the session open | Can open the program | Cannot |
| A program that runs with the account of the user | Can ask the system for the key, as this one does | Has to wait until the password is written, and then can take it |

Nobody can recover a password. The **recovery key**, 14 groups of 4 letters and numbers that the settings show, is the
key of the data: it opens them without the password and without the system, also in another computer. Without either,
"Start again" sets the data aside, encrypted, in `aside-<time>`, and opens the program empty, to connect it again.

The same screen has two switches, both on from the start. Each says what is lost before changing, and asks for the present password.

| Switch | Off |
| --- | --- |
| Ask also for the key of the system | The password is enough, also in another computer, and the system keeps nothing. Whoever copies the disk can then try passwords without limit, so it takes one like that of the folder: 12 varied characters. It is only offered with a password set, and where the system keeps the key (not in a Linux without a keyring, where it would change nothing) |
| Have a recovery key | Nothing on paper opens the data. As the recovery key is the key of the data, they are all encrypted again with a new one: the database, its copies and the access to the server (`Renewal.kt`) |

To encrypt them again, the program closes the data, makes everything in `renewing` and only then puts it in its place, so it can be
cut off at any moment. What cannot be read, such as `damaged-*`, stays as it was, and the old recovery key still opens it. It also opens
any copy of the folder made before, and what the disk may keep of the deleted files. Turning the switch on again shows the new key, and encrypts nothing.

With the password being enough, `data.key` is of version 2, which the programs before 0.3.38 do not open: they say that the key is missing.

### Coming from a version before 0.3.22

Those did not encrypt the data, and since 0.3.27 the program does not look at what they left. Open
[0.3.26](https://github.com/NOAFS/urdimbre/releases/tag/v0.3.26) once first, which encrypts it. Without that, the
program opens empty, `data/gtd.db` stays as it was, and connecting again brings what is in the server.

### The assistant

The assistant (`assistant`) is another program, with a copy of the data and a key of its own, encrypted in the same way. A password
on opening does not cover it, because nobody is there to write it.

It trusts the certificates that the system trusts, for servers at home.

## Which folder it uses

When connecting, it looks for the folder that already has the data, wherever the phone took it: up to four
folders deep, 150 folders and 20 seconds. The phone does the same since 0.3.24. If it finds none, it proposes `Urdimbre`, and one can choose another.
Once connected it follows the folder if it is moved, as the phones do ([sync.md](sync.md)).

## When it synchronises

When it opens, when one comes back to the window, 5 seconds after a change, every 10 minutes while it is
open, and on closing, for 8 seconds at most. Closed, it does nothing.

## Reminders

On from the start; they are turned off in Settings, Features. They come at each time that an action has, while the program is
open, also if its window is minimised. Closed, it does nothing. What came before it was opened is not repeated: it is in Today.
What came while the computer slept comes when it wakes, on the same day.

- Before giving one it synchronises, for 5 seconds at most, so that what was already done on the phone does not come. If nobody has
  done it, both the phone and the computer remind.
- On Linux they go through the notification service of the desktop (`org.freedesktop.Notifications`), with the buttons to open
  and complete, and they go away if the action is done on another device. Without such a service there are none, and Settings says so.
- On Windows they come from an icon beside the clock, which appears with the first one. They have no button to complete, they cannot
  be taken away, and touching one offers to complete the last action, or opens it if it has steps left. Windows does not keep them in its list, so the
  button of the window in the taskbar also calls for attention until the person comes back.

## Appointments

On from the start too. A computer has no calendar that all the programs share, so they are read from the calendars of the Nextcloud
where the data are, with the access that the program already has: nothing else is asked for or connected. They include the
shared ones and the subscriptions, and leave out those hidden in Nextcloud, what was called off and what the person declined. With another
WebDAV server there are none.

They are only read, never written, and only kept in memory. The server is asked at most every 5 minutes, while they are on the screen,
and works out the repetitions itself (`expand`, RFC 4791). Appointments without a time zone are taken as Nextcloud takes them.
`ServerCalendars.kt`, in `:nextcloud-tasks`, reads them.

## Tasks in Nextcloud

As on the phone ([nextcloud-tasks.md](nextcloud-tasks.md)), and off until the person turns it on, because it is not encrypted and
has to be on in only one device.

## New versions

It is a folder that is copied, without an installer, and it does not update itself. When it opens, and once a day
while it is open, it asks GitHub for the list of releases, and says so above everything if there is a later one with
a file for its system. It opens the page in the browser, and the person downloads it and copies the folder. It sends
nothing about the person, but GitHub sees the address of the connection, like any web page. It can be turned off in
Settings, About.

The files go to a release with the workflow "Program for the computer", on request, with the name of the release.

## What it does not have

The record for other programs and the connection with a game, which the phone does. It is not signed, and is only for 64-bit Intel and AMD computers.

## Making and testing it

- `./gradlew :desktop:run`, and `./gradlew :desktop:test`. With `-Pnextcloud=url,user,password`, also against
  a Nextcloud started for the occasion.
- `tools/desktop-package.sh` makes both programs on Linux. The Windows one takes the Java and the launcher
  from a Windows JDK, and `tools/exe-icon.py` gives it the icon.
- `tools/desktop-test.py` uses the packaged program with the keyboard. The workflow "Program for the computer"
  runs it on Windows and, on request, `tools/desktop-phone-test.py` with the app on a virtual phone.

## Wide windows

The same for a computer and a tablet, because it only depends on the room there is (`Layout.kt`), measured as large as the app draws:

| Room, in dp | What is seen |
| --- | --- |
| Less than 840 wide, or than 480 high, such as a phone on its side | One screen of 720 at most, with the tabs below, as on a phone |
| From 840 | The menu always at the left, with the tabs in it, and one screen |
| From 1040 | The same, and what is opened from a list (`Route.isList`) goes in a panel at its right, until it is closed |

The list is alone, in the middle, while nothing is open. Only the calendar has a panel from the start, for the days of its month.
There are no blocks as on a phone, only thin lines, and each action takes one line, with its place and its time at the right.
Touching an action opens it, and only its circle marks it, because with a mouse one looks more than one marks. On a phone
touching it marks it, as always. In Today, what is not for now is behind a button for each group, below the rest.

`Navigator` keeps only one path for both sides, so narrowing the window leaves in sight what was at the right.
The first time, the window opens with room for the panel.

## Opening sooner on Linux

Java takes half of the time to open in reading its classes. It can keep them ready in a file (class data sharing), but only for programs
that are where they were when it was made, and with the same dates in their files. So it does not come in the package: `instalar.sh` makes it
at the end, in some seconds, as `lib/runtime/lib/server/classes.jsa`, where Java looks for it by itself. If it cannot, or if the
program is used without installing it, everything works as before, only more slowly.

Which classes to prepare is in `desktop/classes.txt.gz`. `tools/desktop-classes.sh` writes it again by using the program. An old
list does no harm: what is not in it is read as before.

Measured on 2026-12-31 on a virtual computer without a graphics card, with the program empty:

| | Window | First screen | Memory (RSS) | Disk |
| --- | --- | --- | --- | --- |
| Without | 1.1 s | 2.1 s | 321 MB | 152 MB |
| With | 0.6 s | 1.1 s | 289 MB | 233 MB |

Preparing only the classes of Java itself, which could come in the package, saves about 0.1 s. The program for Windows does not have this.

## The window on Linux

Java waits for the window manager to frame the window, and ignores its size until then. Those that put no frame, such as
Sway or bspwm, left the app in a corner of a black window, so `Main.kt` sets `_JAVA_AWT_WM_NONREPARENTING` on starting.
Checked on 2026-12-31 with Sway, bspwm, dwm, i3, awesome, Mutter, Metacity, KWin, Xfwm, Marco, IceWM and Openbox: in all
of them the app fills the window. In the X11 ones, all but Sway, a click also lands where it should.
