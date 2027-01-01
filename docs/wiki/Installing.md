> **English** · [Español](Instalar)

You need a phone with **Android 10 or later**. Google services are not needed.

1. Open the [releases](https://github.com/NOAFS/urdimbre/releases) on the phone and download the `.apk` file of the latest one.
2. Open the file. Android asks for permission to install apps from your browser, only the first time.
3. Open Urdimbre and go on with [First steps](First-steps).

It is not on F-Droid or Google Play yet.

## New versions

The app does not look for updates by itself. There are two ways of hearing about them:

- With [Obtainium](https://github.com/ImranR98/Obtainium), add `https://github.com/NOAFS/urdimbre` and allow
  pre-releases, because the versions are still marked that way.
- On GitHub, with **Watch**, **Custom**, **Releases**.

Install the new version over the one you have: your data stay. **If you use several devices, update all of them.** One
that is behind stops synchronising when it finds something it does not know, and goes on after updating.

## If you come from 0.3.16 or earlier

Version 0.3.17 is signed with a new key, so Android does not install it over an earlier one. Only this once:

1. In Settings, **Data and copies**, **Synchronisation and copies**, choose **Save an encrypted copy**, with a password you will not forget.
   Keep the file outside the app, for example in Downloads.
2. If you synchronise, wait until it says **Up to date** and have the encryption password at hand.
3. Uninstall the app and install the new one.
4. Connect to the same folder, or choose **Restore a copy** in Settings, **Data and copies**, **Backups**.

## Checking the file

Each release says the SHA-256 of its file. On a computer, `sha256sum urdimbre-….apk` has to give the same.
