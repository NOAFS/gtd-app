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

| | Password of the server and key of the folder | Tasks |
| --- | --- | --- |
| Windows | `sync.secret`, encrypted with a key that Windows (DPAPI) ties to the user's account | `data/gtd.db`, readable by who can read the user's files |
| Linux, with a keyring | The same, with the key in the keyring (GNOME, KDE and others, through libsecret) | The same |
| Linux, without one | The key is in `sync.key`, that only the user can read | The same |

They are in `%LOCALAPPDATA%\urdimbre` and `~/.local/share/urdimbre`, or where `URDIMBRE_HOME` says. The encryption
password itself is never kept. Whoever gets a disk that is not encrypted can read the tasks, so on a laptop
it is worth encrypting the whole disk. If a computer is lost, change the encryption password from a phone
and remove the device in Nextcloud, in Security.

It trusts the certificates that the system trusts, for servers at home.

## Which folder it uses

When connecting, it looks for the folder that already has the data, wherever the phone took it: up to four
folders deep, 150 folders and 20 seconds. If it finds none, it proposes `Urdimbre`, and one can choose another.
Once connected it follows the folder if it is moved, as the phones do ([sync.md](sync.md)).

## When it synchronises

When it opens, when one comes back to the window, 20 seconds after a change, every 10 minutes while it is
open, and on closing, for 8 seconds at most. Closed, it does nothing.

## New versions

It is a folder that is copied, without an installer, and it does not update itself. When it opens, and once a day
while it is open, it asks GitHub for the list of releases, and says so above everything if there is a later one with
a file for its system. It opens the page in the browser, and the person downloads it and copies the folder. It sends
nothing about the person, but GitHub sees the address of the connection, like any web page. It can be turned off in
Settings, About.

The files go to a release with the workflow "Program for the computer", on request, with the name of the release.

## What it does not have

Reminders, the calendar and the list of Nextcloud Tasks, which the phone does. It is not signed, and is only for 64-bit Intel and AMD computers.

## Making and testing it

- `./gradlew :desktop:run`, and `./gradlew :desktop:test`. With `-Pnextcloud=url,user,password`, also against
  a Nextcloud started for the occasion.
- `tools/desktop-package.sh` makes both programs on Linux. The Windows one takes the Java and the launcher
  from a Windows JDK, and `tools/exe-icon.py` gives it the icon.
- `tools/desktop-test.py` uses the packaged program with the keyboard. The workflow "Program for the computer"
  runs it on Windows and, on request, `tools/desktop-phone-test.py` with the app on a virtual phone.
