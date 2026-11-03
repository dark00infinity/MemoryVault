# Embeddings and retrieval upgrades for an offline Android personal-memory search app (research date 2026-10-17)

Scope note: this builds on `reports/On-device RAG reliability roadmap.md` and `research_notes/On-device RAG reliability roadmap/embeddings_rerankers.md`, which already covered EmbeddingGemma v1 vs bge/arctic/MiniLM/jina v5/Qwen3 sizes, MTEB numbers, prefix conventions, generic reranker/ColBERT data, and the abstention-gate design. Those facts are not repeated except where needed; the reference to them is marked "(prior notes)". Several fetched pages were read through a summarising fetch tool, so exact table values should be re-checked against the model cards before they are quoted externally. Facts taken from search summaries only, or from secondary/aggregator sites, are labelled "(secondary)" or "(search summary)".

App facts read from the repo (not web): `gradle/libs.versions.toml` pins `mediapipeTasks = "1.1.0"` (tasks-text) and `litertlm = "0.16.0"`. LiteRT-LM is therefore already a dependency, but one that predates the embedding API (v0.18.0).

---

## 1. Newest on-device embedding models (Oct 2026): is moving from EmbeddingGemma 300M v1 to EmbeddingGemma 2 worthwhile, and what are the risks (licence, file availability, runtime)?

### Takeaway
EmbeddingGemma 2 (released 2026-10-06) is real, has a 270M text-only tower with a 165 MB int4 `.litertlm` file, an 8K context, an Apache-2.0 tag on the model cards, and ships through LiteRT-LM v0.18.0 (Kotlin `EmbeddingEngine`). For English text it is about 1.2 MTEB points below v1 and multilingual is flat (+0.2); the real reasons to move are licence cleanliness, the 8K context, a single LiteRT-LM runtime already used for the LLM, and a vision path in the same vector space. Do not move for retrieval quality alone; A/B on your own held-out suite first. Jina v5 nano is the best on paper but CC BY-NC; Qwen3-Embedding-0.6B is stronger on retrieval but about 4.5x larger and slower on phones.

