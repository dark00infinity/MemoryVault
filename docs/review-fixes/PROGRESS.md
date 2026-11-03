# Progress log

Branch: `review-fixes` (never `main`). One commit per task.

Build environment: JDK 17 (`C:\Users\pc\.jdks\jbr-17.0.14`). Android Studio's JDK 25 breaks Robolectric
("Unsupported class file major version 69"). Set `JAVA_HOME` to JDK 17 before running Gradle.

Check command after every task:

```
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest
```

## Baseline (before any patch)

Measured at commit `7139b3d` (wrapper committed, nothing else changed since the WIP commit `d1c3b13`).

| Check | Result |
|---|---|
| `:app:testDebugUnitTest` | 670 tests, 0 failures, 0 errors, 0 skipped |
| `:app:lintDebug` | 0 errors, 66 warnings |
| `:app:assembleDebug` | passes |
| `:app:assembleDebugAndroidTest` | passes |

## Tasks

| Task | Status | Notes |
|---|---|---|
| P0.1 Branch, WIP commit, wrapper | done | `d1c3b13` WIP commit (RecencyOrder, ScreenshotTest, no-model passage fallback, guide, reports, research notes, review docs); `7139b3d` wrapper 9.4.1 + CI uses `./gradlew`. `gradlew` is committed as executable; `.gitattributes` keeps `gradlew` on LF. |
| P0.2 Patch 01 | done | Applied cleanly (`git apply --check` passed). 680 unit tests (670 + 10 `AnswerEvidenceTest`), 0 failures; lint 0 errors / 66 warnings; both assemble tasks pass. All `AnswerRequest` call sites already pass `evidence` (main, `QualityHarness`); `EnglishQualityTest` and `ListingAnswerTest` use the default. `RetrievalPipeline` builds the evidence from the recency-ordered chunks. |
| P0.3 Patch 02 | done | Applied cleanly. 685 unit tests (680 + 5 `DatabaseKeyTest`), 0 failures; lint 0 errors / 67 warnings (one more `UseKtx` warning: `DatabaseKey` uses `commit()` on purpose, like `DatabaseSafety` already does); assemble tasks pass. When the Keystore does not answer, `DatabaseModule` runs on an in-memory database and leaves the key and files alone. |
| P0.4 Patch 03 | done | Applied cleanly. 695 unit tests (685 + 7 `ModelDownloaderTest` + 3 `AiModelManagerTest`), 0 failures; lint 0 errors / 67 warnings; assemble tasks pass. One hand edit: `AiModelDownloadWorker` always passes the `dataSync` type (minSdk is 29, so the `SDK_INT >= Q` check was an `ObsoleteSdkInt` warning). First build downloaded `okhttp-mockwebserver`. Known gap, as the plan says: "download hands the work to the foreground worker" returns early on Robolectric (0 RAM); fixed in P1.7. P7.3 replaces the `dataSync` foreground service on Android 14+. |
| P0.5 Patch 04 | done | Applied cleanly. 697 unit tests (695 + 2 `TempFilesTest`), 0 failures; lint 0 errors / 67 warnings; assemble tasks pass. One hand edit: `TempFilesTest` runs with a plain `Application` (`@Config(application = Application::class)`). The real `MemoryVaultApplication` now sweeps temp files at start on a background thread, and under Robolectric that raced with the test and deleted its files first (expected 3, got 0). The FileProvider now serves `cache-path` `camera/`; 🔧 owed below. |
| P0.6 Patch 05 | done | Applied cleanly. 702 unit tests (697 + 5 `GpuRetryTest`), 0 failures; lint 0 errors / 72 warnings (+5: `ApplySharedPref`/`UseKtx` on the `commit()` calls around the GPU crash marker, kept on purpose so the marker is on disk before the native call; one `PluralsCandidate` for the new Settings string). Judgements (`asksOnlyForList`, `asksForSeveral`, `isOneOfThem`) are now greedy. This can move quality numbers: re-run owed below. |
| P0.7 Patch 06 | done | Applied cleanly. 702 unit tests (no new tests, as the patch has none), 0 failures; lint 0 errors / 74 warnings (+2 `UseKtx` on the new preference edits); assemble tasks pass. After 3 downloads that fail the pinned checksum the background worker stops (the person can still download by hand). The `latest` URL itself is pinned in P3.3. |
| P0.8 Patch 07 | not started | |

## Device steps owed (🔧)

- After P0.5: take a photo with the in-app camera on a phone, then rotate the screen / switch apps while the camera is open, and confirm the photo is imported and `cache/camera/` is empty afterwards (`adb shell run-as com.memoryvault.app ls cache/camera`).

- After P0.6 and P0.8 (patches 01, 05, 07 can all move numbers): run the locked, held-out and first sets and report them against the bands (locked >= 212/232, held-out 79-81/89, first 78-82/83). Compare with 213/232, 81/89, 80/83 from before the patches.
- GPU retry: Settings now has a retry-GPU action; check it appears only after the GPU was switched off.

After P0.8: `MigrationTest` (all cases) and `DatabaseEncryptionDeviceTest`, with
`adb shell am instrument -w -e class <class> com.memoryvault.app.test/androidx.test.runner.AndroidJUnitRunner`
(never `connectedAndroidTest`, which uninstalls the app and deletes the downloaded model).

## Notes

- The WIP commit includes the user's own work from before the review: `RecencyOrder` (newest item first for
  same-kind documents), the no-model "closest text" fallback, and `ScreenshotTest`.
- The patch files in `docs/review-fixes/patches/` are stored with LF endings. If `git apply` reports whitespace
  or line-ending failures on Windows, retry with `--ignore-whitespace`.
