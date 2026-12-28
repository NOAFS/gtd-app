# Signing the versions

Android only updates an app with another one signed with the same key. Whoever loses it cannot update the app
of anybody any more, and whoever takes it could pass off an app of theirs as this one. So one person keeps it,
and neither the repository nor those who write the code, an AI included, ever have it.

## Making it, once

1. On a computer of one's own, `tools/make-key.sh`. It asks for a password and leaves a folder, `urdimbre-key`.
2. Keep `urdimbre.p12` in two places, such as an encrypted USB stick and another computer, and the password in a
   password manager.
3. In GitHub, Settings, Environments, New environment: `release`. There:
   - «Required reviewers»: oneself. Without this anybody who can write in the repository could use the key,
     or take it by changing the workflow in `main`. It is off since 27 December 2026, while the app is only
     being tested, so that the versions come out by themselves. **Turn it on again before publishing the app.**
   - «Deployment branches»: only `main`.
   - Two secrets of the environment: `SIGNING_KEY`, with what `for-github.txt` has, copied from a text
     editor, and `SIGNING_PASSWORD`.
4. Delete `for-github.txt`.

Reviewers of environments are only free in public repositories, so it is done after opening it.

## Signing a version

The workflow "Sign a version", from `main`, with the number of the run of Check that built it. It signs the app
and leaves it among the releases of the repository, marked as a version to be tested. With a reviewer, GitHub
notifies them first, and the key is not used until they accept.

If it is signed but not published, with an error 403, the commit of that run has other workflows than `main`: GitHub
does not let a workflow make a release there. Leave those changes for a later commit and run Check again.

F-Droid can offer the app with this same signature, because the build is reproducible: it builds it, checks that
both are the same and keeps the fingerprint of the key in `AllowedAPKSigningKeys`.

## Coming from the test key

Up to now the versions were signed with a key for tests. Changing it means installing the app again: export
a copy, wait until it has synchronised, uninstall, install the new one and connect it to the same folder.
