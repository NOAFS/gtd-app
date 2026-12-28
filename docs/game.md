# The connection with a game

An option, off by default, that lets a game on the same phone read how much was done each day, so that
something in it can grow. Urdimbre can also read how the hero and the village of the game are. It works
inside the phone, without internet, a server or Google services, and neither app changes anything of the other.

This document is the contract: a game can be made from it alone. `FakeGame.java`, in `app/src/shared-test`,
is a small game side written only from it, and can be copied.

The person turns it on in Settings, «Features», «Connection with a game». Only one game can be connected.

## Summary

| | Urdimbre | The game |
| --- | --- | --- |
| Package | `io.github.noafs.urdimbre` | Any |
| Address of its `ContentProvider` | `content://io.github.noafs.urdimbre.game` | `content://<package of the game>.urdimbre` |
| Methods | `pair_start`, `pair_finish`, `pair_status`, `days` | `state` |

Everything goes through `ContentProvider.call(method, null, extras)`, with a `Bundle` each way. The other
operations (`query`, `insert`, `update`, `delete`) do nothing. Every `Bundle` has `version`, an `int` that is `1`.
An answer has either what was asked for or `error`. Ignore what you do not know: there can be new things.

## What the game has to declare

```xml
<queries>
    <package android:name="io.github.noafs.urdimbre" />
</queries>

<application>
    <!-- Any activity of the game. Without this filter, Android hides the game from Urdimbre. -->
    <activity android:name=".ConnectActivity" android:exported="true">
        <intent-filter>
            <action android:name="io.github.noafs.urdimbre.action.GAME" />
            <category android:name="android.intent.category.DEFAULT" />
        </intent-filter>
    </activity>
    <provider
        android:name=".StateProvider"
        android:authorities="${applicationId}.urdimbre"
        android:exported="true" />
</application>
```

The provider is exported without a permission: one of the kind `signature` would not work, because the two
apps can be signed with different keys. So **each provider has to look at who calls** (see below).

Call Urdimbre from a thread that is not the main one, and with
`ContentResolver.acquireUnstableContentProviderClient`. With the usual client, Android closes the app that
asks if the one that answers closes. If the client is `null`, Urdimbre is not installed or the option is off.

## Who calls

Each app keeps, when connecting, the name of the package of the other one and the SHA-256 of its signing
certificate, and checks both **on every call**, when answering and before asking:

1. When answering, the name comes from `ContentProvider.getCallingPackage()`, which Android verifies. It has to be
   the only package of `Binder.getCallingUid()`.
2. The certificate comes from `PackageManager.getPackageInfo(name, GET_SIGNING_CERTIFICATES).signingInfo`. The one
   kept has to be in `signingCertificateHistory`, whose last one is the present one. An app with several signers at
   once is refused.
3. Before asking, `PackageManager.resolveContentProvider(address)` has to belong to that package.

F-Droid, Google Play and GitHub can sign the same app with different keys. Going from one to another means
installing it again, and so connecting again. The same goes for a test build of the game.

## Connecting

It is done once, and the person confirms it in both apps.

1. In Urdimbre, the person touches «Connect a game». For ten minutes, or until they cancel, a game can ask.
2. In the game, the person chooses to connect with Urdimbre. The game makes a new pair of keys for ECDH on the curve
   P-256 (`secp256r1`) and 16 random bytes, `nonce`. It calls **`pair_start`** with:
   - `commitment`, 32 bytes: `SHA-256("urdimbre game 1 commitment" ‖ key ‖ nonce)`, where `key` is its public key as
     `PublicKey.getEncoded()` gives it (X.509 `SubjectPublicKeyInfo`, DER).

   The answer has the `key` and the `nonce` of Urdimbre, of the same kinds.
3. The game calls **`pair_finish`** with its `key` and its `nonce`. Urdimbre checks that they are those of the
   commitment. The answer has `state`, which is `waiting`. Each `pair_start` serves for only one `pair_finish`.
4. Both work out the keys and the code:

   ```
   shared     = ECDH(own private key, public key of the other)            the 32 bytes of the x coordinate
   transcript = SHA-256(commitment ‖ game key ‖ game nonce ‖ Urdimbre key ‖ Urdimbre nonce)
   secret     = HMAC-SHA-256(key = transcript, shared)
   to game      = HMAC-SHA-256(key = secret, "urdimbre game 1 to game" ‖ 0x01)
   to urdimbre  = HMAC-SHA-256(key = secret, "urdimbre game 1 to urdimbre" ‖ 0x01)
   code       = first 8 bytes of SHA-256("urdimbre game 1 code" ‖ transcript),
                as a positive big-endian number, modulo 1,000,000, with six digits
   ```

   `‖` is one after the other, and the texts are in UTF-8. It is HKDF with SHA-256, with one block for each key.
5. The two apps show the code. The person sees that it is the same and accepts in both. Until then, the
   game must not keep the keys as good, and Urdimbre answers `not_paired` to `days`.
