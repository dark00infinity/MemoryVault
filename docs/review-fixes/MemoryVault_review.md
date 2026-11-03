# MemoryVault — code review

Scope: the full Kotlin app (`app/src/main`, 96 files), the build config, CI, the README and the test inventory. The Python `research/` scripts and the Compose screen layouts were only skimmed. **I did not build the app or run the tests.** There is no JDK or Gradle on PATH in this sandbox, and the Android SDK is outside the granted folders. One finding (H1) was confirmed by porting the code to Python and running it. The rest come from reading the code; their line numbers are from the working tree, which has uncommitted changes in the RAG layer.

## Overall

This is an unusually careful project for a single-developer app. The strongest parts:

- **Evaluation discipline.** There are three question sets (a design set, a held-out set and a locked set). Contamination is called out when a set was used for a decision, and negative results are written down (BERT readers, line selection, LoRA, fact cards, the ambiguity detector). Few production RAG projects document this much.
- **Data-safety engineering.** The database is copied aside before a migration and put back if the upgrade fails. Corrupt files are renamed, not deleted. Plaintext-to-SQLCipher conversion is checked by row count. A read-only fallback counts as a failure. Migration tests run over the whole chain.
- **Vector index.** `FlatVectorIndex` stores int8 vectors plus a scale and does an exact scan. Mean-centring is done algebraically from three stored numbers per vector; I checked the formula and it is correct.
- **Platform hygiene.** SAF is used instead of broad storage permission, `allowBackup=false`, `FLAG_SECURE`, generation is stateless, and a marker file guards against GPU-driver crashes.

The issues below are mostly edge-case correctness, behaviour on real devices, and scaling. They are not design flaws.

---

## High

### H1. The answer verifier checks values against the whole prompt, so the prompt's own example values always pass (confirmed)
`LlmService.kt:184` calls `AnswerVerifier.unsupportedValues(answer, request.prompt)`. `request.prompt` contains the system prompt (`PromptBuilder.systemPrompt`), which includes the worked example `Rent is Rs 20,000, due on the 1st`, the example `(3 days ago)`, and the line `Today is <weekday>, <d> <Month> <yyyy>`.

I ported `exactValues` / `digitGroups` / `unsupportedValues` to Python unchanged and ran them on a prompt built the way `PromptBuilder` builds one, with a saved rent of Rs 18,500:

| Model answer | vs full prompt (current) | vs context block only |
|---|---|---|
| Your rent is Rs 18,500. | accepted | accepted |
| Your rent is Rs 20,000. | **accepted** | rejected (`20000`) |
| Your rent is Rs 19,000. | rejected | rejected |
| Your rent is due on 28 October. (today = 28 Oct) | **accepted** | rejected (`28`) |
| You paid it 3 days ago. | **accepted** | rejected (`3`) |

Copying a few-shot example value is a well-known failure mode of small models, and it is exactly what this check is meant to catch. **Fix:** have `PromptBuilder` return the context section (the annotated chunks plus user notes) separately and verify against that. Decide deliberately whether the "Today is" line counts as evidence. `AnswerVerifierTest` passes context strings directly and never a built prompt, so the tests could not catch this. Add one test that goes through `PromptBuilder.buildPrompt`.

### H2. Any failure to unwrap the database key permanently replaces it
`DatabaseKey.passphrase()` (`DatabaseKey.kt:74-86`): if `wrapper.unwrap` throws *any* exception, the code calls `onKeyLost()`, generates a new key and **overwrites** `sealed_key` with `commit()`. Some Keystore failures are transient: errors right after boot or an OTA, `KeyStoreException` from the keystore daemon, or an OEM-specific error. On any of these the old sealed key is destroyed. The old database is then unreadable even after the Keystore recovers, and the user's whole vault is lost.

**Fix:** only treat `AEADBadTagException`, `KeyPermanentlyInvalidatedException`, `UnrecoverableKeyException` and a missing alias as "key lost". Retry or fail the start for anything else. Never overwrite the old sealed blob: write the new one under a new pref key and keep the old one.

