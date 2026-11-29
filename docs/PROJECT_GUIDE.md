# MemoryVault: project guide

A complete walkthrough of the project for explaining it in an interview or a review: what it is, how data flows through it, why each design choice was made, what it cost, what was measured, and what did not work. The README is the short version; this is the long one.

Contents

1. [The project in 30 seconds and in 2 minutes](#1-the-project-in-30-seconds-and-in-2-minutes)
2. [Problem, goals and non-goals](#2-problem-goals-and-non-goals)
3. [Architecture at a glance](#3-architecture-at-a-glance)
4. [Flow 1: saving an item](#4-flow-1-saving-an-item)
5. [Flow 2: search as you type](#5-flow-2-search-as-you-type)
6. [Flow 3: asking a question](#6-flow-3-asking-a-question)
7. [Data and storage](#7-data-and-storage)
8. [Security and privacy](#8-security-and-privacy)
9. [On-device ML: models and runtimes](#9-on-device-ml-models-and-runtimes)
10. [Design principles](#10-design-principles)
11. [How quality is measured](#11-how-quality-is-measured)
12. [Results](#12-results)
13. [Trade-off log](#13-trade-off-log)
14. [Things I tried that did not work](#14-things-i-tried-that-did-not-work)
15. [Bugs and lessons worth telling](#15-bugs-and-lessons-worth-telling)
16. [Limitations and what is next](#16-limitations-and-what-is-next)
17. [Interview questions and answers](#17-interview-questions-and-answers)
18. [Numbers to remember](#18-numbers-to-remember)
19. [Glossary](#19-glossary)

---

## 1. The project in 30 seconds and in 2 minutes

**30 seconds.** MemoryVault is an Android app that remembers things for you. You save photos, screenshots, PDFs and notes; later you ask in plain language ("when is my insurance premium due", "what is due next week", "who is my landlord") and get an answer with the source shown. All of it runs on the phone: text is read from images on-device, search uses an on-device embedding model, and answers are written by an on-device language model. Nothing is sent anywhere after a one-time model download, and the data is encrypted at rest.

**2 minutes.** It is a retrieval-augmented generation (RAG) system, built to fit a phone instead of a server. Saving an item encrypts the file, reads its text (ML Kit OCR for images and PDFs), splits it into chunks, embeds each chunk, and stores the text and vectors in an encrypted SQLCipher database. A question goes through a hybrid retrieval stage (semantic vectors plus IDF-weighted keywords, typo correction, date understanding, rank fusion), the best chunks go into a prompt for Gemma 4 E2B running on the GPU through LiteRT-LM, and the reply is checked before it is shown: a "not in your items" reply becomes a clear message, and any number or reference in the answer must exist in the retrieved text or the app shows the source sentence instead.

What makes it more than a demo is the engineering around the model: a flat int8 vector index that keeps 50,000 chunks in about 40 MB, versioned embeddings and a safe database upgrade path, a protocol for measuring quality that separates a locked test set from tuning, and a record of what was tried and rejected with numbers (BERT readers, fine-tuning, line selection, HDC retrieval, and others).

---

## 2. Problem, goals and non-goals

**The problem.** People keep important things (bills, tickets, policy numbers, IDs, notes) as photos and files scattered across the phone, and finding one means remembering where it is. Cloud assistants solve this by uploading your documents, which is the wrong trade for IDs, medical papers and bank statements.

**Goals**

- Natural-language questions over your own items, with the source shown.
- Fully offline after setup, and encrypted at rest.
- Honest answers: say "not found" instead of guessing; never show a number that is not in the document.
- Runs on a mid-range 64-bit phone, with search working even where the language model cannot run.
- Measured quality, not guessed.

**Non-goals (deliberate)**

- No account, no cloud sync, no analytics, no backup (backups are switched off in the manifest).
- No export or import in this version.
- Not multilingual in quality claims: the search and date code work across languages through locale data, but the test sets and results are English only.

**Constraints that shaped everything.** A phone gives an app about 256 MB of heap; a 2-billion-parameter model is slow and makes mistakes a large model would not; GPU runtimes can crash on some devices; OCR is noisy; users type with typos; the model file is 2.6 GB and has to be downloaded once.

---

## 3. Architecture at a glance

```
                          SAVE                                     ASK
  photo / PDF / note / watched folder                     typed question
            |                                                    |
            v                                                    v
   encrypt original (EncryptedFile)                  normalise, find a date phrase,
            |                                         correct typos, mis-read IDs
            v                                                    |
   read text: ML Kit OCR / PDF page render                       v
            |                              dense search (EmbeddingGemma) + keyword search (IDF)
            v                              + date lookups (saved date / dates inside items)
   split into chunks (400-600 tokens, 20% overlap)               |
            |                                                    v
            v                                  reciprocal rank fusion  ->  pick 5 chunks (char budget)
   embed each chunk (title label + text)                         |
            |                              list question? judge each item, render the list
            v                                                    |
   SQLCipher database: memories, chunks,                         v
   chunk_dates, embeddings (float blobs)             prompt -> Gemma 4 E2B (LiteRT-LM, GPU, CPU fallback)
            |                                                    |
            v                                                    v
   in-memory int8 flat index (exact scan)             NO_ANSWER? -> message.  Numbers checked against text.
                                                      Source cards shown under the answer.
```

**Layers**

| Layer | Package | What it does |
|---|---|---|
| UI | `feature_home`, `feature_upload`, `feature_viewer`, `feature_settings` | Compose screens and view models: search box, answer card, item viewer, settings, lock screen |
| Domain | `core/domain` | Models (`MemoryItem`, `Chunk`, `RetrievalResult`), repository interfaces, use cases |
| Data | `core/data` | Room entities, DAOs, repositories, SQLCipher open helper, key management, database safety, settings (DataStore) |
| ML | `ml/` | Embeddings, vector index, retrieval pipeline, LLM service and runtimes, OCR, file processing, model downloads |
| DI | `di/` | Hilt modules (database, dates, models) |
| Background | WorkManager workers | File processing, re-indexing, embedding-model download, folder scan |

**Stack.** Kotlin, Jetpack Compose, Hilt, Room with SQLCipher, WorkManager, DataStore, MediaPipe text embedder, LiteRT-LM (Gemma 4 E2B), ML Kit text recognition v2, Android Keystore, BiometricPrompt. Tests: JUnit, Robolectric, MockK, instrumented device tests.

---

## 4. Flow 1: saving an item

Entry points: the Add button (file picker or a note), a share action, or a watched folder found by `FolderScanWorker`.

1. **Copy and encrypt.** The file is streamed into app-private storage through `EncryptedFile` (AES-256-GCM, key in the Android Keystore). The copy stops with a clear message above 25 MB, counted while reading, so a file of unknown size cannot fill the storage. Watched folders skip videos, installers and archives, since only text, images and PDFs can be searched.
2. **Create the item** with status PROCESSING and enqueue a `FileProcessingWorker`. The work name is unique per item with REPLACE, so saving a note on the same item cancels any older run instead of racing it. On Android 12 and later the job is expedited; before that it runs as ordinary work (an expedited job on Android 10/11 needs a foreground notification the workers do not provide).
3. **Read the text.** Text files are decoded; images go through ML Kit OCR; PDFs are drawn page by page (first 20 pages) with Android's PDF renderer and run through the same OCR. Password-protected PDFs are reported as an error. Other file kinds are not read into memory at all.
4. **Combine with the user's note** and **chunk**: about 400 to 600 tokens per chunk with 20% overlap.
5. **Label and embed.** Each chunk is embedded together with the readable part of the item's title ("flight ticket. ..."), because file names are often descriptive; names with digits (camera counters, codes) are dropped. The stored chunk text stays as written.
6. **Write in one transaction**: the chunks, their vectors (labelled with the model that made them), the dates found in each chunk, and the READY status. The transaction first checks the item still exists, so an item deleted while it was being embedded leaves nothing behind.
7. **Keep the index in step**: the in-memory vector index is updated in place if it already exists.
8. **On any failure**, partial chunks and vectors are rolled back and the item is marked ERROR with a user-facing code, so a failed file is never half-searchable.

Background upkeep: `ReindexWorker` rebuilds embeddings after a model change, reads dates of items saved before dates were indexed, and sweeps chunks whose item no longer exists.

---

## 5. Flow 2: search as you type

The search box serves two purposes: live results while typing, and an Ask button for an answer.

- Typing waits for a short pause (so every keystroke does not embed the question; each embedding costs about a second of CPU), and the last few question embeddings are cached.
- Live results combine keyword matches and the nearest vectors, the same retrieval stages as in the next section, without the language model.
- Matched words are highlighted in the result excerpts. When nothing matches, no sources are listed.

---

## 6. Flow 3: asking a question

The pipeline lives in `RetrievalPipeline` and `LlmService`. Each step exists because a specific failure was measured.

**A. Normalise.** Collapse spaces and repeated punctuation; a question typed in capitals is lower-cased (capitals changed the embedding and hurt ranking). Scripts without case are untouched.

**B. Find a date phrase.** The date resolver reads relative phrases ("yesterday", "3 days ago", "last friday", "tomorrow", "next week", "in 2 weeks") from the phone's ICU locale data and explicit dates from `java.time` formats, in every language set on the phone plus English. The period it gives is classified as past, present or future:

- **Past** means "when was it saved" ("what did I add last week"). The answer is built from the database.
- **Future** means "what falls in that period": the items' own dates are looked up in the `chunk_dates` index ("what is due tomorrow", "bills due next week").
- **Present** ("today", "this week") uses both readings.

**C. Fix typos and OCR look-alikes.** A typed word that is in none of the saved text and is one edit away from a saved word (a letter inserted, left out, changed, or two neighbours swapped) is replaced: "passprt" becomes "passport". The vocabulary is the user's own text, so there is no dictionary. Identifiers that OCR may have misread ("AI-101" saved as "Al-1O1") are also searched under their look-alike spellings (characters from the Unicode confusables data).

**D. Retrieve.**

| Signal | How |
|---|---|
| Dense | EmbeddingGemma query embedding against the int8 flat index (exact scan), for the question as typed and as corrected |
| Keyword | Words of the question weighted by rarity in the user's own text (IDF); a word in most items counts as filler. No stop-word list |
| Expansion | Only if the keyword search found nothing telling: the model suggests words an answering document might contain |
| Date | Items saved in the period (for past and present) and chunks with a date in the period (for present and future) |

**E. Fuse and select.** Reciprocal rank fusion (k = 60) merges the rankings, with a small boost for date matches. A context selector keeps at most five chunks, skips repeated text, and stays inside a character budget. Day questions keep one or two chunks per item so every item shows.

**F. Special answers without the model.** A question that only asks what was saved in a period ("what did I add today") is answered by the database as a list. If a question names something specific that matches nothing ("which movie did I watch last week"), the list is shown with a message saying nothing matched the content.

**G. Lists of dated items.** When a period picks out two or more items, the model is asked once whether the question wants a list. If so, each item is judged on its own ("is this one of the things asked for?") and the answer is built from the items' own text, one line each. This is limited to dated lists because asking every question made ordinary answers worse.

**H. Prompt and generate.** The prompt has fixed rules (answer only from the context, say NO_ANSWER when the text does not hold it, a related item is not an answer), today's date, each chunk with its source and saved date, relative date notes ("due 20 Oct (tomorrow)", computed in code because small models are poor at date arithmetic), and the question. Generation runs on LiteRT-LM (GPU first, CPU fallback) at temperature 0.3.

**I. Check the reply.**

- A reply of `NO_ANSWER` is replaced by a localized "I couldn't find this in your saved items" message and no sources are listed.
- The whole reply is read first, then every value in it that must be exact (any word containing a digit: amounts, dates, references) is compared with the prompt. "9,600" and "9600" count as equal; a value not in the text is rejected and the best matching sentence from the saved text is shown instead.
- Without a loaded model, answers fall back to the best matching sentence from the retrieved text.

**J. Show.** The answer, the source cards with highlighted excerpts, and a line saying the answer was written by the on-device model and can be wrong.

---

## 7. Data and storage

**Tables (Room, version 12)**

| Table | Contents |
|---|---|
| `memories` | One row per saved item: file name, title, type, dates (saved and captured), note, status, source URI (for watched folders) |
| `chunks` | Chunk text, owning item, order, the embedding blob and the id of the model that made it |
| `chunk_dates` | Each calendar day written in a chunk (local midnight, milliseconds), with a marker row for chunks read and found to hold no date; deleted with the chunk (foreign key cascade) |
| `models` | Downloaded model records |
| `indexed_folders` | Watched folders |

**Vectors.** The database blobs are the source of truth. An in-memory index is built on the first search (and warmed at app start): one signed byte per dimension plus a scale per vector in a single array. Search is an exact scan, ordered by cosine similarity. After 8 vectors the average vector is subtracted by algebra on three stored numbers per vector (no second copy), because sentence embeddings share a large common part that makes short generic items look close to everything; the average is refreshed when the collection doubles, halves, or drops below 8.

**Versioned embeddings.** Every vector records the model and prompt format that made it. A model switch re-embeds in the background from stored text without losing the old vectors until the new ones exist, and vectors from different models are never compared. A stand-in made when the embedder cannot run is saved under its own name and is never searched as if it were real.

**Migrations.** Twelve schema versions, with a migration test that runs every step and checks data survives. The "one memory per watched file" rule is a trigger plus an ordinary index, because Room cannot validate a hand-made partial index.

**Database safety.** Before the first start of an update that changes the layout, the database file is copied aside; if the upgrade fails, the copy is put back and the app runs on a temporary empty database with a message, so nothing is lost. A database SQLite reports as damaged (or unreadable because its key is gone) is renamed and kept, not deleted, which is what Android does by default.

---

## 8. Security and privacy

| Asset | Protection |
|---|---|
| Original files | `EncryptedFile`, AES-256-GCM, Keystore master key |
| Searchable text, notes, vectors | SQLCipher (AES-256) database. The key is 32 random bytes made on the phone, wrapped by a Keystore AES-GCM key and stored only in wrapped form. It is not tied to the fingerprint, so changing biometrics does not lock the user out |
| App access | Optional biometric lock. The vault relocks after 30 seconds out of sight (long enough for the file picker); the lock state lives in a view model, never in saved state, so it is not restored as "open" in a new process |
| Screen | The window is secure (no screenshots, blank in the recent-apps list) while the lock is on, and optionally always |
| Backups | Switched off |
| Network | Used only for the one-time model downloads (internet permission) |

**What this does and does not defend against.** It protects data at rest against someone who copies files off the phone or a backup, and against shoulder-surfing through the recent-apps screen. It does not protect against a rooted device with the app running and unlocked, malware with accessibility access, or a compromised Keystore. The models are downloaded from third-party hosts, mitigated by pinned SHA-256 checks.

**Privacy claims that are literally true:** no account, no analytics, no cloud sync, nothing leaves the device after the downloads. Claims that were reworded because they were not true: "everything is encrypted" was false while the database was plain, which is why SQLCipher was added.

---

## 9. On-device ML: models and runtimes

| Role | Model | Size | Runtime | Notes |
|---|---|---|---|---|
| Answers | Gemma 4 E2B (instruction tuned), Apache-2.0 | about 2.6 GB file, `.litertlm`, 4-bit | LiteRT-LM 0.16.0, GPU first, CPU fallback | Context 4,096 tokens; top-k 40, top-p 0.9, temperature 0.3 |
| Search | EmbeddingGemma 300M, int4/int8 `.task`, Gemma terms | about 184 MB | MediaPipe text embedder | 768 dimensions; separate query and document formats; downloaded on Wi-Fi, resumable, checksum-verified |
| Search fallback | Universal Sentence Encoder, bundled | small | MediaPipe | 100 dimensions; used until EmbeddingGemma is in place |
| Text in images | ML Kit text recognition v2, bundled | in the APK | ML Kit | PDFs are drawn page by page first |

**Runtime choice.** The first engine was llama.cpp on the CPU with a GGUF file: 25 to 53 seconds per answer on the S24. LiteRT-LM on the GPU: about 0.9 seconds to the first word and about 1.8 seconds for a whole answer (2.6 seconds of extra load time on start). The same weights; the difference is the runtime. llama.cpp has since been removed (task P9.4).

**GPU safety.** The first GPU start leaves a marker; if the process dies before it is cleared, the next start uses the CPU and remembers the GPU is unusable on that device.

**Device support.** About 6 GB of RAM is advised for the model; phones under about 4.5 GB report that instead of downloading it, and search keeps working. 64-bit ARM only.

---

## 10. Design principles

1. **No hand-written word lists or regular expressions decide meaning.** Which question words matter is learned from the user's own text (rare words count more). Dates come from locale data (ICU, `java.time`). Typo correction uses the saved vocabulary. The model's replies are read only through agreed markers (`NO_ANSWER`, one digit, one word), not by matching language. Consequence: the same code works in any language the phone has data for.
2. **Measure before and after, and report negatives.** Every idea has a number next to it, including the ones removed.
3. **Never lose data.** Copy before upgrade, keep damaged files, roll back half-written items, check before write.
4. **Say less rather than something wrong.** Refuse, or show the source sentence, rather than show an unverified answer.
5. **Everything the user reads is a string resource**, errors travel as codes, so translation is possible.

---

## 11. How quality is measured

**Three question collections**, each built by hand from realistic items (bills, tickets, notes, IDs, photos with text):

| Collection | Items | Questions | Purpose |
|---|---|---|---|
| First set | 20 | 83 | Development |
| Held-out | 26 (plus 150 look-alike distractors) | 89 | Choosing between options, so no longer untouched |
| Locked | 42 (plus 160 distractors) | 232 | Written after the first two had been used for decisions, kept for measurement. Not to be tuned against |

Question groups: direct lookups, reworded questions that share no words with the item, messy questions (typos, capitals, one word), dates and date reasoning, yes/no, never saved, and near-misses (a related item is saved but not the fact asked for). Each question has the words a right answer must contain; a refusal is right for never-saved and near-miss questions.

**Judge.** Compares the answer's text with the expected words, ignoring formatting (grouping commas, leading zeros, word order of dates). A wrong or missing value still fails.

**Layers of tests**

- 660 unit and integration tests (JVM, Robolectric with a real Room database).
- Device tests on the phone: the real engines, the database migration chain, quality suites for retrieval and for answers, an invariance suite, a due-date suite.
- **Invariance (metamorphic) tests**: the same question with one typo, two typos, capitals, chatty wording, and a vault three times fuller; a question counts as lost when it was found as asked and is not afterwards.

**Statistics.** Differences are judged with paired comparisons (bootstrap interval, exact McNemar test) on the same questions. Two runs of the same code differ by up to about three questions on the held-out set because the model samples at temperature 0.3, so differences smaller than that are noise.

**Pitfalls found in the measuring itself** (all worth telling):

- A run with the wrong embedder selected (the bundled one, not EmbeddingGemma) made retrieval look 5 to 10 points worse, until the flag was fixed.
- A result measured on the PC with a 16-bit model (three chunks beat five) reversed on the phone with the 4-bit model.
- Choosing a setting while looking at the locked set makes that set unusable as a final test.

---

## 12. Results

All on a Galaxy S24 with EmbeddingGemma search and Gemma 4 E2B answering, final build, English only.

**Retrieval** (is the right item in what the model reads?)

| Set | Questions | In the top five | Ranked first |
|---|---|---|---|
| First set | 71 | 71 (100%) | 69 (97%) |
| Held-out | 79 | 75 (95%) | 72 (91%) |
| Locked | 168 | 166 (99%) | 153 (91%) |
| All | 318 | 312 (98%) | 294 (92%) |

**Answers (whole pipeline)**

| Set | Correct |
|---|---|
| First set | 80 of 83 (96%) |
| Held-out | 81 of 89 (91%) |
| Locked | 213 of 232 (92%) |
| All | about 371 to 374 of 404 (92%); repeated runs differ by about 3 because the model samples |

Later changes (the dated-list path, the prompt experiments) moved the three-set total by only a few questions either way, inside that noise; the README has the log.

**By kind (locked set).** Answerable questions 96.5% (165 of 171, measured on the earlier emulator build); questions never saved: 19 of 20 refused; near-misses 35 of 41 (85%) after the refusal example was added to the prompt (it was 24 of 41, 59%, before). The near-miss figure is no longer a clean measurement because the prompt was changed after seeing those failures. Date reasoning is the weakest group.

**Robustness** (71 first-set questions, still found after the change)

| Change | Before the fixes | After |
|---|---|---|
| One typo | 65 | 69 |
| Two typos | 62 | 65 |
| Capitals with "???" | 70 | 71 |
| Chatty wording | 68 | 69 |
| Vault three times fuller | not measured | 70 |

**Dates inside items** (21 due-date questions with known dates)

| | Feature off | On |
|---|---|---|
| Dated items that reached the model | 18 of 33 | 33 of 33 |
| Answers naming exactly the right items | 3 of 21 | 12 of 21 |
| Items named: precision / recall / F1 | not measured | 0.81 / 0.88 / 0.84 |

**Scale and speed**

| Chunks | Old index (per-vector objects + random-projection codes) | Current flat int8 index |
|---|---|---|
| 10,000 | first search 24 s, 75 MB heap | 2.9 s, 12 MB |
| 30,000 | out of memory | 7.5 s, 29 MB |
| 50,000 | out of memory | 10.8 s, 46 MB |

A later search costs about one second (nearly all of it embedding the question); the scan itself is under 100 ms. Whole questions take about 3 to 5 seconds on the S24 GPU (the model alone: 0.9 s to the first word, 1.8 s for a short answer).

---

## 13. Trade-off log

| Decision | Alternatives | Chosen and why | Cost |
|---|---|---|---|
| On-device RAG | Cloud LLM | Privacy is the product; works offline | A 2B model is weaker and the model download is large |
| Gemma 4 E2B | Qwen3-1.7B, Qwen3.5-2B, SmolLM3-3B, granite-4.2-3b, bigger E4B | Scored 343 of 386 on the same prompts against 316 to 327 for the others; E4B rejected for size and RAM | 2.6 GB file, about 6 GB RAM advised |
| LiteRT-LM on GPU | llama.cpp on CPU | 25 to 53 s down to about 2 s per answer | Pinned to an older version (newer ones need a newer Kotlin); GPU crash handling needed |
| EmbeddingGemma 300M | Bundled USE (100-d) | Much better on questions that share no words with the text | A 184 MB download and a background re-embed on switch |
| Exact flat int8 scan | Approximate indexes (random-projection codes, HNSW, binary prefilter) | Exact results, 8x less memory than per-vector objects, simple, fast enough to 50,000 chunks | Linear time; would need a different index near 200,000 chunks |
| Hybrid retrieval with rank fusion | Dense only | Keyword catches exact IDs and rare words that vectors miss; fusion needs no score calibration | Two code paths |
| IDF word weights from the vault, locale data for dates | Stop-word lists, regexes | Works in any language, no maintenance | Needs a vocabulary snapshot; small vaults give weak statistics |
| Exact-value check on answers | Trust the model; LLM judge | Cheap, deterministic, language-independent; catches invented numbers | Cannot catch a right value taken from the wrong field, or a wrong value that appears elsewhere in the text |
| Read the whole answer before showing it | Stream tokens | Allows the check | Text appears after generation, not word by word |
| Five chunks in the prompt | Three | Three won on the PC and lost on the phone (371 vs 366) | Longer prompts |
| List path only for dated lists | Ask every question whether it wants a list | Asking all fell from 371 to 355 correct and tripled the time | Lists without dates ("list my bills") get the normal one-sentence answer |
| SQLCipher with a random Keystore-wrapped key | Key from the fingerprint; plain database; encrypt fields | Survives biometric changes; whole database protected | Extra native library; a lost key means the data cannot be opened (the file is kept) |
| Backups off | Cloud backup | No plaintext copy leaves the phone | Uninstall or a new phone loses the vault (export was deferred) |
| Own open helper for SQLCipher | The library's Room adapter | The library's adapter lets SQLite delete a file it cannot open; this one renames and keeps it | A small amount of code to maintain |
| Relock after 30 s | Immediately; never | Lets the file picker and notifications work without asking again | A short window with the vault open |
| Local database upgrade snapshot | Trust migrations | A failed upgrade restores the old file | Disk space for one extra copy until two clean starts |
| Quality sets written by hand, locked one kept apart | Generated questions | Realistic wording; honest final test | Small (404 questions), single author |

---

## 14. Things I tried that did not work

Each was measured; none is in the app. This list is as useful in an interview as the successes.

| Idea | Result |
|---|---|
| Ask the model to quote evidence and give a verdict in a structured format | The 2B model drifted from the format; correctness fell (held-out 69 of 89, first set 68 of 83). Reverted |
| Separate yes/no relevance call on the retrieved text | Refused 10 of 10 never-saved but also 13 of 75 answerable questions, and doubled the time |
| Raw search scores as an answer-or-refuse threshold | The medians for answerable and not-saved questions overlap (dense 0.46 vs 0.43), so no threshold separates them |
| Small BERT readers (TinyRoBERTa and MiniLM, SQuAD 2.0) | Found the value for 56 to 75% of lookups against about 96% for Gemma; as a veto they would have refused 38 to 44% of answerable questions to catch 2 of 6 mistakes |
| Zero-shot NER as a reader (GLiNER, the question as label) | 42 to 56% of lookups; recovered at most 2 questions per set that Gemma missed |
| Pick the answer line first (numbers over reordered lines, majority), then answer from it | Fixed one lookup but hurt date reasoning and yes/no, and took 5 to 11 s. As a refusal gate it did not help: the model picks the same wrong line every time, so agreement does not expose a near-miss |
| Ambiguity detector from how question words spread over items | Flagged 7 of 168 questions that have one right item, fired on questions that should say "not found", and missed the case it was built for |
| Fact cards (the model writes "label: value" per chunk, kept only if the value is verbatim in the text) | 94% of expected values recovered (lenient), but 3.7 s per chunk, unreliable format, and no way to check label correctness. Not shipped |
| Hyperdimensional (HDC) character n-gram retrieval | Beats word matching clearly under typos (130 vs 117 of 168 in the top five) and OCR noise, but adds nothing to dense plus keyword plus spelling correction: the top five is unchanged and first place gets worse. Binary storage loses 3 to 6 points. Look-alike-aware character codes gave no gain |
| A second short search for long chatty questions | No change on the invariance tests; held-out retrieval fell from 75 to 72 of 79 |
| Reword the prompt so a name in the text is never "you" | 369 correct against 371 over the three sets |
| LoRA fine-tune for grounded refusals (trained on machine-written records, adapter strength set after training) | On unseen record kinds, correct refusals rose from 35% to 54% at 4-bit with almost no loss on answerable questions (significant). On human-written questions: changes of -3 to +3 per set, no consistent effect. Not shipped |
| Three chunks in the prompt | +7 of 386 on the PC, -5 of 386 on the phone |
| Open Knowledge Format | Not an accuracy tool; could serve as an export format |

The recurring lesson: a 2B model is the bottleneck on judgement, so anything that asks it to decide more makes things worse, while anything done deterministically around it (checking, date logic, rendering from source) helps.

---

## 15. Bugs and lessons worth telling

- **Room and a hand-made partial index.** Early builds added a unique partial index by raw SQL for "one memory per watched file". Room validates every index against its exported schema and cannot declare a partial one, so every later upgrade failed with "Migration didn't properly handle: memories". Fix: an ordinary index declared on the entity plus a trigger that replaces the older row, migration 10 to 11, and a migration test that runs the whole chain.
- **Android deletes a corrupt database by default,** and a probe I wrote to read the version number used the default handler and deleted a damaged file. Fix: a do-nothing error handler for probes, and an open helper that renames damaged files instead.
- **Android quietly opens a database read-only** when it cannot lock it, skipping the upgrade. The opener now treats read-only or a wrong version as a failed start.
- **Native-library and toolchain traps.** Newer LiteRT-LM versions are built with a Kotlin version this project cannot read; the Flow API crashed with a missing-method error, so the callback API is used. R8 stripped classes MediaPipe references; keep rules were added. The SQLCipher library is 16 KB aligned (a Play requirement), checked on the release build.
- **A job that works on Android 12 and breaks on 10 and 11.** Expedited work needs a foreground notification before Android 12; the workers had none. Found by reading the platform rules, fixed and tested.
- **A deletion race.** Deleting an item while the background worker was embedding it left orphan chunks and vectors. Fix: an existence check inside the write transaction, work cancelled on delete, an orphan sweep, and results dropped when their chunk is gone.
- **Mislabelled stand-in vectors.** A hash-based vector used when the embedder fails was saved under the real model's name and never rebuilt. Fix: its own name, kept out of the index, always due for re-embedding.
- **The index average after deletions.** The subtracted average vector went stale after many deletes; it is now recomputed or dropped.
- **The first user-visible bug found by measuring robustness:** typed capitals (shouted questions) cut first-place retrieval nearly in half with the bundled model; a normaliser fixed it.
- **Honest documentation.** The README claimed everything was encrypted while the database was plain; that was found in review, fixed with SQLCipher, and the claim now says exactly what is encrypted.

---

## 16. Limitations and what is next

**Known limitations**

- Answers that need several items at once are the weakest area: lists of dated items reach 12 of 21 exactly right, and lists without dates get a one-sentence answer. "Today" and "this week" offer both readings, so "what did I add today" can list items dated today.
- Near-misses (a related item saved, the asked fact missing) are answered wrongly about 15% of the time on the locked set (6 of 41), and that figure was tuned after seeing failures.
- Role mix-ups ("who owns testing" answered "you") and answerable questions refused are model-judgement errors the exact-value check cannot catch.
- English only in the measurements; Hindi and others are untested for answer quality. One device (Galaxy S24) plus an emulator.
- 404 hand-written questions, one author; differences under about three questions are noise.
- No export or import; uninstalling loses the vault.
- Models are downloaded from third-party hosts (checksum-pinned).

**What I would do next**

1. A closed beta on 4 or more different phones with a real release key.
2. Mirror the models on a host I control; add a crash and GPU-hang safety net (GPU, then CPU, then extractive) and a local diagnostics log.
3. A larger question set with human-checked labels and several runs per setting.
4. A grounded-refusal fine-tune trained on more human-like data, if it can be made to transfer.
5. Export (possibly in an open format) and the "documents that remind you" feature (local reminders from dates already extracted).

---

## 17. Interview questions and answers

**Why on-device instead of calling a hosted model?**
Because the content is bills, IDs and medical papers. Sending them to a server is the wrong default, and an offline assistant is also a clear point of difference. The cost is a smaller model, which the rest of the design is built around.

**Walk me through what happens when I ask a question.**
Normalise, find a date phrase, correct typos from my own vocabulary, run dense and keyword retrieval (plus date lookups), fuse the rankings, pick up to five chunks, build a prompt with computed date notes, generate on the GPU, then handle a not-found reply, check every number against the text, and show the answer with sources.

**Why hybrid search?**
Dense vectors handle meaning ("where did I stay on my trip" finds a hotel booking) but miss exact identifiers and rare words; keyword search is the reverse. Reciprocal rank fusion combines them without calibrating two different score scales.

**Why an exact flat int8 index and not HNSW?**
At phone scale exactness and simplicity win. Per vector it stores one byte per dimension plus a scale, so 50,000 chunks take about 40 MB and a scan is under 100 ms. The previous per-vector object index ran out of memory at 30,000 chunks. HNSW would help beyond roughly 200,000 chunks.

**What does subtracting the average vector do?**
Sentence embeddings share a big common component, so short generic items look close to every question. Subtracting the corpus mean (done algebraically from stored dot products, without a second copy of the data) removes that and improves ranking.

**How do you stop the model from making things up?**
Three layers: the prompt tells it to reply with a marker when the text lacks the answer (with one example that a related item is not an answer; near-misses went from 59% to 85% on the locked set), which the app turns into a clear message; every number or reference in an answer must appear in the retrieved text or the answer is replaced with the source sentence; and the user sees the source cards. The honest limit: it cannot catch a right value taken from the wrong field.

**Why no stop-word list?**
It would be per-language maintenance. A word that appears in most of the user's own items is, by definition, filler for that user; rare words carry weight. This is inverse document frequency computed from the vault, so it works in any language.

**How do dates work?**
Relative phrases come from the phone's ICU data and explicit dates from `java.time`, in all the phone's languages. A period in the past means when something was saved; a period in the future means what falls in it, found through a table of the dates written inside each chunk. The relative labels shown to the model ("in 3 days") are computed in code, since small models are bad at date arithmetic.

**What did you do about typos and OCR errors?**
Typos are corrected only toward words that exist in the user's own text and only for words not already in it; swaps are corrected from five letters. OCR look-alikes (I, l, 1, |; O, 0) are searched in all their spellings for identifiers. I measured the effect with an invariance test: one typo went from 65 to 69 of 71 still found.

**How do you evaluate quality when there is no benchmark for this?**
Three hand-written collections with a locked one never used to choose settings, question groups including near-misses and never-saved, an invariance suite (typos, capitals, chatter, a fuller vault), a due-date suite whose right answers come from the calendar, and paired statistics. I also record run-to-run noise (about three questions) so I do not over-read small differences.

**Tell me about something that did not work.**
Many things; for example fine-tuning for refusals. It raised correct refusals from 35% to 54% on record kinds it had never seen, but on my human-written sets it changed results by -3 to +3 per set, so I did not ship it. Or: asking every question whether it wants a list made the three sets fall from 371 to 355 correct and tripled the time, so I limited it to dated lists. The pattern is that asking a 2B model to decide more usually hurts; deterministic checks around it help.

**What was the hardest bug?**
The database upgrade failure from a raw partial index that Room could not validate, which broke every later upgrade. It led to a trigger-based design, a migration test across all versions, and a safe-upgrade mechanism that snapshots the file first.

**How do you handle a failed database upgrade or corruption?**
The file is copied before an upgrade; on failure the copy is restored and the app runs on a temporary empty database with a message. A damaged file is renamed and kept, not deleted.

**How is the data secured?**
Files are encrypted with EncryptedFile; the searchable database is SQLCipher with a random key wrapped by an Android Keystore key, not derived from the fingerprint. There is an optional biometric lock that relocks after 30 seconds away, the window is hidden from screenshots and the recent-apps list while it is on, and backups are off. It does not defend against a rooted phone with the app unlocked.

**Why did you choose Gemma 4 E2B?**
I compared it with four other models of at most 3 billion parameters on the same 386 prompts: 343 correct against 316 to 327. A bigger model (E4B) was rejected for storage and RAM. It is Apache-2.0, and LiteRT-LM provides a phone-ready file with GPU support.

**Why LiteRT-LM and not llama.cpp?**
Same weights, very different speed on the S24: 25 to 53 seconds per answer on the CPU with llama.cpp against about 2 seconds on the GPU with LiteRT-LM. The GPU path has a crash marker so a device where it fails falls back to the CPU.

**What would break at 10 times the data?**
Retrieval would hold (the scan is linear but small), the first-search index build would take longer (about 11 seconds at 50,000 chunks, hidden by a background warm-up), and the keyword path's per-word scans would need a proper full-text index. The vocabulary snapshot is rebuilt when the chunk count changes, so it would also need to become incremental.

**What would you do differently?**
Set up the evaluation protocol on day one (locked set, paired statistics, the right embedder flag), because early numbers were wrong in ways I only caught later. And measure on the phone's 4-bit model from the start, not on a PC.

**How did you decide what not to build?**
Each idea had to beat a baseline on the same questions. Small readers, NER, line selection, HDC fusion, fine-tuning and a second search all lost or tied, so they are documented but not in the app.

**What is novel here?**
Not any single technique; the contribution is the system and its measurement: a no-word-list pipeline that works across locales, verification of answers against the source, a metamorphic robustness test on a phone, dated-list answers rendered from source with per-item judgement, and a negative-results record (including a PC-to-phone transfer failure).

**What are the privacy trade-offs?**
No backup means no recovery; the lock has a 30-second grace window; models come from third-party hosts. All of these are stated, not hidden.

**Is it production ready?**
It is a release candidate for a closed beta: builds, tests and a release build pass, and it runs on a real phone with real data. A public launch needs a release key, store paperwork, more devices, a mirrored model host and a crash safety net.

---

## 18. Numbers to remember

| Fact | Number |
|---|---|
| Unit and integration tests | 660 |
| Question sets | 404 questions (83 + 89 + 232) |
| Retrieval, right item in top five | 98% (312 of 318) |
| Retrieval, ranked first | 92% (294 of 318) |
| Answers correct (whole pipeline) | about 92% (371 to 374 of 404) |
| Never-saved questions refused (locked) | 19 of 20 |
| Near-misses answered right (locked) | 35 of 41 (85%; was 59% before the refusal example) |
| One typo still found | 69 of 71 |
| Capitals with "???" still found | 71 of 71 |
| Due-date questions exactly right | 12 of 21 (was 3) |
| Dated items reaching the model | 33 of 33 (was 18) |
| Index memory at 50,000 chunks | about 46 MB |
| First search at 50,000 chunks | 10.8 s (hidden by warm-up) |
| Answer time on the S24 GPU | about 3 to 5 s per question (was 25 to 53 s on llama.cpp CPU) |
| Model file | about 2.6 GB (Gemma 4 E2B), 184 MB (EmbeddingGemma) |
| Database schema version | 12 |
| Upload cap | 25 MB |
| Relock grace | 30 s |
| RRF constant | 60 |
| Prompt chunks | 5 |

---

## 19. Glossary

- **RAG**: retrieval-augmented generation; fetch relevant text, then let a language model answer from it.
- **Embedding**: a vector that represents the meaning of a text; similar meanings are close.
- **Chunk**: a piece of an item's text (about 400 to 600 tokens) that is embedded and searched.
- **Dense and keyword search**: vector similarity versus word matching.
- **RRF (reciprocal rank fusion)**: merging rankings by summing 1 / (k + rank) for each list.
- **IDF**: inverse document frequency; rare words weigh more.
- **Near-miss**: a related item is saved but the fact asked for is not.
- **Invariance (metamorphic) test**: change the input in a way that should not change the result and check it does not.
- **McNemar test**: a paired test for whether two systems differ on the same questions.
- **LoRA**: a small trainable add-on to a model's weights; its strength can be scaled after training.
- **Quantisation (int8, 4-bit)**: storing numbers in fewer bits to save memory.
- **LiteRT-LM**: Google's on-device runtime for language models (the engine that runs Gemma here).
- **SQLCipher**: an encrypted version of SQLite.
- **Keystore**: Android's hardware-backed key storage.
- **HDC (hyperdimensional computing)**: representing data as very long random vectors combined by simple operations.
