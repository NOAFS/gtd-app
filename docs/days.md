# The record for other programs

An option, off by default, that leaves one file for each day in the server, so that a program of the
person (a summary, a dashboard, a spreadsheet) can read what the day was like. It is turned on in
Settings, «Data and copies», «Record for other programs», once the app synchronises with Nextcloud
or any WebDAV server. Turn it on in only one phone: it includes what was marked on the others.

## It is not encrypted

Everything else that the app sends is encrypted; these files are not. Whoever runs the server, and
whoever gets into the account, can read them.

- What is noted with numbers, quantities included, the notes and the reasons for resting stay out unless each is turned
  on. Whole areas can be kept out.
- The app asks before sending anything, for one account. If the phone is later connected to another
  server, the option turns itself off.
- Turning it off, or changing the folder, deletes the files that the app wrote. The server may keep
  them in its trash and in its own copies.
- When what is shared changes, the last 8 days are written again and the older files are deleted.
- What is moved to an area that is kept out, or deleted, also goes from the files that are there.
- If the app is uninstalled without turning it off, the files stay.

## The files

They are called `2026-03-04.json` and are in the chosen folder, which cannot be the encrypted one.
Use a folder only for this: a file there with one of those names would be replaced.

They are brought up to date each time the app synchronises. Those that are there are written again if
something in them changed, because a mark can be corrected or arrive late from another phone. Files
are deleted after 30 days. Today's file is there too, with `complete` as `false`. A day ends at the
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
  also have `variant`, `quantity` with its `unit`, `measures` and `note`. The name of a
  measure is one line of 40 characters at most.
- `done`: one-off actions done that day.
- `avoid`: what the person wants to avoid, and how many times it happened.
- What has no value is left out. The `id` stays the same if the name changes.

New fields can appear without notice, so ignore the unknown ones. If an existing one changed its
meaning, the number in `format` would change.

## For whoever changes the code

`DayReport.kt`, in `:core`, says what goes in a file, and `SharedDays.kt`, in `:nextcloud-tasks`,
when files are written and deleted. `DayReportTest` and `SharedDaysTest` test them.
