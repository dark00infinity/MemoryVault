# Play Console answers for MemoryVault

Ready to paste. Check each against the build you upload.

## Data safety form

- Does your app collect or share any of the required user data types? **No.** Saved items, questions and answers never leave the phone; the developer has no server. Data processed only on the device is not "collected" under Play's definition.
- Is all of the user data collected by your app encrypted in transit? Not applicable (nothing collected). The model downloads use HTTPS.
- Do you provide a way for users to request that their data is deleted? Not applicable (nothing collected). Items can be deleted in the app; uninstalling removes everything.
- Note for the Google Play services scanner: Scan a document uses the ML Kit document scanner. Check Google's current data disclosure for that SDK before submitting, and declare what it requires.
- The optional answer report is an e-mail draft the person sends from their own mail app; the app sends nothing itself.

## Foreground service declaration (App content -> Foreground service permissions)

- Permission: `FOREGROUND_SERVICE_DATA_SYNC`.
- Task: downloading the on-device AI model (about 2.6 GB), started by the person from the app. The download must continue when the app is in the background and shows its progress in a notification.
- Why not something else: a transfer of this size outlasts the limits of normal background work, and the person expects it to finish.
- Video (you record it, 30 seconds): open the app, tap the model download, show the progress notification, leave the app, show the download continuing.

## App content

- Privacy policy: publish `docs/privacy_policy.md` at a public address (fill in the date, contact name and e-mail) and paste the URL.
- Ads: no ads.
- App access: no login needed; all functions are available without an account. The reviewer needs to download the model on Wi-Fi first.
- Content rating: utility or productivity questionnaire; no user-generated content shared with others.
- Target audience: 18 and over.
- Health apps declaration: not a health app (a person may save medical papers, but the app gives no medical function).
- Financial features: none.

## Internal testing track

1. Create the upload key once (keep the file and passwords safe; losing them means asking Google for a key reset):

   keytool -genkeypair -v -keystore memoryvault-upload.jks -alias upload -keyalg RSA -keysize 4096 -validity 10000

2. Create `keystore.properties` in the project root (never commit it). It needs four lines: `storeFile`, `storePassword`, `keyAlias`, `keyPassword`. Both file types are git-ignored.
3. `./gradlew :app:bundleRelease` gives `app/build/outputs/bundle/release/app-release.aab`, signed with that key.
4. Play Console -> Testing -> Internal testing -> Create release -> upload the bundle -> add tester e-mails. Raise `versionCode` for every upload.
