# Typo-tolerant lexical search and OCR-error robustness for an offline Android search app

Scope: Room/SQLite store of ML Kit OCR text, PDF text and notes. Failing cases: "wehn does my passprt appointment hapen" (typos, no fuzzy matching) and "AI-101" OCR'd as "Al-101". Constraint: no hard-coded word lists or regexes, statistical or structural methods only. Research date: 2026-10-12. Claims marked UNVERIFIED are not confirmed by a primary source I could open. Arithmetic marked "(my calculation)" is derived by me, not cited.

## 1. SQLite FTS5 on Android: availability, tokenizers, bundling, size, BM25

### Takeaway
The framework SQLite on Android cannot be relied on for FTS5 or the trigram tokenizer: AOSP historically compiled only FTS3/FTS4, and API <= 33 ships SQLite <= 3.32 (trigram needs 3.34, as stated in the assignment). Bundling SQLite (androidx.sqlite `BundledSQLiteDriver`, which Room documents as supporting FTS5 regardless of SDK, or requery sqlite-android 3.50.4) is the production route. FTS5 trigram gives indexed substring/LIKE matching and bm25 ranking, at roughly 2-3x index size in the small public examples I found.

### Cited Findings
- Android SQLite version depends on the Android version; upgrades normally arrive with a new API level but can occur within one (API 34); OEMs may ship different versions. The table as summarized by a search tool (not read verbatim by me): API 21 = 3.8, 24 = 3.9, 26 = 3.18, 28 = 3.22, 30 = 3.28, 31 and 33 = 3.32, 34 = 3.42/3.39, 35 = 3.44, 36.1 and 37 = 3.50. A release not in the table uses the next-lower listed version. — [Android reference: android.database.sqlite](https://developer.android.com/reference/android/database/sqlite/package-summary) (UNVERIFIED rows: my direct fetches of this page returned only the nav sidebar; the values come from a search-engine summary, which itself flagged API 34 listed twice)
- AOSP `external/sqlite` build files (older branches such as oreo-dev) list SQLITE_ENABLE_FTS3, FTS3_BACKWARDS and FTS4 with no FTS5 entry, and compile with SQLITE_OMIT_LOAD_EXTENSION. Current-branch flags not confirmed. — [AOSP external/sqlite Android.mk (oreo-dev)](https://android.googlesource.com/platform/external/sqlite/+/refs/heads/oreo-dev/dist/Android.mk)
- A forum poster states no Android version's SQLite includes FTS5 and recommends bundling SQLite; anecdotal, not official. — [B4A forum thread](https://www.b4x.com/android/forum/threads/sqlite3-fts5.110369/)
- Room docs: FTS is available through `@Fts3`, `@Fts4`, `@Fts5`; with `AndroidSQLiteDriver` it depends on the SDK's SQLite, and "If you use `BundledSQLiteDriver`, Room supports all FTS versions regardless of the Android SDK version." — [Android Room docs: defining data](https://developer.android.com/training/data-storage/room/defining-data)
- A search summary of the Room `Fts5` reference says FTS5 availability depends on the driver and that for Android `BundledSQLiteDriver` supports FTS5 (page body itself not readable via fetch). — [androidx.room3 Fts5 reference](https://developer.android.com/reference/androidx/room3/Fts5)
- `androidx.sqlite:sqlite-bundled` is "SQLite compiled from source"; `BundledSQLiteDriver` is the recommended driver, offering "the most up-to-date version and consistency" across KMP platforms. Since 2.6.0 (2025-09-10) it supports `addExtension` for loading SQLite extensions; 2.6.1 reduced JNI dependencies; 2.5.1 allows loading the native lib from a custom path. Current stable is 2.7.1 (2026-09-09). The bundled SQLite version and compile options are not stated on these pages. — [AndroidX sqlite release notes](https://developer.android.com/jetpack/androidx/releases/sqlite); [Android KMP SQLite docs](https://developer.android.com/kotlin/multiplatform/sqlite)
- requery/sqlite-android: bundles SQLite 3.50.4; README lists JSON1 and FTS5 among features while its Changes section says FTS3, FTS4 and JSON1 are compiled in (inconsistent, verify with `PRAGMA compile_options`); ICU not mentioned; native library about 1.2 MB (armeabi-v7a), 1.7 MB (arm64-v8a), 1.7 MB (x86), 1.8 MB (x86_64); minSdk 21; releases tab empty in the captured page, so maintenance cadence unclear. — [requery/sqlite-android](https://github.com/requery/sqlite-android)
- FTS5 trigram tokenizer: "a query or phrase token may match any sequence of characters within a row"; options `case_sensitive` (default 0) and `remove_diacritics` (only with case_sensitive 0); indexed LIKE and GLOB are supported "unless the remove_diacritics option is set"; substrings under 3 unicode characters "do not match any rows"; LIKE/GLOB with no 3-char literal run falls back to a full scan; with `detail=none`/`column`, full-text queries may not contain tokens longer than 3 characters; ESCAPE clauses defeat the index. — [SQLite FTS5 docs](https://www.sqlite.org/fts5.html)
- `remove_diacritics` for trigram was added in a Nov 2023 check-in and is available from SQLite 3.45 (per GRDB), so it is absent on API <= 35's framework SQLite 3.44 if the table above is right. — [GRDB.swift PR 1655](https://github.com/groue/GRDB.swift/pull/1655); [SQLite check-in](https://sqlite.org/cgi/src/info/0d50172477064dce)
- unicode61: separators = Unicode 6.1 space/punctuation by default; options `remove_diacritics` (0/1/2), `categories` (default "L* N* Co"), `tokenchars`, `separators`. E.g. `tokenchars '-_'` keeps hyphenated codes as one token. — [SQLite FTS5 docs](https://www.sqlite.org/fts5.html)
- bm25(): k1 = 1.2 and b = 0.75 are hard-coded; lower is better; per-column weights via extra arguments, e.g. `bm25(email, 10.0, 5.0)`. — [SQLite FTS5 docs](https://www.sqlite.org/fts5.html)
- `fts5vocab` virtual table exposes the index vocabulary: type "row" gives `term`, `doc` (rows containing it), `cnt` (total instances). — [SQLite FTS5 docs](https://www.sqlite.org/fts5.html)
- Index-size levers: `detail=full/column/none` (an email test: 743 / 340 / 134 MiB FTS index for a 1636 MiB corpus), `columnsize=0` drops the docsize table, contentless tables, and contentless_delete (3.43+, preferred over classic contentless). — [SQLite FTS5 docs](https://www.sqlite.org/fts5.html)
- Custom tokenizers can emit synonyms at the same position with `FTS5_TOKEN_COLOCATED` (the page's "1st"/"first" example), recommended for either document-side or query-side, not both. — [SQLite FTS5 docs](https://www.sqlite.org/fts5.html)
- Trigram size/speed anecdotes (small, not benchmarks): 6.7 MB plain table grew to 17.6 MB with FTS5 trigram (about 2.6x; Japanese write-up); about 200k patient records gave a ~17 MB trigram index and `LIKE '%term%'` took ~110 ms at 200k rows before trigram; unicode61 matches token prefixes, so "mith" will not find "Smith". — [Issoh.co.jp write-up](https://www.issoh.co.jp/tech/details/9314/); [Bitfount migration](https://docs.bitfount.com/api/bitfount/cache/migrations/indexes/create_patients_search_index)
- spellfix1 is "not included in the SQLite amalgamation and is not a part of any standard SQLite build", loaded as an extension, can be populated from `fts4aux`; its phonetic key maps vowels and letters like p/b/f/v to shared symbols (hand-written English-oriented rules). — [SQLite spellfix1](https://www.sqlite.org/spellfix1.html)

### Inferences
- Treat "FTS5 + trigram" as requiring a bundled SQLite. Gate startup with `SELECT sqlite_version()` and a trial `CREATE VIRTUAL TABLE ... USING fts5(x, tokenize='trigram')`; fall back to a plain LIKE path if it fails.
- Because `remove_diacritics` disables indexed LIKE/GLOB for trigram tables and needs 3.45+, do diacritic/case folding yourself (NFKC + case fold + diacritic strip with `java.text.Normalizer`/ICU) on both indexed text and query, then use the plain trigram tokenizer on the folded text.
- `fts5vocab` gives the corpus vocabulary and document frequencies (IDF) without extra storage, which is exactly the input SymSpell-style correction needs. spellfix1 is not recommended (not in standard builds, English-centric phonetic hash conflicts with the no-hard-coded-rules constraint).
- `detail=none` plus queries expressed as OR of individual trigram tokens (each at most 3 characters) is compatible with the documented restriction and could cut index size a lot, but this is untested.
- 10k-100k small documents is far smaller than any size in the anecdotes; expect trigram index of a few MB to tens of MB. No benchmark specific to that scale was found.

### Gaps
- The exact SQLite version and compile options (FTS5, trigram) of `sqlite-bundled` 2.7.x were not found on any page I could read. Check `PRAGMA compile_options` on a built APK.
- Android per-API SQLite table could not be read verbatim; no source confirms whether any current Android build enables FTS5.
- Trigram tokenizer introduction version (3.34) was not in the fetched docs; taken from the assignment.
- No published trigram vs unicode61 benchmark at 10k-100k documents on a phone; no Room-FTS5 performance data.

## 2. N-gram matching, edit distance, SymSpell, BK-trees, and how search engines define typo tolerance

### Takeaway
For a corpus-built vocabulary, SymSpell symmetric-delete is the fastest and simplest typo corrector (author-reported 0.033 ms/word at edit distance 2, 1870x faster than a BK-tree at 500k words) and works from a corpus with no hand lists; character n-gram overlap (pg_trgm style) catches multi-character damage but misses short-word transpositions. All major engines cap at 2 edits and scale allowed edits by word length, but the thresholds are tunable heuristics aimed at false-positive control, not derived from data.

### Cited Findings
- SymSpell: 0.033 ms/word (edit distance 2) and 0.180 ms/word (distance 3), single core on a 2012 MacBook Pro; "1,870 times faster than BK-tree" (dictionary 500,000, max distance 3); about 25 deletes generated for an average 5-letter word versus about 3 million possible errors within distance 3; prefix indexing cuts memory by "more than 90%" depending on prefix length and edit distance; `CreateDictionary` builds a dictionary from a text corpus; terms must be lowercase; author benchmarks only, ports not verified by the author. — [SymSpell README](https://github.com/wolfgarbe/SymSpell)
- Lucene FuzzyQuery: Damerau-Levenshtein (optimal string alignment) by default, transpositions optional; max 2 edits; docs say larger distances "are generally not useful and will match a significant amount of the term dictionary" and suggest n-gram approaches beyond that; very short terms may not match because of scaled distance. — [Lucene FuzzyQuery source (8.7.0)](https://code.yawk.at/org.apache.lucene/lucene-core/8.7.0/org/apache/lucene/search/FuzzyQuery.java)
- Elasticsearch `fuzziness: AUTO`: length 0-2 exact, 3-5 one edit, more than 5 two edits (`AUTO:[low],[high]` defaults 3 and 6). — [Elasticsearch fuzziness docs](https://www.elastic.co/guide/en/elasticsearch/reference/current/common-options.html#fuzziness)
- Meilisearch defaults: 1-4 chars no typo, 5+ one typo, 9+ two typos; never 3+; docs recommend `oneTypo` 2-8 and `twoTypos` 4-14 because thresholds that are too low cause "a large number of false-positive results"; a typo in the first character counts as two typos (caturday does not match saturday); adjacent words can be concatenated at the cost of one typo; typo tolerance on numbers gives false matches (2024 vs 2025 or 2004), with `disableOnNumbers` to force exact numeric matching. — [Meilisearch typo tolerance settings](https://www.meilisearch.com/docs/learn/relevancy/typo_tolerance_settings)
- Typesense: Damerau-Levenshtein, `num_typos` 0-2 (default 2), `min_len_1typo` default 4, `min_len_2typo` default 7, `typo_tokens_threshold` default 1 (only look for typo variants if a term returns fewer than N results), `drop_tokens_threshold` default 1, `split_join_tokens` default fallback, `max_candidates` default 4. — [Typesense search API](https://typesense.org/docs/29.0/api/search.html)
- pg_trgm: ignores non-alphanumerics, pads each word with two leading spaces and one trailing space, similarity = shared trigrams measure in [0,1], default `similarity_threshold` 0.3, `word_similarity_threshold` 0.6, `strict_word_similarity` 0.5; the page does not give the formula or multi-byte handling. — [PostgreSQL pg_trgm](https://www.postgresql.org/docs/current/pgtrgm.html)
- Typos in queries hurt lexical retrieval too: one random character typo in one query keyword reduced BM25 MRR@10 from .187 to .120 (-35.8%) on MS MARCO dev (synthetic typo types: insert, delete, substitute, neighbour swap, adjacent-keyboard swap). — [Zhuang & Zuccon 2021](https://arxiv.org/pdf/2108.12139)

### Inferences
- Worked check on the failing query (my calculation): "wehn"-"when" is Damerau distance 1 (adjacent transposition), "passprt"-"passport" and "hapen"-"happen" are distance 1 (single deletion). With pg_trgm-style padded trigrams, Jaccard is about 0.55 for passprt/passport and about 0.63 for hapen/happen (above the 0.3 default) but only about 0.11 for wehn/when. So n-gram overlap handles the longer words and edit-distance handles the transposition in the short word; SymSpell delete-neighbourhoods of "wehn" and "when" share "wen"/"whn", so it finds it.
- Meilisearch's 5-char minimum would not correct "wehn" (4 chars); Typesense's 4 and Elasticsearch's 3 would. In practice "when" is a very frequent word with near-zero IDF, so the loss is small. This suggests thresholds should depend on candidate corpus frequency, not only length.
- None of the engine thresholds is justified by published data in the docs I read; they are length heuristics for false-positive control. A principled, corpus-statistical alternative: accept a correction only if (a) the query token is absent or rare in the vocabulary (the Typesense `typo_tokens_threshold` idea), and (b) the candidate is much more frequent (a noisy-channel/Norvig-style prior), with edit distance capped by length (about 1 up to 8-9 characters, 2 beyond) and a penalty for first-letter edits (Meilisearch rule).
- Digit-bearing tokens (IDs, dates, amounts) should get stricter tolerance than words (Meilisearch's false-match example), but for OCR damage on IDs, 1 edit against ID-vocabulary is wanted (see Q5). Detect "digit-bearing" structurally with `Character.isDigit` / `getType`, no regex.
- Multilingual: delete/transposition neighbourhoods operate on code points and work for any alphabetic script; for CJK (no spaces, 1-2 character words) edit distance on words is meaningless and trigram needs 3+ characters, so bigram/char-level handling is needed there (see Gaps).

### Gaps
- No phone-measured memory or latency for SymSpell; all numbers are the author's on 2012 hardware, and the memory of a 20k-200k-term vocabulary at prefix 7 and distance 2 has not been measured.
- No source comparing BK-tree vs SymSpell on mobile; I found no empirical justification of the "most typos are one edit" assumption (commonly attributed to Damerau 1964, not verified here).
- I did not find Tantivy documentation or source on its fuzzy implementation; not covered.
- No evidence on multilingual calibration of the 3/5/9-style thresholds (Meilisearch itself warns multilingual sets may need care).

## 3. Dense/subword models and typo robustness

### Takeaway
Published evidence consistently shows BERT-style dense retrievers lose more from query typos than BM25 (about 52% vs 36% MRR@10 drop in one controlled study), because WordPiece fragments a misspelled word into different tokens. Character-aware encoders and typo-augmented training mitigate but do not remove the drop. I found no measurements for bge, e5 or EmbeddingGemma with typos, and nothing on identifiers.

### Cited Findings
- With one typo injected into one query keyword (MS MARCO dev, 6,980 queries): dense retriever MRR@10 .296 to .141 (-52.3% average, Recall@1000 -24.3%), BM25 .187 to .120 (-35.8%), BERT re-ranker -34%. Typos-aware training (50% of training queries get a typo) halves the DR loss to -24.3% and the re-ranker loss to -22.7% without hurting clean-query effectiveness. Dense retriever was slightly more tolerant of random-deletion typos. — [Zhuang & Zuccon, "Dealing with Typos for BERT-based Passage Retrieval and Ranking" (EMNLP 2021)](https://arxiv.org/pdf/2108.12139)
- Mechanism: "information" is one WordPiece token, but "infromation" becomes ['in','fr','oma','tion']; a typo changes 2-3 tokens in most queries, and the loss grows with the tokenization difference. CharacterBERT (character-CNN replaces WordPiece) plus Self-Teaching gives significantly higher effectiveness on typo queries; authors release DL-typo, a real-typo query set. Also reports dense retrievers are more sensitive to typos than BM25. — [Zhuang & Zuccon, CharacterBERT and Self-Teaching (SIGIR 2022)](https://arxiv.org/pdf/2204.00716)
- Other typo-robust training lines: typos-aware bottlenecked pre-training (ToRoDer), multi-positive contrastive learning (2403.10939), typo-robust representation learning (2306.10348). I did not read their result tables. — [ToRoDer](https://arxiv.org/pdf/2304.08138); [Multi-positive contrastive](https://arxiv.org/pdf/2403.10939); [Typo-robust representation learning](https://arxiv.org/html/2306.10348v1)
- BEIR-wide observation (ToRoDer paper): dense retrievers do well when query-passage term overlap is low but lose ground to BM25 when overlap is high, which is the situation for identifier and exact-token queries. — [ToRoDer](https://arxiv.org/pdf/2304.08138)
- E5 reports its unsupervised model beating BM25 by 1.2 points over 15 BEIR datasets on clean queries; BGE-M3 sparse beating BM25 is also on clean queries. Neither is a typo test. — [E5 paper](https://arxiv.org/pdf/2212.03533)

### Inferences
- A 100-d USE vector is a poor tool for typo or code matching; larger subword encoders (bge, e5, EmbeddingGemma) very likely inherit the WordPiece/SentencePiece fragmentation problem, but this is an inference, not a measurement. Dense retrieval should be the semantic layer, not the typo/identifier layer.
- The cheapest robust fix is query-side lexical correction before embedding (correct the query using the corpus vocabulary, then embed the corrected query, optionally also the original), which needs no model change. This is consistent with the 2022 paper comparing against spell-checking pipelines, though I did not read its conclusions.
- Char-CNN/ColBERT-with-char-input options exist in research but I found no mobile-ready checkpoint; not recommended for a minimal architecture.

### Gaps
- No typo-perturbation evaluation of bge, e5, EmbeddingGemma, or multilingual variants found; the 2026 arXiv paper "On the Robustness of LLM-Based Dense Retrievers" (2604.16576) is relevant but its text could not be extracted.
- No evidence on dense retrieval for alphanumeric IDs; the failure the user observed with USE is not backed by a citation.
- ColBERT-style late interaction typo robustness not found.

## 4. OCR confusion tolerance, post-correction, engines, preprocessing

### Takeaway
UTS #39 confusables data is a genuine data-driven source for visually confusable folding: the Unicode 18.0.0 `confusables.txt` (2026-08-06) maps capital I, digit 1 and "|" to lowercase l, and digit 0 to capital O, so "AI-101" and "Al-101" get the same skeleton. ML Kit exposes per-symbol confidence but I found no alternate-hypothesis API. LLM post-correction is risky (mixed results, hallucination), and I found no head-to-head public benchmark of ML Kit vs PaddleOCR vs Tesseract on small printed text or identifiers.

### Cited Findings
- UTS #39 skeleton: NFD, remove default-ignorables, map each character to its prototype via confusables data, NFD again; two strings are confusable iff skeletons are equal; the spec says skeletons "should definitely not be used as a normalization of identifiers"; mappings are idempotent. — [UTS #39](https://www.unicode.org/reports/tr39/)
- confusables.txt (version 18.0.0, 2026-08-06) lines read from the file: `0049 ; 006C ; MA # ( I → l ) LATIN CAPITAL LETTER I → LATIN SMALL LETTER L`; `0031 ; 006C ; MA # ( 1 → l ) DIGIT ONE → LATIN SMALL LETTER L`; `0030 ; 004F ; MA # ( 0 → O ) DIGIT ZERO → LATIN CAPITAL LETTER O`; `007C ; 006C ; MA # ( | → l )`. Lowercase l and capital O are targets only. — [confusables.txt](https://www.unicode.org/Public/security/latest/confusables.txt)
- ICU4J 74.2 docs: `getSkeleton(CharSequence)` computes a skeleton, and skeletons "are not guaranteed to be the same between ICU releases", so compute at runtime rather than storing them; the ICU4J `SpoofChecker` pages are upstream, not the Android `android.icu` copy. — [ICU4J SpoofChecker 74.2](https://javadoc.io/static/com.ibm.icu/icu4j/74.2/com/ibm/icu/text/SpoofChecker.html) (Android availability and API level UNVERIFIED: the developer.android.com page returned 404 to my fetch)
- ML Kit text recognition v2: `Text.Symbol` has `getText`, `getConfidence` (0.0-1.0; returns 0 in older unbundled Play services versions), `getAngle`, `getRecognizedLanguage`, `getBoundingBox`, `getCornerPoints`; no alternate-hypothesis method is listed. — [ML Kit Text.Symbol reference](https://developers.google.com/android/reference/com/google/mlkit/vision/text/Text.Symbol)
- ML Kit sizes and guidance: unbundled about 260 KB per script architecture (model downloaded at runtime), bundled about 4 MB per script per architecture; scripts Latin, Chinese, Devanagari, Japanese, Korean; "each character should be at least 16x16 pixels" and no accuracy benefit above 24x24; poor focus hurts accuracy. — [ML Kit text recognition v2 Android](https://developers.google.com/ml-kit/vision/text-recognition/v2/android)
- PP-OCRv5 mobile recognition accuracy figures from PaddleOCR docs are on each model's own dataset (en mobile rec 85.25%, latin mobile rec 84.7%) and are not comparable across engines; the PP-OCRv6 paper (2606.13108) gives PP-OCRv5_mobile speed on desktop hardware only. — [PaddleOCR PP-OCRv5 multilingual docs](https://github.com/PaddlePaddle/PaddleOCR/blob/main/docs/version3.x/algorithm/PP-OCRv5/PP-OCRv5_multi_languages.en.md); [PP-OCRv6](https://arxiv.org/pdf/2606.13108)
- I found no same-dataset comparison of PP-OCRv5 mobile, Tesseract and ML Kit. A blog claims PaddleOCR 85-90% vs Tesseract 60-70% on ICDAR2015 (methodology unverified); an older Fritz AI test found ML Kit beat Tesseract on iOS. — [ML Journey](https://mljourney.com/paddleocr-vs-tesseract-comprehensive-comparison-for-ocr-implementation/); [Fritz AI](https://fritz.ai/comparing-ml-kits-text-recognition-api-on-android-ios/)
- Alphanumeric identifiers: a 2026 container-number study (search-summary only, full text not read) reports initial CER of 3.82% (PaddleOCR) and 1.64% (TrOCR) on alphanumeric formats, falling to 0.36% for both after post-processing rules, with Tesseract 6.50% CER on letters. The post-processing there is rule/format based. — [Advances in Technology Innovation 11(3), 2026](https://ojs.imeti.org/index.php/AITI/article/download/15750/1934)
- LLM post-correction: open-weight LLMs reduced CER on historical English but did not reach useful performance on Finnish ("No Free Lunches"); another study stresses LLMs can introduce new errors through hallucination and that CER alone misses over-correction; a Twente thesis found fine-tuned ByT5 corrected OCR better than a prior state of the art while few-shot prompting without fine-tuning did not work. — [Kanerva et al. 2025](https://arxiv.org/pdf/2502.01205); [Koynov & Doan](https://annals-csis.org/Volume_45/drp/pdf/4697.pdf); [Veninga 2024](https://essay.utwente.nl/essays/102117)
- Preprocessing evidence is thin and old: deskew most consistently helpful, noise hurts more than uneven lighting, upscaling has a sweet spot (doubling helped, tripling hurt in one Tesseract anecdote), binarisation is engine-dependent; no rigorous study on modern neural engines found. — [DocParser blog](https://docparser.com/blog/improve-ocr-accuracy/); [Image preprocessing survey](https://ar5iv.labs.arxiv.org/html/2105.07983)

### Inferences
- Skeleton step order matters (my calculation from the data above): skeleton("AI-101") = "Al-lOl" and skeleton("Al-101") = "Al-lOl", equal. But capital I only maps to l before case folding; a user-typed lowercase query "ai-101" gives skeleton "ai-lol" which does NOT equal "al-lol". So skeleton keys alone fix the exact-case query but not case-lowered queries. Mitigation: edit-distance-1 matching against digit-bearing tokens (ai-101 vs al-101 is one substitution), or fold both before and after case-fold; lowercase "i"/"l" confusion is not covered by confusables.txt.
- Skeleton keys are a recall-widening key, not an identity: use them to get candidates, then rank exact-form matches above skeleton-only matches. The spec's warning against using skeletons as normalization is about identifier equivalence/security, so using them for retrieval candidates is a different use (my reading).
- Multi-character confusions like "rn" vs "m" cannot be expressed in confusables.txt (single-character sources, as far as I observed); catching them needs edit-distance or n-gram overlap. UNVERIFIED that the file has no multi-character sources.
- Because ML Kit offers symbol confidence but no n-best list, "index multiple OCR hypotheses" can be approximated by indexing the skeleton form plus (optionally) low-confidence-symbol-expanded variants, using confidence as a statistical signal, but no source documents this working; treat as experimental.
- On-device LLM correction is the highest risk/lowest evidence option: use it at most as an optional offline pass on low-confidence lines, never replacing the stored text (keep the original, add the corrected as an additional indexed field). No on-device LLM numbers were found.
- The persisted skeleton index depends on the confusables data version (ICU docs warn skeletons change between releases): store the data version with the index and rebuild on mismatch, or bundle a fixed copy of the confusables table (derived data, not a hand list).
- OCR engine choice: no public evidence ranks ML Kit against PaddleOCR on identifiers or receipts; the fair move is a small in-house test set measuring CER per character class (0/O, 1/l/I). Ship ML Kit (already integrated) first; the retrieval-side fixes in this note apply regardless of engine.

### Gaps
- ML Kit alternates: a negative finding only from reference docs; confirm in the API/source.
- No public benchmark of ML Kit v2 on receipts, screenshots or identifiers; no ML Kit vs PP-OCR vs Tesseract comparison; no Google Document AI on-device comparison found (Document AI is cloud-based as far as I know, UNVERIFIED).
- Android availability and API level of `android.icu.text.SpoofChecker` and whether it bundles current confusables data: not verified.
- Quantified effect of upscaling/binarisation/deskew on ML Kit: none found.

## 5. Identifier and code search (AI-101, LB-90210, QW8ZTR, phone numbers)

### Takeaway
No source documents this exact problem; the building blocks are cited: FTS5 trigram supports indexed substring matching for 3+ character fragments, unicode61 `tokenchars` can keep hyphenated codes whole, and engines advise exact matching on numbers because fuzziness on digits creates false hits. The design below is therefore inference from those blocks.

### Cited Findings
- Trigram matching finds any 3+ character substring ("90210" inside "LB-90210"), but 1-2 character fragments return nothing without a scan. — [SQLite FTS5 docs](https://www.sqlite.org/fts5.html)
- `unicode61` can treat `-` and `_` as token characters (`tokenchars '-_'`), so "AI-101" can remain one token, or be left as separators so it splits to "ai" and "101". — [SQLite FTS5 docs](https://www.sqlite.org/fts5.html)
- Meilisearch warns typo tolerance on numbers matches 2024 with 2025 and 2004 and offers `disableOnNumbers`. — [Meilisearch typo tolerance settings](https://www.meilisearch.com/docs/learn/relevancy/typo_tolerance_settings)
- Meilisearch concatenation rule: adjacent terms may be merged as one typo ("any way" matches "anyway"), relevant to phone numbers split by spaces. — [Meilisearch typo tolerance settings](https://www.meilisearch.com/docs/learn/relevancy/typo_tolerance_settings)
- Postgres pg_trgm drops non-alphanumerics when making trigrams and pads word boundaries, so punctuation inside a code does not create trigrams. — [PostgreSQL pg_trgm](https://www.postgresql.org/docs/current/pgtrgm.html)

### Inferences
- Add a secondary "compact" column per document built structurally: keep only characters where `Character.isLetterOrDigit` is true, map Unicode digits to ASCII via `Character.digit`, fold case, then apply the confusable skeleton. "AI-101", "Al-101", "ai 101" all compact to the same string family, and phone numbers "555 0142" and "5550142" compare equal. This uses the Unicode character database via the JDK/ICU, not regex or word lists.
- Also tokenize on letter/digit class boundaries structurally (compare `Character.getType`/`isDigit` of adjacent code points) so "QW8ZTR" is indexed both whole and as qw/8/ztr; BreakIterator does not do this.
- Query side: for a token that mixes letters and digits, query the compact trigram index (exact substring for 3+ chars) and run SymSpell distance 1 against the vocabulary of digit-bearing tokens only (small), which also recovers lowercase "ai-101" against "Al-101". Keep numbers-only tokens exact unless the digit-bearing path finds nothing, to limit the 2024/2025-style false positives.
- For ranking partial codes, query trigrams as an OR of individual 3-character terms and let bm25 rank by overlap (a pg_trgm-like score); this is untested with FTS5 and should be benchmarked.

### Gaps
- No published evaluation of identifier retrieval under OCR error; no source on ICU Transliterator-based identifier normalization. Short codes (under 3 characters after compaction) fall below trigram's minimum and need the LIKE scan fallback or exact-token table.

## 6. Recommendation: minimal architecture, expected effect, complexity, risks

### Takeaway
Use a bundled SQLite with one FTS5 trigram table over folded text, a corpus-vocabulary SymSpell corrector (built from `fts5vocab`, applied only to rare/absent query tokens), and a confusable-skeleton "compact" column for identifiers; keep dense retrieval as the semantic layer on the corrected query. By my calculation this fixes all three failing cases; nothing here is benchmarked, so a held-out typo/OCR test set is a required first step.

### Cited Findings
- Bundled SQLite is the documented way to guarantee FTS5 in Room (`BundledSQLiteDriver` supports all FTS versions regardless of SDK). — [Android Room docs](https://developer.android.com/training/data-storage/room/defining-data)
- Trigram gives indexed substring/LIKE; bm25 ranks; `fts5vocab` exposes term/doc/cnt. — [SQLite FTS5 docs](https://www.sqlite.org/fts5.html)
- SymSpell builds from a corpus and is the fastest published corrector (author-reported). — [SymSpell README](https://github.com/wolfgarbe/SymSpell)
- UTS #39 confusables map I, 1 to l and 0 to O. — [confusables.txt](https://www.unicode.org/Public/security/latest/confusables.txt)
- Typos hurt dense retrievers more than BM25 (52% vs 36% MRR@10 drop). — [Zhuang & Zuccon 2021](https://arxiv.org/pdf/2108.12139)

### Inferences
Proposed architecture (all inference):
1. Storage: bundled SQLite (androidx.sqlite bundled via Room, or requery 3.50.4 if not on Room KMP); startup self-test for FTS5 and trigram, with LIKE fallback.
2. Fold text once at index and query time: NFKC, case fold, diacritic strip (`Normalizer`/ICU). Store the folded text in an FTS5 external-content or contentless_delete table with `tokenize='trigram'` (plain trigram, since `remove_diacritics` disables indexed LIKE and needs 3.45).
3. Word index: a second small FTS5 table with `unicode61` (tokens), whose `fts5vocab` row table supplies the term list, document frequency (IDF for query weighting) and counts to build an in-memory SymSpell dictionary (distance 2 above about 8-9 characters, 1 below, prefix length about 7). Rebuild incrementally on ingest.
4. Query pipeline: tokenize with BreakIterator; for each token with low or zero document frequency, get SymSpell candidates, accept the best by frequency-weighted score, with first-character edits penalised (Meilisearch rule). Query FTS with original and corrected tokens (OR, bm25), exact matches weighted higher. Surface "did you mean" from the same candidates.
5. Identifier path: compact column (letters and digits only, digits to ASCII, case-folded, confusable skeleton) indexed with trigram; SymSpell distance 1 over the small vocabulary of digit-bearing tokens; skeleton-only matches ranked below exact.
6. Dense retrieval: embed the corrected query (and possibly the original); do not rely on it for typos or codes. Fuse with lexical scores.
7. OCR: keep the original text; store the per-line mean symbol confidence from ML Kit and use it as a prior for how much fuzziness to allow on that document. LLM correction only as an optional added field, never overwriting.

Expected effect on the failing cases (my calculation, unbenchmarked):
- "wehn does my passprt appointment hapen": all three misspellings are 1 edit from corpus words, so SymSpell proposes when/passport/happen if those words occur in the user's data; padded-trigram overlap independently gives about 0.55 and 0.63 for passprt and hapen. "wehn" is rescued only by the transposition-aware edit distance, but it is a low-IDF word whose loss would barely change ranking. Risk: if the user's corpus does not contain the correct word as a token, no correction is possible (vocabulary only from own data).
- "AI-101" vs OCR "Al-101": skeletons match ("Al-lOl"); lowercase "ai-101" matches via distance-1 on digit-bearing tokens. "LB-90210"/"QW8ZTR": substring via trigram on the compact column; "555 0142" vs "5550142" via compaction.

Complexity: about 400-800 lines (my estimate, not sourced): fold function, SymSpell wrapper over `fts5vocab`, query rewriter, compact-column builder, skeleton mapper, test harness. No new model, no word lists, and all of it is language-independent apart from the CJK caveat.

Risks:
- Native bundling adds APK size (requery about 1.2-1.8 MB per ABI; androidx bundled size not found), plus a possible JNI/16 KB page-size compatibility concern UNVERIFIED (not researched).
- Trigram index growth (about 2.6x in one small example) and write amplification on ingest of large PDFs; mitigate with the `detail`/OR-of-trigrams option after benchmarking.
- Over-correction: valid rare words and names get "corrected"; mitigate with frequency/ratio gating and always including the original token.
- Confusable data tied to ICU/Unicode version (ICU warns skeletons change between releases): version-tag the index and rebuild.
- Lowercase i/l and multi-character OCR confusions (rn/m) are not covered by confusables.txt, only by edit-distance/n-gram fallback.
- CJK: trigram misses 1-2 character words and edit distance is not meaningful; needs a separate bigram approach or LIKE scan.
- No benchmark exists for this exact mix; the first deliverable should be a held-out query set with injected typos (insert/delete/substitute/swap, per Zhuang & Zuccon) and real OCR errors, measuring recall@k with and without each layer.

### Gaps
- No end-to-end measurement of this architecture; all effects above are computed on single examples by hand.
- Android bundled SQLite compile options, APK size, and phone-measured SymSpell memory/latency remain unmeasured.
- Tantivy and on-device LLM post-correction were not researched in depth; ML Kit alternates not confirmed beyond the reference docs.
