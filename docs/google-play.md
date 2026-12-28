# Getting ready for Google Play

Nothing has been sent. The person who publishes the app makes the account and presses every button. Checked in
December 2026: the forms change, so read them again when filling them in.

## The order

1. The repository is public, so that the privacy policy has an address.
2. The key of the app. See [signing.md](signing.md).
3. A personal developer account: 25 dollars once, an identity document, and a physical phone with Android 10 or
   later, not rooted, for the Play Console app.
4. The app is created with a first bundle: `./gradlew :app:bundleRelease`, signed with the key. In «App signing»,
   **«Change key» and give ours, before any open test or production**. Afterwards it cannot be changed, and the app
   from Google Play and the one from F-Droid or GitHub could not update each other.
5. The listing and the forms, below.
6. A closed test: 12 people, 14 days in a row without leaving. Then, ask for production.

## The listing

- Texts and pictures: `fastlane/metadata/android`, in Spanish and English.
- Missing: the final icon at 512 × 512, and the feature graphic of 1024 × 500, which depends on it.
- Category: Productivity. Free, without purchases or advertising.
- Privacy policy: `https://github.com/NOAFS/gtd-app/blob/main/PRIVACY.md`

## Draft of the forms

**Data safety.** Google calls «collecting» anything that leaves the phone, even if we never receive it. What is
encrypted from end to end does not count, but tasks in Nextcloud and the record for other programs, which can go without it, do. So, to be on the safe side:

- Does it collect or share data? Yes, collects. Shares, no: it only goes where the person says, when they say it.
- Which: «Other user-generated content» and «Other actions» in «App activity». And «Health info» and «Fitness info»,
  because people may write them.
- Optional for the person, only for the app to work, and not processed ephemerally.
- Encrypted in transit: yes, always https.
- Can they ask for it to be deleted? They delete it themselves, by turning off the option. What is deleted in the app is erased for good after 30 days, or at once from the trash. The weekly and monthly copies on the device keep it until others take their place, two months at most. The periodic copies that the person sends outside the app are theirs, encrypted, and are not changed.

**The rest**

- Access: everything works without an account. Synchronising is optional and needs a server of one's own.
- Advertising: none. Content rating: a utility, without content of others or conversations between people.
- Audience: 18 or over, or 13 or over. Not for children.
- Health: it is not a health app, although one can note habits.
- Exact alarms: `SCHEDULE_EXACT_ALARM`, for the reminders with an hour that the person sets.
- Calendar: read on the phone to show the appointments of the day, if the person turns it on.
