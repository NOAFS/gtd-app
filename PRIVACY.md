# Privacy policy of Urdimbre

*[En español](PRIVACIDAD.md). Last changed on 30 December 2026.*

Urdimbre is a personal-management app, free software, published by [NOAFS](https://github.com/NOAFS).
**Whoever publishes the app receives none of your data.** There is no account, server of our own, advertising,
statistics of use or tracking.

## What the app keeps, and where

What you write and mark (tasks, habits, areas, goals, notes and records, which may be about your health if you
write that) stays in the storage of the app on your phone or computer, with the copies it makes by itself. Android does not
let other apps read it, and the app does not let Android take it to a backup in the cloud. On the computer they are encrypted, with a key that Windows or the keyring
of Linux keeps. In a Linux without a keyring the key is next to the data, and there only a password on opening protects them.

If the app closes by itself, it keeps the reason on the device for you to read. It is not sent to anybody.

## What leaves the app, only if you turn it on

| What | Where to | How |
| --- | --- | --- |
| Synchronisation | The Nextcloud or WebDAV server that you choose | Encrypted on the device before leaving. The server cannot read it, and neither can we |
| Periodic copies | The folder of the device or of your server that you choose | Encrypted on the device with a password of yours, which the app does not keep |
| Tasks in Nextcloud | Your Nextcloud | Without encryption beyond the connection: whoever runs the server can read the tasks that you share, with their notes unless you turn them off. You choose whether routines and what you cannot do yet go too |
| Record for other programs | Your server | Encrypted with a password that you give to the other program, unless you turn that off. Notes and numbers stay out unless you turn them on |
| Connection with a game | A game on the same phone that you accept | Encrypted, without internet. Only how many things there were to do and were done each day by level and by the tags that you choose one by one, the names of those levels and tags, whether you were resting and when it changed |
| Import from Todoist | Todoist | The app only reads, with the token that you give it. It is not kept |

The program for the computer does one more thing, and this one is on until you turn it off in Settings, About: once a day
it asks GitHub which is the latest version. It sends nothing of yours, but GitHub sees the address of your connection,
as when you visit its page. The app for Android does not do it.

The program for the computer also reads the appointments in the calendars of your Nextcloud, if you synchronise with one, to show them in Today. It only
reads them, does not keep them, and it can be turned off in Settings, Features.

All the connections with a server are https. Each server has its own privacy policy, and what it keeps is between it and you.
What you share or export yourself goes where you send it.

## Permissions

- **Calendar**: only if you want to see the appointments of the day. They are read on the device, and never kept or sent. Only the names and accounts of the calendars that you hide are kept with your data, so that a new device begins the same.
- **Notifications, exact alarms and starting with the phone**: only for the reminders that you set.
- **Fingerprint and lock of the phone**: only to open the app, if you turn that on, or to confirm that it is you. Android
  checks it, and the app only learns whether it was right.
- **Internet**: only for what the section above says.

## Keeping it and deleting it

Your data are kept until you remove them. What you delete stays in the trash for 30 days, and then it is erased from the
device, from its seven daily copies and, the next time it synchronises, from your server. «Erase for good», in the
trash, does it without waiting. Each device also keeps a weekly and a monthly copy, in case its data get damaged: what
was erased stays there until another copy takes their place. With normal use that is two months at most; if you stop using
the app, they stay as they are, with no time limit. The earlier texts of what you edit, and what was noted in a mark that you undo, are
erased between 30 and 40 days later. What stays is that something was done on a day, without its name or its notes,
for the statistics. «Erase for good» also lets you leave nothing in the statistics, or keep only its name.

A device that does not open the app, or does not synchronise, keeps what it had until it does. The files that you export
are yours to delete. Of the periodic copies, the app removes the oldest and leaves as many as you say; what was erased stays in
them while they exist, and if you turn the copies off or uninstall the app they stay where they are until you delete them. To remove everything, uninstall the app and delete the encrypted folder. In your server, turning off «Tasks in Nextcloud» or the «Record for other programs» deletes their files.
Your server may keep copies of its own.

## Questions

Open an issue in <https://github.com/NOAFS/urdimbre/issues>. It is public, so do not write private data there.
If this policy changes, its history can be read in the same place.
