# On-device vector search and storage architecture for MemoryVault (Android, offline, up to ~50k documents / ~200k chunks)

Research date: 2026-10-17. Method: primary sources fetched where possible (androidx release notes and source via GitHub raw/API, SQLite docs, AOSP source, sqlite-vec / USearch / ObjectBox / SQLCipher repos and release assets, Android developer docs). I also downloaded and inspected release binaries myself (labelled MEASURED-BY-ME) and ran a synthetic recall simulation (labelled SIMULATION). Numbers are tagged: [measured by a third party], [measured by me], [vendor claim], [estimate/inference]. Search-tool summaries that I could not confirm on the primary page are marked "snippet only".

Project facts read from the repo (not from the brief): Room 2.8.4, WorkManager 2.10.0, AGP 9.0.0, Kotlin 2.3.10, minSdk 29, targetSdk 36, `jniLibs.useLegacyPackaging = true`, `ChunkEntity(id, text, fileId, chunkIndex, embeddingBlob)`; `VectorStore.kt` and `RandomProjection.kt` as described in the brief (2048 sign-LSH bits, shortlist = max(50, 5*topK), no persisted codes). Another researcher's note (`database_security_durability.md`) proposes SQLCipher (`sqlcipher-android`) before launch and a split `chunk_embeddings` table; this note is written to be consistent with that.

---

## 1. Options and trade-offs on Android (sqlite-vec, ObjectBox, HNSW libraries, FAISS, DiskANN/IVF/PQ, Room + FTS5), with sizes and measured numbers

### Takeaway
For 50k to 200k chunks no ANN index is needed: a flat (exact) scan over int8 vectors held in one contiguous buffer or memory-mapped file is the simplest option with the best accuracy, and its limit is memory and the current JVM implementation, not CPU. sqlite-vec is still pre-v1 and brute-force only, and its official Android arm64 binaries are NOT 16 KB aligned (I checked). ObjectBox HNSW is float32-only and its native library is not Apache-licensed (separate binary licence). USearch (HNSW with i8 and disk "view") is the most credible growth-path ANN library on Android.

### Cited Findings
**Current design (read from repo, not web)**
- Search path loads every chunk (id, fileId, full text, raw float vector, centred float vector, 2048-bit code) into one JVM `List`; codes are recomputed for the whole corpus at first search after each process start (not persisted); every `insert()` rebuilds the list with `filterNot + updated` (O(n) copy per insert). Source: `app/src/main/java/com/memoryvault/app/ml/vector/VectorStore.kt` and `RandomProjection.kt` (local files).