6. The game can call **`pair_status`**, for example every two seconds while its screen is open. `state` is `waiting` or
   `accepted`. If the person cancels or the time ends, the error is `not_pairing`.

The commitment is there so that nobody can look for a key that gives the same code: whoever wanted to would have to
choose it before seeing the other one.

**Keeping the keys.** Each app keeps them encrypted with a key of Android Keystore that never leaves the phone, and out
of the backups of Android. Keystore itself cannot do ECDH before Android 12, so the agreement is made with the
usual `KeyPairGenerator` and `KeyAgreement`, and the private key is not kept. These keys have nothing to do with those that Urdimbre
uses to synchronise.

## Encryption

What each app tells goes in `data`, an array of bytes:

```
data = iv (12 random bytes, new each time) ‖ AES-256-GCM(key, iv, JSON in UTF-8) with its tag of 16 bytes
additional data = "urdimbre game 1 " ‖ method ‖ request
```

The key is `to game` for `days` and `to urdimbre` for `state`. `request` is 16 random bytes that whoever asks sends
each time: an answer only serves for its question. If it cannot be decrypted, take it as an error and show
nothing.

Android already keeps other apps from seeing these calls. The encryption is a second barrier, in case the check of
who calls failed one day, and it makes a game that was uninstalled ask the person again. It does not protect
from somebody who has root on the phone.

## `days`: what the game reads

Send `request` and, if you want, `days`: how many, from 1 to 30. Without it, 30. The answer has `data`, with:

```json
{
    "format": "urdimbre game days 1",
    "today": "2026-03-05",
    "levels": [
        { "id": "essential", "name": "Essential" },
        { "id": "important", "name": "Important" },
        { "id": "improvement", "name": "Optional" }
    ],
    "tags": [
        { "id": "0b6f2c1e-7d54-4a4e-9f0a-3c1d5e8a9b21", "name": "Meditation" }
    ],
    "days": [
        {
            "day": "2026-03-04",
            "complete": true,
            "resting": false,
            "updated": "2026-03-05T07:12:44.120Z",
            "counts": {
                "essential": { "planned": 4, "done": 3 },
                "important": { "planned": 2, "done": 2 },
                "improvement": { "planned": 0, "done": 0 }
            },
            "tagCounts": {
                "0b6f2c1e-7d54-4a4e-9f0a-3c1d5e8a9b21": { "planned": 1, "done": 1 }
            }
        },
        {
            "day": "2026-03-05",
            "complete": false,
            "resting": false,
            "updated": "2026-03-05T18:40:02.310Z",
            "counts": {
                "essential": { "planned": 4, "done": 1 },
                "important": { "planned": 1, "done": 0 },
                "improvement": { "planned": 1, "done": 1 }
            },
            "tagCounts": {
                "0b6f2c1e-7d54-4a4e-9f0a-3c1d5e8a9b21": { "planned": 1, "done": 0 }
            }
        }
    ]
}
```

- `today`, `day`: dates of Urdimbre, where the day changes at the hour that the person chose, 4:00 if they did not. Use
  `today` instead of the clock of the phone.
- `levels`: always these three `id`, from the most important to the least, which never change. `name` is what the person calls
  them now, only to be shown.
- `tags` and `tagCounts`: only if the person shares some tag. See «Tags» below.
- `days`: from the oldest to today, without gaps, also before the person used the app.
- `complete`: whether the day had ended. Today's is there with `false`.
- `resting`: whether a rest or holidays were on, of any kind. The reason is not told.
- `updated`: when something of that day changed for the last time, its `tagCounts` included, in universal time (ISO 8601, with or without fractions). It
  always goes forward. On the first reading it is the moment of connecting. A day also changes when it ends.
- `counts`: `planned` is how many things there were to do, and `done` how many of them were done. `done` is never more than `planned`.

### How it is counted

- **Each thing counts once**: on the day it was done or, if it was not, on the last day it could be.
  Adding up the days never counts anything twice.
- Something to do three times a week adds one to each day on which it is done. What is missing when the week ends goes to
  its last day. Until then it is not in `planned`.
- What is done late leaves the day on which it was missing and goes to the day on which it was done.
- A task without a date only counts when it is done. One with a date that has not come does not count yet.
- What was skipped, what waits for somebody, what a rest pauses and, on a day of only the essential, everything else do not count. If
  something paused is done all the same, it counts as planned and done. Nor does what is missing in the
  week or month in which a routine changes its days or its times: what was done then does count.
- Habits to avoid do not count, because there is nothing to do.

### Tags

The person can choose, one by one, tags that the game can read, for example so that what is done with «Meditation» feeds a craft of
the hero. None is shared until then. Of the others nothing goes out, not even that they exist.

- `tags` has those that are shared now: an `id`, which is only to tell them apart and never changes, and the present `name`, only to be shown.
- `tagCounts`, in each day, has all the tags of `tags` by their `id`, also those with nothing that day, as `{ "planned": 0, "done": 0 }`.
  They are counted with the same rules as the levels.