### Cited Findings
**EmbeddingGemma 2 facts**
- Released 6 Oct 2026 by Google DeepMind, Apache 2.0, built on Gemma 4; maps text, code, images, video and audio into one 768-d space. — [Google on X](https://x.com/Google/status/2107505117511528640); [Google blog](https://blog.google/innovation-and-ai/technology/developers-tools/embeddinggemma-2/)
- Module sizes: text 270M (130M backbone + 140M embedder), vision encoder 170M, audio encoder 300M; selectable loaded sizes 270M text / 440M text+vision / 570M text+audio / 740M full; unused encoders are never loaded; all configurations share one vector space, so a query embedded with the 270M model can match documents embedded with the full model. — [HF model card](https://huggingface.co/google/embeddinggemma-2); [Developer guide](https://developers.googleblog.com/embeddinggemma-2-the-developer-guide/)
- Architecture details: 24 layers, local:global attention 5:1 with a 1024-token sliding window, mean pooling then 512 to 768 projection, vocabulary 262,144, context 8,192 tokens (v1: 2,048), 100+ supported languages (web training data covers 140+), data cutoff Jan 2025. — [HF model card](https://huggingface.co/google/embeddinggemma-2); [Gemma model card 2](https://ai.google.dev/gemma/docs/embeddinggemma/model_card_2.md.txt)
- MTEB (768-d, full precision): multilingual v2 61.36 (v1 61.15), code 78.68 (v1 68.76); English v2 68.46 vs v1 69.67 (the English v1 number is from the v1 card, prior notes). The v2 model card page gives no text-only retrieval sub-score. — [Gemma model card 2](https://ai.google.dev/gemma/docs/embeddinggemma/model_card_2.md.txt); [eesel (secondary)](https://www.eesel.ai/blog/embeddinggemma-2)
- Google's own blog states that multilingual text performance "matches" v1 and that gains are code, context length and modalities; the blog gives no English-retrieval claim. — [Google blog](https://blog.google/innovation-and-ai/technology/developers-tools/embeddinggemma-2/)
- LiteRT-LM text-only file: `litert-community/embeddinggemma-2-text-270m-litert-lm`, 165 MB, int4 per-channel QAT for transformer and embeddings, licence apache-2.0, selectable text signatures 128/256/512/1024/2048/8192 tokens and output dims 128/256/512/768. Latency (128-token signature, average of 5): Pixel 11 Pro TPU 8.3 ms, Galaxy S26 Ultra CPU 27.1 ms, S26 Ultra GPU 25.9 ms, Raspberry Pi 5 CPU 161 ms. Android CPU memory 112 MB (Pixel TPU), 334 MB (S26 Ultra CPU). — [HF litert-community text-270m](https://huggingface.co/litert-community/embeddinggemma-2-text-270m-litert-lm)
- Other repos in the same org: `embeddinggemma-2-text-vision-440m-litert-lm` (388 MB) and `embeddinggemma-2-740m-litert-lm`. — [HF litert-community org page](https://huggingface.co/litert-community); [HF text-vision-440m](https://huggingface.co/litert-community/embeddinggemma-2-text-vision-440m-litert-lm)
- Runtime: LiteRT-LM v0.18.0 (6 Oct 2026) "shipped multimodal EmbeddingGemma 2" with Matryoshka truncation for Python, Kotlin, Swift, Web and C++; the release adds `litert-lm serve` with an OpenAI-compatible `/v1/embeddings` endpoint. — [LiteRT-LM releases](https://github.com/google-ai-edge/LiteRT-LM/releases)
- Kotlin API per the docs page: `com.google.ai.edge.litertlm.*`, `EmbeddingEngineConfig(modelPath, backend, visionBackend, audioBackend)`, `EmbeddingEngine(config)` used with `.use {}`, `engine.initialize()`, `engine.computeEmbedding(listOf(InputData.Text(...))).embedding`, `Backend.GPU()`; the page does not state dimensions or on-disk size and the Kotlin example shows no prefix. — [LiteRT-LM embedding models doc](https://developers.google.com/edge/litert-lm/embedding_models)
- MediaPipe has a separate `tasks-retrieval` artifact (`UniversalEmbedder`, `UniversalEmbedderOptions`, `setL2Normalize`, separate text/vision delegates) that "pulls in LiteRT-LM automatically"; code samples are Java; no prefix handling documented on the page. — [MediaPipe Universal Embedder Android guide](https://developers.google.com/edge/mediapipe/solutions/retrieval/universal_embedder/android)
- Truncation (re-normalise after truncating; never run float16; queries and documents must use the same dimension). — [HF model card](https://huggingface.co/google/embeddinggemma-2); [Developer guide](https://developers.googleblog.com/embeddinggemma-2-the-developer-guide/)

**Prefix inconsistency (important for the migration)**
- HF card for v2 (search/asymmetric): query `task: search result | query: {query}`, document `title: {title} | text: {content}`, untitled documents `title: none`. — [HF model card](https://huggingface.co/google/embeddinggemma-2)
- LiteRT-LM embedding docs list different strings: document indexing `task: search result | text:`, search query `task: search query | text:`; whitespace must be trimmed before adding the prefix. — [LiteRT-LM embedding models doc](https://developers.google.com/edge/litert-lm/embedding_models)
- The two sources disagree; the Gemma model card states that omitting the recommended prefix "may reduce embedding quality". — [Gemma model card 2](https://ai.google.dev/gemma/docs/embeddinggemma/model_card_2.md.txt)

**Licence conflict**
- Apache 2.0 per HF tag, Google blog, model card and litert-community cards; the model card links the licence to the Gemma 4 licence page. — [Gemma model card 2](https://ai.google.dev/gemma/docs/embeddinggemma/model_card_2.md.txt); [Google blog](https://blog.google/innovation-and-ai/technology/developers-tools/embeddinggemma-2/)
- The MediaPipe Universal Embedder page still says the model is "available under the Gemma license" (the Apache 2.0 mention on that page applies to code samples). — [MediaPipe Universal Embedder](https://developers.google.com/edge/mediapipe/solutions/retrieval/universal_embedder)
- v1 (300M) is under Gemma terms and gated on HF, per the eesel comparison and the prior notes. — [eesel (secondary)](https://www.eesel.ai/blog/embeddinggemma-2)

**Alternatives**
- jina-embeddings-v5-text-nano: 239M, 768-d, MRL to 32, MTEB English v2 71.0, MMTEB 65.5, 8192 max sequence, GGUF and ONNX builds (no LiteRT/mobile mention), licence CC BY-NC 4.0 (commercial use needs a sales contact). — [HF jina v5 nano](https://huggingface.co/jinaai/jina-embeddings-v5-text-nano)
- Qwen3-Embedding-0.6B: MTEB(Multilingual) retrieval mean 64.65 vs EmbeddingGemma 62.49 (Table 5 of the EmbeddingGemma paper). Its LiteRT build is about 881 MB fp16 and about 390 ms per 128-token embedding on a Pixel 8a GPU (2,077 ms CPU) (both from prior notes). — [EmbeddingGemma paper](https://arxiv.org/html/2509.20354)
- Search found no results for granite-embedding-r2 or small Qwen3 numbers in this session beyond prior notes; the leaderboard itself was not reachable. — (search summary) [SurrealDB comparison](https://surrealdb.com/blog/embedding-models-comparison)
- EmbeddingGemma v1 paper claims state-of-the-art among sub-500M models and that the lead persists under int4 quantization and 128-d truncation. — [arXiv 2509.20354](https://arxiv.org/abs/2509.20354)

**Reliability notes on EG2 itself**
- A Hacker News user reported a refund-related example from Google's own demo being misclassified; a single anecdote, in a secondary article. — [eesel (secondary)](https://www.eesel.ai/blog/embeddinggemma-2)
- One early aggregator page said the module split was not officially confirmed; the HF/Google pages cited above do confirm the split, so that caveat is superseded. — (search summary) [techjacksolutions.com](https://techjacksolutions.com/?p=93921)

### Inferences
- Because the app already ships LiteRT-LM for Gemma 4 E2B, adopting `EmbeddingEngine` adds no new native runtime; it requires bumping `litertlm` from 0.16.0 to at least 0.18.0 (11 days old at research date), which also touches the LLM path, so regress the LLM tests after the bump. Keeping MediaPipe tasks-text 1.1.0 for v1 in parallel is possible during a migration.
- Switching from MediaPipe `TextFormatContext` (which injects v1 prefixes) to `EmbeddingEngine` means the app must build prefixes itself; given the HF-vs-LiteRT prefix mismatch, A/B both strings on the held-out suite (one run with the HF card strings, one with the LiteRT docs strings, one with no prefix) before freezing the format, and store a `prefix_version` with every vector.
- v1 and v2 vectors should be treated as incompatible (different models; neither card says otherwise; the developer guide only says adding a v2 encoder does not require re-embedding previously computed v2 vectors). A switch is a full re-embed.
- Quality: expect roughly flat on multilingual and about 1 point lower English MTEB mean; the retrieval sub-score for the text tower is unreported, so any retrieval gain or loss is unknown until measured. The reasons to move are non-quality: (a) licence, which removes the Gemma-terms question for distribution if the Apache tag holds, (b) 8K context for long PDFs (though the 1024-token sliding window with 5:1 local:global means long-range behaviour is not equal to a full-attention 8K model, an inference from the architecture), (c) the vision path (question 5).
- Licence risk management: ship only after reading the LICENSE file in the exact repo you bundle, and keep the repo commit hash in release notes. If the MediaPipe "Gemma license" wording is what a lawyer reads, Gemma terms permit commercial use with a use policy (prior notes); so the worst case is v1's status quo, not a blocker. This is an inference, not legal advice.
- Jina v5 nano is excluded for any commercial release; Qwen3-0.6B is excluded by size and latency (881 MB and about 0.4 to 2 s per embedding on a mid-range phone, from prior notes).
- Latency: S26 Ultra 27 ms per 128-token text is flagship; v1 numbers (66 ms at seq 256 on S25 Ultra, prior notes) are on a different device and sequence length, so v2 being faster is not established. For a mid-range CPU estimate 2 to 4x slower (prior notes' extrapolation).

### Gaps
- No text-only retrieval (BEIR/MTEB-retrieval) sub-score for EmbeddingGemma 2 was found; the cards give only task means.
- No independent (non-Google) benchmark of EG2, and no mid-range Android latency for EG2 or v1.
- Could not confirm the exact prefix strings the shipped LiteRT-LM v2 model was trained with; HF card and LiteRT-LM docs disagree.
- Whether a MediaPipe `.task` bundle for v2 exists (the path the app currently uses) was not found; only `.litertlm` files were listed.
- The licence conflict was not resolved from the actual LICENSE file; only page statements were compared.
- Granite-embedding-r2, bge/nomic/arctic updates in 2026 and the MTEB/MMTEB leaderboards were not checked directly.

---

## 2. Matryoshka truncation and quantization of stored vectors at 50k chunks, and rescoring

### Takeaway
At 50k items brute-force search is cheap either way; the benefit of truncation is memory and I/O, not speed. EmbeddingGemma 2 loses about 0.6 MTEB points (English) and 0.95 points (multilingual) at 256-d versus 768-d, and about 2.8 / 3.5 points at 128-d. A pragmatic default is 256-d (or 512-d) int8 or float vectors held in memory, with optional rescoring from full 768-d vectors kept on disk; binary codes are not needed at this scale.

### Cited Findings
- EG2 MTEB by dimension 768/512/256/128: multilingual 61.36 / 61.17 / 60.41 / 57.89; English v2 68.46 / 68.41 / 67.78 / 65.68; code 78.68 / 77.24 / 76.18 / 71.41; MIEB lite 64.64 / 64.32 / 63.13 / 59.06; MMEB v2 overall 59.01 / 58.38 / 56.24 / 45.65. — [Gemma model card 2](https://ai.google.dev/gemma/docs/embeddinggemma/model_card_2.md.txt)
- Google guidance: 768 or 512-d for multimodal/visual-document retrieval, 256-d for storage-constrained indexes (about one third of storage), 128-d for large text-only indexes and first-stage shortlisting before reranking; "validate on your target data before deploying 128d for multimodal queries". — [Developer guide](https://developers.googleblog.com/embeddinggemma-2-the-developer-guide/)
- Storage figures from Google: about 1.5 GB per million 768-d bfloat16 vectors and about 250 MB at 128-d. — [Developer guide](https://developers.googleblog.com/embeddinggemma-2-the-developer-guide/)
- EG v1 paper truncation, multilingual retrieval-heavy mean: 768 = 61.2, 512 = 60.7, 256 = 59.7, 128 = 58.2; on the retrieval-only mean the paper's Table 6 gives 128d = 55.3, 256d = 58.8, 512d = 61.5, 768d = 62.5 (a 3.7 point drop at 256-d for multilingual retrieval specifically). — [EmbeddingGemma paper](https://arxiv.org/html/2509.20354)
- Weight quantization of v1: bf16 61.15, int8 per-block 60.93, mixed per-channel 60.69, int4 per-block 60.62 (multilingual task mean). — [EmbeddingGemma paper](https://arxiv.org/html/2509.20354)
- Vector quantization benchmarks (prior notes): int8 keeps about 97% retrieval without rescoring and about 99% with rescoring; binary keeps 92.5% without and 96.5% with rescoring on mxbai-large; 32x smaller for binary, 4x for int8. — [HF embedding-quantization blog](https://huggingface.co/blog/embedding-quantization)
- jina v5 claims binary quantization costs under 2 MTEB points and retrieval degrades noticeably below 256 dims (prior notes). — [jina v5 nano card](https://huggingface.co/jinaai/jina-embeddings-v5-text-nano); [jina v5 paper](https://arxiv.org/html/2602.15547v2)

### Inferences
- Storage at 50k chunks (arithmetic, not sourced): 768-d float32 = 154 MB; 768-d int8 = 38 MB; 256-d float32 = 51 MB; 256-d int8 = 12.8 MB; 128-d int8 = 6.4 MB. A full scan at 768-d is about 38M multiply-adds per query, which should be a few ms to tens of ms on a phone CPU (estimate, not measured). The cost to avoid is reading the whole BLOB table through SQLite cursors on every query: hold a contiguous in-memory (or memory-mapped) matrix and keep SQLite as the source of truth.
- Retrieval-specific drop at 256-d may be larger than the overall MTEB mean suggests (3.7 points on the v1 retrieval mean per the paper's Table 6 versus 1.5 on the task mean). With 94 to 98% top-5 recall currently, the headroom is small, so test 256 vs 512 vs 768 on your suite; at 50k and 768-d int8 (38 MB) there is little reason to go below 512 unless memory pressure shows up.
- Recommended scheme: store full 768-d int8 (per-vector scale) for rescoring and a 256-d slice for the in-memory first pass only if scan time is measured as a problem. Rescoring candidate set 100 to 200 from the cheap pass with the full vectors is the standard recipe (HF blog above).
- Re-normalise after truncation; do not store float16 activations, but storing final vectors as float16 or int8 is separate and unaffected by the float16 warning (the warning concerns model activations; this reading is an inference).
- Binary/Hamming prefiltering is unjustified below about 1M vectors; its extra recall loss on 128-256 bit codes is unmeasured.

### Gaps
- No published binary-quantization numbers specifically for EmbeddingGemma 1 or 2.
- No measurement of in-memory scan latency on phones at 50k x 768; figures above are arithmetic.
- No retrieval-only per-dimension table for EG2 (only task means).

---

## 3. Hybrid retrieval improvements: real BM25, learned sparse, query expansion, late interaction, on-device reranker

### Takeaway
Replace SQL LIKE+IDF with a real BM25 over an in-memory inverted index (or FTS5 if verified on a bundled SQLite) and tune fusion on the held-out suite; this is cheap and also yields a usable raw lexical score for the abstention gate. Learned sparse, LLM query expansion and cross-encoder rerankers have no on-device or personal-document evidence and are post-launch experiments at best. No source measures any of them on short personal documents.

### Cited Findings
**BM25 / FTS5**
- Search found no authoritative statement of whether Android's platform SQLite supports FTS5 (forum posts say it does not and suggest bundling SQLite); sqlite.org documents building FTS5 in. — (search summary) [B4X forum](https://www.b4x.com/android/forum/threads/sqlite3-fts5.110369/); [sqlite.org FTS5](https://sqlite.org/fts5.html)
- Android docs recommend `BundledSQLiteDriver` (`androidx.sqlite:sqlite-bundled`) as "SQLite compiled from source, offering the most up-to-date version"; the page does not mention FTS5, compile options, or library size. — [Android KMP SQLite doc](https://developer.android.com/kotlin/multiplatform/sqlite)
- Earlier notes already flagged FTS5 on Android as unresolved (prior report); nothing new resolved it.

**Fusion**
- RRF operates on ranks without normalisation and discards score magnitude (prior report, Elastic). — [Elastic](https://www.elastic.co/blog/improving-information-retrieval-elastic-stack-hybrid)
- Bruch et al.: RRF is sensitive to its parameter, convex combination (CC) of normalised scores is sample efficient (a small labelled set tunes its single weight) and outperforms RRF in-domain and out-of-domain (abstract only). — [arXiv 2210.11934](https://arxiv.org/abs/2210.11934)
- E-commerce WANDS write-up: BM25 0.6983 nDCG, vector 0.6953, plain RRF 0.7068 (+1.2%), tuned variant with a boost 0.7497 (+7.4%); no short-document-specific result. — (secondary, search summary) [hybrid-search write-up](https://tianpan.co/blog/2026-04-12-hybrid-search-production-bm25-dense-embeddings)

**Learned sparse**
- Inference-free sparse retrievers precompute document representations and do simple query processing; SPLADE query encoding is the online bottleneck; small ~0.1B inference-free models exist in the Sentence Transformers sparse collection; no mobile benchmark appears in any result. — [arXiv 2504.14839](https://arxiv.org/pdf/2504.14839); [HF sparse-encoder collection](https://huggingface.co/sparse-encoder/collections) (search summary)

**Query expansion**
- Expansion helps weak retrievers and generally hurts strong ones (11 techniques, 12 datasets, 24 retrievers); HyDE depends on the LLM scale, and smaller LMs give shorter outputs with more factual errors; expansion does not consistently help learned sparse retrievers. — [Weller et al.](https://ar5iv.labs.arxiv.org/html/2309.08541); [best practices paper](https://arxiv.org/html/2401.06311v3) (search summaries)

**Rerankers and late interaction (adding to prior notes)**
- A 0.6B cross-encoder reranking top-5 of 20 took 5,754 ms and 1,184 MB peak on a Mac Mini even at 4-bit; the reranker was 96.3% of pipeline latency. — [GRATING, arXiv 2510.15620](https://arxiv.org/html/2510.15620v1)
- No measured Android latency for MiniLM-class cross-encoders was found; server-side blog numbers are unsourced. — (search summary) [Mintlify docs](https://www.mintlify.com/avnlp/vectordb/features/reranking)
- Tiny rerankers, ColBERT-small and MUVERA figures are in the prior notes; cloud-reranker gain (Anthropic: failures 5.7% to 1.9% with contextual embeddings + BM25 + reranker) is the only quantified gain and used a large reranker. — [Anthropic](https://www.anthropic.com/news/contextual-retrieval)

### Inferences
- BM25 over an in-memory inverted index in Kotlin is sufficient for 50k short documents (index built from the already-tokenised text, rebuilt or updated incrementally); this avoids the FTS5 availability question. If FTS5 on a bundled driver is verified with `PRAGMA compile_options` on a built APK, `bm25()` ranking with column weights (title/field vs body) is the lower-effort route. Either way store raw BM25 score, not only rank.
- Moving fusion from RRF to a tuned convex combination (min-max or z-score normalised per query, weight tuned on the held-out suite) gives a calibrated-ish combined score for the abstention gate; the Bruch result is from an abstract and general corpora, not short personal docs. Keep RRF as the baseline in the A/B.
- On exact-value personal queries (invoice numbers, phone numbers, names, IDs) lexical match is expected to dominate; the typo and OCR-confusable work in the prior report should be applied to the BM25 query side, not to the dense side. This matches the user's measured weak spots only partly: paraphrase queries are a dense problem, near-miss is a gating problem.
- LLM query expansion is a poor fit: a 2B generator (Gemma 4 E2B) is the "small LM" case the cited work warns about, and EmbeddingGemma is already a strong dense retriever; skip it. A cheaper deterministic alternative for paraphrase is the existing spell/vocabulary layer plus more document-side context (question 4).
- Cross-encoder reranker: still the lowest-confidence item; budget 20 to 30 pairs only if measured gains on near-miss items are expected. Because near-miss is a "related but not the asked fact" problem, a pair-wise relevance model could help gating, but this is the prior report's reasoning and remains untested here.
- Learned sparse and ColBERT-style late interaction need new assets (ONNX export, MaxSim code, English-only models) and have no phone evidence; defer.

### Gaps
- No evidence for any technique on short personal documents (bills, receipts, tickets, OCR notes).
- No on-device latency for SPLADE-style models, MiniLM/mxbai/jina rerankers, or ColBERT-small on Android.
- FTS5 availability and bundled SQLite version on Android remain unverified.
- The WANDS and hybrid-search numbers come from a secondary blog summary; Bruch et al. was read as an abstract only.

---

## 4. Chunking for short OCR documents and long PDFs, parent retrieval, chunk size and EmbeddingGemma

### Takeaway
There is no EmbeddingGemma chunk-size ablation, and published studies say the best size is dataset- and model-dependent (64-128 tokens for fact lookup, 512-1024 for dispersed answers). For this app the evidence supports: one embedding per short document with a title/field prefix, per-field lines for structured documents, and 128-256 token passages with a title/context prefix and parent-document expansion for long PDFs. These are design recommendations; none is measured on this corpus.

### Cited Findings
- Fixed-size chunking study (6 extractive QA datasets, sizes 64-1024, two embedders, Recall@1): short chunks 64-128 tokens best for fact-based short answers (Stella on SQuAD: 64.2% at 64 tokens vs 49.8% at 512), larger chunks 512-1024 for long/dispersed answers (TechQA 16.5% at 128 to 61.4% at 512 for Stella), and the decoder-based model preferred larger chunks while arctic-embed-l-v2 stayed competitive on small chunks; text and table values for TechQA disagree in the paper. — [arXiv 2505.21700](https://arxiv.org/html/2505.21700v2)
- A 36-strategy chunking benchmark (6 domains, 5 embedders) reports that results are task-dependent and that chunk size explains in-corpus effectiveness only weakly (search summaries; numbers not read). — [arXiv 2603.06976](https://arxiv.org/html/2603.06976v1); [arXiv 2602.16974](https://arxiv.org/html/2602.16974v1)
- EmbeddingGemma v1 was evaluated at 512 tokens for most tasks, 1024-2048 only for passkey retrieval, and the paper has no ablation on sequence length or short text. — [EmbeddingGemma paper](https://arxiv.org/html/2509.20354)
- EG document format `title: {title | none} | text: {content}`; a title can be supplied. — [HF model card v2](https://huggingface.co/google/embeddinggemma-2)
- Contextual embeddings (prepending chunk context) cut top-20 retrieval failures by 35% (5.7% to 3.7%) in Anthropic's test; 49% with contextual BM25 as well (prior notes; cloud-LLM-generated context). — [Anthropic](https://www.anthropic.com/news/contextual-retrieval)
- OHR-Bench: even the best OCR pipeline lowers overall RAG scores by at least 14% (5 F1 points) versus ground-truth text; results are about PDF-page OCR, not phone screenshots. — [OHR-Bench, arXiv 2412.02592](https://arxiv.org/html/2412.02592v2) (search summary)

### Inferences
- Short documents (receipts, bills, tickets, contacts, short notes; typically below 256-512 tokens) should be one chunk each; splitting them mainly loses context. Add a second, field-level index for structured documents: one short line per key-value ("Amount due: 4,820", "Due date: 12 Nov") embedded with the document title/type as the `title:` field. This targets the "related item exists but not the fact asked" failure because it lets the dense score reflect the asked field. This is a design idea; no source measures it, and field extraction quality is bounded by OCR.
- For long PDFs use passages around 128-256 tokens with an overlap of one sentence, prefixed with document title and nearest heading in the `title:` slot, and retrieve the parent section (or neighbouring passages) for display and for the LLM. The cited study supports small chunks for fact lookup; the 8K context of EG2 is not a reason to embed whole PDFs because answer-bearing detail would be diluted.
- Because OCR text from screenshots lacks structure, a cheap context prefix can be built without an LLM: source app/filename, capture date, document type from a light classifier. The Anthropic result used LLM-generated context; a metadata-only prefix will likely give less (unmeasured).
- Parent-document retrieval: index small, return the parent for the answer; store parent id on each chunk. Cost is only SQL joins.
- Measure: build a chunking A/B in the existing held-out suite (whole-doc vs doc+field lines vs 256-token passages) and track top-5 recall, near-miss false-answer rate, and index size.

### Gaps
- No EmbeddingGemma-specific chunk-size evidence; both chunking studies used other embedders and mostly QA-over-prose data.
- No evidence on per-line key-value chunking for receipts/tickets.
- The 36-strategy benchmark's actual numbers were not read.
- No benchmark of the effect of phone-screenshot OCR noise on EmbeddingGemma retrieval.

---

## 5. Multimodal photo retrieval (SigLIP 2, CLIP, EmbeddingGemma 2 vision, MobileCLIP): worth shipping at launch?

### Takeaway
EmbeddingGemma 2's 440M text+vision variant (388 MB, 70/140 image tokens) puts photos in the same space as the text vectors, with about 119 ms (S26 Ultra GPU) to 175 ms (CPU) per image, so "photo of my passport" or "red car" can be searched without OCR text. No head-to-head against SigLIP 2 or MobileCLIP2 on photo retrieval was found. It is a good soon-after-launch feature: keep launch to text, but pick the embedder (EG2) now so the vision tower can be added later without re-embedding text.

### Cited Findings
- EG2 text+vision 440M LiteRT-LM file: 388 MB (int4 transformer, int4 embeddings, int8 vision encoder). Image-embedding latency: Pixel 11 Pro TPU 49 ms, Galaxy S26 Ultra GPU 119 ms, S26 Ultra CPU 175 ms, iPhone 18 Pro GPU 69.8 ms, Raspberry Pi 5 CPU 1,761 ms; image token budgets of 70 or 140; vision benchmarks used the 70-token signature; Android CPU memory 694 MB on S26 Ultra CPU (427 MB GPU, 125 MB Pixel TPU). — [HF text-vision 440M](https://huggingface.co/litert-community/embeddinggemma-2-text-vision-440m-litert-lm)
- EG2 image quality: MIEB lite 64.64, MMEB v2 Image Hit@1 57.28, VisDoc NDCG@5 67.84 at 768-d; MIEB lite 63.13 at 256-d and 59.06 at 128-d. — [Gemma model card 2](https://ai.google.dev/gemma/docs/embeddinggemma/model_card_2.md.txt)
- Google: 256-d keeps about 95% of image/video/audio retrieval quality, 128-d about 75%. — [Developer guide](https://developers.googleblog.com/embeddinggemma-2-the-developer-guide/)
- Similarity scores are not calibrated across modalities, so compare ranks within a search. — [eesel (secondary)](https://www.eesel.ai/blog/embeddinggemma-2)
- Default image cost is 280 tokens (70 to 1,120 budget); image prompts take no task prefix; text queries use the search-query prompt. — [HF model card v2](https://huggingface.co/google/embeddinggemma-2); [Developer guide](https://developers.googleblog.com/embeddinggemma-2-the-developer-guide/)
- MobileCLIP2 (Apple): S0 11.4M image + 63.4M text params, 1.5 + 3.3 ms (iPhone 12 Pro Max), ImageNet zero-shot 71.5; S2 35.7M + 63.4M, 77.2; B 86.3M + 63.4M, 79.4; code MIT, weights under "Apple ML Research Model Terms of Use"; no Android guidance and no retrieval numbers on the page. — [apple/ml-mobileclip](https://github.com/apple/ml-mobileclip)
- SigLIP 2: ViT-B 86M, L 303M, So400m 400M, g 1B, multilingual training and better retrieval than SigLIP at all scales; base checkpoint tagged apache-2.0 on HF (0.4B params including text tower); no Android latency found. — [SigLIP 2 paper](https://arxiv.org/abs/2502.14786); [HF siglip2-base](https://huggingface.co/google/siglip2-base-patch16-224)
- ML Kit Image Labeling: base model recognises more than 400 categories; custom LiteRT classifiers can be bundled; the page does not say on-device/offline or the size. — [ML Kit image labeling](https://developers.google.com/ml-kit/vision/image-labeling)

### Inferences
- Throughput at flagship: 119 to 175 ms per image means about 20 to 30 min of background work per 10,000 photos (arithmetic from the table); a mid-range phone may be several times slower (extrapolation). The 694 MB CPU RSS is a memory-pressure risk next to the Gemma 4 E2B LLM and should be loaded only for the indexing job, not at query time. Text queries only need the 270M text tower (query vectors are compatible per the developer guide).
- Cost-benefit for launch: a text-only EG2 deployment loses nothing if vision is added later, because text vectors do not change. The 388 MB extra download is large; ship it as an optional download ("search photos by what's in them") after launch with a measured quality check on real user-like photos.
- Photo-by-content queries that matter most (passport, ID, receipt, whiteboard, car) are partly documents: OCR already covers text-bearing ones. Vision embeddings add value for text-free photos; the MMEB VisDoc score (67.84) suggests document-image handling is decent, but this is unmeasured on phone screenshots.
- Choose between EG2-vision, SigLIP 2, and MobileCLIP2 only by a local test on 200 to 300 real photo/query pairs. EG2 has operational advantages (one runtime, one space, Apache tag); SigLIP 2 and MobileCLIP2 would require a second index, a separate query tower, and for MobileCLIP2 a non-OSI weights licence. MobileCLIP's small footprint (S0: 11M image tower) could be attractive for low-end phones, but its Android runtime path is not documented in the sources read.
- The ML Kit Image Labeling fallback (400+ labels) can add object/scene keywords at near-zero cost, but colour/attribute queries ("red car") likely need the embedding route (inference).
- Keep image results as a separate result lane or fuse by rank; do not mix raw image-text cosine values with text-text cosine in one threshold.

### Gaps
- No independent or head-to-head benchmark of EG2 vision vs SigLIP 2 vs MobileCLIP2 on text-to-photo retrieval (no MIEB per-task breakdown found).
- No Android latency/size data found for SigLIP 2 or MobileCLIP2; one vendor-authored post with implausible numbers was discarded.
- ML Kit image labeling offline status not confirmed from the page fetched.
- Face/ID privacy and sensitive-content handling for photo embeddings were not researched.

---

## 6. Multilingual behaviour (Hindi, Hinglish, Arabic, Spanish, code-mixed) and need for language ID

### Takeaway
EmbeddingGemma is multilingual out of the box (100+ languages supported, 140+ in training data); the paper reports strong Hindi retrieval on XTREME-UP and 84.14 on XOR-Retrieve. No evaluation of Roman-script Hinglish or code-mixed queries was found, so that is untested. A language-ID step is not needed for the dense side; it is needed (or a script detector is) for the lexical side.

### Cited Findings
- MTEB(Multilingual, v2): 131 tasks, 250+ languages; retrieval mean 62.49 (Qwen3-Embedding-0.6B 64.65, Gemini Embedding 67.71); MIRACLRetrievalHardNegatives 66.20; XOR-Retrieve Recall@5kt 84.14; XTREME-UP (20 under-represented languages) MRR@10 average 47.72 and Hindi 63.19 (bge-m3, the strongest open model listed for Hindi, 35.1; voyage-3-large 54.3) — taken from tables read through a summarising tool, so re-verify Tables 5, 9 and 12. — [EmbeddingGemma paper](https://arxiv.org/html/2509.20354)
- EG2 languages: 100+ supported; "performance may not be equal across them"; multilingual MTEB 61.36 vs 61.15 for v1. — [Gemma model card 2](https://ai.google.dev/gemma/docs/embeddinggemma/model_card_2.md.txt)
- EG2 task prefixes are English strings (`task: search result | query:` etc.) for all languages per the card. — [HF model card v2](https://huggingface.co/google/embeddinggemma-2)
- No result evaluated EmbeddingGemma on Hinglish/code-mixed retrieval; Hinglish studies note that language models are ineffective on Roman-script code-mixed text, and L3Cube HingCorpus (arXiv 2204.08398) and Hindi-BEIR (in the Granite R2 paper) are candidate test resources. — (search summary) [BITS Pilani HinglishEval](https://arxiv.org/pdf/2206.08680); [HingCorpus](https://arxiv.org/pdf/2204.08398v1)
- A practitioner write-up tests BM25 against BGE-M3 dense/hybrid on transliterated and vocabulary-mismatched Indian-language queries but numbers were not visible. — (search summary) [Towards AI write-up](https://pub.towardsai.net/e-governance-for-vernacular-india-moving-from-lexical-to-sparse-vector-hybrid-search-7502f558529d)

### Inferences
- A single multilingual embedder handles mixed-language corpora and cross-lingual queries (English query to Hindi document) without per-language routing; a language-ID model adds nothing on the dense side, and the prefixes stay English.
- Roman-script Hindi is the main risk: a tokenizer/pretraining mix where Hinglish is rare will place "kal bijli ka bill kitna tha" far from the English "electricity bill" document. Mitigations in order of cost: (1) rely on lexical match of shared tokens (names, numbers, brand names), (2) build a small Hinglish test set of 50 to 100 queries from the owner or a collaborator before enabling Hindi, (3) consider transliteration of Roman Hindi to Devanagari (or vice versa) for the lexical channel only after measurement. All speculative.
- Lexical channel needs script-aware tokenisation (Devanagari combining marks, Arabic diacritics and tatweel, CJK without spaces, Spanish accent folding) and per-language spell-correction vocabularies; use Unicode script detection (cheap, no model) to select tokenisers. A true language-ID model is optional. The vocabulary spell-corrector must not mix languages' vocabularies or it will "correct" valid foreign words.
- The score thresholds for abstention (question 7) will differ per language; test per language before enabling a language at launch.

### Gaps
- No Hinglish, Arabic or Spanish retrieval numbers for EmbeddingGemma 1 or 2 beyond aggregate MTEB/MIRACL/XTREME-UP rows.
- Several paper numbers (Hindi 63.19 vs bge-m3 35.1) rest on one tool-summarised read; the bge-m3 figure looks surprisingly low and should be double-checked.
- No evidence on OCR text in non-Latin scripts through ML Kit's text recognisers (not researched here).

---

## 7. Score calibration and "no answer" detection with dense scores

### Takeaway
No source shows EmbeddingGemma producing calibrated similarity thresholds, and the general literature says dense scores are model-, corpus- and query-dependent, not probabilities. Use raw cosine plus margin as features in a small model fitted on your own near-miss set, refit after any embedder swap, and keep the dense score separate from fused scores.

### Cited Findings
- Dense retriever scores are not probabilities, thresholds depend on the embedding model, and score distributions shift across queries even for one model. — (search summary) [Selecting which Dense Retriever to use](https://arxiv.org/pdf/2309.09403); [Telecom embeddings distributions](https://arxiv.org/pdf/2406.12336)
- Practitioner guidance: combine a minimum similarity score with a margin check against the runner-up; calibrate per model with normalisation or Platt/isotonic mapping; cosine 0.31 can be strong for one model and noise for another. — (search summary, practitioner) [Mixpeek calibration guide](https://mixpeek.com/guides/calibrating-similarity-scores)
- A Pinecone forum thread reports that a fixed cosine threshold stopped working once unbounded sparse (SPLADE) scores were blended in. — (search summary) [Pinecone community](https://community.pinecone.io/t/score-threshold-to-filter-out-irrelevant-results/966)
- A high retrieval score can still accompany a wrong answer when the evidence misses a required condition (the near-miss case). — (search summary) [Besthub article](https://www.besthub.dev/articles/why-a-high-similarity-score-still-means-rag-should-not-answer-382bbbb42b31)
- EG2 cosine scores are not calibrated across modalities. — [eesel (secondary)](https://www.eesel.ai/blog/embeddinggemma-2)
- Gate design (features, sufficiency, 60 near-miss items) is covered in the prior report. — [prior report](C:/Users/pc/Desktop/MemoryVault/memoryvault/reports/On-device RAG reliability roadmap.md)

### Inferences
- Model cards publish no similarity thresholds for EG v1 or v2, so any threshold must be fitted locally. Procedure: for each held-out question compute top-1 cosine, top1-top2 margin, BM25 normalised score, IDF-coverage of query terms; label answerable / near-miss / far-miss; fit logistic regression or a small tree; pick an operating point from a risk-coverage curve; re-fit on every embedder, dimension, prefix or quantization change (all of which shift cosines).
- Truncation and int8 vector quantization change the cosine distribution slightly; fit thresholds on the exact stored representation used at query time.
- Dense similarity alone cannot separate "related item exists" from "asked fact exists"; the field-level lines from question 4 and the lexical coverage feature are the more promising discriminators. This is reasoning, not a measured result.
- Per-language calibration is probably needed once Hindi/Arabic are added.

### Gaps
- No EmbeddingGemma-specific score-distribution data found, and no published calibration on personal-document search.
- All calibration sources here are search summaries or practitioner posts; none is peer-reviewed evidence for this use case.

---

## 8. Ranked recommendations (value over effort), expected gains, and how to measure

### Takeaway
Before launch: lock the evaluation suite, replace LIKE with real BM25 plus tuned fusion, add document-side context (title/type prefix and field lines), and run the EG2-vs-v1 A/B including the prefix variants; decide embedder (EG2 text-270M if flat) before launch because switching afterwards forces a re-embed of every user's data. Soon after launch: optional photo-content search via the 440M text+vision tower, Hinglish test set, reranker experiment. Gains below are targets, not sourced forecasts.

### Cited Findings
- Grounding for this ranking is in sections 1-7 above; specific sourced figures: EG2 text file 165 MB and 27 ms per 128 tokens on S26 Ultra ([HF](https://huggingface.co/litert-community/embeddinggemma-2-text-270m-litert-lm)); EG2 vs v1 MTEB deltas ([model card](https://ai.google.dev/gemma/docs/embeddinggemma/model_card_2.md.txt)); LiteRT-LM v0.18.0 embedding API ([releases](https://github.com/google-ai-edge/LiteRT-LM/releases)); image latency and 388 MB size ([HF](https://huggingface.co/litert-community/embeddinggemma-2-text-vision-440m-litert-lm)); chunk-size dependence ([arXiv 2505.21700](https://arxiv.org/html/2505.21700v2)); CC vs RRF ([arXiv 2210.11934](https://arxiv.org/abs/2210.11934)).

### Inferences (the ranking)
| Rank | Action | When | Effort (estimate) | Expected effect (target, unsourced) | How to measure |
|---|---|---|---|---|---|
| 1 | Freeze a held-out suite with paraphrase and near-miss items (prior report: about 60 near-miss, 30 far-miss, 180 answerable); log raw dense, BM25, margin scores | Before launch | 3-5 days | Enables every other decision | Wilson intervals; paired McNemar between builds |
| 2 | A/B EG2 text-270M (LiteRT-LM `EmbeddingEngine`) vs EG v1 (MediaPipe) on that suite, with 3 prefix variants (HF card strings, LiteRT-LM doc strings, none), at 768/512/256-d and int8 | Before launch | 3-5 days incl. bumping `litertlm` 0.16.0 to 0.18.0 and LLM regression test | Quality roughly flat (HF cards); licence and vision path improve; decide by recall@5 and near-miss rate | Recall@1/3/5, MRR, near-miss false-answer, ms per doc on a mid-range device, re-embed time for 10k docs |
| 3 | Real BM25 (in-memory inverted index or verified FTS5) with raw score output; tune convex-combination weight vs RRF | Before launch | 3-5 days | Better exact-value and rare-term ranking; supplies a usable lexical score to the gate | Recall@5 on exact-value subset (IDs, names, amounts); fusion A/B (RRF vs CC) |
| 4 | Document-side context: `title:` slot gets document type/filename/date; per-line key-value lines for receipts/tickets/contacts; one chunk per short doc; 128-256 token passages plus parent expansion for PDFs | Before launch | 4-7 days | Targets paraphrase and "related but not the asked fact" misses; size unknown | Per-document-type recall@5; near-miss rate; index size |
| 5 | Store vectors as one in-memory int8 matrix (768 or 512-d) with SQLite as source of truth; model id + prefix version + dimension on every row; background re-embed job | Before launch | 2-3 days | Keeps queries fast at 50k; prevents mixed-model indexes | Query latency at 1k, 10k, 50k docs on a mid-range phone; memory |
| 6 | Re-fit abstention features (top cosine, margin, BM25, term coverage) on the new embedder; per-language later | Before launch | 2-3 days | Gate stays valid after the swap | Risk-coverage curve; ship criteria from the prior report |
| 7 | Shortlist plus rescoring (256-d scan then 768-d rescore) only if scan time exceeds budget | After launch, if needed | 1-2 days | Latency only; about 1 point recall risk at 128-256 | Recall of cheap pass at 100-200 candidates vs exact |
| 8 | Photo-content search: EG2 text+vision 440M as an optional download; separate result lane; 70-token images; run only while charging | Soon after launch | 1-2 weeks | New capability for text-free photos | 200-300 real photo/query pairs; recall@10; ms per image; RAM next to LLM |
| 9 | Hinglish/Arabic/Spanish test sets (50-100 queries each); script-aware tokenisation for BM25 | Soon after launch (before enabling languages) | 1 week | Prevents silent failure in new languages | Per-language recall@5 and calibration |
| 10 | Tiny cross-encoder reranker over top 20-30, only if the suite shows a measured recall gap and the device budget allows | Later experiment | 1-2 weeks | Unproven for this domain | Gain on near-miss and rank-5 misses vs added ms |
| Skip | LLM query expansion/HyDE, SPLADE, ColBERT, binary/Hamming prefilter at this scale, Qwen3-Embedding-0.6B, jina v5 (non-commercial) | - | - | Evidence against or unmeasured | - |

Additional risks to record: LiteRT-LM 0.18.0 was released 11 days before this research and the embedding API is new; pin the version and test on target devices. The licence line should be settled by reading the LICENSE in the bundled repo, not the web pages. The 165 MB (text) or 388 MB (text+vision) assets affect APK/asset delivery.

### Gaps
- Expected-gain figures are targets: no source quantifies any of these changes on short personal documents.
- No sourced mid-range Android measurements for EG2 or for any reranker.
- Re-embed time estimates for 10k-50k items on mid-range phones are extrapolations, not measurements.

---

## Source reliability summary
- Primary or first-party (fetched): HF cards for google/embeddinggemma-2, jina v5 nano, litert-community embeddinggemma-2 text-270m and text-vision-440m; Google developer guide; Gemma model card 2; LiteRT-LM releases and embedding docs; MediaPipe Universal Embedder pages; arXiv 2509.20354, 2505.21700, 2210.11934 (abstract); Apple ml-mobileclip README; Android KMP SQLite doc.
- Secondary/aggregator: eesel, unite.ai, cellcog, MarkTechPost (403 on fetch), pasqualepillitteri.it, emergent.sh (which describes EG2 as text-and-image only and cites sub-100 ms CPU latency; discarded). Treat their numbers as unverified unless matched by first-party pages.
- Search-summary-only: chunking benchmark 2603.06976 and 2602.16974, OHR-Bench, hybrid-search WANDS numbers, calibration practitioner posts, SPLADE efficiency, query expansion papers, ML Kit image labeling offline status, Hinglish resources.
- Known contradictions: licence (Apache 2.0 on cards/blog vs "Gemma license" on the MediaPipe page); prefix strings (HF card vs LiteRT-LM docs); in the chunk-size paper the text and table values for TechQA disagree.
