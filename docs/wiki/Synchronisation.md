> **English** · [Español](Sincronizacion)

Your devices keep in step through a folder in **your Nextcloud or any WebDAV server**. Everything leaves the phone encrypted: the
server keeps files that it cannot read. The app works the same without it.

## The first device

1. In Settings, **Data and copies**, **Synchronisation and copies**, write the address of your Nextcloud and touch **Connect**.
2. The browser opens. Log in, accept, and come back to the app.
3. Choose the folder, if you do not like the one it offers.
4. Write the **encryption password** down on paper. The app suggests six random words.

> [!WARNING]
> Nobody can recover the encryption password, not even the app. You will need it to add another device or to get your data back if you lose the
> phone.

For another WebDAV server, touch **Use another WebDAV server** and give its address, user and password. It has to be `https`.

## The others

Do the same with **the same folder** and the same password. What was on that device is added to the rest. The first time it
copies the look of the others and offers their calendars; from then on each one has its own.

## When it synchronises

After each change, when you open the app, and every hour in the background if Android allows it. If something goes wrong, Today says so. Two devices
can be used without connection at once: their changes are joined afterwards, without asking.

## Changing things

- **The folder** can be moved from the app, with the data inside. The other devices follow it by themselves, and a new one looks for it when it is connected. Do not move it by hand in Nextcloud.
- **The encryption password** can be changed, by writing the present one or confirming that it is you. The other devices will ask for the new one.
- **If you lose a device**, change the encryption password from another one, and remove the lost one in Nextcloud, in Security.

## Post-quantum encryption

The key of your data is protected against the quantum computers that may exist one day. If your server can, the connection is too, and you can
require it. If your folder is from before version 0.3.15, change the encryption password to have it. What it protects from, and what it does not, is explained in [the technical document](https://github.com/NOAFS/gtd-app/blob/main/docs/sync.md).