### H3. Cancelling the model download does not stop it, and a second download can run at the same time
`AiModelManager.fetchToPartFile()` is a blocking `input.read` loop that never checks for cancellation and never calls `call.cancel()`. `delete()` (`:128`) cancels the job, but the 2.6 GB transfer keeps running while `delete()` removes `partFile` underneath it. When the loop ends, `verifyAndInstall` fails, and the catch block sets the state to `Failed`, overwriting the `NotDownloaded` that `delete()` set. Because a cancelled job reports `isActive == false`, the guard at `:101` also lets a new `download()` start while the old loop is still writing to the same `.part` file. `EmbeddingModelManager` has the same loop.

**Fix:** call `ensureActive()` in the loop, or `runInterruptible`, and keep the `Call` so it can be cancelled. Move the shared code into one `ModelDownloader`.

Related: the 2.6 GB LLM download runs in an app-scope coroutine, not WorkManager. On most phones it stops as soon as the user leaves the app for long. The embedding model already uses a worker; the LLM download should too, with `setForeground` and a progress notification.

### H4. A camera photo can be left unencrypted on external storage
`HomeScreen.kt:57,61` keeps `currentPhotoUri` and `pendingCameraFile` in `remember`, not `rememberSaveable`. The activity is often recreated while the camera app is in front (process death on low-memory phones, rotation inside the camera). When that happens the result callback finds `currentPhotoUri == null`. The photo is never imported, and the JPEG stays **unencrypted** in `Android/data/<pkg>/files/Pictures` for good. The same happens when the user cancels or the upload fails. That contradicts the README's statement that everything is stored encrypted.

**Fix:** use `rememberSaveable` (store the path as a String). On start, delete any `camera_*.jpg` in that folder that is not pending, or point the FileProvider at a path under `cacheDir` that you sweep.

---

## Medium

### M1. Keyword search is a set of full-table `LIKE '%word%'` scans
For each question, `ChunkKeywordSearch` runs `countMatching` and `findMatching` for up to 16 words, plus `searchLabels`. That is about 33 or more unindexed scans of the whole `chunks.text` column, every page of which SQLCipher must decrypt. `MemoryRepositoryImpl.keywordMatches` does the same over six columns of `memories` after each typing pause. The 50,000-chunk measurements in the README cover only the vector index. Substring matching also produces the "rent" inside "parents" false match the README mentions, and SQLite's `LIKE` only folds ASCII case, which affects the French and Hindi text the date code supports.

**Fix:** an FTS5 table (SQLCipher includes FTS5) with BM25 for scoring. It also gives document frequencies for `KeywordWeighting` without a separate count query. Use the `trigram` tokenizer if you need substring matching for OCR identifiers.

### M2. With 2,000-character chunks and a 4,000-character budget, the "five chunks" setting is usually one or two for long documents
`Chunker.targetChars = 2000` with 20 % overlap gives chunks of up to about 2,400 characters. `CONTEXT_CHAR_BUDGET = 4000` (`RetrievalPipeline.kt:260`) then fits one or two of them. Short items (bills, notes, screenshots) are unaffected, which may be why the test sets look fine.

Also check the maximum sequence length of `embedding_gemma.task`. If it is 256 or 512 tokens, most of a 2,400-character chunk is never embedded. That would be a strong reason for chunks of about 800 to 1,000 characters.

### M3. The vector-store lock is taken inside a database transaction
`FileProcessingService.kt:125-132` calls `vectorStore.insert()` inside `database.withTransaction`, and `insert` acquires `VectorStore.lock`. Meanwhile `ensureIndex` holds that lock while it reads every vector from the database (about 10 s at 50,000 chunks). During that time the write transaction is held open, so all other writes stall. If the database ever runs with a single connection (no WAL), the two paths can deadlock. **Fix:** commit first, then update the in-memory index. The search path already tolerates vectors whose chunk is missing.

