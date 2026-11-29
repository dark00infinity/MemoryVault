# What would make MemoryVault genuinely novel: personal-memory research frontier, product map, and first-of-kind candidates (as of 2026-10-30)

Scope note for the report writer. This pass ran under heavy access limits. The web-search tool allowed 3 queries in total. Most product sites were proxy-blocked or not re-fetched (Samsung, Apple, Microsoft, Nothing, Plaud, Bee, Fieldy, Rabbit, Humane, F-Droid, reproducible-builds.org). The Google Patents query was held by a safety check awaiting user approval and was not run. The Private Compute Core doc URL returned 404. Fetched primary sources: arXiv abstracts (API), GitHub READMEs/API, Hugging Face model cards, the Pixel Screenshots help page and the Android AppFunctions doc. Every "absent from products" statement below is therefore **provisional**: it rests on the products verified here plus the earlier notes, not on a full sweep.

**Relation to the earlier notes.** Already covered in `research_notes/On-device RAG reliability roadmap/competitors_ux.md` and `Embedding and database launch upgrades/product_utility.md`, and not repeated here:
- Pixel Screenshots limits and its June 2026 cloud shift.
- The Ask Photos pause and the Siri personal-context slip.
- Recall security criticism.
- Rewind/Limitless acquired by Meta (Dec 2025).
- Samsung Personal Data Engine/Now Brief needing a Samsung account.
- Khoj.
- LongMemEval/LoCoMo used only as eval templates.
- The "no INTERNET permission" CI test.
- E2EE sync deferred.

New in this file:
- The memory-agent research frontier (Mem0, Zep/Graphiti, A-Mem, HippoRAG 2, LightRAG/MiniRAG, MemoryOS, MemOS, Second Me, T-Mem, EverMemOS) with numbers.
- 2025-2026 evidence that graph/consolidation memory does **not** reliably beat simple retrieval or full context: ConvoMem, the serving-cost study, the LAPSE "aspectual flattening" paper, RAG vs GraphRAG.
- Closest academic prior art for "smartphone memory graph" (EMG-RAG).
- EmbeddingGemma 2 (released 2026-10-28) with on-device latency and memory figures.
- AnythingLLM Mobile as a direct Android competitor.
- Android AppFunctions (on-device MCP) as the path to a "memory API".
- The privacy risk of source-linked personal knowledge graphs (GraphProfiler).
- A rigorous novelty table.

## 1. Research frontier for personal/episodic memory agents (2024-2026): what raises QA accuracy, and what can run on an Android phone

### Takeaway
Memory-agent systems (Mem0, Zep/Graphiti, MemOS, Mastra OM) report large LoCoMo/LongMemEval gains, but almost all numbers are self-reported, use GPT-4o-class cloud backbones, and are measured on *chat transcripts*, not saved documents.

Independent 2025-2026 studies show three problems:
- Simple full context beats Mem0 on small histories.
- Accuracy on open ~20-30B backbones falls to 21-54%.
- LLM consolidation ("fact extraction") silently loses temporal information.

For MemoryVault the defensible takeaways are:
- the cheap, deterministic pieces: time-aware query expansion, fact-augmented keys, source-linked entity/date indexes;
- not an LLM-built knowledge graph running on a 2B model.

