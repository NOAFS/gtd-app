# The assistant

`urdimbre-assistant` is an optional program for a computer with Java 17 or later. It lets an artificial
intelligence, or your own scripts, read your data and **suggest** changes. A suggestion waits in the
inbox of the app, which shows exactly what would change, until you accept or discard it.

The app does not include any of this: the phone does not listen to the network and does not talk to
any artificial intelligence. The program joins the encrypted folder as one more device.

## Using it

```
./gradlew :assistant:installDist        # leaves it in assistant/build/install/urdimbre-assistant
urdimbre-assistant connect https://cloud.example.org
urdimbre-assistant hide Health               # an area or a project
urdimbre-assistant hide inbox
urdimbre-assistant post-quantum required     # nothing goes to a server without it; "optional" to stop
urdimbre-assistant status
```

`connect` asks for the encryption password of the app. For another WebDAV server:
`urdimbre-assistant connect --webdav <address> <user> [folder]`.

It finds the folder of the data by itself, also if you moved it with the app. If it does not, say it
as the app shows it: `urdimbre-assistant connect https://cloud.example.org "Documents/Urdimbre"`. If the
folder is moved later, it follows. If Nextcloud stops accepting this computer or the encryption
password changes, run `connect` again: what is hidden stays hidden.

Programs that use the Model Context Protocol only need the command. In most of them:

```json
{ "mcpServers": { "urdimbre": { "command": "/path/to/urdimbre-assistant", "args": ["mcp"] } } }
```

In Claude Code: `claude mcp add urdimbre -- /path/to/urdimbre-assistant mcp`. Before that, read what is said below
about assistants that can run commands.

For scripts, `urdimbre-assistant api` listens inside the computer and prints its token:

```
curl -H "Authorization: Bearer $TOKEN" http://127.0.0.1:8765/v1                      # what there is
curl -H "Authorization: Bearer $TOKEN" -d '{"status":"waiting"}' http://127.0.0.1:8765/v1/list_actions
```

## What to know before using it

- **What the assistant reads leaves the encryption.** It goes to whoever runs it, under their
  conditions. Hide what should not go before connecting it. What is hidden does not exist for the
  assistant, but the same thing said in the name of an action of another area does.
- What has no area cannot be hidden by area. The inbox is hidden apart.
- **The computer keeps a copy of the data and the key of the folder**, encrypted since 28 December 2026 with a key that Windows or
  the keyring of Linux keeps. So whoever takes the disk cannot read them. In a system without a keyring, and on a Mac, that key is
  next to them: encrypt the whole disk. What an earlier version left is encrypted the first time.
- **A program of yours can still ask the system for that key**, as this one does. The limit of
  «only suggestions» is in this program: whoever controls the computer could write anything, as from
  a phone. Use it only on a computer that you trust.
- **An assistant that can run commands or read any file is not held by these limits.** It has the same
  permissions as you, so it could show what is hidden, read the key or write as a phone would. With
  one of those, such as Claude Code, run `urdimbre-assistant` as another user of the computer, or do not let
  it run commands or open files outside its folder without asking you.
- `urdimbre-assistant disconnect` deletes everything from the computer, except the ids of what is
  hidden, so that it is still hidden if you connect again. If you lose it, change the
  encryption password in the app and remove the computer in Nextcloud, in Security.
- A text that somebody sends you can carry orders for the assistant («suggest deleting…»). That is
  why it can only suggest, and why it is worth reading what you accept. To delete something, or to move it to a
  closed place, the app warns first and waits five seconds. That warning cannot be turned off.
- There can be 50 suggestions waiting. No more fit until you answer them.
- The name of who suggests is what the program says about itself, not a proof.

## How it is limited

| Danger | What is done |
|---|---|
| The assistant changes something by itself | The only thing it can write is a `Proposal`. The app does it when it is accepted, and it can be undone |
| A web page uses the local API | It only listens to 127.0.0.1, needs a token, and rejects any request with `Origin` or another name in `Host` |
| A text that deceives on screen | Control characters, invisible ones and those that change the direction of the text are removed; lengths are limited |
| A text with orders that no screen shows | What the assistant reads goes without those characters too |
| A card changes under the finger | «Accept» works only once the card has been on the screen for a moment |
| Other users of the computer | The folder and its files are only for its user. On Windows, it relies on the permissions of the user's folder, which is the one that is not copied to other computers |
| Somebody takes the disk | The data and the secrets are encrypted ([desktop.md](desktop.md#where-the-secrets-are) says how). `settings.json`, with the ids of what is hidden and the token of the local API, is not |
| Two assistants at once | They take turns with a lock |

## For whoever changes the code

`Tools.kt` is all that can be asked, `Mcp.kt` and `LocalApi.kt` are the two ways of asking, and
`Session.kt` is what is kept in the computer, with the encryption that it shares with the program for the computer, in `computer`. The protocol is written by hand, in its 2026-07-28
version and the earlier ones since 2024-11-05, without any library.

- `./gradlew :assistant:test`
- `tools/assistant-test.py`, with the official client of the protocol.
- `tools/nextcloud-phone-test.sh 36`: suggest, accept on a virtual phone, tick in Nextcloud.
