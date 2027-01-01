> **English** · [Español](Datos-y-copias)

Everything here is in Settings, **Data and copies**.

## Coming from Todoist

1. Touch **Import from Todoist** and paste your **API token**, which is in the settings of Todoist, Integrations, Developer.
2. Say what each project becomes: an area, a project, or only its tasks. And what your labels mean.
3. Say how what repeats behaves: a habit expires, and a task that comes back waits.
4. Look at what will be created and touch **Import**.

Nothing changes in Todoist, and the token is not kept. Sections, reminders, comments and what is already completed are not brought. If you do not
like the result, **Remove what I imported** takes it to the trash.

## Copies

| Copy | How |
| --- | --- |
| **Daily, weekly and monthly, on the device** | By itself, in case the data get damaged: the app opens the newest one that is well. It goes away if you uninstall the app |
| **Periodic, outside the app** | **Backups**, **Periodic**. Every day, week or month, in a folder of the device or on your server. It stays there if you uninstall the app |
| **In a file, by hand** | **Backups**, **Save an encrypted copy** |
| **On your server** | The [synchronisation](Synchronisation) |

The two that leave the app are encrypted with a password that you choose: without it they cannot be opened, and nobody can recover it.

For the periodic ones:

1. In **Where**, choose a folder of the phone, of a card or of a disk. Nextcloud is not needed. If you synchronise, it can also be a folder
   of your server.
2. Say how often and how many are kept. Making a new one deletes the oldest of those that this device made, and nothing else.
3. Write the password down and touch **Start making copies**.

Each device has its own. If they cannot be made for several days, Today says so.

To bring one back, **Restore a copy**. It is added to what there is: nothing is deleted.

## Taking your data away

**Export without encryption** leaves a readable file with everything, for other programs. Whoever opens it can read it.

## Password or PIN on opening

It is off. It is set in **Password or PIN on opening**, with at least 4 letters or numbers.

| | What it does | If you forget it |
| --- | --- | --- |
| **Phone** | It is a door: it stops whoever picks up your unlocked phone from entering the app. The widget and the reminders still show tasks | You get in with the fingerprint or the lock of the phone, if you left that on. If not, the app has to be installed again and connected |
| **Computer** | Your data are always encrypted. With the password, besides, they do not open without it | You get in with the **recovery key**, if you kept it. If not, you start again and connect again |

If you do not synchronise, save an encrypted copy first: it is all you would have left. On the computer, write the recovery key on paper.

On the computer you can change two things in that same screen. Before each change it tells you what you lose:

- **Ask also for the key of the system.** On, it takes the password and the key that is kept by Windows or the keyring of Linux. Off, the password is enough, and it has to be long: 12 varied characters or more. In a Linux without a keyring it does not appear, because it would change nothing.
- **Have a recovery key.** If you turn it off, your data are encrypted again and the key you may have written down stops working. If you forget the password, you will only be able to start again.

## Deleting

What you delete stays in the **Trash** for 30 days. Then it is erased for good, also from the daily copies and from your server. **Erase for
good** does it without waiting, and asks what to leave in the statistics: nothing, that something was done without saying what, or only the name. It stays in the weekly and the monthly copy of the device until others take their place, which only happens if you go on using the app. What leaves the app, periodic or by hand, is not changed: what was deleted stays in those copies while they exist. More in the [privacy policy](https://github.com/NOAFS/urdimbre/blob/main/PRIVACY.md).
