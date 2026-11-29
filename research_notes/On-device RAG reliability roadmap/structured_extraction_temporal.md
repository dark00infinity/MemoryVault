# Index-time structured extraction, temporal semantics and query understanding for an offline personal-memory search app

Research date: 2026-10-12. Scope: fully offline Android app; no regexes or word lists in the proposed design. Items marked [UNVERIFIED] could not be confirmed from a primary source in this session. Number of searches was limited (about 17 tool calls), so several quantitative gaps remain and are listed per section.

Failing cases being addressed: (a) "bills due this week" matches SAVED date, not DUE date; (b) "return flight number" returns the booking reference; (c) "who owns Project Atlas" extracts the wrong role.

---

## 1. Index-time extraction with a small on-device LLM (schema-driven JSON, grammar-constrained)

### Takeaway
Grammar-constrained JSON from llama.cpp guarantees syntactically valid output but not correct values, and small (1-4B) models degrade on complex or nested schemas, so keep the schema flat, short and field-by-field-verifiable. Extraction-tuned small models exist (NuExtract 2.0 2B, MIT, ~1 GB at Q4), but I found no independent, phone-based accuracy benchmark for 1-4B models on personal-document extraction; accuracy must be measured on the app's own corpus.

### Cited Findings
- NuExtract 2.0 is an open-weight document-to-JSON family spanning ~2B to 8B parameters, plus a larger API-only PRO model; the 2B is built on Qwen2-VL-2B-Instruct under MIT (commercially usable). — [NuMind blog](https://numind.ai/blog/outclassing-frontier-llms----nuextract-2-0-takes-the-lead-in-information-extraction) (via search summary)
- NuMind's headline claims (PRO beats GPT-4.1 by 9 F-score points; 8B open model ~73 F-score) are vendor-reported on an internal ~600-document benchmark scored by tree alignment over leaf values; the benchmark was announced as to-be-open-sourced. Treat as vendor claims. — [NuMind GitHub](https://github.com/numindai/nuextract); [NuMind blog](https://numind.ai/blog/outclassing-frontier-llms----nuextract-2-0-takes-the-lead-in-information-extraction)
- Independent leaderboard VAREX (1,777 US government forms, each with its own JSON schema, exact-match metric) lists NuExtract 2.0 2B with extraction-specific fine-tuning at 90.8% EM; this is a fine-tuned result, not zero-shot. — [VAREX on benchmarklist](https://benchmarklist.com/benchmarks/varex_bench/)
- NuExtract-2.0-2B GGUF is available in llama.cpp-compatible quantizations: Q4_K_M 986 MB, Q5_K_M 1.13 GB, Q8_0 1.65 GB, Q2_K 676 MB, BF16 3.09 GB. Template types: verbatim-string (copy from input), string (may paraphrase), integer, number, date-time (ISO), arrays, enum, multi-label; missing fields return null/[]. The card says use temperature at or near 0, and with llama.cpp the template must be applied manually in the prompt. — [HF: numind/NuExtract-2.0-2B-GGUF](https://huggingface.co/numind/NuExtract-2.0-2B-GGUF) (the card also notes a newer "NuExtract3" exists; not investigated)
- The "verbatim-string vs string" distinction is directly useful here: copy-only fields (identifier values, names) prevent hallucinated values; paraphrase fields (title, doc type) allow normalisation. — [HF: NuExtract-2.0-2B-GGUF](https://huggingface.co/numind/NuExtract-2.0-2B-GGUF)
- llama.cpp can convert a JSON Schema subset to a GBNF grammar (`json_schema` request field, `response_format` on /chat/completions, `--json/-j` on CLI). The schema constrains output only and is NOT added to the prompt, so the prompt must describe the structure. — [llama.cpp grammars README](https://github.com/ggml-org/llama.cpp/blob/master/grammars/README.md)
- llama.cpp JSON-schema limitations: unsupported features are silently skipped; known gaps include mixing `properties` with `anyOf/oneOf`, broken `prefixItems` and nested `$ref`, no `patternProperties`; `additionalProperties` defaults to false; grammar sampling has known performance issues, and bounded repetition `x{0,N}` is much faster than chained `x?`. — [llama.cpp grammars README](https://github.com/ggml-org/llama.cpp/blob/master/grammars/README.md)
- JSONSchemaBench (9,558 real-world schemas, 10 datasets) evaluates six constrained-decoding frameworks including llama.cpp on efficiency, coverage and output quality; the benchmark is from the Guidance maintainers (potential bias), and a rival README claims llama.cpp's grammar engine is significantly slower because it lacks a lexer and uses a backtracking parser (a competitor's claim, not independent). — [JSONSchemaBench arXiv 2501.10868](https://arxiv.org/pdf/2501.10868); [llguidance README](https://github.com/guidance-ai/llguidance)
- A fine-tuned-Qwen3-1.7B model card (author self-reported, not peer reviewed) states the BASE 1.7B model's unconstrained schema compliance is 72.5% overall on its held-out set (87% on flat schemas, 58% on nested/$ref) and 49% on the JSONSchemaBench test split (n=360). — [HF: ujwal00/qwen3-1.7b-json](https://huggingface.co/ujwal00/qwen3-1.7b-json)
- Format constraints can hurt reasoning-heavy tasks (stricter formats degrade reasoning; classification can be equal or better), and key order inside the JSON affects quality; two-step "answer in natural language, then convert" is suggested for reasoning-heavy tasks. — [Let Me Speak Freely?, arXiv 2408.02442](https://arxiv.org/html/2408.02442v1)
- Gemma 3 270M is marketed by Google as a base for fine-tuning to tasks such as text classification and data extraction; a quoted figure is that an INT4 build used 0.75% of a Pixel 9 Pro battery for 25 conversations (Google internal test, via eWeek). Google's own fine-tuning case study used the 4B model, not 270M. — [Google Developers Blog](https://developers.googleblog.com/introducing-gemma-3-270m/); [eWeek](https://www.eweek.com/news/google-gemma-3-270m/)
- A 2026 LREC study on privacy-preserving extraction from Dutch debt-collection letters compared CRF, fine-tuned spaCy and LLMs from 1.1B to 14B: lightweight models did structured fields efficiently but failed on many unstructured fields; LLM performance scaled with size; it concluded a hybrid (lightweight for structured, LLM for unstructured) was adequate. — [LREC 2026 paper](https://aclanthology.org/2026.lrec-1.796/) (abstract-level via search)
- A 2025 thesis on insurance/administrative documents found fine-tuned small models can match or beat larger LLMs on narrow extraction tasks. — [Bologna thesis](https://amslaurea.unibo.it/id/eprint/35299/) (abstract-level via search)
- Pixel Screenshots (Google's shipped product) runs a multimodal Gemini Nano on-device to read each screenshot, produce a title and summary, suggest actions for dates (reminder/calendar), and index for natural-language search; one blog says each image takes ~15-20 s and the app processes ~15 per day (single-blog claim). — [Google Store](https://store.google.com/intl/en_uk/ideas/articles/pixel-screenshots/); [AlternativeTo](https://alternativeto.net/news/2024/8/google-launches-pixel-screenshots-an-ai-powered-on-device-search-for-user-captured-images)

### Throughput and battery (phone)
- Google LiteRT-LM model cards (Gemma 3n E2B, int4, Samsung S24 Ultra): prefill 110.5 tok/s CPU and 816.4 tok/s GPU; decode 16.1 tok/s CPU and 15.6 tok/s GPU. Gemma 3n E4B: prefill 73.5 CPU / 548 GPU; decode 9.2 / 9.4. Preview-stage numbers; the card warns real speed varies with phone state. — [HF: gemma-3n-E4B-it-litert-lm](https://huggingface.co/google/gemma-3n-E4B-it-litert-lm); [HF: MiCkSoftware mirror of E2B card](https://huggingface.co/MiCkSoftware/gemma-3n-E2B-it-litert-lm)
- Third-party (unofficial HF bucket) Gemma 4 E2B on Galaxy S26 Ultra: 557 tok/s prefill and 46.9 tok/s decode on CPU, 3,808 / 52.1 on GPU (1024 prefill, 256 decode). Not directly comparable to Gemma 3n numbers. — [HF bucket cKernel/gemma-4](https://huggingface.co/buckets/cKernel/gemma-4) [low-confidence source]
- llama.cpp on an older chip: Qwen2.5-1.5B-Instruct INT4, Snapdragon 865, 4 threads: 16.8 tok/s decode, 2.4 GB file, 4.5 GB RAM (dataset entry, methodology unverified). — [HF dataset dispatchAI/on-device-latency](https://huggingface.co/datasets/dispatchAI/on-device-latency)
- Google LiteRT Qwen2.5-1.5B card (S25 Ultra, dynamic int8, 1280 ctx): prefill 297.6 tok/s CPU, 1,667.8 tok/s GPU (via search summary). — [HF: litert-community Qwen2.5-1.5B](https://huggingface.co/litert-community)  [exact URL not opened; unverified]
- Decode is memory-bandwidth bound, so GPU does not help decode much while prefill gains a lot (MNN report on Snapdragon 7s Gen 3, Reddit). — search summary only [low-confidence].
- I found NO measured joules-per-token for llama.cpp on Snapdragon.

### Scheduling (WorkManager)
- WorkManager constraints: `setRequiresCharging(true)`, `setRequiresDeviceIdle(true)`, `setRequiresBatteryNotLow(true)`, `setRequiresStorageNotLow(true)`, `setRequiredNetworkType(...)`; all must hold, and WorkManager stops the worker if a constraint becomes unmet mid-run and retries later. No hard runtime limit is stated for regular workers; periodic minimum interval 15 min. Expedited work is quota-limited and meant for short tasks; long-running workers need a foreground service (`setForeground`) and may fail on Android 12+ if launch is restricted. — [Android Developers: define work](https://developer.android.com/develop/background-work/background-tasks/persistent/getting-started/define-work)

### Inferences
- Rough cost model (inference from the figures above, not measured): a ~600-token chunk prompt plus ~120 tokens of JSON at S24-class CPU speeds (prefill ~100 tok/s, decode ~16 tok/s) is about 6 s + 7.5 s, i.e. roughly 10-15 s per document on CPU for a 2B model; GPU prefill cuts the prompt part to about 1 s. A library of 1,000 items would take 3-4 hours of charging-time work on CPU. This matches the order of magnitude of Pixel Screenshots (~15-20 s/image). So: do the LLM pass lazily, per item, once, and store results.
- Schedule: new item gets an immediate cheap pass (ML Kit + embedding, sub-second) so it is searchable at once; the LLM enrichment runs in a WorkManager job constrained to charging + battery-not-low (+ device idle for backfill), as a chain of small per-item units that checkpoint after each item so interruption loses at most one item.
- Keep the schema flat with 8-12 fields and put the high-value fields first (type, title, date list with roles) given the key-order finding; use a verbatim type for values so the output can be verified against the source text (substring check is a code check, not a regex/word list).
- Because the validator can check "value occurs in source text" and "date parses", unverified model output can be dropped without a second model pass.
- 1-4B zero-shot accuracy on date-role labelling is the biggest unknown. Mitigate with few-shot examples in the prompt and a small gold set from the user's own documents.

### Gaps
- No independent benchmark of 1-4B models (Qwen3, Gemma 3/3n/4, Phi) on personal-document field extraction; NuExtract numbers are vendor-reported.
- No energy measurements (mAh per document) found; must be measured on target devices.
- Did not verify whether the NuExtract "3" generation or Gemma 4 small models beat NuExtract 2.0 2B in this niche.

---

## 2. Non-LLM extractors that are not regex: ML Kit Entity Extraction, GLiNER, TextClassifier

### Takeaway
ML Kit Entity Extraction is the cheapest first-stage extractor: on-device, ML-based, ~5.6 MB of app size plus downloadable per-language models, 11 entity types including flight number, IBAN, money, tracking number, and DateTime with granularity and an absolute timestamp. But it returns NO semantic role (it will find a flight number and a booking-reference-like string but cannot tell which is which, and it finds a date but not whether it is a due date). Roles must come from context via a second component (small LLM, or a GLiNER-type zero-shot span labeller, or embedding similarity to role descriptions).

### Cited Findings
- ML Kit entity types (Android): ADDRESS, DATE_TIME (absolute or relative), EMAIL, FLIGHT_NUMBER (IATA format), IBAN, ISBN, PAYMENT_CARD, PHONE, TRACKING_NUMBER, URL, MONEY. — [Entity class reference](https://developers.google.com/android/reference/com/google/mlkit/nl/entityextraction/Entity)
- Supported languages (15 model identifiers): Arabic, Chinese, Dutch, English, French, German, Italian, Japanese, Korean, Polish, Portuguese, Russian, Spanish, Thai, Turkish. — [EntityExtractorOptions reference](https://developers.google.com/android/reference/com/google/mlkit/nl/entityextraction/EntityExtractorOptions)
- Size: base detector assets are statically linked with an app-size impact of up to ~5.6 MB; language models download dynamically (`downloadModelIfNeeded()` / model management API). The docs do not state per-language download size. — [ML Kit Entity Extraction Android guide](https://developers.google.com/ml-kit/language/entity-extraction/android)
- DateTime entities expose granularity (`getDateTimeGranularity()`) and `getTimestampMillis()`; `setReferenceTime`, `setReferenceTimeZone`, `setPreferredLocale` affect DateTime only and default to device values. This lets the app resolve "next Friday" in a note relative to the DOCUMENT's saved time (pass the item's saved timestamp as reference time) instead of today. — [ML Kit guide](https://developers.google.com/ml-kit/language/entity-extraction/android)
- The API is beta, with no SLA or deprecation policy and possible backward-incompatible changes; the docs show minimum API level inconsistently (21 vs 23); the current dependency listed in search was `entity-extraction:16.0.0-beta6`. — [ML Kit guide](https://developers.google.com/ml-kit/language/entity-extraction/android); [search summary of docs](https://developers.google.cn/ml-kit/language/entity-extraction/android?hl=en)
- The model is not Google Play-services-bundled: base assets are linked into the APK and language models are fetched. The docs say to download the model before annotating; for a strictly offline app the language model must be fetched once (or bundled/pre-provisioned) [verify whether a one-time download is acceptable under the owner's "fully offline" requirement]. — [Flutter plugin docs](https://pub.dev/documentation/google_mlkit_entity_extraction/0.16.0/)
- GLiNER (NAACL 2024) is a bidirectional-encoder zero-shot NER model that takes entity-type labels as natural-language prompts and extracts spans in parallel (no token-by-token generation); reported to beat ChatGPT and fine-tuned LLMs on several zero-shot NER benchmarks. — [GLiNER arXiv 2311.08526](https://arxiv.org/abs/2311.08526v1)
- GLiNER multi-task (knowledgator) is 440M parameters; zero-shot NER average F1 0.6276 on CrossNER+MIT; extends to relation extraction, QA, summarisation. — [arXiv 2406.12925](https://arxiv.org/html/2406.12925v2)
- GLiNER2 (arXiv 2507.18546, July 2025) unifies NER, text classification and hierarchical structured extraction through a schema interface, advertised as CPU-efficient and under 500M parameters, Apache 2.0; the abstract gives no latency or accuracy numbers. — [GLiNER2](https://arxiv.org/abs/2507.18546); [search summary](https://arxiv.org/pdf/2507.18546)
- GLiNER2.5 Multi ONNX export (community, jugaadsrl): 287M parameters on mDeBERTa-v3-base; encoder ONNX 1,060 MB FP32 / 531 MB FP16; no int8 listed; no latency/accuracy numbers; texts over 512 words must be chunked; Apache 2.0. — [HF: jugaadsrl/gliner2.5-multi-v1-onnx](https://huggingface.co/jugaadsrl/gliner2.5-multi-v1-onnx)
- gline-rs (Rust) runs ONNX GLiNER models (small v2.1 for span mode). — [gline-rs docs](https://docs.rs/crate/gline-rs/latest)
- Android `TextClassifier` (platform API) historically exposes TYPE_ADDRESS, DATE, DATE_TIME, EMAIL, FLIGHT_NUMBER, PHONE, URL, etc. — I could NOT verify this from the docs in this session (the fetched page was only the navigation shell); the list is from general knowledge. [UNVERIFIED]
- ML Kit GenAI Prompt API (Gemini Nano via AICore) was released in alpha in Oct 2025; it accepts text or image+text and can emit structured output; use cases listed include entity extraction and receipt item categorisation. Gemini Nano versions differ per device, and it works only on supported devices. — [ML Kit GenAI Prompt API docs](https://developers.google.com/ml-kit/genai/prompt/android); [Android Developers Blog](https://android-developers.googleblog.com/2025/10/ml-kit-genai-prompt-api-alpha-release.html)

### Inferences
- Recommended split: ML Kit finds the typed spans (dates with absolute millis, money, flight numbers, IBAN, phone, tracking numbers) deterministically-ish and cheaply, then the LLM (or a role-labeller) only has to ASSIGN ROLES to already-detected spans. This turns a generation problem ("write the due date") into a classification problem ("which role does span #3 play?"), which is where small models are far more reliable, and it removes date-format hallucination.
- Failing case (b): ML Kit tags both the booking reference (not an entity type it knows, so absent) and the flight number (TYPE_FLIGHT_NUMBER). A "flight number" query can therefore be answered by looking up entities of type FLIGHT_NUMBER within chunks of the right document, which directly fixes the booking-reference confusion. To tell outbound from return flight, order of appearance plus the role of the adjacent DateTime (departure date later in the doc than the first) must be resolved by the LLM/role step. [design inference]
- GLiNER-class models are plausible for the "open label" roles ML Kit lacks (person, organisation, "project", "owner" role) but the only mobile-ready export found is 531 MB FP16 for a multilingual 287M model; no int8 or mobile latency evidence. Smaller English GLiNER variants exist but I found no sizes. Net: GLiNER is secondary to the LLM pass for this app unless a quantized small model is validated.
- For languages outside the 15 supported ones, ML Kit does nothing; the LLM pass must be the fallback. Locale data in the owner's constraint is satisfied by ML Kit (statistical model + locale) and by java.time/ICU formatting, not by word lists.

### Gaps
- Per-language ML Kit model size and extraction accuracy (precision/recall by type) are not published on the pages I read; need to test on real bills and tickets.
- Whether the ML Kit flight number detector requires a carrier-code pattern in context and how it handles OCR noise is unknown.
- Android TextClassifier current entity list and on-device status unverified.
- No accuracy/latency numbers for ONNX GLiNER on a phone.

---

## 3. Indexing extracted facts: facts table, "field: value" embeddings, event-date columns, hybrid retrieval

### Takeaway
Store extracted dates as typed rows (item_id, role, start, end, granularity, source span, confidence) in SQLite and answer "due this week / expiring next month / upcoming appointments" as a database query with the existing date-range resolver pointed at the right ROLE column; use semantic search only to rank within or alongside that filter. The literature and practitioner guidance agree: embeddings are poor at temporal constraints, so model them explicitly as filters.

### Cited Findings
- A common hybrid design: an LLM converts the question into a JSON filter (e.g., a due-date minimum), the filter and vector search run in parallel, and results are merged with Reciprocal Rank Fusion. — [C# Corner LangGraph hybrid RAG example](https://www.c-sharpcorner.com/article/hybrid-rag-with-langgraph-vector-keyword-metadata-retrieval-in-action/)
- LangChain's self-query retriever "generates metadata filters dynamically from an input query", with a Translator that converts the generated filter to the store's native syntax; fixed default filters can be merged with the generated ones. — [LangChain JS self-query docs](https://docs.langchain.com/oss/javascript/integrations/retrievers/self_query/memory); [Elastic Search Labs](https://www.elastic.co/search-labs/blog/self-querying-retrievers); [MongoDB Atlas docs](https://www.mongodb.com/docs/atlas/ai-integrations/langchain/self-query-retrieval/)
- Pre-filtering is more accurate but can slow when it narrows a lot; post-filtering risks recall loss unless heavily oversampled. — [Anyscale retrieval strategies](https://docs.anyscale.com/rag/quality-improvement/retrieval-strategies) (via search summary)
- A practitioner thread on invoices says queries like "last quarter" need an LLM to turn them into metadata filters; the h2oGPTe write-up describes extracting expiry dates etc. at ingestion and filtering on them. — [LlamaIndex community thread](https://community.llamaindex.ai/handling-date-and-price-related-queries-in-vector-search-M24Y86NNp5cC); [H2O blog](https://h2o.ai/blog/2026/smart-document-filtering-with-metadata-extraction-in-h2ogpte/)
- Temporal retrieval research: TempRetriever (fusion of temporal and semantic signals in dense retrieval, beats DPR on ChroniclingAmericaQA/ArchivalQA); TMRL (a temporal subspace in Matryoshka embeddings); TG-RAG (temporal graph with time-stamped facts as separate edges, incrementally updatable); T-GRAG (temporal query decomposer); "RAG or Learning?" splits each query into entities, a time-agnostic rewritten query and a time window so the window can be applied as a separate filter because "dense text embeddings often struggle to accurately encode temporal expressions"; MRAG (modular time-sensitive QA); TimelyRAG (semantic-temporal hybrid retrieval; infers granularity, defaults to month). — [TempRetriever 2502.21024](https://arxiv.org/pdf/2502.21024); [TMRL 2601.05549](https://arxiv.org/pdf/2601.05549v1); [TG-RAG 2510.13590](https://arxiv.org/pdf/2510.13590); [T-GRAG 2508.01680](https://arxiv.org/abs/2508.01680v1); [RAG or Learning? 2604.05096](https://arxiv.org/pdf/2604.05096); [MRAG 2412.15540](https://arxiv.org/pdf/2412.15540); [TimelyRAG 2609.11572](https://arxiv.org/pdf/2609.11572)
- Note the "Reading Between the Timelines" paper: standard RAG struggles with questions spanning multiple periods and implicit time constraints. — [arXiv 2507.22917](https://arxiv.org/html/2507.22917v1)
- Several of these papers target news/earnings/knowledge-graph corpora, not personal documents; none benchmarks a due-date-role scenario. (Observation from the abstracts surfaced.)

### Inferences
- Schema sketch (design inference): `items(id, type, title, saved_at, source)`, `chunks(id, item_id, text, embedding)`, `facts(id, item_id, chunk_id, field_key, label_text, value_text, value_kind, value_num, unit, span_start, span_end, confidence)`, `item_dates(item_id, role, start_ms, end_ms, granularity, span, confidence)` with an index on (role, start_ms). Dates stay as events: a bill has saved_at, due_date, maybe issue_date.
- "Due this week" becomes `SELECT item_id FROM item_dates WHERE role='due' AND start_ms BETWEEN :weekStart AND :weekEnd` (week bounds from existing locale-aware resolver). "Expiring next month" and "upcoming appointments" (role=appointment, start >= now, order asc) are the same query shape. This alone should fix failing case (a) provided the role label is right.
- Dense embedding of "field: value" lines: add a synthetic chunk per item such as "Return flight number: XY123" and "Project Atlas owner: Jane Doe" so short semantic questions hit a compact, labelled passage (the label text is whatever the document said, taken from the span before the value, so it is data not a word list). Weight: store these chunks with a `kind='fact'` flag and boost them for questions whose intent is a lookup of a field.
- Combine as: structured filter (if the query parser yields a role+time range) -> candidate items; semantic+BM25 over chunks and fact lines restricted to candidates (pre-filter on a few thousand rows is cheap in SQLite); RRF merge; if the filter returns zero rows, fall back to unfiltered semantic search so extraction misses do not become hard failures.
- Keep a `confidence` and `source_span` so the answer UI can show the highlighted evidence and the user can correct a role (user corrections become gold data for evaluation).
- Failing case (c) "who owns Project Atlas": a person-with-role fact ("owner: Jane Doe", "reviewer: Sam") stored as (entity=Project Atlas, relation label from document text, value=person) makes the question a fact lookup where the label in the question and the label in the fact are matched by embedding similarity, not wrong-role generic NER.

### Gaps
- No published numbers on the recall loss/benefit of structured pre-filtering at the scale of a personal phone corpus (hundreds to tens of thousands of chunks); SQLite can brute-force it, but latency was not measured.
- No source describing a hybrid "event-date column" design for personal-notes apps specifically; the proposal is inferred from general hybrid-retrieval practice.

---

## 4. Query-side understanding (intent, target field, entity, time range, date role)

### Takeaway
Parse the question once with the small LLM under a grammar into a tiny schema {intent, target_field_label, entity, time_range_phrase, date_role}, resolve time with the existing deterministic locale-aware resolver (or ML Kit DateTime with reference = now), and treat the parse as soft: it adds filters/boosts but never removes the unfiltered semantic path. Skip HyDE/multi-query for short-document fact lookup unless measured to help.

### Cited Findings
- Query decomposition into entities + time-agnostic rewritten query + time window is used in the "RAG or Learning?" paper, because dense embeddings encode temporal expressions poorly. — [arXiv 2604.05096](https://arxiv.org/pdf/2604.05096)
- A search-agent paper notes relative expressions ("today", "last N days") must be detected separately and not converted without an anchor date. — [Let the Agent Search, arXiv 2603.01853](https://arxiv.org/pdf/2603.01853)
- SCoP parses temporal conditions into an ordered list of constraints plus an optional ranking requirement (useful as a filter-schema model). — [SCoP arXiv 2609.22213](https://arxiv.org/pdf/2609.22213)
- A USPTO filing describes classifying queries as explicit date, implicit date, special case or none and deriving a range, with a one-period extension to avoid missing recent items. — [USPTO 12724807](https://image-ppubs.uspto.gov/dirsearch-public/print/downloadPdf/12724807)
- HyDE (Gao et al. 2022) has the LLM write a hypothetical answer document and embeds that; an Elastic blog reports gains on 2 of 3 test queries (anecdotal, 3 queries) with benefit tied to short queries against long, formal documents, and warns it can narrow retrieval when the LLM commits to a wrong interpretation. I found no controlled study on short documents or small LLMs. — [Elastic Search Labs: HyDE](https://www.elastic.co/search-labs/blog/hyde-semantic-search-elasticsearch); [FutureAGI glossary](https://futureagi.com/glossary/hypothetical-document-embeddings)
- Constrained decoding is good at classification-style outputs (intent/role labels), per the format-restriction study. — [arXiv 2408.02442](https://arxiv.org/html/2408.02442v1)
- Latency evidence for 2B-class models on phones is in section 1 (prefill 100-800 tok/s, decode ~15 tok/s on S24 Ultra). — [Gemma 3n E2B/E4B cards](https://huggingface.co/google/gemma-3n-E4B-it-litert-lm)

### Inferences
- A query parse needs ~60-120 prompt tokens (with a short few-shot) and ~30-50 output tokens, i.e. about 1-1.5 s prefill on CPU for a prompt this size plus ~2-3 s decode at ~16 tok/s on S24-class hardware; GPU/NPU or a 270M model fine-tuned for this parse could cut it to well under 1 s. This is an estimate from section-1 numbers, not a measurement. Mitigations: run the parse concurrently with the first-pass semantic retrieval; cache by normalised query; use the LLM only when a cheap gate fires (the existing resolver found a time phrase, or embedding similarity of the query to "role/field" descriptors is high) and otherwise go straight to hybrid retrieval.
- A no-LLM option consistent with the "no word lists" rule: embed role descriptions ("due date", "payment deadline", "appointment", "expiry date", "birth date", "issue date") and classify the query (or the text window around a date at index time) by nearest descriptor with a calibrated threshold. Descriptors are model inputs rather than matching lists, but multilingual embeddings are needed for non-English; this has NOT been evaluated by anyone I found and must be tested on a labelled set [design suggestion, unverified]. A small fine-tuned classifier (or the LLM) can replace it if accuracy is poor.
- Date roles in the query ("due", "expires", "appointment") are the new capability: the existing resolver keeps handling "this week", "12 October"; the parser only adds `date_role` so the range is applied to the correct column. Without a role the range applies to saved_at as today.
- Multi-query / HyDE: skip as default for short personal items; they add one or more extra LLM generations (several seconds on a 2B phone model) and can bias retrieval toward the model's guess. Consider only as a fallback when top-k confidence is low, and evaluate A/B.
- Entity and target-field in the parse feed the fact lookup: "return flight number" -> target_field_label="return flight number", entity=null; matched to fact lines by embedding similarity plus type filter via ML Kit entity type (FLIGHT_NUMBER) if the parse states the answer type as a type enum.
- Answer generation: when the top fact has high confidence, answer directly from the fact (value + source) instead of letting a generator re-read chunks; this limits hallucination from a small model.

### Gaps
- No controlled evaluation of HyDE/query rewriting on short personal documents or with 1-4B generators was found.
- No latency measurement of a grammar-constrained 2B query parse on a phone.
- No paper found that benchmarks a fine-tuned small model for date-role query parsing (the closest are the LLM-decomposition papers above).

---

## 5. Document typing, item-level metadata, and knowledge cards

### Takeaway
Typing each item (bill, ticket/booking, contact, note, receipt, ID, ...) at index time lets retrieval filter by type, choose an answer template, and render a card; Google's Pixel Screenshots is the closest shipped analogue (title + summary + suggested actions from dates, on-device).

### Cited Findings
- Pixel Screenshots: on-device multimodal Gemini Nano reads each screenshot, creates a title and summary, offers actions for detected dates (reminders/calendar), and indexes for natural-language search with direct answers plus the source screenshot. — [Google Store: Pixel Screenshots](https://store.google.com/intl/en_uk/ideas/articles/pixel-screenshots/); [AlternativeTo](https://alternativeto.net/news/2024/8/google-launches-pixel-screenshots-an-ai-powered-on-device-search-for-user-captured-images)
- NuExtract's template format supports `enum` and `multi-label` types, so document type can be extracted as an enum field in the same pass. — [HF: NuExtract-2.0-2B-GGUF](https://huggingface.co/numind/NuExtract-2.0-2B-GGUF)
- GLiNER2 offers text classification and structured extraction in one encoder model (schema interface). — [arXiv 2507.18546](https://arxiv.org/abs/2507.18546)
- ML Kit GenAI Prompt API lists receipt item categorisation among use cases. — [ML Kit GenAI Prompt API docs](https://developers.google.com/ml-kit/genai/prompt/android)
- I did not find detailed public design documentation for the card schemas of competing products (Apple, Samsung, Google Magic Cue, Rewind-style apps); claims about them would be unverified.

### Inferences
- Type can also come from a zero-shot embedding classifier over type descriptors (no word list; same caveat as above) with the LLM as arbiter for low-margin cases. Use a type enum only as filter/boost, with "other" always allowed.
- Per-type card templates: Bill -> {issuer, amount (MONEY), due date, issue date, account/reference id with label}; Booking/ticket -> {legs: carrier, flight number, departure datetime, booking reference with label}; Note/project -> {title, entities, people with role}; Contact -> {name, phone, email, address}. Templates keep the UI predictable and let the answer layer choose the field by the question's target field.
- Identifiers should be stored with their printed label (the words immediately preceding, taken as data, e.g. "Booking ref") and an ML Kit type where available; this is how "flight number" vs "booking reference" is disambiguated.

### Gaps
- No competitor card-schema documentation found; no evidence on user-facing card adoption.

---

## 6. Recommendation, expected impact, and evaluation

### Takeaway
Ordered by value over cost: (1) dated-event table with roles, populated by ML Kit DateTime spans + a constrained role-labelling call; (2) typed identifier/fact lines with labels, and fact-line embeddings; (3) query parse into {date_role, target field, entity, time range} gated and run in parallel; (4) document type enum for filtering and templates; (5) only then consider HyDE/multi-query or GLiNER. Everything below is a plan with estimated impact, not measured results.

### Cited Findings
(Evidence base for the ordering is cited in sections 1-5; no source evaluated this exact stack.)
- Hybrid structured-plus-semantic retrieval with LLM-built filters is the widely documented pattern — [LangChain self-query docs](https://docs.langchain.com/oss/javascript/integrations/retrievers/self_query/memory); [Elastic](https://www.elastic.co/search-labs/blog/self-querying-retrievers)
- Temporal constraints are better modelled as explicit filters than embedded — [arXiv 2604.05096](https://arxiv.org/pdf/2604.05096)
- Lightweight extractors handle structured fields, LLMs the unstructured ones, per the debt-letter study — [LREC 2026](https://aclanthology.org/2026.lrec-1.796/)

### Inferences (plan)
1. **Event-date table (highest value, moderate cost).** Index time: ML Kit EntityExtractor with reference time = the item's saved time returns DateTime spans (timestamp + granularity) for the 15 supported languages. A single grammar-constrained LLM call per item receives the text with spans numbered (e.g., "[D1] 14 Nov 2026") and outputs {doc_type, title, date_roles:[{span_id, role}], ...}; role is an enum (due, appointment, expiry, issue, birthday, departure, arrival, other). The LLM chooses among span ids, so it cannot invent dates, and output is validated against the span list. Query time: `date_role` + range -> SQL. Expected impact on case (a): large; "due this week" becomes exact whenever the due date was detected and role-labelled correctly. Residual failure: undetected or mislabelled dates. Fallback to saved-date semantics when no dated rows exist, and surface that to the user.
2. **Labelled identifiers and facts (high value, low-moderate cost).** From ML Kit spans of type FLIGHT_NUMBER, TRACKING_NUMBER, IBAN, PHONE, MONEY etc. plus LLM-extracted labelled values; store label text as printed. Add "label: value" lines as fact chunks. Impact on (b): the question's answer type (flight number) resolves to ML Kit type FLIGHT_NUMBER, excluding the booking reference by construction; "return" selects the later leg via the date role/leg index. Impact on (c): role-bearing person facts replace generic NER; requires that the label is extracted verbatim.
3. **Query parser (medium value, cost: latency).** Constrained JSON call with gating and parallel execution; fallback to current path. Use the 2B model initially; consider a Gemma 3 270M fine-tune later if latency matters (only Google's general claims support fine-tuning for extraction; no measured result found).
4. **Doc type enum** (cheap once the LLM call exists): filter/boost, templates, card UI.
5. **Defer:** HyDE/multi-query, GLiNER ONNX (531 MB FP16, no mobile latency data), temporal graph methods (TG-RAG etc. target different corpora).

Operational points: stage extraction (ML Kit immediately, LLM under WorkManager charging+battery-not-low constraints with per-item checkpointing); version the extraction schema and store `extractor_version` per item so improvements trigger re-indexing; keep ML Kit beta risk in mind (no SLA) and wrap behind an interface so it could be swapped for the LLM-only path; check the one-time language-model download against the "fully offline" requirement; keep the OS-provided Gemini Nano Prompt API as an optional accelerator only on supported devices [availability varies].

**Evaluation plan.**
- Build a gold set (start with 150-300 real items: bills, tickets, notes, OCR text, in the user's languages) labelled with doc type, dated events with roles, labelled identifiers, and people-role facts; plus 100-200 questions tagged by failure class (date-role, identifier-label, person-role, plain lookup, saved-date).
- Extraction metrics: field-level exact match / F1 per field type (tree-alignment style as NuExtract's benchmark or exact match as in VAREX), date-role accuracy given a correct span, JSON validity rate, "value occurs in source" rate (hallucination proxy).
- Retrieval metrics: Recall@k / MRR / nDCG on questions, and for filter questions precision and recall of the returned item set (set-based), compared against the baseline (current system) and ablations (no role filter, no fact lines, no query parse).
- Answer metrics: answer exact-match/"contains correct value" and citation correctness; no-answer correctness (abstention when no fact).
- Systems metrics: seconds/item and mAh/item for the extraction job on at least one low-end and one flagship device; query latency p50/p95 with and without parse; storage growth.
- Regression guard: keep the old pipeline as fallback and measure how often the structured path is used and its precision on the gold set; log (locally) user corrections as new gold.

### Gaps
- Expected impact figures are qualitative; no source supports quantitative predictions for this system.
- Whether the owner's "no word lists" rule allows enum label names in the schema and descriptor strings for zero-shot classification should be confirmed (the enum is a schema, not a matching list, but this needs the owner's reading).
- Multilingual behavior of 1-4B models for date-role labelling in the 15+ languages is unknown.
