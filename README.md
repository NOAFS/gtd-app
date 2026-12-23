# gtd-app

Provisional name. A free, private personal-management app for Android: tasks, habits, projects and goals.

- `core`: the rules (repetitions, what is due today, records). Plain Kotlin Multiplatform, with no Android code.
- `sync` and `sync-android`: encrypted synchronisation through a WebDAV folder. See [docs/sync.md](docs/sync.md).

Run the tests with `./gradlew :core:jvmTest` (Java 21).

Licence: GPL-3.0-or-later. See [LICENSE](LICENSE).
