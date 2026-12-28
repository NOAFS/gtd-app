# The converter of amounts

Until version 0.3.24 an action could have an «Amount», such as 20 pages, apart from «What to note when doing it». Since
0.3.25 both are the same: each thing to note is a scale or a number, with its unit. The app has nothing to change the
data from before. That is done by `urdimbre-converter`, a program for the computer that is **used once** and goes with the release.

Whoever never used «Amount» does not need it.

## Using it

1. Update Urdimbre on all the devices, and synchronise them.
2. Open the program: `urdimbre-converter` on Linux, `urdimbre-converter.bat` on Windows. It asks for the address of the
   Nextcloud, opens the browser to accept the connection, and asks for the encryption password. For another WebDAV server:
   `urdimbre-converter --webdav <address> <user> [folder]`.
3. It says what it would change, and changes it only after a yes. The devices receive it when they synchronise.

Between the first step and the third, the app opens and works, but without showing the amounts.

## What it does

- «Amount: 20 pages» becomes a number called «Amount», with the unit «pages», 20 as the usual value, and added up in the history. As before, one touch
  notes the usual value. It can be renamed in the app.
- What was noted each time goes to the same day and moment, with the rest of what it had.
- What had an amount and no longer does keeps what was noted, and asks for nothing.
- What is in the trash is left as it is. If it is recovered, the program can be used again: it does not repeat what is done.

It joins the encrypted folder as one more device and only adds changes, so nobody has to install or connect anything again. It keeps
everything in memory and leaves only a copy of how the data were, encrypted with the same password, in the folder where it is run.
A device that has not been updated stops receiving at the first number with decimals, and goes on after updating.

## For whoever changes the code

It is the module `:converter`, which no other uses; `tools/converter-package.sh` makes its packages. `Record.quantity` stays in `:core` without any use:
changes are never rewritten, and without that name those from before could not be read. The data of `ConverterTest` were made by version 0.3.24.
