# Getting ready for F-Droid

Nothing has been sent. The text of the listing is a draft in `fastlane/metadata/android`.

## Ready

- Free licence, and only free dependencies from repositories that F-Droid accepts. See [licenses.md](licenses.md).
- No Google services, and nothing that downloads code.
- No encrypted list of dependencies in the APK (`dependenciesInfo`), which F-Droid rejects.
- Reproducible: two builds of the same commit in different folders of one computer gave the same file, byte for byte.
  It still has to be compared with one made on another computer.
- Name and application id: Urdimbre, `io.github.noafs.urdimbre`. The id is based on the GitHub account of the
  repository, because one based on a domain that is not ours is rejected.

- The licences are inside the app, and the README and the listing say that an AI writes the code.
- Screenshots, in `fastlane/metadata/android/<language>/images/phoneScreenshots`. `ListingTest` draws them in
  `ui/build/screens/listing-*`: copy them again when the screens change.
- The [privacy policy](../PRIVACY.md), also linked in Settings, «About».
- The whole history reviewed on 26 December 2026: no keys, passwords, personal data or e-mail addresses.

## Missing

- The final icon. It is still the provisional one.
- A look at the trademark registers (OEPM and EUIPO) for the name, before publishing.
- A public repository, and a tag for each version, such as `v0.1`.
- The key to sign releases, which the person who publishes the app makes. See [signing.md](signing.md).
  Until then `release` is signed with the debug key.
- Time: F-Droid generally asks for six months of public development, or for users who already rely on the app.
  Meanwhile, the APK can be offered in the releases of the repository, for example through Obtainium.

## Draft of the recipe

```yaml
Categories:
  - Task
License: GPL-3.0-or-later
SourceCode: https://github.com/<account>/<repository>
IssueTracker: https://github.com/<account>/<repository>/issues

RepoType: git
Repo: https://github.com/<account>/<repository>.git

Builds:
  - versionName: '0.1'
    versionCode: 1
    commit: <full hash of the tag>
    subdir: app
    gradle:
      - yes

AutoUpdateMode: Version
UpdateCheckMode: Tags
CurrentVersion: '0.1'
CurrentVersionCode: 1
```
