# Urdimbre

A free, private personal-management app for Android: tasks, habits, projects and goals.

*Urdimbre* is Spanish for the warp: the fixed threads of a loom, over which each person weaves their own cloth.
The code keeps the provisional name in its packages (`gtd.*`), which nobody sees in the app.

- `core`: the rules (repetitions, what is due today, records, reviews, goals) and the log of changes. No Android code.
- `data`: the database, which keeps that log in SQLite, and its daily copies.
- `sync` and `sync-android`: encrypted synchronisation through a WebDAV folder. See [docs/sync.md](docs/sync.md).
- `nextcloud-tasks`: optional and off by default, shows actions in Nextcloud Tasks, without encryption. See [docs/nextcloud-tasks.md](docs/nextcloud-tasks.md).
- The same module can leave a file for each day for other programs to read, also off by default and without encryption. See [docs/days.md](docs/days.md).
- `assistant`: optional program for the computer, so that an AI or a script can read and make suggestions. See [docs/assistant.md](docs/assistant.md).
- `ui`: the screens, in Compose Multiplatform. They are tested without a phone and leave pictures in `ui/build/screens`.
- `desktop`: the same app in a window, for Windows and Linux. See [docs/desktop.md](docs/desktop.md).
- `app`: what only Android has: the widget, the calendar and the files.

Run the tests with `./gradlew jvmTest` (Java 21) and build the app with `./gradlew :app:assembleRelease`.
`tools/phone-test.sh` tests the main flows on a virtual phone without Google services. GitHub runs it on request,
from the "Check" workflow.

## Written with an AI

One person designs Urdimbre and tries it, and nearly all the code is written by an AI (Claude) following their
decisions. Each version passes automatic tests and is used every day before it is published. The app has no AI
inside and sends your data to none. The program `assistant` is another thing, optional and apart: it is for whoever
wants an AI of their choice to read what they allow.

Licence: GPL-3.0-or-later. See [LICENSE](LICENSE), [what it is made with](docs/licenses.md), [what is missing for F-Droid](docs/fdroid.md), [for Google Play](docs/google-play.md) and the [privacy policy](PRIVACY.md).
