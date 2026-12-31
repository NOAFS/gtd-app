# The app for trying things

"Urdimbre Debug" is the same app, installed beside the real one, to touch everything without fear. Android keeps
the data of each one apart, and removing one does not touch the other. The band of its icon tells them apart.

    ./gradlew :app:assembleTrial

It leaves `app/build/outputs/apk/trial/app-trial.apk`. It is shrunk like `release`, so what works in one works in
the other. It is signed with the test key and not with the one of the versions, so each trial version only updates
another one signed with the same test key.

## What is different

| | The real one | The one for trying things |
| --- | --- | --- |
| Id | `io.github.noafs.urdimbre` | `io.github.noafs.urdimbre.debug` |
| Folder in the server | `Urdimbre` | `Urdimbre-debug` |
| Backups and record of each day | `Urdimbre-backups`, `Urdimbre-days` | `Urdimbre-debug-backups`, `Urdimbre-debug-days` |
| Nextcloud Tasks | `urdimbre-tasks` | `urdimbre-debug-tasks` |
| Links | `urdimbre://` | `urdimbre-debug://` |

The names are in `Edition`. With them it can use the same Nextcloud: it does not look for the folder of the real
one, and if another one is written by hand, it makes its own inside. The calendars of the phone are only read, in both.

The game of [game.md](game.md) calls the real one. To try with it, it has to call
`content://io.github.noafs.urdimbre.debug.game`.

To begin with something to touch, export a copy from the real one and bring it into this one. What is
changed here does not go back.

`tools/trial-test.sh` checks on a virtual phone that neither touches the other: the "Check" workflow, with `trial-test`.
