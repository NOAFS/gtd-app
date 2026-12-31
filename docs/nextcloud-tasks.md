# Tasks in Nextcloud

An option, off by default, that shows the actions in the Tasks app of Nextcloud and in any other
that uses CalDAV. It is turned on in Settings, «Data and copies», «Tasks in Nextcloud», once the app synchronises with a
Nextcloud. Turn it on in only one device, be it a phone or a computer: two would mark twice what is ticked there.

## It is not encrypted

Everything else that the app sends is encrypted; this list is not, because then nobody else could
show it. Whoever runs the server, and whoever gets into the account, can read the name, the
day, the importance, the notes and the project or area of the actions in it. They can also
tick those actions and add things to the inbox, as the person would from Nextcloud.

Everything goes unless the person says otherwise, before turning it on or later. Three switches keep out the
routines, what cannot be done yet and the notes. Areas can also be kept out, and what was in one stays out if it is deleted.
Who had it on before 0.3.37 goes on sending only what they had accepted until they change it in that screen.

- The app asks before sending anything, for one account. If the phone is later connected to another
  server, the option turns itself off.
- Turning it off deletes the list from the server for good, without going through the trash.
- An action that stops being shared, or that is done more than a week ago, goes to the trash of
  Nextcloud, which empties itself, by default after 30 days. It can be emptied by hand there.
- Copies of the server made in between keep what there was.
- If the app is uninstalled without turning it off, the list stays. Turning it on again finds it, and
  turning it off then deletes it.

## What goes and what comes back

| In the app | In Nextcloud |
|---|---|
| One-off action that can be done now | A task, with its day but not its time |
| One-off action that waits, is paused, is for later or has another before it in its project | The same, if «What you cannot do yet» is on |
| Routine | Its next time, with the last day on which it can be done, if «Routines» is on |
| Routine that is paused with no end, and what the person wants to avoid | Nothing |
| Done | Ticked, during a week. A routine, until the day ends |
| Inbox | Nothing |

The app is in charge: the list is rewritten to match it, so a name or a date changed in Nextcloud
goes back to what it was. What is lost there (reminders, subtasks, percentages) was never in the app.
Two things do come back:

- Ticking or unticking a task does the same in the app.
- A task added to that list goes to the inbox of the app, and two minutes later it is removed from
  the list. If it is ticked or repeats, it is left alone.

Each time of a routine is a task of its own there. Ticking it does that time in the app, and the next one appears:

- Ticked before its day, it counts as done on the day it was ticked. Ticked when the next one had already begun, it
  counts for its own day.
- What is done several times a week counts once a day, so a second tick on the same day is taken back.
- What there is to note takes its usual value. The rest is left blank, and can be noted in the app.

Deleting the whole list in Nextcloud turns the option off; nothing is deleted in the app.

It is brought up to date each time the app synchronises. If nothing has changed, that costs one small
request.

## For whoever changes the code

`:nextcloud-tasks` has no Android code. `VTodo.kt` writes and reads iCalendar, `CalDavList.kt` talks
to the server and `SharedTasks.kt` decides. The list is
`remote.php/dav/calendars/<user>/urdimbre-tasks/` and each task has the UID `<action>@urdimbre`, or
`<action>-<first day of the occasion>-<which of its times>@urdimbre` in a routine. `Agenda.nextTime` says which one is next.

- `./gradlew :nextcloud-tasks:jvmTest`: with a list in memory, including 150 invented lives in which
  the network fails halfway.
- The same with `-Pnextcloud=http://localhost:8088,user,password`: against a Nextcloud **for tests**.
  It deletes the list of that account.
- `tools/nextcloud-phone-test.sh 36`: with the app on a virtual phone and the [assistant](assistant.md).