### M4. Re-processing deletes the old chunks before the new ones are ready
`FileProcessingService.kt:62` deletes the chunks outside the final transaction. For the whole OCR and embedding run (up to 20 PDF pages) the item has no searchable text, and a crash leaves it `READY` with no chunks until the worker retries. Move the delete into the transaction at `:125`.

### M5. One GPU failure turns the GPU off permanently
`LiteRtGenerator.kt:57` sets `gpu_unusable = true` the first time the GPU engine fails to start, which can be a transient out-of-memory or a driver busy with another app. Nothing ever clears the flag, so that phone stays on CPU for good (3.8 s vs 1.8 s per answer in your own table). **Fix:** retry after an app update or after N days, or add a "retry GPU" item in Settings.

### M6. The routing decisions are sampled, not greedy
`asksOnlyForList`, `asksForSeveral` and `isOneOfThem` decide which answer path a question takes, using 3-token replies sampled at temperature 0.3 with top-k 40 (`LiteRtGenerator.kt:142`). Use greedy decoding (top-k 1) for these judgements; only the free-text answer needs sampling. This should also remove some of the run-to-run differences of up to three questions that the README attributes to sampling, which makes A/B comparisons cleaner. A list question can also make up to 12 sequential judge calls; consider asking about all items in one prompt.

### M7. The embedding model URL points at `latest` but is pinned to one SHA and size
`EmbeddingModelManager.kt:49` downloads from `.../int4int8/latest/embedding_gemma.task` but checks a fixed SHA-256 and byte size. As soon as Google publishes a new "latest", every new install fails with `DOWNLOAD_CORRUPT`, retrying with backoff. Pin a versioned URL, or host the file yourself.

### M8. If question embedding fails, the hash fallback silently corrupts search
`EmbeddingService.kt:53`: when `embedQuery` fails it returns a 100-dimension trigram-hash vector.

- With the bundled USE model, which also has 100 dimensions, this vector is scored against real USE vectors as if they were comparable. The ranking is meaningless and nothing indicates it.
- With EmbeddingGemma (768 dimensions), the size mismatch makes `ensureIndex` throw away the 768-dimension index and build an empty 100-dimension one. The next successful query then rebuilds the full index, about 10 s at 50,000 chunks.

**Fix:** when the query cannot be embedded, return no dense ranking and let keyword search carry the question.

### M9. The vocabulary index is rebuilt from all the text whenever the chunk count changes
`SpellCorrector.kt:158`. While a watched folder is being ingested, the count changes all the time, so each question pays for reading and tokenising every chunk. A re-process that produces the same number of chunks (adding a note) leaves the index stale. Update it incrementally on insert and delete, or rebuild it in the background on a version counter.

### M10. Folder scanning cost
`FolderScanWorker` runs every 15 minutes with no constraints. It calls `listFiles()` and then several property getters on each `DocumentFile`, and each getter is a separate ContentResolver query. It does not filter by `lastModified > lastScanDate`. The first time someone adds a Screenshots folder with thousands of images, it makes thousands of encrypted copies and queues thousands of OCR jobs at once. **Fix:** one `DocumentsContract` query with a projection, filtered by modification time, and a cap per run. Consider `requiresBatteryNotLow` or a charging constraint for large backlogs.

### M11. Content from watched folders can steer answers
Files that arrive automatically from Downloads or Screenshots (a scam SMS screenshot, a downloaded PDF) are treated with the same trust as the user's own notes. The verifier cannot help when the wrong value really is in the context, for example a fake "bank helpline" number. Consider showing where each source came from (watched folder vs. added by hand) next to the answer. For phone numbers and account details, consider always showing the source snippet.

### M12. Items saved in recovery mode may be orphaned (please verify)
After a failed upgrade or encryption, `DatabaseModule` opens `memoryvault-recovery.db` (`:224`, `:250`). Nothing I found blocks saving in that state or merges recovery items back afterwards. Anything the user adds there probably disappears from view at the next normal start, while its encrypted file stays in `stored_files`. Either make recovery mode read-only in the UI, or merge on the next successful open.

