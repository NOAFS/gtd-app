# The record for other programs

An option, off by default, that leaves one file for each day in the server, so that a program of the
person (a summary, a dashboard, a spreadsheet) can read what the day was like. It is turned on in
Settings, «Data and copies», «Record for other programs», once the app synchronises with Nextcloud
or any WebDAV server. Turn it on in only one phone: it includes what was marked on the others.

## Encryption

The files are encrypted with a password that is only for them, unless that is turned off. The person writes it, or
takes the one that the app suggests, and puts it in the other program too. The app does not keep it. So whoever takes it from
that program can read these files, but none of the other data. If it is lost, set another one in the same screen: the files
are written again.

They are called `2026-03-04.json.age` and are in the [age](https://age-encryption.org) format, with a
[post-quantum key](sync.md#post-quantum-encryption). That key is beside them, in `key.age`, encrypted with the password. They open with the
`age` command, 1.3 or later, or with a library for it:

    age -d -o key.txt key.age
    age -d -i key.txt 2026-03-04.json.age

The first one asks for the password. A program can give it with `age -d -j batchpass key.age` and the password in `AGE_PASSPHRASE`.
The key is another one each time the password changes.

Whoever gets the files can try passwords for as long as they like, as with the synchronised data. So it has to have at least
12 characters, and the app refuses the one of the synchronised data, because the other program keeps it.

Version 0.3.24 had no password: it showed the key once, and there is no `key.age`. It goes on like that until a password is set.

The server still sees which days there are, how big their files are and when they change.

**Without encryption**, for programs that cannot open them, whoever runs the server, and whoever gets
into the account, can read them. Until version 0.3.23 they were always like that, and they stay so until
«Encrypt the files» is turned on. The files without encryption are then deleted.

## What is shared

- What is noted with numbers, quantities included, the notes and the reasons for resting stay out unless each is turned
  on. Whole areas can be kept out.
- The app asks before sending anything, for one account. If the phone is later connected to another
  server, the option turns itself off.
- Turning it off, or changing the folder or the encryption, deletes the files that the app wrote. The server may keep
  them in its trash and in its own copies.
- When what is shared changes, all the files are written again.
- What is moved to an area that is kept out, or deleted, also goes from the files that are there.
- If the app is uninstalled without turning it off, the files stay.

## The files

They are called `2026-03-04.json`, with `.age` at the end if they are encrypted, and are in the chosen folder, which can be inside others and
cannot be in the encrypted one. If it is changed, the files go to the new one and leave the old one: tell the program that reads them.
Use a folder only for this: a file there with one of those names would be replaced.

They are brought up to date each time the app synchronises. Those that are there are written again if
something in them changed, because a mark can be corrected or arrive late from another phone. There are
as many days as the person chooses, from 2 to 90 counting today, and 8 at first; older files are deleted. Today's file is there too, with `complete` as `false`. A day ends at the
hour chosen in the app, which is not always midnight.

A file only changes when the phone synchronises. If the phone has been off, yesterday's can be
missing or still say `"complete": false`: read it as "not known yet", not as "not done".

```json
{
    "format": "urdimbre day 1",
    "day": "2026-03-04",
    "complete": true,
    "rest": { "paused": "all_but_essential", "reason": "Travel", "also_paused": ["home"] },
    "minimum_day": false,
    "task_of_the_day": { "id": "…", "name": "Paint the door", "done": false, "advanced": true },
    "routines": [
        {
            "id": "…", "name": "Evening check", "area": "Health", "tags": [],
            "from": "2026-03-04", "to": "2026-03-04", "result": "done", "times": 1,
            "marks": [
                {
                    "day": "2026-03-04", "at": "2026-03-04T21:10:05Z",
                    "measures": [{ "name": "Energy", "value": 4, "from": 1, "to": 5 }],
                    "note": "Slept well"
                }
            ]
        }
    ],
    "done": [{ "id": "…", "name": "Call the bank", "tags": ["errands"], "mark": { "day": "2026-03-04", "measures": [] } }],
    "avoid": [{ "id": "…", "name": "Sugary drinks", "times": 0 }]
}
```

- `rest`: only when resting. `paused` is `everything`, `all_but_essential` or, since version 0.3.9,
  `chosen`: only what is in `also_paused`. That has the names of the areas and tags that are paused
  besides, essential things included. What a rest pauses for the whole of its time is not in
  `routines`, unless it was done all the same.
- `minimum_day`: the person chose to do only the essential. The rest is paused, but it stays in `routines`, as `left_out` if it was not done.
- `task_of_the_day`: `advanced` is that it was worked on without finishing it.
- `offered_task`: only in today's file, while no task of the day has been chosen: the `id` and `name`
  of the one that the app offers: the last one that advanced in the seven days before and is still open,
  or else the first one by the person's order, or the most important of the rest when nothing in the order is
  left. The person can put the order first. What the person asked never to offer is left out.
- `routines`: those that could be done that day, between `from` and `to`, `times` times. A weekly one
  is in the seven files of its week, with the same result and marks: do not add them up.
  - `result` is `done`, `missed`, `left_out` (skipped, paused, or changed halfway through, so it does not count) or `open`
    (there is still time).
  - Without `from` and `to`, it is something done that day that belongs to another one, or that is
    counted from the last time it was done.
- `marks`: `day` is the day it counts for and `at` when it was marked, in universal time. They can
  also have `variant`, `measures` and `note`. The name of a
  measure is one line of 40 characters at most. One of a scale has `from` and `to`. Any other number, such as
  72.5 kg, has neither, and can have a `unit`. Until version 0.3.24 there was one number at most, in `quantity`, with its `unit`, next to `measures`.
- `done`: one-off actions done that day.
- `avoid`: what the person wants to avoid, and how many times it happened.
- What has no value is left out. The `id` stays the same if the name changes.

New fields can appear without notice, so ignore the unknown ones. If an existing one changed its
meaning, the number in `format` would change.

## For whoever changes the code

`DayReport.kt`, in `:core`, says what goes in a file, and `SharedDays.kt`, in `:nextcloud-tasks`,
when files are written and deleted. `DayReportTest` and `SharedDaysTest` test them.
