# Privacy policy of Urdimbre

*[En español](PRIVACIDAD.md). Last changed on 26 December 2026.*

Urdimbre is a personal-management app, free software, published by [NOAFS](https://github.com/NOAFS).
**Whoever publishes the app receives none of your data.** There is no account, server of our own, advertising,
statistics of use or tracking.

## What the app keeps, and where

What you write and mark (tasks, habits, areas, goals, notes and records, which may be about your health if you
write that) stays in the storage of the app on your phone or computer, with its daily copies. Android does not
let other apps read it, and the app does not let Android take it to a backup in the cloud.

If the app closes by itself, it keeps the reason on the device for you to read. It is not sent to anybody.

## What leaves the device, only if you turn it on

| What | Where to | How |
| --- | --- | --- |
| Synchronisation | The Nextcloud or WebDAV server that you choose | Encrypted on the device before leaving. The server cannot read it, and neither can we |
| Tasks in Nextcloud | Your Nextcloud | Without encryption beyond the connection: whoever runs the server can read the tasks that you share |
| Record for other programs | Your server | The same. Notes and numbers stay out unless you turn them on |
| Import from Todoist | Todoist | The app only reads, with the token that you give it. It is not kept |

All the connections are https. Each server has its own privacy policy, and what it keeps is between it and you.
What you share or export yourself goes where you send it.

## Permissions

- **Calendar**: only if you want to see the appointments of the day. They are read on the device, and never kept or sent.
- **Notifications, exact alarms and starting with the phone**: only for the reminders that you set.
- **Internet**: only for what the table above says.

## Keeping it and deleting it

Your data are kept until you remove them. What you delete leaves the screens, and the bin shows it for 30 days. It is
also kept after that in the history of changes that the app needs so that your devices agree, on the device and
encrypted in your server. To erase it for good, uninstall the app, which deletes everything that it keeps on the
device, and delete the encrypted folder. In your server,
turning off «Tasks in Nextcloud» or the «Record for other programs» deletes their files.
Your server may keep copies of its own.

## Questions

Open an issue in <https://github.com/NOAFS/gtd-app/issues>. It is public, so do not write private data there.
If this policy changes, its history can be read in the same place.
