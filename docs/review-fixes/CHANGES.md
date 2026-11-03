# MemoryVault review fixes: handoff

**Status: nothing here has been compiled or run.** The sandbox cannot start a JVM, and git writes inside the repo
need your approval. Your repo is untouched: still on `main`, with your uncommitted work as it was.

## Patches (apply in order)

| # | Patch | Fixes | New tests |
|---|---|---|---|
| 01 | [01-verify-answers-against-saved-text.patch]({{artifact:fab38bb5-0407-4764-802c-8b5f4782a254}}) | H1: answers checked against the saved text, not the whole prompt | AnswerEvidenceTest (10) |
| 02 | [02-keep-database-key-on-transient-keystore-errors.patch]({{artifact:97d51444-cdb5-49a2-9165-c9d67a6093ce}}) | H2: a passing Keystore error never replaces the database key | DatabaseKeyTest (+5) |
| 03 | [03-cancellable-model-downloads-in-workmanager.patch]({{artifact:da8019ce-93df-4a18-b317-4780ed47dc63}}) | H3: cancellable downloads; LLM download as a foreground worker | ModelDownloaderTest (7), AiModelManagerTest (+3) |
| 04 | [04-never-leave-camera-photos-unencrypted.patch]({{artifact:d52d25ad-e173-4d26-8bcc-d8445352ae5d}}) | H4: camera photos never left unencrypted; temp-file sweep | TempFilesTest (2) |
| 05 | [05-gpu-retry-and-greedy-judgements.patch]({{artifact:71860149-83f4-4f44-aeb4-c396f97eb081}}) | M5 GPU retry + Settings action; M6 greedy judgements | GpuRetryTest (5) |
| 06 | [06-stop-refetching-mismatched-search-model.patch]({{artifact:77504401-dbde-4e9a-97b1-bccd1403b109}}) | M7: stop re-fetching a search model that fails its checksum | none |
| 07 | [07-fts4-keyword-search-migration-13.patch]({{artifact:2b3bc3aa-5fc0-4d96-8eff-42c53f5aa6f5}}) | M1: FTS4 keyword search, database version 13 | DatabaseIntegrationTest (+1, 1 rewritten), ChunkKeywordSearchTest updated |

The patches were made against your working tree **including your uncommitted changes**. Apply them on a branch that
starts from that state:

```
git checkout -b review-fixes
git add -A && git commit -m "WIP: state at start of review"
git apply --whitespace=nowarn 01-*.patch   # then 02 ... 07, committing after each if you like
./gradlew :app:testDebugUnitTest
```

`git apply --check` was not run here (it needs approval), so a patch may still fail to apply. If one does, the
headers name each file and the hunks are small.

## Held for your approval (not in any patch)

1. **Robustness group (M3, M4, M8, M9, M12, worker cancellation).** The edit was written but held by the safety check
   before it ran:
   - `VectorStore.insert(..., indexNow = false)` plus `addToIndex()` after the commit in `FileProcessingService`.
   - Old chunks deleted inside the final transaction.
   - `embedQuery` returns an empty vector instead of a hash vector, and search skips the index for it.
   - An incremental `VocabularyIndex` keyed on (count, max rowid).
   - Recovery-mode guard in `UploadViewModel` and `FolderScanWorker`.
   - Workers rethrow `CancellationException`.
2. **Rest of the FTS step:** `FtsQueryTest`, a 12->13 case in `MigrationTest`, and `HeldOut`/`LockedQualityTest`
   switched from `LikePattern` to `FtsQuery`. The quality tests still compile, but their keyword counts are wrong
   until then.
3. **AiModelManagerTest:** making the download-enqueue test set Robolectric's memory/ABI shadow. Until then it returns
   early on a test JVM with 0 RAM.
4. **Not started:** chunk-size retune (M2), folder-scan rewrite and source provenance (M10, M11), CI emulator job,
   wrapper jar, dependency bumps, README fixes.

## Things to check by hand

- **Build once and commit `app/schemas/.../13.json`.** `MigrationTest` (on a device) is the real check of patch 07's
  trigger SQL against what Room generates.
- **Robolectric's SQLite must support FTS4 with `unicode61`.** If `DatabaseIntegrationTest` fails on table creation,
  that is the cause, not the app.
- **Patch 03 adds `testImplementation(libs.okhttp.mockwebserver)`,** so the first build downloads it.
- **EmbeddingGemma URL:** storage.googleapis.com is blocked from the sandbox. Confirm that a numbered path
  (`.../int4int8/1/embedding_gemma.task`) serves the pinned SHA-256, then replace the `latest` URL.
- **Re-run the locked and held-out quality sets after 01, 05 and 07.** The verifier, greedy routing and word-based
  keyword search can all move the numbers.