- **Without any shared tag, both fields are missing**, as in an Urdimbre from before there were tags. A game that does not know them
  goes on the same. Nobody has to connect again.
- **Do not add tags to each other, or to the levels.** Something with two shared tags counts in both, and everything in a tag is already
  counted in its level. What has no shared tag is only in the levels.

What happens with the days already read:

| What the person does | In the answer | In the game |
| --- | --- | --- |
| Begins to share a tag | It is in `tags` and in the 30 days, counted from the first one. `updated` changes in the 30 | Replace the 30 days: there is the past of the tag |
| Stops sharing it, or deletes it | It goes from `tags` and from the 30 days. `updated` changes in the 30. Which of the two it was is not told | **Missing is «no longer known», not zero.** Keep the counts of that tag that you had, and do not add to them |
| Shares it again, or takes it out of the trash | The same `id` is back, with its 30 days | Go on with it, replacing those days |
| Renames it | The same `id` with another `name`. `updated` does not change | Take the names from `tags` each time |
| Puts it on something, or takes it off | The past of that thing changes too, because Urdimbre does not keep since when it has a tag. `updated` changes in the days whose counts change | Replace those days |
| Deletes it and makes another one with the same name | Another `id`, which is not shared until it is chosen | It is another tag |
| Disconnects the game | Nothing is shared any more, and the choice is forgotten | After connecting again, the tags have to be chosen again. Their `id` is the same |

So, when replacing a day, replace `counts` whole, and in `tagCounts` only the tags that come in it.

### Days change afterwards

A mark can be corrected, undone or arrive late from another device. **Read the 30 days each time, and replace what you had of
each one whose `updated` is another.** Work out what the game gives from what is kept of each day, and do not add up what is new.
The changes that can surprise are:

- Changing the level or the tags of a task changes them also in the past, because Urdimbre only keeps the present ones.
- Deleting a task takes it out of its days. Finishing a project, or pausing it, does not touch what was already done.

What is older than 30 days can no longer be corrected: take it as final.

The names of what is done, notes, areas, values, moods and reasons never go out. Of the tags, only those that the person shares. How much each level is worth is decided in the game.

## `state`: what Urdimbre reads

Urdimbre calls it when the person opens the screen of the connection, and only shows it there. It sends `request`.
The game checks who calls and answers with `data`, with:

```json
{
    "format": "urdimbre game state 1",
    "updated": "2026-03-05T18:41:00Z",
    "hero": { "name": "Ana", "level": 3, "progress": 0.5 },
    "village": { "name": "Green Valley", "level": 2, "buildings": 7 }
}
```

- All except `format` can be left out, and what is missing is not shown.
- `level` and `buildings` are whole numbers from 0, and `progress` is how much of the way to the next level is done, from 0 to 1.
- Names are cut to 60 characters, on one line. `updated` is not shown for now.
- `data` can have 64 KB at most, and the answer has to come in 5 seconds. Have it ready, without working it out then.

## Errors

| `error` | When | What to do |
| --- | --- | --- |
| (no client) | Urdimbre is not installed, or the option is off | Go on without it. Say how to connect |
| `not_paired` | Whoever calls is not the app connected, or its signature is another | Stop asking, and offer to connect again |
| `not_pairing` | Nobody has begun to connect in Urdimbre, it was cancelled or the time ended | Ask the person to touch «Connect a game» |
| `busy` | Another app has already asked to connect | Ask the person to cancel in Urdimbre and begin again |
| `bad_request` | Something is missing, has another size or does not match the commitment | It is a mistake in the game |
| `not_ready` | The data are still being read, or Keystore does not answer | Try again later |
| `failed` | Something unexpected | Try again later |

The game uses the same names in `state`: `not_paired` if whoever calls is not Urdimbre as it was when connecting, and `not_ready`.
Take an unknown error as `failed`. None of them says more to an app that is not connected.

A game that finds an error keeps what it had. No day is lost if it reads again within 30 days.

## Disconnecting

Each app disconnects by itself: it deletes the keys and what it kept of the other one. The other finds out on the next call.
Urdimbre also turns its provider off, so Android no longer lets anybody call it. What the game had already read stays in the game.

If the game is uninstalled, Urdimbre says so in that screen and goes on the same. After installing it again, its keys are
gone, so the person has to disconnect in Urdimbre and connect again.

## If it changes

New fields can appear without notice. If an existing one changed its meaning, the number in its `format` would change,
and if the way to connect or encrypt did, `version` and the `1` in the texts above.

## For whoever changes the code

`GameDays.kt`, in `:core`, counts and says what goes out. In `:app`, `GameProvider.kt` is the door, `GameLink.kt` decides who can
read and `GameCrypto.kt` agrees on the keys and encrypts. `GameDaysTest` and `GameLinkTest` test them, and `tools/game-test.sh`
does it on virtual phones with another app, connected and not.
