# Getting ready for Google Play

Nothing has been sent. The person who publishes the app makes the account and presses every button. Checked in
December 2026: the forms change, so read them again when filling them in.

## The order

1. The repository is public, so that the privacy policy has an address.
2. The key of the app. See [signing.md](signing.md).
3. A personal developer account: 25 dollars once, an identity document, and a physical phone with Android 10 or
   later, not rooted, for the Play Console app.
4. The app is created with the package name `io.github.noafs.urdimbre`, which can never be changed.
5. The listing and the forms, below. A closed test needs them all, internal tests do not.
6. The bundle. The workflow "Bundle for Google Play", from `main` and with the number of a published version, leaves it
   in that release as `urdimbre-<version>-google-play.aab`. It goes into a draft of the closed test. **Before sending it**, our key: «Protected with Play», «Manage Play app signing», «Change key»,
   and a copy of ours. Google offers its tool, PEPK, and its own public key. In the folder of the key:

   ```
   java -jar pepk.jar --keystore=urdimbre.p12 --alias=urdimbre --output=for-google.zip --include-cert \
     --rsa-aes-encryption --encryption-key-path=encryption_public_key.pem
   ```

   It asks for the same password twice. What Google shows afterwards has to be the SHA-256 of `fingerprint.txt`. After
   an open test or production it cannot be changed, and whoever installed before the change would have to reinstall.
   The bundle is signed with the same key, which Google allows, though it recommends another one.
   On Android 17 or later, Google may add keys of its own for new apps. Look at what it says when changing ours.
7. In GitHub, «Required reviewers» again. See [signing.md](signing.md).
8. The closed test: 12 people who do not leave in 14 days in a row. Then, ask for production.

## The listing

- Texts and screenshots: `fastlane/metadata/android`. English (en-US) is the default language, and Spanish a translation.
- The icon of 512 × 512 and the feature graphic of 1024 × 500 are needed too. The icon is the drawing of `desktop/icon/icon.svg`
  without its round corners, because Google rounds them.
- Category: Productivity. Free, without purchases or advertising.
- Privacy policy: `https://github.com/NOAFS/urdimbre/blob/main/PRIVACY.md`. It has to say in `main` what the version
  that is sent does.

## Draft of the forms

**Data safety.** Google calls «collecting» anything that leaves the phone, even if we never receive it. What is
encrypted from end to end does not count, but tasks in Nextcloud and the record for other programs, which can go without it, do. So, to be on the safe side:

- Does it collect or share data? Yes, collects. Shares, no: it only goes where the person says, when they say it.
- Which: «Other user-generated content» and «Other actions» in «App activity». And «Health info» and «Fitness info»,
  because people may write them.
- Optional for the person, only for the app to work, and not processed ephemerally.
- Encrypted in transit: yes, always https.
- Can they ask for it to be deleted? They delete it themselves, by turning off the option. What is deleted in the app is erased for good after 30 days, or at once from the trash. The weekly and monthly copies on the device keep it until others take their place, with no time limit if the app is no longer used. The periodic copies that the person sends outside the app are theirs, encrypted, and are not changed.

**The rest**

- Access: everything works without an account. Synchronising is optional and needs a server of one's own.
- Advertising: none. Content rating: a utility, without content of others or conversations between people.
- Audience: 18 or over. Not for children.
- Health: «My app doesn't provide any health features», although one can note habits.
- Exact alarms: `SCHEDULE_EXACT_ALARM`, for the reminders with an hour that the person sets.
- Calendar: read on the phone to show the appointments of the day, if the person turns it on.
