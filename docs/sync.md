# Synchronisation

The app keeps an encrypted copy of everything in a WebDAV folder, such as one in Nextcloud. Each
phone writes its own files there and reads those of the others. There is no server of our own, and
no Google service takes part.

## What is in the folder

```
0001-k3x9ab/                                          one folder per password ("epoch")
    key.age                                           the key, encrypted with the password
    c-<device>-<from>-<to>-<random>.age               changes <from>..<to> of a device
    f-<device>-<to>-<random>.age                      full copy: everything that device knew
    r-<device>-<to>-<random>.age                      the same, but others must read it
```

After moving to another folder, `moved.age` is also there: where the data are now, encrypted.

- Files are never modified. They are uploaded as `.tmp` and renamed when complete.
- A phone deletes only its own files, once two newer full copies hold what is in them. The
  exceptions are the files of a device that has been silent for 90 days, when a full copy already
  has everything in them, and the previous epoch after changing the password.
- When something is erased, the files of a phone that still say it do not wait for a second copy: it
  uploads a new full copy, checks it, and deletes them. See below.
- The epoch with the highest name that has a `key.age` is the good one.

Each data file is lines of JSON, compressed with gzip and encrypted in the
[age](https://age-encryption.org/v1) format. The key is hybrid, ML-KEM-768 with X25519, so that whoever
keeps the files cannot open them one day with a quantum computer. See below. The first line repeats the name and the epoch of the
file, so a file moved or renamed by the server is rejected. The others are changes, as defined in
[`Change.kt`](../core/src/commonMain/kotlin/gtd/core/log/Change.kt).

## Erasing

Changes are never removed, because the numbers of each device have no gaps. What is erased is what
they say: the value becomes null, and a record loses its note, its measures, its quantity and its
variant. Only the place of a deleted area or project stays, an id, so that what was inside goes on being
as private as before.

- 30 days after something is deleted each device erases it by itself, and also the values that another
  one replaced and the records that were taken back. All of them get there without telling each other.
- «Erase for good» writes a change of its own, `erase`, which acts as `delete` and makes every device
  erase it as soon as it arrives, also in what arrives later. Versions before 0.3.15 do not
  know it: they stop, and go on after updating.
- «Erase for good» also asks what stays of what was done. By default a `kept` without a name; with only the name,
  its `named` stops the devices from erasing it later (versions before 0.3.22 do not know it, and erase it); with
  nothing, the `kept` is deleted and the records are cancelled, so only their dates and an id are left in the changes.
- The daily copies on the device are erased too, and the free parts of the files are written over.
- A weekly and a monthly copy are kept as they were, because going back to them is going back to that day. A daily
  copy that is no longer needed becomes the weekly one if the last is a week older, and that one the monthly one in
  the same way. The last ones have no time limit: if nothing changes in the app, they stay, with what was erased.
  They only open if the file and the newer copies are damaged.
  Synchronising then brings what came later, with the orders to erase, so nothing odd reaches the other devices.
- Editing beats deleting, as always. The device that was editing without knowing says the whole thing
  again, because the others may have erased the rest.
- A phone that has given up its place, or is never opened again, leaves its files until the 90 days
  pass. The server may have its own trash and its own copies.

## Moving to another folder

The folder is chosen when connecting and can be changed later. The phone that moves it uploads a full
copy to the new folder, with the same password, checks it, and only then leaves `moved.age` in the
old one. The other devices read it, upload there what they had pending, and go on in the new folder.
Each one deletes its own files from the old folder, which disappears when nobody's are left. After 90
days without news of the rest, or when the person says so, everything in it is deleted except
`moved.age`, so that a device that comes late still finds the way. From then on the folders left by
those devices keep it too. It can be deleted by hand once all have come. If the notice leads to a
folder that is no longer there, the device stops and asks instead of going on alone. Until the notice is written nothing has
changed for anybody, so being cut off at any point either leaves everything as it was or is finished
later. Versions before 0.3.5 do not know the notice: they would put their files back in the old folder.

## Opening the data without the app

With the [age](https://github.com/FiloSottile/age) command, version 1.3 or later, and the password:

```sh
age -d -o key.txt 0001-k3x9ab/key.age          # asks for the password
age -d -i key.txt 0001-k3x9ab/f-….age | gunzip
```

The newest `f-` or `r-` file of each device, plus the `c-` files that follow it, contain
everything. A copy exported to a file opens in one step: `age -d copy.age | gunzip`. Delete
`key.txt` afterwards: whoever has it can read the folder.

The periodic copies are made without asking for the password, so each one is a zip with the key that opens it, locked
with that password:

```sh
unzip urdimbre-2026-12-28-1609-k3x9ab.urdimbre   # key.age and copy.age
age -d -o key.txt key.age                        # asks for the password
age -d -i key.txt copy.age | gunzip
```

The app keeps `key.age` and the public half of the key, which only serves to encrypt. The key is new each time the
password is chosen, and has nothing to do with the one of the folder that is synchronised. Whoever has a copy can try
passwords on it, as with `key.age` in the folder. Each device deletes only the copies that it remembers having made. After writing one it reads it
back, and only if it is the same does it delete the oldest.

## What it protects from

| Who | What they can do |
| --- | --- |
| Whoever runs the server, or steals its disk | See how many devices there are, and the number, size and dates of the files. Not read them, nor create or alter one without it being noticed |
| Somebody with a stolen phone | Read what is on it if they unlock it. Changing the password on another phone makes a new key, so they can no longer read anything new. Their access to the server has to be withdrawn too, in Nextcloud's security settings |
| Somebody with an open phone or computer in their hands | Not change the encryption password, which would leave the owner out: the app asks for the present one. Whoever forgot it confirms with the fingerprint or the lock of the phone, or with the password on opening Urdimbre |
| Somebody listening to the connection | Nothing: only https is accepted |

What it does not protect from:

- **A weak password.** The server can try passwords without limit against `key.age`. Each attempt
  costs 64 MB of memory, and the app suggests six random words, which is out of reach. A password
  chosen by hand may not be.
- **A forgotten password.** Nobody can recover it. With a phone that still works, it can be changed.
- **Old versions kept by the server.** Nextcloud's bin and backups may keep files encrypted with an
  earlier password. Whoever knows that password and gets those files can read them.
- **A server that hides files.** What it hid from everybody could not be noticed. If a phone had
  seen it, the others will say that changes are missing.

## Post-quantum encryption

Somebody can keep today what they will be able to open in some years. This is what is done about it:

| What | How |
| --- | --- |
| The files of the folder | Their key is ML-KEM-768 with X25519: both would have to be broken |
| `key.age`, copies in a file (the periodic ones, besides, as the files of the folder) | They depend only on a password, through scrypt and ChaCha20-Poly1305. There is no public key to break, and trying passwords is not faster in practice. What matters is that the password is good |
| What each device keeps | AES with 256 bits, which a quantum computer does not open either |
| Connections: this folder, Nextcloud Tasks, the daily files and Todoist | TLS 1.3 with X25519MLKEM768 whenever the server can. The programs carry Conscrypt for it, because Android before 18 and Java 21 do not offer it. With «Require post-quantum connections», nothing is sent to a server that cannot. Each device has its own setting |

What is not:

- **The certificates of the servers and the signature of the app.** They are classical. They cannot be
  attacked with something kept from today, only by somebody who already has a quantum computer.
- **The page of Nextcloud where the connection is accepted.** It is opened by the browser.

The first folders have a key that is only X25519, which can still be read. Changing the password makes a
new one and deletes the files that had the old one.

What Nextcloud keeps in its bin or in backups still has the old key.

## When something goes wrong

| What happens | What the app does |
| --- | --- |
| The connection is cut at any point | The next synchronisation looks at what is really there and goes on |
| A file is cut short or damaged | It is rejected whole. Its owner compares sizes every time and contents every week, and uploads it again. In the meantime, the full copies of any device serve |
| The folder is emptied, or goes back to an old backup | Each phone puts back what is missing, also of the others |
| Two phones change things at once | Each has its own files. Conflicts are settled by the rules in `core`, always with the same result |
| A phone's clock is wrong | It does not decide what is read or deleted |
| A backup is restored, or a phone cloned | The copy goes on as a new device, so two different changes never share a number |
| Another phone has a newer version of the app | Reading stops at the first change that is not understood, and goes on after updating. Nothing is dropped |

## Tests

- `./gradlew :sync:jvmTest`: the protocol, with simulated phones that suffer all of the above at
  random. For a long run, `-Plives=5000 --tests '*SyncEngineTest*'`.
- `tools/webdav-test.sh`: against a real Nextcloud and another server, started for the occasion.
- `tools/sync-phone-test.sh 36`: on a virtual phone, with Android's own Keystore and XML parser.