**sqlite-vec**
- Pre-v1: "expect breaking changes". README lists Linux/macOS/Windows/WASM/Raspberry Pi; Android is not mentioned in the README. — [sqlite-vec README](https://raw.githubusercontent.com/asg017/sqlite-vec/main/README.md)
- Releases: latest stable v0.1.9 (2026-03-31); newest is pre-release v0.1.10-alpha.4 (2026-05-18). Release assets include `loadable-android-aarch64`, `armv7a`, `i686`, `x86_64` tarballs. Repo had 8,192 stars, 216 open issues, last push 2026-05-18. — [GitHub API: sqlite-vec releases](https://api.github.com/repos/asg017/sqlite-vec/releases?per_page=12), [repo](https://api.github.com/repos/asg017/sqlite-vec)
- Android tracking issues #68 ("Android Support", open), #71 ("Better Mobile Support", open, updated 2026-10-16), #102 (publish `.aar`, open since 2024). PR #254 "Support android 16kb pages" is still open (opened 2025-12-24, updated 2026-10-09). — [#68](https://github.com/asg017/sqlite-vec/issues/68), [#71](https://github.com/asg017/sqlite-vec/issues/71), [#102](https://github.com/asg017/sqlite-vec/issues/102), [PR #254](https://github.com/asg017/sqlite-vec/pull/254)
- MEASURED-BY-ME: I downloaded `sqlite-vec-0.1.9-loadable-android-aarch64.tar.gz` (vec0.so, 151,680 bytes) and `0.1.10-alpha.4` (192,816 bytes) and parsed the ELF program headers: PT_LOAD alignment is 4096 in both, i.e. NOT 16 KB aligned. Google requires 16 KB support from Play (see section 1/Gaps for the date). Source: release assets at [v0.1.9](https://github.com/asg017/sqlite-vec/releases/tag/v0.1.9) and [v0.1.10-alpha.4](https://github.com/asg017/sqlite-vec/releases/tag/v0.1.10-alpha.4).
- Search is brute force only. ANN (issue #25) is still open and pinned; the last maintainer comment (2024-10-31) promised IVF then DiskANN by Dec 2024/Jan 2025; that was not met; a June 2026 comment references a `tests/test-diskann.py` in the repo but nothing confirms a usable ANN. — [issue #25](https://github.com/asg017/sqlite-vec/issues/25), [sqlite-vec stable-release blog](https://alexgarcia.xyz/blog/2024/sqlite-vec-stable-release/index.html)
- Benchmarks by the author (Mac M1 mini, 8 GB; not a phone): sift1m (1M x 128) vec0 33-35 ms/query; GIST (500k x 960) static 41 ms, vec0 87-89 ms; on-disk 100k vectors: float 768/1024/384/192-dim all under 75 ms, 1536-dim 105 ms, 3072-dim 214 ms; 1M vectors: no float dimension passes 100 ms, 192-dim 192 ms, 3072-dim 8.52 s; binary quantization brings 1M to about 124 ms. Author says binary quantization costs about 5-10% quality for about 10x speed (anecdotal ~95% accuracy with OpenAI embeddings) and that faiss/usearch typically outperform sqlite-vec. The `vec0` table inserts are slow to build (4.6 s per 1M x 128 in the chart) and metadata filtering was not available at that time. — [sqlite-vec stable-release blog](https://alexgarcia.xyz/blog/2024/sqlite-vec-stable-release/index.html)
- Android loading path: `BundledSQLiteDriver.addExtension` was added in androidx.sqlite 2.6.0-beta01 (2025-08-01). A community KMP helper `room-vec` wires sqlite-vec into the bundled driver, but it is 0.1.0-alpha01, 1 GitHub star, 0 dependents, last activity about 3 months old. — [androidx.sqlite releases](https://developer.android.com/jetpack/androidx/releases/sqlite), [room-vec on klibs.io](https://klibs.io/project/hub-bla/room-vec)
- The stock Android system SQLite is compiled with `SQLITE_OMIT_LOAD_EXTENSION`, so loadable extensions only work with a bundled/SQLCipher SQLite, not the framework one. — [AOSP external/sqlite Android.bp](https://raw.githubusercontent.com/aosp-mirror/platform_external_sqlite/master/dist/Android.bp)
- SQLCipher for Android is compiled with `SQLITE_ENABLE_LOAD_EXTENSION` (and FTS5, see section 3). — [sqlcipher-android Android.mk](https://raw.githubusercontent.com/sqlcipher/sqlcipher-android/master/sqlcipher/src/main/jni/sqlcipher/Android.mk)

**ObjectBox (HNSW)**
- Vector search arrived in ObjectBox 4.0 (2024-05-16): `@HnswIndex(dimensions=...)` on a float vector property, `nearestNeighbors(query, k)`, results with distance via `findWithScores()`. Latest stable Java/Android release is 5.4.2 (2026-05-06); 6.0.0-beta2 published 2026-10-06. Release notes through 5.x show only minor HNSW performance work (4.0.3, 5.3.0 "Linux ARM"), a GEO distance (4.1.0), and no quantization or prefiltering item. — [objectbox-java releases](https://api.github.com/repos/objectbox/objectbox-java/releases?per_page=60), [ObjectBox 4.0 Android post](https://objectbox.io/the-on-device-vector-database-for-android-and-java/)
- Docs (fetched page may be dated): HNSW params `neighborsPerNode` default 30, `indexingSearchCount` default 100 (recommend >=200 if indexing time is no issue); `vectorCacheHintSizeKB` default 2 GB, "uses disk storage when data exceeds available memory"; updates are ACID deltas; no initial load at startup; "Not yet available: quantization and non-float vectors"; "closer integration to prefilter" is a future plan; vectors are not created by ObjectBox. — [ObjectBox vector search docs](https://docs.objectbox.io/on-device-vector-search)
- No vector-search benchmark exists on the ObjectBox site: the 2024 post says benchmarks are "coming soon"; the benchmark category contains only CRUD posts (Galaxy S9+, Android 10). — [ObjectBox benchmarks category](https://objectbox.io/category/benchmarks/)
- Licence: the Java bindings repo is Apache-2.0 "for the code in this repository only"; a Maven listing labels the native component "ObjectBox Binary Licence" (proprietary). — [objectbox-java README](https://github.com/objectbox/objectbox-java), [mvnrepository listing (snippet)](https://badges.mvnrepository.com/artifact/io.objectbox/objectbox-android-db-admin/5.4.2)
- Size (ObjectBox 3.0.0 FAQ): about +2.3 MB Play download per ABI (about +0.6 MB with App Bundle/per-ABI APK per the same FAQ), raw APK/AAB +6.1 MB because the library is stored uncompressed. — [ObjectBox FAQ (snippet only)](https://docs.objectbox.io/faq)

**USearch / hnswlib / FAISS**
- USearch: Apache-2.0, last push 2026-10-05, releases include `usearch_android_arm64` and `arm32` zips (v2.26.4, 2026-10-05); supports `f64/f32/bf16/f16/e5m2/e4m3/u8/i8/b1` storage, "view large indexes from disk without loading into RAM"; "i8 only valid for cosine-like metrics"; Java binding (Gradle fat JAR including Android, not on Maven Central). Android issues: #278 "Feature: Android port" (open), #617 "Crash on older arm64_v8a architecture" (closed), #627 example request (open). — [USearch README](https://raw.githubusercontent.com/unum-cloud/USearch/main/README.md), [Java README](https://raw.githubusercontent.com/unum-cloud/USearch/main/java/README.md), [releases](https://api.github.com/repos/unum-cloud/USearch/releases?per_page=3), [Android issues search](https://api.github.com/search/issues?q=repo:unum-cloud/USearch+android)
- MEASURED-BY-ME: `usearch_android_arm64_2.26.4.zip` (621 KB zipped) contains `libusearch_c.so` 2,669,424 bytes with PT_LOAD alignment 4096, i.e. NOT 16 KB aligned (the C library; the Java fat JAR was not inspected). Source: [USearch v2.26.4 asset](https://github.com/unum-cloud/USearch/releases/tag/v2.26.4).
- hnswlib: 5.3k stars, last push 2026-09-15. I found no Android-specific benchmark, JNI binding or mmap/index-load behaviour for it. — [hnswlib repo](https://api.github.com/repos/nmslib/hnswlib)
- Third-party desktop comparison (single core x86-64, AG News 45k x 1024): hnswlib float32 about 2,194 QPS at recall 0.995; usearch int8 about 5,726 QPS at 0.928. Made by the competing library's author; not a phone. — [MonaVec README (via search snippet)](https://pypi.org/project/monavec/)
- FAISS: I found no first-party Android build or phone benchmark. Closest ARM data is armscope (below).
- Qdrant Edge: embedded Rust engine; beta; about 11 MB install footprint; vendor demo "single-vector query over 10,000 vectors on iPhone 16 Pro about 0.1 ms"; no crash-recovery description; Dart package has Android arm64/x86_64 binaries (0.8.0-dev). Rust crate 0.7.0. — [Qdrant Edge blog](https://qdrant.tech/blog/qdrant-edge-on-device-vector-search/), [pub.dev changelog (snippet)](https://pub.dev/packages/qdrant_edge/changelog)
- Kalan DB (Flutter proof of concept, Realme RMX3870, Android 16, own C++ HNSW + BM25 in one memory-mapped file, bge-small int8): vector search median 1.6 ms, hybrid 2.4 ms, query embedding 37 ms, model+DB cold load 472 ms; corpus size not stated in my fetch; v0.1.0, about 103 downloads. [vendor claim, tiny corpus likely]. — [kalan_db on pub.dev (snippet only)](https://pub.dev/packages/kalan_db)
- LanceDB: I found no official Android/Kotlin SDK. — [search results, no primary source](https://objectbox.io/category/benchmarks/)
- Google AI Edge RAG SDK for Android stores embeddings with `SqliteVectorStore(768)` (persistent) or `DefaultVectorStore` (non-persistent) through `DefaultSemanticTextMemory`; implementation and scale limits are not documented in what I saw. — [AI Edge RAG guide for Android](https://developers.google.com/edge/mediapipe/solutions/genai/rag/android)
- HNSW graphs must stay in RAM for classic HNSW; MobileRAG (arXiv 2507.01079, Galaxy S24) argues for disk-resident clustered graphs with only centroids in RAM; it reports retrieval power 47-75% lower than baselines but gives no index build times and no flat-scan baseline. — [MobileRAG](https://arxiv.org/html/2507.01079)
- Anecdote (LinkedIn, wearable hardware, not a phone): HNSW build of 100k vectors about 30 minutes on 4 cores; author prefers exact search with zero build time. [snippet only, low reliability] — [LinkedIn profile page](https://pk.linkedin.com/in/musaddiq625)

**Raw size table (arithmetic, per vector and per collection; excludes text and index overhead)**
- see Inferences (computed, not sourced).

### Inferences
Storage size of vectors alone (computed from bytes/dim x count; 1 MB = 10^6 B):

| Format | bytes/vec | 10k | 50k | 200k |
|---|---|---|---|---|
| 768 f32 (today) | 3,072 | 30.7 MB | 153.6 MB | 614 MB |
| 768 int8 (+4-8 B scale) | ~776 | 7.8 MB | 38.8 MB | 155 MB |
| 256 f32 / int8 | 1,024 / ~260 | 10.2 / 2.6 MB | 51.2 / 13 MB | 205 / 52 MB |
| 128 f32 / int8 | 512 / ~132 | 5.1 / 1.3 MB | 25.6 / 6.6 MB | 102 / 26 MB |
| 768 / 256 / 128 binary | 96 / 32 / 16 | 0.96 / 0.32 / 0.16 MB | 4.8 / 1.6 / 0.8 MB | 19 / 6.4 / 3.2 MB |
| current 2048-bit LSH code | 256 | 2.6 MB | 12.8 MB | 51 MB |

- Current in-heap cost per chunk is roughly raw (3,072) + centred copy (3,072) + code (256) + object/array headers + the chunk text (>=1 KB, more if non-Latin-1) = about 6.5 KB + text. At 50k that is about 330 MB + text; at 200k about 1.3 GB + text. That exceeds a typical Java heap limit (Android documents only that the limit "depends on device RAM", see section 4), so the present design likely fails with OutOfMemoryError somewhere between about 35k (256 MB heap) and about 70k (512 MB large heap) chunks. This is arithmetic from the code, not a measurement; the actual limit must be read at runtime (`ActivityManager.memoryClass`).
- Cost of the LSH build: 2048 planes x 768 dims = 1.57M multiply-adds per vector; at 200k vectors that is 315 G MACs, versus 154 M MACs for one full exact scan. Building codes costs about 2,048 exact scans' worth of work, and it is redone every process start. At an assumed 0.5-1 GMAC/s of scalar JVM float throughput this is about 15-30 s at 10k, 1.5-3 min at 50k, 5-10 min at 200k [estimate, unmeasured on a phone].
- sqlite-vec: viable technically (bundled driver + `addExtension`), but at launch it adds a pre-v1 alpha dependency, a non-16 KB-aligned binary you would have to rebuild with NDK r28+ (which the page-size doc says compiles aligned by default), and gives only brute force, which you can do yourself in a flat buffer faster and with less moving parts. Its advantage is SQL-side filtering and transactional storage of vectors, which MemoryVault does not need at 200k.
- ObjectBox would replace or duplicate Room for the vectors: float32 only (614 MB at 200k plus graph), proprietary native binary, Play-size +2-6 MB; it solves update/delete and cache handling, but the benefit over a flat scan below ~1M vectors is small and there are no published Android recall/latency numbers.
- USearch (i8 + mmap view + HNSW) is the best growth option, but needs: a JNI/Java integration check, rebuilding or confirming 16 KB alignment, and a real-phone benchmark.
- DiskANN/IVF/PQ: none of these has a mature Android library I could verify; sqlite-vec's planned versions never shipped. At <=200k they add complexity without need.

### Gaps
- No real-phone benchmark found for sqlite-vec, ObjectBox HNSW, hnswlib, USearch or FAISS at 10k/50k/200k and 768 dims (index build time, query latency, memory, update cost). The only phone numbers are Kalan DB (tiny, vendor) and the Qdrant iPhone demo (10k vectors, vendor).
- sqlite-vec PR #254 resolution and whether any future release is 16 KB aligned: unknown as of 2026-10-17.
- USearch Java fat-JAR Android .so alignment not checked (only the C library zip).
- ObjectBox native licence terms and current APK delta not verified from a primary page; its docs page fetched may predate current features.
- Exact index crash-safety guarantees of USearch/hnswlib (save/load atomicity) not researched.
- Google's 16 KB deadline text differs by source: the Android page I fetched says updates that don't support 16 KB can't be released starting 2027-02-01; older secondary sources say 2025-11-01 or 2026-05-01. Treat 2027-02-01 as the current official statement. — [Android 16 KB page size doc](https://developer.android.com/guide/practices/page-sizes)

---

## 2. Brute-force limits on a mid-range phone, and does the random-projection prefilter help or hurt vs exact int8?

### Takeaway
With int8 vectors in a contiguous buffer, an exact scan of 200k x 768 is about 150 MB per query; with a NEON/SDOT native kernel it should take roughly 10-30 ms on mid-range and flagship phones [estimate anchored on measured ARM server data], and even a plain JVM loop should stay under about 300 ms. The binding limit is memory (and the current object-per-vector design), not compute. The sign-LSH prefilter hurts: building codes costs ~2,000 scans, and with the default shortlist of 50 it lost a lot of recall on hard queries in my synthetic simulation, while int8 exact kept 97-99%.

### Cited Findings
- armscope (third-party, GitHub): on a Neoverse N2 (4 vCPU) single thread, 60k real MiniLM embeddings x 384: FAISS IndexFlatIP float32 263 QPS (about 3.8 ms/query), sq8 NEON 751 QPS, sq8 SDOT 1,628 QPS (0.61 ms), SMMLA 2,106 QPS; int8 recall@10 about 0.98 vs exact. On a Neoverse N1 (Cortex-A76-class, 2 vCPU, dotprod, "stand-in for Pi 5-class hardware"), FAISS int8 flat took 52.9 ms for 500k x 384 (194 MB) and 100.6 ms for 1M, while sq8 SDOT/SMMLA took 14.2 ms and 27.5 ms. Caveats on the page: the demo latencies may include network time; recall queries drawn from the corpus; scalar non-SIMD sq8 was slower than FAISS (the speedup comes from the dot-product instructions). — [armscope](https://github.com/mark124/armscope)
- Hugging Face embedding quantization: int8 scalar keeps about 97% (no rescoring) and about 99% with rescoring (rescore multiplier 4-5) of retrieval quality for mxbai-embed-large; binary keeps 92.5% without and 96.45% with rescoring; speedups on CPU about 3.7x (int8, USearch) and about 25x (binary, FAISS); model dependent (e5-base-v2 binary retained only 74.8%, int8 94.7%). int8 depends on calibration data. — [HF blog: embedding quantization](https://huggingface.co/blog/embedding-quantization)
- EmbeddingGemma 300M (per the model card values quoted by search, and the sibling note): MRL truncation MTEB multilingual v2 mean 61.15 (768) / 60.71 (512) / 59.68 (256) / 58.23 (128); QAT checkpoints lose about 0.2 (Q8_0) to 0.5 (Q4_0) points. English v2 full-precision figures differ between mirrors (69.67 vs 68.36), so use the official card. — [EmbeddingGemma model card mirror via search](https://huggingface.co/google/embeddinggemma-300m-qat-q8_0-unquantized)
- sqlite-vec blog data (Mac M1 mini): 500k x 960 float in 41 ms in-memory; 100k x 768 on-disk under 75 ms. — [blog](https://alexgarcia.xyz/blog/2024/sqlite-vec-stable-release/index.html)
- Rust brute-force crate `bfes`: 100k x 512 cosine about 11.3 ms (M1 Max) and about 30 ms on an AWS Graviton (c6g.medium). [search snippet only; page returned HTTP 403 when fetched] — [bfes on lib.rs](https://lib.rs/crates/bfes)
- Mobile vector-processing study: large working sets lower cache hit rates and reduce NEON speedups. [snippet only] — [arXiv 2309.02680](https://arxiv.org/pdf/2309.02680)
- Android spec-sheet memory bandwidth for Snapdragon 7-series is a peak (about 25.6 GB/s for 7 Gen 1 per one source, sources conflict); I found no measured single-core bandwidth for phones. — [Bajaj comparison page (snippet, conflicting)](https://www.bajajfinserv.in/snapdragon-7-gen-1-vs-snapdragon-730g)

**SIMULATION (mine; synthetic anisotropic clustered 768-d vectors, centred like the app, NOT real EmbeddingGemma data; PC numpy; script `lsh_sim.py` in the session scratchpad)**
Recall@10 against exact float cosine top-10, 2048-bit Gaussian-hyperplane sign-LSH (same as the app) vs int8 exact (global scale):
- Easy queries (top-1 cosine about 0.74): 10k docs: Hamming shortlist 50 -> 0.958, 100 -> 0.993, 200 -> 1.0; int8 exact 0.991. 50k docs: shortlist 50 -> 0.932, 100 -> 0.983, 200 -> 0.997; int8 0.990.
- Hard queries (top-1 cosine about 0.37, many near-ties): 50k docs: shortlist 50 -> 0.665, 100 -> 0.795, 200 -> 0.886, 500 -> 0.965, 1000 -> 0.983; int8 exact 0.988. 200k docs: shortlist 50 -> 0.58, 100 -> 0.71, 200 -> 0.813, 500 -> 0.919, 1000 -> 0.971; int8 exact 0.971.
- Plain 768 sign bits without any projection (free to compute) was worse than the 2048-bit projection: 50k easy shortlist 50 -> 0.843 (vs 0.932); 50k hard -> 0.507 (vs 0.665).

### Inferences
- Cost per query, flat exact scan, estimates (bandwidth-bound for native code; compute-bound for scalar JVM float code, because ART does not vectorise floating-point reductions - general knowledge, unverified here):
  - 100k x 768 float32 (307 MB): native NEON roughly 15-45 ms on mid/flagship, roughly 40-80 ms on low-end (A55-class, slower LPDDR4X); scalar Kotlin roughly 100-300 ms.
  - 200k x 768 int8 (155 MB): native SDOT roughly 10-30 ms (anchor: 500k x 384 int8 = 194 MB in 14.2 ms on 2 N1 cores, measured by armscope on a server); Kotlin scalar byte loop roughly 100-250 ms.
  - 1M x 768 int8 = 768 MB: still tens of ms natively, but not practical in RAM on 4-6 GB phones; use a 128/256-d int8 or binary first stage (26-51 MB at 200k) plus 768-d rescoring.
- Where brute force stops being acceptable: with a 200-300 ms interactive budget for the search stage, JVM scalar float stops at roughly 100k chunks on a mid-range phone; JVM int8 at roughly 150-200k; native int8 SDOT well beyond 1M by CPU, but memory (page-cache pressure, 4 GB phones) and thermal throttling bind first. So for the stated ceiling (200k chunks) exact search is acceptable provided vectors are int8 in a contiguous buffer. These thresholds are estimates and must be replaced by the phone test in section 6.
- The prefilter hurts rather than helps at this scale: (a) the code build is ~2,048x one exact scan and is paid at each process start; (b) the Hamming pass itself in the app allocates a `Pair` per vector and sorts the whole list (`map{}.sortedBy{}`), which costs about as much as a scalar exact pass; (c) with the default shortlist (max(50, 5*topK)) my simulation shows recall@10 of only 0.58-0.67 on hard queries, vs 0.97-0.99 for int8 exact. A shortlist of >=500 is needed for >=0.92-0.96, at which point the exact re-rank is a large part of the corpus anyway. Real embeddings differ from my synthetic data (the sibling note cites model-dependent quantization retention), so rerun on real data, but the direction (LSH worse, int8 exact near-lossless) matches the Hugging Face evidence.
- Centroid subtraction does not need a second stored copy. For unit vectors x, q and centroid c: (x-c)·(q-c) = x·q - x·c - c·q + c·c and ||x-c||^2 = 1 - 2 x·c + ||c||^2. Store one float per vector (x·c) next to the int8 vector, and the "compared" vector never has to be materialised; when the centroid changes, only the per-vector x·c scalar needs recomputing (a single linear pass, no codes). This is derived algebra; verify numerically against the current implementation before relying on it (int8 quantisation error enters x·q and x·c).
- If a prefilter is ever needed (>500k chunks), use an MRL funnel instead of LSH: scan 128-d (or 256-d) int8 from the same stored vector (truncate and renormalise; no re-embedding), keep top ~200-500, rescore with 768-d int8. MRL quality loss from the model card is about 1.5 (256-d) to 3 (128-d) MTEB points; expected recall of the funnel is unmeasured.

### Gaps
- No measured brute-force numbers on an actual phone for 100k x 768 (float or int8), neither in Kotlin nor NEON. The estimates above are extrapolations from server ARM cores and desktop chips.
- ART auto-vectorisation behaviour for int8 dot-product loops on current Android versions not verified.
- `jdk.incubator.vector` (Java Vector API) is not part of the Android runtime as far as I know; I did not find a source either way, so I did not rely on it.
- Simulation uses synthetic data; no real EmbeddingGemma embeddings were available to test int8, MRL-truncated and binary recall.

---

## 3. Keyword side: SQLite FTS5 + BM25, trigram, prefix, tokenizers, bundled SQLite facts

### Takeaway
Android's framework SQLite is compiled with FTS3/FTS4 only (no FTS5, no extension loading), so FTS5 requires shipping your own SQLite: `androidx.sqlite:sqlite-bundled` (FTS5 + trigram + unicode61 present, arm64 .so 16 KB aligned, about 0.65 MB zipped per ABI) or `sqlcipher-android` (FTS5 compiled in, 16 KB flags). FTS5 with BM25 would replace both the per-word `LIKE '%w%'` scans and the hand-written per-word count scoring.

### Cited Findings
**What Android's own SQLite has**
- AOSP `libsqlite` flags include `SQLITE_ENABLE_FTS3`, `FTS3_BACKWARDS`, `FTS4`, `SQLITE_OMIT_LOAD_EXTENSION`, and builds with `SQLITE_ENABLE_ICU` on device variants (the ICU extension replaces `LIKE`, `upper()`, `lower()` with Unicode-aware versions). `SQLITE_ENABLE_FTS5` is not in the list. — [AOSP Android.bp](https://raw.githubusercontent.com/aosp-mirror/platform_external_sqlite/master/dist/Android.bp), [SQLite ICU README](https://raw.githubusercontent.com/sqlite/sqlite/master/ext/icu/README.txt)
- Room 2.x supports FTS3/FTS4 only; Room 3 adds `@Fts5` (3.0.0-alpha02, 2026-03-25; constants `TOKENIZER_ASCII`, `TOKENIZER_TRIGRAM`, `detail` enum FULL/COLUMN/NONE); Room 3.0.0 stable 2026-07-01. — [Room 3 release notes (search snippet)](https://developer.android.com/jetpack/androidx/releases/room3), [Android Developers blog: Room 3.0](https://android-developers.googleblog.com/2026/03/room-30-modernizing-room.html)
- Framework SQLite version per API level is documented in the `android.database.sqlite` package page (I could not extract the table; page too large). OEMs may differ. — [Android reference](https://developer.android.com/reference/android/database/sqlite/package-summary)

**androidx.sqlite bundled**
- Latest stable androidx.sqlite is 2.7.1 (2026-09-09); 2.8.0-alpha01 same day. `BundledSQLiteDriver.addExtension` since 2.6.0; minSdk raised from 21 to 23 in 2.6.0; 2.6.2 enabled `@FastNative` JNI and extended error codes. The release notes page does not mention SQLite version, FTS5 or 16 KB. — [androidx.sqlite releases](https://developer.android.com/jetpack/androidx/releases/sqlite)
- Compile flags (androidx-main `build.gradle`): `SQLITE_ENABLE_FTS3, FTS3_PARENTHESIS, FTS4, FTS5, JSON1, MATH_FUNCTIONS, RTREE, STAT4, COLUMN_METADATA, NORMALIZE`, `SQLITE_SECURE_DELETE`, `SQLITE_THREADSAFE=2`, `SQLITE_TEMP_STORE=3` (temp in RAM), `SQLITE_DEFAULT_AUTOVACUUM=1`; no ICU flag. — [sqlite-bundled build.gradle](https://raw.githubusercontent.com/androidx/androidx/androidx-main/sqlite/sqlite-bundled/build.gradle)
- SQLite version in main: 3.53.4, bumped 2026-10-02 (so only in upcoming 2.8.x); earlier bumps: 3.50.1 in June 2025. — [build.gradle](https://raw.githubusercontent.com/androidx/androidx/androidx-main/sqlite/sqlite-bundled/build.gradle), [commit history of sqlite-bundled](https://api.github.com/repos/androidx/androidx/commits?path=sqlite/sqlite-bundled&per_page=100)
- MEASURED-BY-ME (AAR from Google Maven, `sqlite-bundled-android`): 2.7.1 AAR total 2,551,019 bytes (4 ABIs); `arm64-v8a/libsqliteJni.so` 1,281,456 bytes uncompressed, 645,789 zipped; x86_64 similar; arm64 and x86_64 PT_LOAD alignment = 16384 in 2.5.2, 2.6.2 and 2.7.1 (32-bit ABIs not relevant to the 16 KB rule). The strings `fts5`, `trigram`, `unicode61` are present; `fts3_icu` is absent (no ICU tokenizer). SQLite source-id date inside 2.6.2 and 2.7.1 is 2025-06-06, which matches SQLite 3.50.1 (2.5.2 contains the 2024-05-23 source id, SQLite 3.46.0). Source: [sqlite-bundled-android 2.7.1 AAR](https://dl.google.com/android/maven2/androidx/sqlite/sqlite-bundled-android/2.7.1/sqlite-bundled-android-2.7.1.aar).
- Added APK size: about 0.65 MB compressed per ABI for arm64 (this project uses `useLegacyPackaging = true`, i.e. compressed libs; ABI filters apply).

**SQLCipher for Android**
- `sqlcipher-android` v4.19.1 (2026-09-29) compiles `SQLITE_ENABLE_FTS4`, `FTS4_UNICODE61`, `FTS5`, `LOAD_EXTENSION`, `RTREE`, `JSON1`, with linker flags `-Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384`; a v5.0.0-beta exists (2026-09-15). — [Android.mk](https://raw.githubusercontent.com/sqlcipher/sqlcipher-android/master/sqlcipher/src/main/jni/sqlcipher/Android.mk), [releases](https://api.github.com/repos/sqlcipher/sqlcipher-android/releases?per_page=3)

**FTS5 facts (SQLite docs)**
- BM25: `bm25()` returns lower-is-better, multiplied by -1 so ascending order gives best first; k1=1.2, b=0.75; per-column weights; ordering by the `rank` column is faster than calling `bm25()`. — [FTS5 docs](https://sqlite.org/fts5.html)
- Trigram tokenizer: indexes every 3-character window, so any substring of >=3 characters matches; also accelerates `LIKE`/`GLOB`; case-insensitive by default; `remove_diacritics` option; substrings shorter than 3 characters match no rows (a LIKE with no 3-char run falls back to a full scan); not usable with `ESCAPE`. — [FTS5 docs](https://sqlite.org/fts5.html)
- unicode61 (default): token characters are Unicode categories L*, N*, Co; everything else separates; options `remove_diacritics`, `categories`, `tokenchars`, `separators`. — [FTS5 docs](https://sqlite.org/fts5.html)
- `prefix='2 3'` builds prefix indexes for fast `word*` queries. External-content tables (`content=<table>`) read text from your table, you keep them in sync with triggers, and `rebuild` repairs them; contentless-delete exists from 3.43.0. `optimize` merges everything (can be long); incremental `merge` is available. `detail=full/column/none`: in the docs' example index sizes were 743 MiB / 340 MiB / 134 MiB (corpus not specified in my fetch). — [FTS5 docs](https://sqlite.org/fts5.html)
- CJK/Indic reports: unicode61 keeps an unbroken run of Han characters as one token, so a 2-character query returns nothing; trigram cannot match 1-2 character CJK queries; workarounds are per-character splitting plus `LIKE` fallback or a dictionary tokenizer such as Lindera (FTS5 extension, needs loading). Blog-level sources, not verified against SQLite docs. — [CSDN write-up](https://deepseek.csdn.net/6a8779bc10ee7a33f29d4c3c.html), [llm-kernel cjk.rs](https://docs.rs/crate/llm-kernel/0.23.0/source/src/graph/cjk.rs), [lindera-sqlite](https://docs.rs/lindera-sqlite)

### Inferences
- Replace the current per-word `LIKE '%w%'` scans with one FTS5 external-content table over `chunks.text` (and label text), BM25-ranked: a `LIKE '%w%'` over 200k chunks of about 1 KB each reads about 200 MB per word and runs once per query word, while an FTS5 query reads only posting lists. (The per-query LIKE cost is arithmetic; no phone measurement exists in my sources.)
- Tokenizer plan for a multilingual app: primary table `unicode61 remove_diacritics 2` with `prefix='2 3'`; consider adding `categories 'L* N* Co M*'` so combining marks (Devanagari/Bengali/Tamil vowel signs, category Mn/Mc) stay inside tokens - the docs only say `categories` exists and that default token categories exclude M*; the exact effect on Indic text must be tested. A second `trigram` table (or a trigram-only table) covers substring/typo-tolerant matching for >=3-character Latin queries and CJK queries of >=3 characters; 1-2 character CJK queries fall back to `LIKE` on the (small) recent subset or a per-character tokenised column. Trigram index size is expected to be large (about 3 index entries per character) - measure it, no sourced size.
- Fuzzy matching: FTS5 has no built-in edit distance. Use trigram candidate retrieval then Kotlin-side Levenshtein/Jaro rerank on the few hundred candidates (design suggestion; `fts5vocab` could drive query-term spell-correction, from general SQLite knowledge, not fetched).
- Engine choice: if the DB-encryption item in the sibling note is adopted, SQLCipher already provides FTS5 and 16 KB-aligned binaries, so no second SQLite is needed; if not, the androidx bundled driver gives FTS5 at +0.65 MB/ABI but requires moving Room onto `setDriver(BundledSQLiteDriver())` (Room 2.8.x supports drivers, but this changes the DB layer; test migrations). Do not mix both engines in one process unless needed. FTS4 on the framework SQLite is a no-new-dependency fallback but has no built-in `bm25()` (needs `matchinfo()` code) - not recommended.
- Bundled version is 3.50.1 in stable androidx 2.7.1; the sibling note mentions a WAL-reset fix in 3.51.3 - another reason to prefer a newer engine (SQLCipher 4.19 core version not checked; androidx main 3.53.4 will ship in 2.8).

### Gaps
- No measured FTS5 build time, update cost or index size for 10k/50k/200k chunks on a phone (docs example sizes only).
- Android framework SQLite version table not extracted.
- Whether Room 2.8.4's schema validation tolerates a hand-created FTS5 virtual table plus triggers created in a migration/callback is not verified (Room only knows FTS3/4); also how `fallbackToDestructiveMigration` treats it.
- ICU tokenizer: stock Android supports an `icu` FTS3/4 tokenizer; no ICU tokenizer exists for FTS5 in the bundled build (confirmed by absence of strings); Indic behaviour of unicode61 not tested.

---

## 4. Startup and memory management (lazy loading, mmap vs Room blobs, JVM heap, process death)

### Takeaway
Do not load vectors through Room/cursor into JVM objects. Keep a flat derived vector file (int8, fixed-size records) that is memory-mapped or read into one primitive array; keep text in SQLite and fetch it only for the top-K ids. Page-cache-backed mappings are not Java heap objects, so the heap limit does not apply, but the memory still counts toward the process and the system's low-memory killer.

### Cited Findings
- Android sets a hard per-app Java heap limit that depends on device RAM; exceeding it throws `OutOfMemoryError`; `getMemoryClass()` / `getLargeMemoryClass()` report the limits; `largeHeap="true"` is discouraged except when necessary and can still be too small on low-end devices; the system may call `onTrimMemory()` and kill processes to reclaim memory. The article gives no per-device heap sizes and does not discuss native memory or mmap. — [Nutrient: large memory requirements on Android](https://www.nutrient.io/blog/android-large-memory-requirements/)
- `MappedByteBuffer` content is a memory-mapped file region and stays valid until the buffer is garbage-collected. — [Android reference: MappedByteBuffer (snippet)](https://developer.android.google.cn/reference/java/nio/MappedByteBuffer)
- AOSP memory guidance covers PSI, LMK, RSS/PSS/USS as the signals used to monitor memory pressure. — [AOSP development guides (snippet)](https://android.googlesource.com/platform/development/+/android17-release/guides/)
- 16 KB page size: devices with 16 KB pages use slightly more memory on average; Google reports 3.16% lower app launch time under memory pressure. The page says to remove hard-coded `PAGE_SIZE` and check `mmap()` use in native code. Pure Java/Kotlin apps already support 16 KB. — [Android 16 KB page size doc](https://developer.android.com/guide/practices/page-sizes)
- Room/cursor: SQLCipher 4.7.0 introduced a new CursorWindow implementation that makes fetching "much faster" (relevant to reading many large blobs). — [Zetetic SQLCipher 4.7.0 blog](https://www.zetetic.net/blog/2025/03/25/sqlcipher-4.7.0-release/)
- ObjectBox's approach: no initial data load, memory-mapped-style caching up to a hint size. Qdrant Edge and Kalan DB also use embedded mmap files. — [ObjectBox docs](https://docs.objectbox.io/on-device-vector-search), [Kalan DB (snippet)](https://pub.dev/packages/kalan_db)
- MobileRAG keeps only centroids in RAM and loads per-cluster graphs from flash on demand (Galaxy S24). — [MobileRAG](https://arxiv.org/html/2507.01079)

### Inferences
- Mapped pages are file-backed, not counted in `getMemoryClass()`, and evictable by the kernel; they do show up in PSS/RSS and can be dropped under pressure. This is general Android/Linux knowledge, not confirmed by the sources above; verify with `dumpsys meminfo` during the phone test. Java `FileChannel.map` is limited to 2 GB per mapping (fine: 200k x 768 int8 = 155 MB).
- Startup: reading 155 MB sequentially from a flat file is roughly 0.1-0.2 s on UFS flash and roughly 0.8 s on slow eMMC (estimate); building the same from 200k Room blobs involves 614 MB of float32 through CursorWindows plus allocation of 400k float arrays (likely many seconds, unmeasured). The page cache usually survives process death (not reboot), so a mapped file warms quickly on next launch.
- Recommended lifecycle: (1) open the vector file lazily on first search (or in a low-priority coroutine after app start); (2) run a tiny warm-up scan (touch pages) after the UI is idle; (3) release the mapping in `onTrimMemory` at `TRIM_MEMORY_BACKGROUND` or worse (it is cheap to re-map); (4) for low-end phones (4-6 GB) use the 256-d int8 view (52 MB at 200k) as the default scan and rescore only the shortlist at 768-d.
- Per-chunk text and labels should be fetched with `WHERE id IN (...)` for the final top-K (and for BM25 hits) rather than cached; the id-to-slot map is an `IntArray`/`LongArray` pair (or the slot is the vector file row index stored in SQLite).
- Process death: the DB is the source of truth; the vector file is a derived cache that can be rebuilt (stream from the embedding table), so a corrupt or half-written file is a performance event, not data loss.

### Gaps
- No documented Android heap-limit values per RAM class found (device dependent); read `memoryClass` on the test phones.
- No source confirming how current ART accounts `allocateDirect` buffers versus `FileChannel.map` regions against process limits; confirm by measurement.
- No measurement of Room cursor read time for 50k/200k blobs.

---

## 5. Index consistency and migration (versioning, re-embedding, dual-index, resumable jobs, battery/thermal/storage)

### Takeaway
Version every vector with model id, dimension, document-prefix format version and a hash of the embedded text; write new-model vectors in new rows instead of clearing blobs; flip the "active" model only when coverage is complete, and in the meantime fuse FTS5 and partially available vectors (RRF) so search never gets worse. Prefer MRL truncation (256/128) over re-embedding when you only want a smaller index. Re-embedding 200k chunks takes hours on a phone, so make it resumable, charge-friendly and rare.

### Cited Findings
- WorkManager constraints available: `BatteryNotLow`, `RequiresCharging`, `DeviceIdle`, `StorageNotLow`, network type; if a constraint becomes unmet while running, WorkManager stops the worker and retries when all are met again; `Result.retry()` with backoff (min 10 s, default exponential 30 s). — [WorkManager: define work](https://developer.android.com/develop/background-work/background-tasks/persistent/getting-started/define-work)
- Long-running workers can run longer than 10 minutes via `setForeground()`; for targetSdk >= 34 a foreground service type is required; starting with Android 16 long-running workers can exhaust the app's job quota (suggestion: launch a foreground service directly); WorkManager still schedules through JobScheduler. — [WorkManager: long-running workers](https://developer.android.com/develop/background-work/background-tasks/persistent/how-to/long-running)
- Android 15 target: `dataSync` foreground services are limited to 6 hours per 24 hours, then `onTimeout()` is called; Google advises WorkManager for deferrable work. — [FGS timeouts (search snippet)](https://developer.android.com/develop/background-work/services/fg-service-timeout)
- Device latency for EmbeddingGemma 300M (HF litert-community card, quoted in the sibling note): Samsung S25 Ultra CPU 4 threads 66 ms (seq 256), 169 ms (seq 512); NPU 7.8 ms (seq 256). — [litert-community/embeddinggemma-300m](https://huggingface.co/litert-community/embeddinggemma-300m)
- Sibling note extrapolates mid-range CPU-only to roughly 130-270 ms per short document at seq 256 (an extrapolation, not a measurement). — `research_notes/On-device RAG reliability roadmap/embeddings_rerankers.md` (local)
- Sibling note proposes `chunk_embeddings(chunk_id, model_id, dim, vector)` plus an atomic switch, and a DB-state-driven resumable pipeline. — `research_notes/Embedding and database launch upgrades/database_security_durability.md` (local)
- Hugging Face reports quantization quality is model- and calibration-dependent. — [HF blog](https://huggingface.co/blog/embedding-quantization)

### Inferences
- Row metadata to add (per embedding row): `model_id`, `dim` (stored dimension), `prefix_ver` (an integer naming the document/query template, since EmbeddingGemma uses task prefixes), `text_hash` (hash of the exact text that was embedded; lets you skip re-embedding unchanged chunks and detect stale vectors after OCR re-runs), `quant` (`f32|i8`), `scale`, `xc` (x·centroid scalar, if using the algebra in section 2), `embedded_at`. Primary key `(chunk_id, model_id, prefix_ver)`.
- Do not clear blobs on a model switch (current behaviour). Instead: new model writes new rows; `settings.active_embedding` = (model_id, prefix_ver) flips only when `coverage = embedded_with_active / total_chunks >= 1.0` (or 0.98 plus a "finish later" fallback). Before the flip: search queries are embedded by the OLD model only if its file is still on disk (the repo's recent commits delete the old llama.cpp model after the new one is in place, so old-model query embedding may not be possible). Practical dual-index rule: keep serving the old index while the old embedder exists; once it is gone, use the new model for queries against the partially re-embedded set and let FTS5/BM25 cover chunks without new vectors (reciprocal-rank fusion, vector weight scaled by coverage). Never compare vectors of different models or dims (the current code already skips mismatched lengths, but not same-length different models, e.g. 768-d of two models).
- Time to re-embed (arithmetic from the sourced latencies): 200k chunks x 66 ms = 3.7 h (flagship CPU), x 130-270 ms = 7-15 h (mid-range extrapolation); 50k chunks = 0.9 h (flagship) to 3.8 h (mid). Re-embedding is therefore the dominant migration cost, which argues for locking the embedding model before launch and using MRL truncation instead of new models where possible (768 -> 256 needs no model run: truncate and renormalise stored full vectors; this is why keeping the full 768-d int8 as the stored truth is useful).
- Resumable job design: queue is a SQL query (`chunks LEFT JOIN embeddings ON active key WHERE embedding IS NULL OR text_hash mismatch ORDER BY id LIMIT 32`); one transaction per batch; unique `OneTimeWork` name with `ExistingWorkPolicy.KEEP`; constraints `BatteryNotLow + StorageNotLow`, and `RequiresCharging` for bulk jobs above a threshold (e.g. >2,000 chunks) with an "embed now anyway" user override; set foreground only for user-visible bulk work; checkpoint = DB rows themselves (no separate progress file); append vectors to the vector file after the DB commit and treat the file as rebuildable. Poison-chunk handling: after N failures mark `embed_error` and skip.
- Thermal: check thermal status before each batch and sleep when severe (API 29+ `PowerManager.getCurrentThermalStatus` - general knowledge, not fetched here) and cap threads to 2-3 on CPU; I found no source with measured sustained embedding throughput under throttling.
- Low storage: before writing the new-model rows plus a rebuilt vector file, require free space >= (new vectors + 2x file size + WAL headroom); `StorageNotLow` constraint is coarse (system-defined), so add an explicit check; the int8 format keeps the new-model overhead to about 155 MB at 200k.
- Crash safety: vector file written to `*.tmp`, `fsync`, then atomic rename with a small header (magic, version, model_id hash, dim, count, CRC of header+tail); on open, verify header and row count against `SELECT count(*)` for the active key; on mismatch rebuild in the background and serve from BM25 meanwhile.

### Gaps
- No published guidance on thermal-aware embedding batch sizes on phones; no measurements of sustained throughput.
- Could not verify EmbeddingGemma task-prefix strings in this research; take them from the official card and store only a version integer.
- WorkManager stop reasons and checkpointing guidance were not on the pages fetched.
- Whether Android 16/17 job quota limits affect multi-hour WorkManager re-embedding in practice is untested.

---

## 6. Recommendation: concrete architecture, launch-vs-later changes, and test plan

### Takeaway
Launch with: Room (or SQLCipher-backed Room) as the source of truth, a separate versioned `chunk_embeddings` table holding int8+scale vectors, an FTS5 external-content index for keywords, and a derived flat int8 vector file scanned exactly (no LSH, no ANN, no new vector library). Revisit sqlite-vec / USearch / ObjectBox only if the phone tests show exact search over 200k chunks is too slow or too memory-heavy.

### Cited Findings
- Facts supporting the choice are cited above: bundled/SQLCipher engines have FTS5 and 16 KB-aligned arm64 libs (sections 3); sqlite-vec is pre-v1, brute-force only, non-16 KB binaries (section 1); int8 retains about 97-99% quality (section 2); ObjectBox is float-only with a proprietary native binary (section 1); USearch supports i8 + disk views and ships Android zips (section 1).
- Google Play will block updates lacking 16 KB support from 2027-02-01 per the current page; NDK r28+ compiles 16 KB aligned by default; AGP 8.5.1+ with uncompressed libs is the recommended packaging (this project uses `useLegacyPackaging = true`, which the page describes as the workaround for AGP <= 8.5). — [Android 16 KB page size doc](https://developer.android.com/guide/practices/page-sizes)

### Inferences
**Tables and files (proposal)**
- `chunks(id PK, file_id, chunk_index, text, text_hash, ...)` - no vectors.
- `chunk_embeddings(chunk_id, model_id, prefix_ver, dim, quant, scale REAL, xc REAL, vec BLOB, text_hash, embedded_at, PRIMARY KEY(chunk_id, model_id, prefix_ver))` - vec is int8 (dim bytes); keep float32 only transiently. Index on `(model_id, prefix_ver)`.
- `chunks_fts` FTS5 external-content over `chunks(text)` (+ labels), `unicode61 remove_diacritics 2`, `prefix='2 3'`, optional `chunks_tri` trigram table for substring/typo candidates; sync via triggers; run `INSERT INTO chunks_fts(chunks_fts) VALUES('rebuild')` as a repair path.
- `vectors_<modelhash>_<dim>.bin` in `noBackupFilesDir`: header + fixed-size records [int8 x dim][scale f32][xc f32][chunk rowid]; append-only plus tombstone bitmap, periodic compaction; memory-mapped read-only for search; rebuilt from `chunk_embeddings` when header/count mismatches.
- Settings: `active_embedding(model_id, prefix_ver)`, `embedding_coverage`.

**Before launch (small, low-risk)**
1. Remove LSH and the per-vector object cache: contiguous int8 matrix (primitive `ByteArray`/mapped buffer), top-K min-heap selection (no sort of the whole list, no `Pair` allocation), text fetched only for winners. This removes the OOM risk and the multi-minute code build (sections 1-2). Keep the centroid effect via the one-float `xc` algebra, verified against the current implementation on a golden query set.
2. Make inserts O(1): append to the buffer/file instead of `filterNot + updated` list copies.
3. Add the embedding metadata columns (model, dim, prefix version, text hash) now; stop clearing blobs on model change; add the coverage-based fusion rule.
4. Keyword search: add FTS5 (via SQLCipher if that item ships, otherwise via bundled driver) and BM25 ranking; keep `LIKE` only as a fallback for 1-2 character CJK queries. If neither engine change fits before launch, at minimum cap `LIKE` work (limit rows, search only labels first) and plan the engine switch for the first update.
5. 16 KB: verify every `.so` with `llvm-objdump -p`/`check_elf_alignment.sh`; do not ship sqlite-vec's current Android binaries.
6. Add the runtime self-checks: on first run log `memoryClass`, `SELECT sqlite_version()`, `PRAGMA compile_options`, and an FTS5 probe table creation.

**Later (growth)**
- Native NEON/SDOT scan via the project's existing NDK toolchain (llama.cpp/LiteRT-LM already bring native build infrastructure) if JVM int8 scan latency misses the budget on low-end phones.
- 256-d/128-d MRL int8 funnel + 768-d rescoring above ~300-500k chunks or on 4 GB devices.
- USearch (i8/f16 HNSW, `view()` from disk) or ObjectBox only if exact search is no longer enough or incremental update cost is an issue; sqlite-vec only after a stable release with 16 KB-aligned Android artifacts and shipped ANN.
- Room 3 (`@Fts5`, drivers) as part of the sibling note's "later" list.

**Test plan (synthetic 10k / 50k / 200k collections on real phones)**
- Devices: one low-end (4 GB, A55/A76-class), one mid (6-8 GB), one flagship (12 GB); also one Android 15+ device booted in 16 KB mode (Pixel 8/9 developer option per the page-size doc) or the 16 KB emulator image.
- Data: embed a real corpus once on desktop with EmbeddingGemma 768-d (real notes plus public passages), store the f32 vectors; for 200k replicate with controlled perturbation (only for latency/memory scale tests; use real data up to the available size for recall).
- Metrics per size (10k/50k/200k) and per format (768 f32, 768 int8, 256 int8, 128 int8, 768/256 binary, current LSH):
  - Recall@10 and nDCG vs exact f32 on >=200 held-out queries (pass: int8 >= 0.97 recall@10; MRL-256 funnel >= 0.93; LSH reported for the record).
  - Cold start: process start -> first result (pass: <= 1 s for vector stage with mapped file at 200k; current design measured as baseline).
  - Warm query latency p50/p95 for the vector stage (target p95 <= 150 ms at 50k, <= 300 ms at 200k on the mid phone), plus sustained 5-minute loop for thermal drift.
  - Memory: `dumpsys meminfo` PSS and Java heap, `Debug.getNativeHeapAllocatedSize`, peak during build/load; test under `adb shell am send-trim-memory` and with other apps loaded.
  - Index build / insert: bulk build time, single insert latency, delete-by-file cost, compaction time; FTS5 build time, index size (unicode61 vs trigram vs `detail=column`), `optimize` time, query latency for 1-5 word queries and prefix queries, vs current `LIKE`.
  - Multilingual keyword set: English, Spanish, Hindi/Devanagari, Bengali/Tamil (matras), Chinese/Japanese 1-, 2-, 3+-character queries; record hit/miss tables for unicode61 variants and trigram.
  - Reliability: kill the process mid re-embed (`adb shell am kill`), fill storage to near-full, airplane mode, low battery constraint toggling, simulated model switch with search quality sampled every 10% coverage (pass: no drop below baseline nDCG at any coverage level with fusion).
  - 16 KB: run on a 16 KB device; confirm no mmap/JNI problems.
- Decision rule: if exact int8 at 200k misses the p95 budget on the low-end phone after native NEON, evaluate USearch i8 HNSW (recall >= 0.95 at the same latency budget, extra memory <= 30%, build time acceptable under charging) before adopting any DB extension.

### Gaps
- All "estimate" latencies above need replacing by the phone measurements; none of the candidate libraries has a published phone benchmark at this scale.
- Whether stable androidx.sqlite 2.7.x (bundled SQLite 3.50.1) or SQLCipher's core is the better long-term engine depends on the DB-encryption decision in the sibling note.
- Real-data recall of int8, MRL and binary for EmbeddingGemma specifically is unmeasured (generic Hugging Face and MTEB numbers only; my simulation is synthetic).
- Play deadline text conflicts across sources (see section 1 Gaps); confirm in Play Console.
