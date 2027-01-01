> **English** · [Español](Ordenador-y-otros-programas)

## The program for Windows and Linux

The same app in a window. It joins your encrypted folder as one more device, so it needs [synchronisation](Synchronisation). For now it is not among the releases: it is [built from the code](https://github.com/NOAFS/urdimbre/blob/main/docs/desktop.md).

In a wide window, the menu is always at the left and touching a task opens it beside the list, without leaving it. To mark it as done, touch its circle. A tablet does the same.
The right button of the mouse shows the options of a task.

Your data are kept encrypted on the computer, and you can also ask for a [password on opening](Data-and-copies#password-or-pin-on-opening).

It is up to date five seconds after each change. These come turned on, and are turned off in Settings, **Features**:

- **Reminders**, while the program is open, even if it is minimised. If your phone also reminds you, both will come, unless you have already done it.
- **Appointments of the day**, read from the calendars of your Nextcloud. It never changes anything in them or keeps them.

| Keys | What they do |
| --- | --- |
| Ctrl+N | Note something |
| Ctrl+Enter | Save what was noted |
| Ctrl+F | Search |
| Ctrl+1 to Ctrl+4 | Change tab |
| Ctrl+plus, Ctrl+minus, Ctrl+0 | Bigger, smaller, usual size |
| Esc | Go back |

## Tasks in Nextcloud

It shows your actions in the Tasks app of Nextcloud, and in any other that uses CalDAV. If you tick one there, it is ticked in the app, and
what you add goes to the inbox. Of each routine, its next time is shown. Everything goes, also the notes, except what you turn off: the routines,
what you cannot do yet, the notes or the areas that you choose. [How it works](https://github.com/NOAFS/urdimbre/blob/main/docs/nextcloud-tasks.md).

## Record for other programs

It leaves a file for each day in your server, so that a summary or a dashboard of yours can read it.
[What is in the files](https://github.com/NOAFS/urdimbre/blob/main/docs/days.md).

> [!IMPORTANT]
> Tasks in Nextcloud are **not encrypted**, because otherwise other programs could not read them. The record is encrypted with a password that is
> only for its files and that you put in the other program; you can turn that off. Both options are off, you choose which areas stay out,
> and each is turned on in only one device. The record is only on the phone.

## Connection with a game

A game on the same phone can read how many things you did each day, without internet and without seeing what they were. You can also choose tags for it to read how many you did of each one. It is off, and you connect it by
comparing a code. It is in **Settings**, **Features**. [How a game connects](https://github.com/NOAFS/urdimbre/blob/main/docs/game.md).

## An assistant that suggests

The app has no artificial intelligence. If you want one, `urdimbre-assistant` is a separate program for the computer: the AI that you choose can read
what you allow and **suggest** changes. Each suggestion waits in the inbox until you accept or discard it. If it is to delete something or move it to a closed place, the app warns you and waits five seconds. What it reads leaves the encryption, so
read first [what to know before using it](https://github.com/NOAFS/urdimbre/blob/main/docs/assistant.md).

## Links

From a note or another app, these addresses open Urdimbre:

```
urdimbre://today    urdimbre://next    urdimbre://areas    urdimbre://review
urdimbre://capture?text=Buy%20milk
```

**Copy link**, in the menu of an action, a project or a goal, gives its own.

Another two add something or mark it as done. They always ask first, because anybody can write a link:

```
urdimbre://new?text=Buy%20milk&due=2027-01-31&time=18:00
urdimbre://done/…
```

The date and the time are optional. The second one takes what comes after `action/` in the copied link of the action.
