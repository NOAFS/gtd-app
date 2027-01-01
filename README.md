**English** · [Español](README.es.md)

<p align="center"><img src="docs/images/en/header.png" alt="Urdimbre: tasks, habits, projects and goals in one place, without rush or guilt. Three screens of the app: Areas, Today and Statistics" width="100%"></p>

<p align="center">
  <a href="https://github.com/NOAFS/urdimbre/releases"><img src="https://img.shields.io/github/v/release/NOAFS/urdimbre?include_prereleases&label=version&color=B4533A" alt="Latest version"></a>
  <img src="https://img.shields.io/badge/Android-10%20or%20later-B4533A" alt="Android 10 or later">
  <a href="LICENSE"><img src="https://img.shields.io/badge/licence-GPL--3.0--or--later-B4533A" alt="Licence: GPL-3.0-or-later"></a>
  <img src="https://img.shields.io/badge/Google%20services-not%20needed-B4533A" alt="Google services: not needed">
</p>

<p align="center"><b><a href="https://github.com/NOAFS/urdimbre/releases">Download</a> · <a href="https://github.com/NOAFS/urdimbre/wiki">Guide</a> · <a href="PRIVACY.md">Privacy</a> · <a href="https://github.com/NOAFS/urdimbre/issues">Report a problem</a></b></p>

Urdimbre is a personal-management app for Android, free and private, meant to last for years. It is **deep to set
up and trivial to use**: open, touch, done.

*Urdimbre* is Spanish for the warp: the fixed threads of a loom, over which each person weaves their own cloth.

> [!NOTE]
> It is still being tested. It is used every day, but until the first stable version it is worth keeping
> [a copy of your data](https://github.com/NOAFS/urdimbre/wiki/Data-and-copies).

## What it is like

<table>
  <tr>
    <td align="center" width="33%"><img src="docs/images/en/today.png" alt="Today, with what is essential first" width="240"><br><b>Today</b><br>Only what it is time for. One touch completes, and another takes it back.</td>
    <td align="center" width="33%"><img src="docs/images/en/capture.png" alt="Noting something, with something similar that is already there" width="240"><br><b>Capture</b><br>Note it without questions. You clarify it later.</td>
    <td align="center" width="33%"><img src="docs/images/en/areas.png" alt="Areas, with their projects and goals" width="240"><br><b>Areas</b><br>The parts of your life, with their projects and goals.</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/images/en/goal.png" alt="A goal, with its milestone and what helps it" width="240"><br><b>Goals</b><br>Six questions turn a vague goal into a first step.</td>
    <td align="center"><img src="docs/images/en/stats.png" alt="Statistics of a week" width="240"><br><b>Statistics</b><br>How the week, the month or the year went.</td>
    <td align="center"><img src="docs/images/en/today-dark.png" alt="Today with the dark look" width="240"><br><b>Your own look</b><br>Light, dark, pure black or electronic ink, in the colour you like.</td>
  </tr>
</table>

## What it does

- **Tasks and habits, with the same piece.** A habit expires and a task waits. There are also things to avoid,
  where the day counts as overcome if you touch nothing.
- **Repetitions for real life.** Fixed days, some days after the last time, three times a week, workouts that
  take turns, or reviews further and further apart to remember what you learn.
- **Rests without guilt.** Holidays, an illness or a hard day pause what you choose, and it does not count as missed.
- **Reviews** of the week, the month and the year, one question at a time, to learn to plan better.
- **A widget** to complete things without opening the app.
- **Attributes and coins**, if you like them. They are off at first, and the app works the same without them.
- **Import from Todoist**, seeing what will be created before saving anything.

<p align="center"><img src="docs/images/en/widget.png" alt="The widget on the home screen, with a completed task crossed out" width="420"></p>

## Your data are yours

- They live on your phone. There is **no account, no advertising, no tracking and no server of ours**.
- If you want, your devices synchronise through a folder in **your Nextcloud or any WebDAV server**, always
  encrypted before leaving, with [post-quantum encryption](docs/sync.md#post-quantum-encryption). The server cannot read it.
- Two options leave something in your server for other programs: [tasks in Nextcloud](docs/nextcloud-tasks.md), without encryption,
  and [a record of each day](docs/days.md), encrypted with a password of its own unless you say otherwise. Both are off until you turn them on.
- Everything can be exported to a readable file.

More in the [privacy policy](PRIVACY.md) and in [how synchronisation works](docs/sync.md).

## Installing it

1. On a phone with Android 10 or later, open the [releases](https://github.com/NOAFS/urdimbre/releases) and download
   the `.apk` file of the latest one.
2. Open it. Android will ask for permission to install apps from your browser.
3. Choose the parts of your life you want to look after, touch **+** and write the first thing on your mind.

It is not on F-Droid or Google Play yet. The [guide](https://github.com/NOAFS/urdimbre/wiki) explains the rest, and
[how to be told of new versions](https://github.com/NOAFS/urdimbre/wiki/Installing).

There is also [a program for Windows and Linux](docs/desktop.md), and [an optional assistant](docs/assistant.md) with
which an AI of your choice can suggest while you decide. For now, both are built from the code.

## For whoever wants to look inside

It is written in Kotlin Multiplatform, with Compose. With Java 21 and the Android SDK:

```sh
./gradlew jvmTest                  # the tests, without a phone
./gradlew :app:assembleRelease     # the app
./gradlew :desktop:run             # the program for the computer
```

<details>
<summary><b>What each part is</b></summary>

| Part | What it is |
| --- | --- |
| `core` | The rules (repetitions, what is due today, records, reviews, goals) and the log of changes. No Android code |
| `data` | The database, which keeps that log in SQLite, and its daily copies |
| `sync`, `sync-android` | Encrypted synchronisation through a WebDAV folder. See [sync.md](docs/sync.md) |
| `nextcloud-tasks` | The two options for other programs: [tasks in Nextcloud](docs/nextcloud-tasks.md) and [a file for each day](docs/days.md) |
| `ui` | The screens, in Compose Multiplatform. They are tested without a phone and leave pictures in `ui/build/screens` |
| `app` | What only Android has: the widget, the calendar, the reminders and the files |
| `desktop` | The same app in a window, for Windows and Linux. See [desktop.md](docs/desktop.md) |
| `assistant` | The optional program for an AI or a script. See [assistant.md](docs/assistant.md) |

The code keeps the provisional name in its packages (`gtd.*`), which nobody sees in the app.
`tools/phone-test.sh` tests the main flows on a virtual phone without Google services, and GitHub runs it on request,
from the "Check" workflow. To touch everything
without fear there is [an app for trying things](docs/trial.md), installed beside the real one. The [wiki](https://github.com/NOAFS/urdimbre/wiki) is written in [docs/wiki](docs/wiki).

</details>

## Written with an AI

One person designs Urdimbre and tries it, and nearly all the code is written by an AI (Claude) following their
decisions. Each version passes automatic tests and is used every day before it is published. The app has no AI
inside and sends your data to none. The program `assistant` is another thing, optional and apart: it is for whoever
wants an AI of their choice to read what they allow.

## Licence

[GPL-3.0-or-later](LICENSE). Also: [what it is made with](docs/licenses.md), what is missing for
[F-Droid](docs/fdroid.md) and [Google Play](docs/google-play.md), and [how versions are signed](docs/signing.md).
