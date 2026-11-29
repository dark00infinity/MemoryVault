# Play Console answers for MemoryVault

Ready to paste. Check each against the build you upload. Google's ML Kit text recognition sends usage data to Google ([its disclosure](https://developers.google.com/ml-kit/android-data-disclosure)), so "No data collected" would be false for this build. The answers below say so. If that telemetry is removed from the build, this section and the privacy policy change.

## Data safety form, field by field

**Data collection and security**

| Question | Answer |
|---|---|
| Does your app collect or share any of the required user data types? | Yes |
| Is all of the user data collected by your app encrypted in transit? | Yes (ML Kit sends over HTTPS; model downloads use HTTPS) |
| Do you provide a way for users to request that their data is deleted? | No. The developer holds no data about anyone. Items are deleted in the app; uninstalling removes everything on the phone |

**Data types.** Select only these:

| Form group | Data type | Collected | Shared | Processed ephemerally | Required or optional | Purpose |
|---|---|---|---|---|---|---|
| App info and performance | Diagnostics (latency, API settings, event type) | Yes | No | No | Required | Analytics |
| App info and performance | Other app performance data: device model, OS version and build, ML hardware. If the form's wording fits "Device or other IDs" better on the day, use that | Yes | No | No | Required | Analytics |

Everything else is No: location, personal info, financial info, health and fitness, messages, photos and videos, audio, files and docs, calendar, contacts, app activity, web browsing. Saved items, their text, questions and answers stay on the phone and are never sent, so they are not "collected" under Play's definition.

**Things to confirm when you fill it in**
- Compare against [Google's ML Kit disclosure](https://developers.google.com/ml-kit/android-data-disclosure) on the day you submit. It says the developer is responsible for the final answers.
- Scan a document uses Google Play services' scanner; check the same page for it.
- Hugging Face sees an ordinary download request with the IP address, and that is not data the app collects.
- The optional answer report is an e-mail draft the person sends from their own mail app; the app sends nothing itself.

## Foreground service declaration (App content -> Foreground service permissions)

- Permission: `FOREGROUND_SERVICE_DATA_SYNC`.
- Task: Network transfer, downloading the on-device AI model.
- Justification (paste):

  MemoryVault answers questions on the phone with an on-device AI model. The person starts a one-time download of the model file (about 2 GB, or 2.6 GB on phones that need the larger version) by tapping Download. A file of this size takes several minutes or more, and the person expects it to finish when they leave the app. The transfer runs as a foreground service with a progress notification, and they can cancel it in the app. It stops as soon as the download ends. The app never starts this service by itself except to resume a download the person started.

- Why not something else: a transfer of this size outlasts the limits of normal background work.

**Demo video script, about 30 seconds. Use a fresh install on Wi-Fi.**

1. Open MemoryVault. Show the home card: "Search works now. Want written answers too?"
2. Tap **Download**. Allow notifications when asked.
3. Show the progress bar moving on the card.
4. Pull down the notification shade. Show "Downloading the on-device AI" with its progress.
5. Press Home to leave the app.
6. Open another app for a few seconds, then pull down the shade: the percentage has gone up.
7. Return to MemoryVault, tap **Cancel** to show the person is in control, or let it finish.

Upload the video unlisted and paste the link.

## App content

- Privacy policy: publish `docs/privacy_policy.md` at a public address (fill in the date, contact name and e-mail) and paste the URL.
- Ads: no ads.
- App access: no login needed; all functions are available without an account. The reviewer needs to download the model on Wi-Fi first.
- Content rating: utility or productivity questionnaire; no user-generated content shared with others.
- Target audience: 18 and over.
- Health apps declaration: not a health app (a person may save medical papers, but the app gives no medical function).
- Financial features: none.

## Upload key and internal testing track

1. Create the upload key once, in a folder outside the project. Keep the file and passwords safe; losing them means asking Google for a key reset. Never put them in the repository.

   keytool -genkeypair -v -keystore memoryvault-upload.jks -alias upload -keyalg RSA -keysize 4096 -validity 10000

2. Give the build the key in one of two ways. Neither is committed:
   - `keystore.properties` in the project root (git-ignored), with `storeFile`, `storePassword`, `keyAlias`, `keyPassword`; or
   - environment variables `MEMORYVAULT_STORE_FILE`, `MEMORYVAULT_STORE_PASSWORD`, `MEMORYVAULT_KEY_ALIAS`, `MEMORYVAULT_KEY_PASSWORD`.
3. `./gradlew :app:bundleRelease` gives `app/build/outputs/bundle/release/app-release.aab`, signed with that key.
4. Play Console -> Testing -> Internal testing -> Create release -> upload the bundle -> add tester e-mails. Raise `versionCode` for every upload.