---

## Low

- `androidx.security:security-crypto` (1.1.0-alpha06), used for `EncryptedFile`/`MasterKey`, has been deprecated. You already have `KeystoreKeyWrapper`; a small AES-GCM streaming wrapper, or Tink directly, would remove the dependency. Plan a migration path for files already stored.
- The SQLCipher passphrase is already 32 random bytes but goes through PBKDF2 on every open. Passing a raw key (`x'…'`) skips the KDF and makes app start faster.
- The app lock uses `BIOMETRIC_WEAK` with no device-credential fallback, and the data keys are not bound to authentication. That makes the lock a UI gate only. The README is honest about this; just make sure the Settings text is too.
- `FileProcessingWorker` and `ReindexWorker` catch `Exception`, which also catches `CancellationException` (a REPLACE re-enqueue), and return `retry()`. Rethrow it.
- `PdfTextExtractor` writes a decrypted copy to `cacheDir`. It is deleted in `finally`, but not if the process is killed. Sweep stale `pdf_*.pdf` files at start.
- `last_crash.log` is plaintext in `filesDir`. Exception messages can contain URIs or filenames.
- Build: `okhttp` is declared inline instead of in the version catalog. The `kotlin-android` plugin alias is unused. The Compose BOM (2024.12.01), lifecycle (2.8.7) and coroutines (1.9.0) versions are old next to Kotlin 2.3 / AGP 9, and per the README the coroutines version blocks LiteRT-LM's Flow API.
- Repository: a 20 MB `.aar` and a 6 MB `.tflite` are committed without Git LFS, so every update adds its full size to the history. `gradle-wrapper.jar` is missing, and the wrapper properties say Gradle 9.3.1 while CI installs 9.4.1. Commit the wrapper jar and use one version.
- Comments that are out of date: `FileProcessingService` KDoc says "vectors in ObjectBox"; `EmbeddingService` KDoc describes only the bundled USE model.

## Testing and CI

- There are 670 `@Test` methods in JVM tests and 52 in instrumented tests (counted by annotation). The README's "about 445" is out of date.
- CI runs only the JVM tests plus lint and the release build. `MigrationTest`, `DatabaseEncryptionDeviceTest` and `DatabaseSafetyDeviceTest` are instrumented tests, so the migration chain and the SQLCipher path are never checked automatically. Those are exactly the paths where a regression destroys user data. An emulator job in CI (for example `reactivecircus/android-emulator-runner`) running just those three classes would be worth the minutes.
- `LlmService` has no direct unit test, even though it holds the decision logic (no-answer marker, verifier fallback, list path, stop handling). A fake `TextGenerator` would make it testable, and it is where H1 sits.

## README inconsistencies

- "Status and known limitations" is out of date. It says the app has not been tested on a real device, the engine is llama.cpp, the download is 3.1 GB, and answers take 10–30 s. Earlier sections report Galaxy S24 results with LiteRT-LM, and the catalog size is 2,588,147,712 bytes (about 2.6 GB).
- "How it works" step 2 says the embedder ships inside the app and needs no download. Search now prefers the downloaded EmbeddingGemma model.
- "Search quality with the bundled embedder has not been benchmarked" is contradicted by the EmbeddingGemma comparison earlier in the file.

## Suggested order

1. H1 (a few lines plus one test), H2, H4: correctness, data loss and privacy, each a small change.
2. H3 together with moving the LLM download to WorkManager.
3. M3, M4, M8: small concurrency and robustness fixes.
4. M2 (measure chunk size against embedder truncation), M6 (greedy judgements). Both can change quality numbers, so re-run the locked set afterwards.
5. M1 (FTS5) before you advertise the 50,000-chunk scale.
6. An emulator CI job for the migration and encryption tests.