### Cited Findings
**Benchmarks**
- LongMemEval (ICLR 2025): commercial chat assistants and long-context LLMs show about a 30% accuracy drop on memorising information across sustained interactions. The paper proposes three optimisations that improved recall and QA: session decomposition (value granularity), fact-augmented key expansion for indexing, and time-aware query expansion. — [arXiv 2410.10813](https://arxiv.org/abs/2410.10813)
- LoCoMo (2024, older source) is the de-facto conversational-memory benchmark used by Mem0, MemoryOS, MemOS and others. — [arXiv 2402.17753](https://arxiv.org/abs/2402.17753)

**Systems and their reported numbers**
- Mem0 (Apr 2025): reports a 26% relative LLM-as-Judge improvement over OpenAI's memory and about 2% more with its graph variant (Mem0g). It reports 91% lower p95 latency and more than 90% token saving versus full context. — [arXiv 2504.19413](https://arxiv.org/abs/2504.19413)
  - Per-category LoCoMo J scores (Mem0 ≈66.9, Mem0g ≈68.4, full-context ≈72.9) were seen only in a search snippet of the PDF. **Unverified**; the PDF was not opened. Note that full context scored *higher* than both Mem0 variants on accuracy in that table. — [arXiv PDF 2504.19413](https://arxiv.org/pdf/2504.19413)
  - Mem0's 2026 blog reports much higher self-reported LoCoMo/LongMemEval scores (seen in a search snippet; vendor claim, not reproduced). — [Mem0 blog, State of AI Agent Memory 2026](https://mem0.ai/blog/state-of-ai-agent-memory-2026)
- Zep/Graphiti (Jan 2025) is a temporal knowledge graph. It reports DMR 94.8% vs MemGPT 93.4%. On LongMemEval it reports accuracy improvements "up to 18.5%" and 90% lower response latency versus baselines. — [arXiv 2501.13956](https://arxiv.org/abs/2501.13956)
  - The Graphiti README: Graphiti uses bi-temporal tracking with automatic fact invalidation. It defaults to OpenAI for LLM and embeddings, needs Neo4j/FalkorDB/Neptune (Kuzu deprecated), and warns that non-structured-output services cause "incorrect output schemas and ingestion failures. This is particularly problematic when using smaller models." — [GitHub getzep/graphiti](https://github.com/getzep/graphiti)
- MemOS (2025): its README self-reports LoCoMo 88.83 and LongMemEval 89.20. A "local plugin" (Apr 2026) uses hybrid FTS5 + vector retrieval and is advertised as "100% local, zero cloud dependency" for desktop agents. — [GitHub MemTensor/MemOS](https://github.com/MemTensor/MemOS); [arXiv 2507.03724](https://arxiv.org/abs/2507.03724)
- MemoryOS (BAI-LAB, 2025): three-tier memory (short/mid/long-term personal). Reports +49.11% F1 and +46.18% BLEU-1 over baselines on LoCoMo with GPT-4o-mini. — [arXiv 2506.06326](https://arxiv.org/abs/2506.06326)
- A-MEM (2025) is a Zettelkasten-style note memory: notes with LLM-generated keywords, tags and context, links between notes, and "memory evolution" that rewrites old notes. Its reference code uses all-MiniLM-L6-v2 plus gpt-4o-mini or Ollama. — [arXiv 2502.12110](https://arxiv.org/abs/2502.12110); [GitHub agiresearch/A-mem](https://github.com/agiresearch/A-mem)
- HippoRAG 2 (2025) uses Personalized PageRank over an OpenIE graph plus passage nodes. It reports 7% better associative-memory performance than the best embedding model while not losing factual QA, and its README says offline indexing uses fewer resources than GraphRAG, RAPTOR and LightRAG. Examples use gpt-4o-mini or a vLLM server. — [arXiv 2502.14802](https://arxiv.org/abs/2502.14802); [GitHub OSU-NLP-Group/HippoRAG](https://github.com/OSU-NLP-Group/HippoRAG)
- LightRAG (2024): dual-level (entity + theme) graph retrieval with incremental updates. — [arXiv 2410.05779](https://arxiv.org/abs/2410.05779)
- MiniRAG (2025), aimed at small models: a heterogeneous chunk+entity graph and topology-based retrieval that needs little language ability. It claims performance comparable to LLM-based methods with SLMs, using 25% of the storage, and ships an "on-device scenarios" benchmark. — [arXiv 2501.06713](https://arxiv.org/abs/2501.06713)
- GraphRAG (Microsoft, 2024) targets query-focused *summarisation* over a whole corpus ("global" questions), not single-fact lookup. — [arXiv 2404.16130](https://arxiv.org/abs/2404.16130)
- MemGPT/Letta (2023; older) is OS-style virtual context management with memory tiers. — [arXiv 2310.08560](https://arxiv.org/abs/2310.08560); [GitHub letta-ai/letta](https://github.com/letta-ai/letta)
- Second Me (2025) is "AI-native memory" by LLM *parameterisation* (fine-tuning a personal model) that pre-fills information for other apps and agents. — [arXiv 2503.08102](https://arxiv.org/abs/2503.08102)
- T-Mem (Jun 2026) writes "triggers" at write time (episodic future thinking) so that associative queries with no shared wording still reach the memory. It claims to be the first to cover both descriptive and associative recall. A LoCoMo ≈80.3 figure was seen only in a search snippet (**unverified**). — [arXiv 2606.15405](https://arxiv.org/abs/2606.15405)
- EverMemOS (Jan 2026) is a self-organising memory OS for long-horizon reasoning (abstract only seen in search). — [arXiv 2601.02163](https://arxiv.org/abs/2601.02163)
- Mastra Observational Memory reports 84.23% on LongMemEval with gpt-4o and 94.87% with gpt-5-mini (search snippet; vendor claim). — [Mastra research](https://mastra.ai/research/observational-memory)

**Independent evidence against complex memory**
- ConvoMem (Nov 2025): 75,336 QA pairs. Simple full-context approaches score 70-82% even on multi-message evidence cases, while Mem0 scores 30-45% on histories under 150 conversations. Long context "excels for the first 30 conversations". — [arXiv 2511.10523](https://arxiv.org/abs/2511.10523)
- "Total Recall at What Cost?" (Aug 2026) compares Mem0, Hindsight and Mastra OM with rolling-window and full-transcript baselines on 665 LoCoMo questions with two backbones. Accuracy spans 21-54%, "no system wins on both axes", and the backbone drives cost as much as the memory system. The backbones were reported in a search snippet as open ~20-30B models (Gemma 4 26B, gpt-oss-20b); **unverified** until the PDF is read. — [arXiv 2608.11879](https://arxiv.org/abs/2608.11879)
- LAPSE / "Memory Consolidation Flattens the Temporal Shape of User Facts" (Sep 2026): memory writers turn "I am driving a Peugeot" into "The user drives a Peugeot". Writers flattened the progressive form but kept the simple-present match in 244 of 381 pairs, never the reverse. This held in all 11 configurations and in installed mem0, Graphiti and Letta pipelines. The flattening shifted readers' estimates of whether a fact still holds. — [arXiv 2609.36457](https://arxiv.org/abs/2609.36457)
- RAG vs GraphRAG (Feb 2025, systematic evaluation): each paradigm has distinct strengths by task. The best results came from selection or integration strategies, not GraphRAG alone. — [arXiv 2502.11371](https://arxiv.org/abs/2502.11371)
- HippoRAG 2's own abstract notes that prior structure-augmented RAG "drops considerably below standard RAG" on basic factual memory tasks. — [arXiv 2502.14802](https://arxiv.org/abs/2502.14802)

**Closest academic prior art for MemoryVault's idea**
- EMG-RAG (Sep 2024, older): "smartphone memories" put in an Editable Memory Graph, with RL-optimised selection. It reports about 10% over the best existing approach on a real-world dataset, and was "transferred into a real smartphone AI assistant" (vendor not named in the abstract). — [arXiv 2409.19401](https://arxiv.org/abs/2409.19401)
- Personalized graph-empowered LLM for *proactive* information access (Feb 2026): a personal knowledge graph over lifelogs to detect when a user has forgotten an event. — [arXiv 2602.21862](https://arxiv.org/abs/2602.21862)
- OpenLifelogQA (Aug 2025): 14,187 QA pairs over 18 months of wearable lifelog data. Baseline LLaVA-NeXT-Interleave 7B: BERTScore 89.7%, ROUGE-L 25.87%. — [arXiv 2508.03583](https://arxiv.org/abs/2508.03583)

**Retrieval models that change what fits on the phone**
- EmbeddingGemma 2 (Hugging Face card dated 2026-10-28): 740M total, built from a 270M text backbone (130M transformer + 140M embedder), a 170M vision encoder and a 300M audio encoder.
  - Single 768-d space shared by text, image, video and audio; MRL 128/256/512/768; 8,192-token context; 100+ languages; Apache 2.0.
  - MTEB multilingual v2 61.36 (vs EmbeddingGemma 1 61.15); MMEB v2 VisDoc NDCG@5 67.84.
  - [HF google/embeddinggemma-2](https://huggingface.co/google/embeddinggemma-2)
- EmbeddingGemma 2 LiteRT-LM packages: text-only 270M int4 QAT is 165 MB; text+vision 440M is 388 MB; full 740M is 485 MB.
  - Text latency at the 128-token signature: S26 Ultra GPU 25.9 ms (333 MB), S26 Ultra CPU 27.1 ms (334 MB), generic Arm CPU 105 ms (310 MB).
  - Text+vision on S26 Ultra GPU: 119 ms (427 MB).
  - Also runs under MediaPipe.
  - [HF litert-community/embeddinggemma-2-740m-litert-lm](https://huggingface.co/litert-community/embeddinggemma-2-740m-litert-lm)
- Google AI Edge Gallery (Android 12+, iOS 17+) now demos EmbeddingGemma 2 "Instant Media Search", fully on device. It also ships FunctionGemma-270M "Mobile Actions". — [GitHub google-ai-edge/gallery](https://github.com/google-ai-edge/gallery)
- LEANN (2025): a vector index that recomputes embeddings on the fly. It cuts index size by up to 50x (to about 5% of the raw data) for personal-device RAG. — [arXiv 2506.08276](https://arxiv.org/abs/2506.08276)

### Inferences
- **What has been shown to raise QA accuracy** on personal-memory benchmarks, ranked by how directly it transfers to MemoryVault's documents:
  1. Time-aware query expansion and fact-augmented keys (LongMemEval's own ablations). MemoryVault already has date-based ranking and LLM expansion. The missing piece is *fact-augmented keys*: index short extracted facts ("Policy X expires 2027-03-01") as extra retrieval keys that point to the chunk, not as replacement text.
  2. Bi-temporal validity (Zep: valid-from/valid-to plus superseded-by). This is the main lever for "knowledge update" questions ("what's my *current* address?").
  3. Associative/write-time triggers (T-Mem), which partly overlap with MemoryVault's LLM query expansion.
- **What has *not* been shown to help MemoryVault's case**:
  - LLM-built knowledge graphs on small models. Graphiti warns of ingestion failures; MiniRAG exists precisely because SLMs break GraphRAG.
  - LLM consolidation that rewrites user text. LAPSE shows it loses tense and validity. MemoryVault's design of answering from original spans is *better* than Mem0-style notes on this axis.
- **On-device feasibility on a 6-8 GB phone:**
  - Feasible:
    - a SQLite entity/date/fact table filled by deterministic extractors (ICU dates, regex amounts, ML Kit Entity Extraction) plus at most one Gemma 4 E2B pass per item at ingest;
    - Personalized PageRank over a small entity-chunk graph (HippoRAG-style; PPR on tens of thousands of nodes is milliseconds in Kotlin);
    - MiniRAG-style chunk-entity topology.
  - Not feasible or not sensible:
    - Graphiti/Neo4j;
    - GraphRAG community summarisation (many LLM calls per chunk);
    - Second-Me parameter fine-tuning on the phone. The earlier notes already rejected LoRA for refusal.
- MemoryVault's corpus is small per user (hundreds to a few thousand items), which is the regime where ConvoMem found simple approaches strongest. Expect graph structure to help mainly on multi-hop or entity questions ("who is Aman?" assembled from several items) and knowledge-update questions, not on single-fact lookup, which is already about 98-99% retrieval top-5.

### Gaps
- No published LoCoMo or LongMemEval result was found for any memory system running *fully on a phone* with a ≤4B model. The serving-cost paper is the closest (open 20-30B models, server-side).
- Mem0, T-Mem and Mastra per-category numbers come from search snippets; the PDFs were not opened.
- No benchmark of personal *document* memory (bills, IDs, screenshots) exists among those found. OpenLifelogQA is wearable images; LongMemEval, LoCoMo and ConvoMem are chat.
- MemoryOS and Second Me READMEs could not be fetched (raw.githubusercontent proxy error).

## 2. Existing products: on-device vs cloud, platform, limitation

### Takeaway
No verified product combines all of the following:
- (a) any Android phone,
- (b) fully offline Q&A over photos, screenshots, PDFs and notes,
- (c) answers verified against sources,
- (d) no account.

The nearest Android competitors are Pixel Screenshots (Pixel-only, now "device or cloud") and AnythingLLM Mobile (open-source, on-device RAG, but chat-first and hybrid-cloud by design). Several hardware "memory" products were acquired, shut down or are cloud-first. Big-vendor personal-context assistants are cloud-hybrid and platform-locked.

### Cited Findings
| Product | Platform | On-device vs cloud | Main limitation | Source |
|---|---|---|---|---|
| Pixel Screenshots | Pixel 9, 10, 11 families only | Help page now says data is protected "in a secure, isolated environment on your device or in the cloud" | English, German, Japanese only; 10 countries (incl. India) | [Pixel Help, fetched 2026-10-30](https://support.google.com/pixelphone/answer/15312581?hl=en) |
| Pixel Screenshots (cloud shift) | as above | Setting renamed from "on-device AI" to "AI" in v1.26 (June 2026), tied to Private AI Compute | Silent privacy change | earlier note, [9to5Google](https://9to5google.com/2026/06/17/pixel-screenshots-cloud-ai/) |
| Pixel Screenshots (dates) | as above | — | Already suggests reminders/calendar events from detected dates (user approves) | earlier note, [9to5Google 2024](https://9to5google.com/2024/11/04/pixel-screenshots-update/) |
| Samsung Personal Data Engine / Now Brief | Galaxy S25+, One UI 8+ | On-device, Knox Vault | Samsung account; country/language gated | earlier note, [Samsung HR](https://www.samsung.com/hr/news/local/vasa-privatnost-osigurana-tehnologija-koja-pokrece-sigurna-i-personalizirana-galaxy-ai-iskustva) |
| Rewind / Limitless | Mac, pendant | Cloud-dependent | Acquired by Meta 2025-12-05; capture disabled 2025-12-19 | earlier note, [9to5Mac](https://9to5mac.com/2025/12/05/rewind-limitless-meta-acquisition/) |
| AnythingLLM Mobile | Android (open source, GPL-3.0; 174 stars, pushed 2026-10-05) | On-device RAG (embedding, vector DB, reranking on device), llama.rn GGUF inference; also connects to desktop, server or cloud providers ("hybrid approach") | Chat- and agent-first; memory is "a basic manually managed memory system"; no answer verification documented | [GitHub Mintplex-Labs/anythingllm-mobile](https://github.com/Mintplex-Labs/anythingllm-mobile) |
| Screenpipe | macOS, Windows, Linux only (no Android) | Local capture by default; cloud AI, sync and team storage optional; optional E2EE sync; per-pipe YAML data permissions for AI agents | Desktop; source-available, personal non-commercial use permitted | [GitHub mediar-ai/screenpipe](https://github.com/mediar-ai/screenpipe) |
| Khoj | Self-host or cloud; browser, Obsidian, Emacs, desktop, phone, WhatsApp | Local or online LLMs | Phone access is a client, not on-device inference | [GitHub khoj-ai/khoj](https://github.com/khoj-ai/khoj) |
| Reor | Desktop | Local (Ollama, Transformers.js, LanceDB) | Last push 2025-05-13 (appears inactive) | [GitHub reorproject/reor](https://github.com/reorproject/reor) |
| Google AI Edge Gallery | Android 12+, iOS | 100% on-device demos, incl. EmbeddingGemma 2 media search | A demo app, not a personal-memory product | [GitHub google-ai-edge/gallery](https://github.com/google-ai-edge/gallery) |

- Android AppFunctions is an experimental Android platform API plus Jetpack library. Apps "behave like on device MCP servers", contributing functions to an OS registry used by agents and proactive features. "As of May 2026, AppFunctions integration with Gemini is in a private preview with trusted testers." — [Android Developers: AppFunctions](https://developer.android.com/ai/appfunctions)

### Inferences
- The products cluster in three groups:
  - OS-vendor features: Pixel Screenshots, Samsung PDE, Apple. These are device-locked and increasingly hybrid-cloud.
  - Desktop capture tools: Screenpipe, Recall, Rewind.
  - Open-source chat-with-documents apps: AnythingLLM Mobile, Khoj.
- MemoryVault's niche of "saved items, cross-app, any Android, offline, verified answers" is between these groups. The positioning is credible, but it is a *combination*, not a single new capability.
- Pixel Screenshots already does date-detected reminder suggestions, so "proactive reminders" alone **cannot** be claimed as first of its kind.

### Gaps (not verified in this pass; do not use for absence claims without checking)
- Gemini "personal context" / Personal Intelligence and Magic Cue: the help URL tried returned 404.
- Apple Intelligence personal context and Visual Intelligence in iOS 27.
- Microsoft Recall 2026 status (beyond the earlier note).
- Nothing Essential Space: what runs on device vs cloud, and which models.
- Plaud, Fieldy, Bee (Amazon acquisition status), Rabbit, Humane (HP acquisition and shutdown).
- None of these pages were reachable or fetched; they need a follow-up pass before the report states anything about them beyond the earlier notes.

## 3. Candidate first-of-kind capabilities for MemoryVault (Android, late 2026)

### Takeaway
Rigorously, "first of its kind" is defensible only as "first **Android** app to ship X **fully offline and without an account**". Every candidate has close prior art in papers, desktop tools or OS features. Absence claims are provisional (see scope note); the patent search was not run.

The four most defensible candidates:
1. Proof-carrying answers with span- and pixel-level evidence and abstention.
2. A source-linked, bi-temporal fact/event ledger with "still valid?" reasoning.
3. A consent-gated local memory API via AppFunctions.
4. Offline Hindi/Devanagari memory.

Proactive reminders and a family E2EE vault are weaker: the first is already shipped by Pixel Screenshots, and the second is too risky for one developer.

### Cited Findings and per-candidate analysis

**C1. Proof-carrying answers: every claim in the answer linked to an exact span, with the OCR bounding box highlighted on the original image, and a refusal when proof is missing**
- Prior art:
  - Pixel Screenshots shows the source screenshot under an answer (earlier note, [9to5Google](https://9to5google.com/2024/11/04/pixel-screenshots-update/)). This is item-level, not span-level.
  - GraphProfiler shows that source-linked graphs can cite evidence for over 98% of predictions. — [arXiv 2609.12448](https://arxiv.org/abs/2609.12448)
  - The AnythingLLM Mobile README documents no answer verification. — [GitHub](https://github.com/Mintplex-Labs/anythingllm-mobile)
- Evidence of absence: none of the verified products documents claim-level verification on device. This is **provisional**.
- Technical path:
  1. Extend AnswerVerifier from digit values to entities, dates and names: every content token span in the answer must align to a source span (char offsets within the chunk).
  2. Keep ML Kit line/element bounding boxes at ingest and store them in a `span_boxes` table.
  3. The answer card highlights the box on the image.
  4. Refuse when the *asked attribute* has no aligned span. This targets the near-miss group directly.
- Main risk: over-refusal (false abstentions) and paraphrase misalignment.
- Measure:
  - near-miss group (currently 24-37/41) and locked set (212-214/232) for regressions;
  - attribution precision: % of answers whose highlighted span a human accepts, on a 50-question sample.

**C2. Bi-temporal, source-linked fact/event ledger with validity reasoning ("is my car insurance still valid?", "current address")**
- Prior art:
  - Zep/Graphiti bi-temporal edges (cloud LLM; warns small models fail). — [arXiv 2501.13956](https://arxiv.org/abs/2501.13956); [GitHub](https://github.com/getzep/graphiti)
  - EMG-RAG smartphone memory graph. — [arXiv 2409.19401](https://arxiv.org/abs/2409.19401)
  - LAPSE shows mem0, Graphiti and Letta lose the temporal aspect. — [arXiv 2609.36457](https://arxiv.org/abs/2609.36457)
- Novelty angle: keep the *original span* as the fact's payload and store explicit `valid_from`, `valid_to`, `observed_at` and `superseded_by` fields. This avoids aspectual flattening by construction.
- Technical path: extend the existing `chunk_dates` table into `facts(entity, attribute, value_span, valid_from, valid_to, doc_date, superseded_by)`.
  - Fill it deterministically first (ICU dates with role keywords such as "expiry", "due" and "valid till"; regex amounts).
  - Add an optional single Gemma 4 E2B JSON pass per item at ingest (about 2-4 s per item on an S24 GPU, an estimate from the stated 1.8 s generation).
  - Add a MiniRAG/HippoRAG-style entity-chunk graph with PPR as one more RRF ranking.
- Main risk: extraction errors on high-stakes dates. Mitigate with a confirm UI (as the earlier notes recommended) and by never answering from the ledger without the span.
- Measure: add knowledge-update and validity questions (LongMemEval-style templates) to the held-out set; target ≥ +5 points on that subset with no drop on the locked set.

**C3. Local, consent-gated "memory API" for other apps and agents (AppFunctions on-device MCP)**
- Prior art:
  - The AppFunctions platform itself (experimental; Gemini integration private preview May 2026). — [Android Developers](https://developer.android.com/ai/appfunctions)
  - Screenpipe's per-pipe permissioned local API (desktop). — [GitHub](https://github.com/mediar-ai/screenpipe)
  - MemOS local plugin (desktop agents). — [GitHub](https://github.com/MemTensor/MemOS)
  - Second Me's "pre-fill for other apps" vision. — [arXiv 2503.08102](https://arxiv.org/abs/2503.08102)
- Novelty angle: a third-party Android personal-document memory exposed as AppFunctions that return *answers with spans*, with each call shown to and approved by the user. No such provider was found in this pass (provisional).
- Technical path: implement 2-3 functions with the AppFunctions Jetpack library: `findItem(query)`, `getFact(entity, attribute)` and `listUpcoming(days)`. Each returns {answer, spans, item ids} after a biometric or consent prompt.
- Main risks:
  - The API is experimental and may change.
  - Indirect prompt-injection and exfiltration by calling agents (the code review already flags injection from auto-imported folders).
  - Play policy review.
- Measure: functional tests with the AppFunctions dev tools. Record the share of calls refused or approved; use no accuracy metric beyond reusing the existing question sets through the API path.

**C4. Offline Indian-language memory (Hindi first: Devanagari OCR plus multilingual embeddings plus Gemma 4 answers)**
- Prior art and gap:
  - Pixel Screenshots supports only English, German and Japanese, although India is a supported country. — [Pixel Help](https://support.google.com/pixelphone/answer/15312581?hl=en)
  - EmbeddingGemma 2 covers 100+ languages. — [HF](https://huggingface.co/google/embeddinggemma-2)
- Technical path:
  1. Add the ML Kit Devanagari text recognizer next to the Latin one. This rests on training knowledge that ML Kit v2 ships a Devanagari model; **unverified in this pass**.
  2. Swap in the EmbeddingGemma 2 text 270M (165 MB int4) model.
  3. Build a 50-question Hindi and Hinglish set from real bills and IDs.
- Main risks:
  - Scripts other than Devanagari (Tamil, Telugu, Bengali) would need other OCR.
  - Gemma 4 E2B Hindi answer quality on device is unmeasured.
  - The answer verifier must handle Devanagari digits.

**C5 (weaker). Proactive due-date and expiry reminders extracted on device.** Pixel Screenshots already suggests reminders from detected dates (earlier note), so only "cross-app, any Android, offline, with span proof" is new. Build it as a by-product of C2.

**C6 (weaker). Family/shared E2EE vault.** The earlier note (database_security_durability.md) already judged E2EE sync a multi-month, high-risk project. No new evidence changes that.

**Privacy differentiators.**
- Source-linked personal graphs raise the stakes of a device compromise: GraphProfiler reaches 86.7% attack success inferring sensitive attributes on SynthPAI. — [arXiv 2609.12448](https://arxiv.org/abs/2609.12448) This argues for keeping the C2 ledger inside SQLCipher and exposing it via C3 only per call.
- "Verifiable no network": INTERNET is an app-wide permission (general Android knowledge), so a "no-network process" is not enforceable by permission alone. The verifiable design is two packages:
  - a vault app with **no INTERNET permission**;
  - a separate downloader companion, or SAF import of model files, that hands models over through a content URI.
- The earlier note proposed a CI manifest check; the two-package split is new. Reproducible builds and F-Droid verification were not researched (sites unreachable).

### Inferences
- **Single most promising change: C1, proof-carrying answers.** It extends the existing AnswerVerifier and ML Kit output rather than adding a new model. It attacks the weakest group (near-miss, 24-37/41) by refusing when the asked attribute has no aligned span. It is visible to users (a highlighted box on their own photo), and no verified competitor documents it.
  - Effort: about 2-3 weeks for one developer.
  - Latency: no added model calls (alignment is string and offset work, well under 50 ms); box storage costs a few KB per page.
  - Feasible identically on 6-8 GB mid-range phones and the S24.
- C2 is the most *research-novel*. It is the on-device, span-preserving answer to LAPSE's critique of Mem0, Graphiti and Letta, but it carries extraction risk and needs new question types to show value.
- C3 has the best timing: AppFunctions is new, and a third-party memory provider is plausible early.
- C4 is the best market differentiator for India.

### Gaps
- The Google Patents prior-art search was **not run** (held by a safety check pending user approval). Patents for C1-C4 are unknown and must be searched before any "first" claim.
- Product absence is verified only for Pixel Screenshots, AnythingLLM Mobile, Screenpipe, Khoj, Reor and Gallery, plus the earlier notes. Samsung, Apple, Gemini, Nothing, Recall and the wearables are unverified this pass.
- The Android Private Compute Core / Private Compute Services documentation URL returned 404; its current status and whether third-party apps can use it are unknown.
- ML Kit Devanagari support, Gemma 4 E2B Hindi quality, and EmbeddingGemma 2 latency on an S24 (the card lists the S26 Ultra) were not verified.
