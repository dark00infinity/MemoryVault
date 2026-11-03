# Retrieval, embeddings and ranking for MemoryVault: what changed in 2025-2026 beyond the earlier notes

Research date 2026-10-30. Scope: on-device (Android) retrieval for MemoryVault, evaluated against the current stack: MediaPipe `embedding_gemma.task` (int4/int8), chunks of ~2000 chars with 20% overlap, int8 flat scan, keyword path, RRF fusion, 5 chunks / 4000 chars to Gemma 4 E2B.

**Method and limits (read first).**
- The web-search tool allowed only 3 queries in this session, after which it refused further calls. Most evidence below therefore comes from primary pages fetched directly: arXiv abstract/HTML full text, Hugging Face model cards, and Google AI Edge / ai.google.dev docs.
- Topics that needed open-ended search (screenshot/personal-photo QA benchmarks, IndicMTEB, phone-measured reranker latency, nomic v2 / jina v4 / BGE-M3 updates) are therefore under-covered. They are listed as gaps, not as negative findings.
- One measurement was run locally: token counts with the EmbeddingGemma tokenizer (`onnx-community/embeddinggemma-300m-ONNX/tokenizer.json`) on three synthetic texts: 2,400 chars of English prose from an arXiv paper, a synthetic Indian electricity bill repeated, and a synthetic Hindi sentence repeated. These texts are illustrative, not the user's corpus.
- The intended save path `research_notes\On-device memory AI frontier\retrieval_embeddings_frontier.md` could not be written: the write needed an approval that expired. These notes were saved as an artifact instead.

**What the earlier notes already covered (not repeated, referred to as "prior notes"):**
- `embeddings_rerankers.md`: EmbeddingGemma v1 vs bge-small/arctic/MiniLM/nomic v1.5/jina v5; MRL and int8/binary loss; prefixes; LiteRT seq-length latencies on S25 Ultra (66 ms at seq 256, 169 ms at 512, 549 ms at 1024, 2455 ms at 2048, CPU); answerai-colbert-small; mxbai-edge-colbert abstract only; Anthropic contextual-retrieval numbers (failure 5.7% to 1.9%).
- `embeddings_retrieval.md`: EmbeddingGemma 2 (released 2026-10-06): 270M text tower, 165 MB `.litertlm`, 8K context, English -1.2, multilingual +0.2; 440M text+vision (119-175 ms per image on S26 Ultra); Qwen3-0.6B retrieval 64.65 vs EG 62.49 (MMTEB); BM25/FTS5 over LIKE; learned sparse "no mobile evidence"; chunk-size literature (64-128 tokens for fact lookup); Hindi XTREME-UP.
- `vector_storage_search.md`: flat int8 scan is enough up to 200k chunks; FTS5 needs bundled SQLite; versioned embeddings table; LSH prefilter hurts.

**New in this note:**
- (a) The MediaPipe `.task` file actually used by the app has a 512-token limit, which conflicts with the app's chunk sizes. This was quantified with the real tokenizer.
- (b) Reranker generation 2025-2026: jina-reranker-v3/v3.5 (CC BY-NC), the mxbai-edge-colbert BEIR table, and Qwen3-Reranker numbers.
- (c) Inference-free learned sparse numbers.
- (d) Visual-document retrieval 2025-2026: ColModernVBERT, NanoVDR, DistilVDR, EG2 VisDoc, MobileCLIP2.
- (e) Measured late-chunking and contextual-retrieval comparisons, including a negative result.
- (f) Personal-memory benchmarks (LongMemEval, LoCoMo, Mem0, PerLTQA) and what wins there.
- (g) A retrieval-side recommendation for near-miss errors.

---

## 1. Best small embedding models for Android in late 2026, and what EmbeddingGemma's max sequence length implies for 2000-char chunks

### Takeaway
- The decisive new fact is not a new model. Google's MediaPipe Text Embedder guide states that the provided EmbeddingGemma task file uses a maximum sequence length of 512 tokens, although the model itself supports 2,048 (v1) and EG2 supports 8,192.
- With the real EmbeddingGemma tokenizer, 512 tokens cover about 2,270 chars of English prose but only about 935 chars of bill/receipt-style text and about 1,200 chars of Hindi.
- MemoryVault's chunker prepends a ~400-char overlap and only re-splits pieces longer than 4,000 chars. So for bills, IDs and Hindi text, most of each chunk's new content is probably never seen by the dense embedder.
- Re-chunking to fit 512 tokens is the cheapest retrieval fix available. Among models, nothing new beats EmbeddingGemma v1/EG2 for this app once licence, size and Android tooling are counted.

### Cited Findings
**Sequence-length facts**
- The provided task file "uses a maximum sequence length of 512 tokens" for embeddinggemma-300m in the MediaPipe TextEmbedder. Document format is `title: <title> | text: <text>`, query format is `task: <task> | query: <text>`. — [Google AI Edge, Text embedding guide](https://developers.google.com/edge/mediapipe/solutions/text/text_embedder)
- EmbeddingGemma v1 (model weights) has a maximum input context of 2048 tokens; the Sentence Transformers config is `max_seq_length: 2048`, mean pooling, 768-d. — [HF google/embeddinggemma-300m](https://huggingface.co/google/embeddinggemma-300m); [Google Developers Blog, EmbeddingGemma architecture](https://developers.googleblog.com/gemma-explained-embeddinggemma-architecture-and-recipe/)
- Other runtimes fail past 2,048 tokens: RoPE caches are sized to `max_position_embeddings` = 2048, and the upstream tokenizer has `truncation: null`. — [vllm-project/semantic-router issue #3388](https://github.com/vllm-project/semantic-router/issues/3388)
- Silent truncation in a real app: an issue reports that chunks over EmbeddingGemma's limit are silently truncated. It measured ~2.7-3 chars/token on task lists and recommends sizing chunks in tokens. — [tpierrain/kenjaku issue #137](https://github.com/tpierrain/kenjaku/issues/137)
- EmbeddingGemma 2:
  - Context 8,192 tokens; MRL to 512/256/128.
  - Text path is a 130M backbone plus a 140M embedder (270M); 740M total with vision (170M) and audio (300M).
  - MTEB multilingual v2 61.36 vs v1 61.15; English v2 68.46 vs 69.67 (v1); Code 78.68 vs 68.76.
  - At 256-d: multilingual 60.41, English 67.78. At 128-d: 57.89 and 65.68.
  - Source: [ai.google.dev EG2 model card](https://ai.google.dev/gemma/docs/embeddinggemma/model_card_2). Release date and Apache 2.0 licence are also reported by [Unite.AI](https://www.unite.ai/deepmind-debuts-embeddinggemma-2-mapping-five-modalities-into-one-space/) (secondary).
  - The prior notes record that the LiteRT-LM EG2 text build has selectable 128/256/512/1024/2048/8192-token signatures.

**Measured locally (this session; synthetic texts; EmbeddingGemma tokenizer including the `title: none | text: ` prefix)** — tokenizer from [onnx-community/embeddinggemma-300m-ONNX](https://huggingface.co/onnx-community/embeddinggemma-300m-ONNX)

| Text type (synthetic) | chars/token | chars that fit in 256 / 512 / 1024 / 2048 tokens | tokens for a 2,400-char chunk |
|---|---|---|---|
| English prose (arXiv paper text) | 4.39 | 1,166 / 2,270 / >2,400 / >2,400 | 547 |
| Electricity bill / receipt layout (numbers, IDs, labels) | 1.85 | 474 / 935 / 1,882 / 2,574 | 1,299 |
| Hindi (Devanagari) sentence | 2.35 | 578 / 1,201 / 2,410 / 3,144 | 669 (1,572 chars) |

**App code facts (read from the repo)**
- `ml/rag/Chunker.kt`: `targetChars = 2000`, `minChars = 600`, `overlapRatio = 0.2`. A merged piece is re-split only when it is longer than `targetChars * 2` (4,000 chars). `applyOverlap` **prepends** the last 20% of the previous chunk (≥50 chars) to each following chunk. So a chunk can reach roughly 4,400 chars, and its first ~400 chars are the previous chunk's tail.
- `ml/embedding/TextEmbedderEngine.kt`: EmbeddingGemma is called through MediaPipe with `TextFormatContext` (RETRIEVAL_DOCUMENT / QUERY). No title is set in the context, so the title travels inside `text`. `EmbeddingModelManager.kt` downloads `.../text_embedder/embedding_gemma/int4int8/latest/embedding_gemma.task`.

**Models (new numbers not in prior notes)**
- Qwen3-Embedding-0.6B (Apache-2.0, 28 layers, 32K context, 1,024-d, MRL):
  - MTEB(Multilingual) Mean(Task) 64.33, Retrieval 64.64.
  - MTEB(English v2) Mean(Task) 70.70, Retrieval 61.83.
  - Comparison: BGE-M3 (0.6B) has multilingual Mean(Task) 59.56, Retrieval 54.60.
  - Source: [HF Qwen/Qwen3-Embedding-0.6B](https://huggingface.co/Qwen/Qwen3-Embedding-0.6B); [arXiv 2506.05176](https://arxiv.org/abs/2506.05176)
- MMTEB (Feb 2025): 500+ tasks across 250+ languages. The best public model in that paper was multilingual-e5-large-instruct (560M). — [arXiv 2502.13595](https://arxiv.org/abs/2502.13595)
- Small English-only successors to MiniLM:
  - granite-embedding-small-english-r2: LongEmbed average 0.637 vs bge-small-en-v1.5 0.312 and all-MiniLM-L6-v2 0.298.
  - mxbai-edge-colbert-v0-32m (Apache-2.0, Ettin-32M/ModernBERT, 64-d per token, 32K tokens): BEIR-subset average 0.521 vs bge-small-en-v1.5 0.517 and all-MiniLM-L6-v2 0.419.
  - Source for both: [HF mixedbread-ai/mxbai-edge-colbert-v0-32m](https://huggingface.co/mixedbread-ai/mxbai-edge-colbert-v0-32m)

### Inferences
- **Probable truncation.** With the 512-token `.task` file, a typical bill/receipt chunk would be cut after about 935 chars. About 400 of those are overlap from the previous chunk, so only about 500 chars of new content reach the dense vector. For Hindi the figure is about 800 chars; for English prose almost all of it. This is the likely answer to the code review's open question "chunk size vs embedder max input length unknown".
  - It probably does not show up in the 98-99% top-5 retrieval figure, because the keyword path indexes the full text and RRF fusion masks dense misses.
  - It would hurt dense-only, paraphrase and "corrected-dense" retrieval.
  - Whether MediaPipe truncates silently or rejects the input is not verified; check on device.
- **Fix options, in order of effort:**
  1. Size chunks in tokens. MediaPipe's Java API exposes no tokenizer, so either bundle a SentencePiece port or use a conservative char budget by script and digit density: about 900 chars for digit-heavy/OCR text, about 1,100 for Devanagari, about 2,000 for Latin prose.
  2. Stop prepending overlap for dense embedding (keep it for LLM context).
  3. Move to the EG2 LiteRT-LM 1024-token signature. Prior-note EG v1 CPU latency on S25 Ultra was about 549 ms per chunk at 1024 tokens versus 169 ms at 512, so 512-token chunks are cheaper to index.
- **Model choice is unchanged.** Qwen3-0.6B is +2 points on multilingual retrieval but about 2x the parameters, with no first-party LiteRT/MediaPipe path. jina v5 and the jina rerankers are CC BY-NC. Correct chunking is worth more than a model swap now.

### How to measure
- **Truncation check.** For about 50 items, compare the cosine between `embed(full_chunk)` and `embed(first_N_chars)` for N = 800 / 1,000 / 1,500 / 2,000. A plateau near N≈935 on bills confirms truncation.
- **Dense-only ablation.** Run the three question sets with dense-only rankings before and after re-chunking. Report recall@5 per document type plus end-to-end scores.

### Gaps
- No primary 2025-2026 data was retrieved for nomic-embed v2, jina-embeddings-v4, BGE-M3 updates, mxbai-embed v2, or IndicMTEB/Hindi MIRACL per model (search budget). Hindi evidence is limited to the prior notes.
- Not verified whether MediaPipe truncates or errors above 512 tokens.
- Not verified whether longer-sequence `.task` builds exist; storage.googleapis.com is unreachable from the sandbox.
- No phone latency numbers for Qwen3-Embedding-0.6B.

---

## 2. Multimodal and visual-document retrieval to skip or complement OCR

### Takeaway
- 2025-2026 brought smaller visual-document retrievers: ColModernVBERT 250M, ColSmol 256M/500M, and distilled single-vector models (NanoVDR with a 69M text-only query encoder, DistilVDR at 524M).
- No Android latency or memory measurement for any of them was found, and their benchmarks (ViDoRe) are PDFs and reports, not phone photos or receipts.
- The practical route remains EmbeddingGemma 2's vision tower: same vector space, LiteRT path, 67.84 NDCG@5 on MMEB-v2 VisDoc. Use it for photos with little text, alongside OCR, not instead of it.

### Cited Findings
- ViDoRe v1 / v2 / v3, NDCG@5 (from the NanoVDR paper):

| Model | Params | Type | v1 | v2 | v3 |
|---|---|---|---|---|---|
| ColQwen3-8B (Tomoro) | 8.8B | multi-vector | 90.6 | 65.0 | 59.0 |
| ColPali (PaliGemma) | 3.0B | multi-vector | 84.2 | 54.7 | 42.0 |
| ColModernVBert | 250M | multi-vector | 76.7 | 33.4 | 17.4 |
| DSE-Qwen2 | 2B | single-vector | 85.1 | 55.7 | 41.x (truncated in fetch) |

  4-8B multi-vector models have CPU query latency above 7 s. — [NanoVDR, arXiv 2603.12824 (Mar 2026)](https://arxiv.org/abs/2603.12824)
- NanoVDR: a 2B VLM teacher indexes documents offline; a 69M text-only student encodes queries in about 50 ms on CPU. NanoVDR-S-Multi retains 95.1% of teacher quality. — [arXiv 2603.12824](https://arxiv.org/html/2603.12824)
- DistilVDR (Aug 2026): 524M end-to-end single-vector model, 61.74 average NDCG@5 on ViDoRe v1+v2+v3 (86.9% of its 8B teacher), 15.6x smaller index than the best sub-1B multi-vector baseline. Efficiency was measured on an H200 GPU, not on a phone. — [arXiv 2608.10636](https://arxiv.org/abs/2608.10636)
- ModernVBERT (Oct 2025): 250M encoder that "outperforms recent models up to 10 times larger" when fine-tuned for document retrieval; aimed at cheap CPU inference. — [arXiv 2510.01149](https://arxiv.org/abs/2510.01149)
- Visual RAG Toolkit (Feb 2026): ColSmol-500M produces about 832 patch vectors per page. Pooling gives about 4x QPS, but "small models degrade more". — [arXiv 2602.12510](https://arxiv.org/abs/2602.12510)
- SmolVLM paper: ColSmolVLM (256M/500M) is described as suitable for on-device use, without phone numbers. — [arXiv 2504.05299](https://arxiv.org/pdf/2504.05299)
- EmbeddingGemma 2:
  - MMEB v2 VisDoc NDCG@5 67.84; MMEB v2 Image Hit@1 57.28; MIEB-lite 65.67.
  - Image token budget 70-1,120 soft tokens.
  - MMEB v2 overall 59.01 at 768-d falls to 45.65 at 128-d.
  - Source: [ai.google.dev EG2 model card](https://ai.google.dev/gemma/docs/embeddinggemma/model_card_2)
- MobileCLIP2 (TMLR Aug 2025):
  - S0: 11.4M + 63.4M params, image+text latency 1.5 + 3.3 ms, ImageNet-1k zero-shot 71.5%.
  - B: 86.3M + 63.4M, 10.4 + 3.3 ms, 79.4%.
  - Measured on iPhone 12 Pro Max; licence `apple-amlr` (not Apache/MIT).
  - Source: [HF apple/MobileCLIP2-S0](https://huggingface.co/apple/MobileCLIP2-S0); [arXiv 2508.20691](https://arxiv.org/abs/2508.20691)
- SigLIP 2 (Feb 2025): multilingual encoders at 86M, 303M, 400M and 1B, with native-aspect variants. — [arXiv 2502.14786](https://arxiv.org/abs/2502.14786)

### Inferences
- **ColPali-family multi-vector is a poor fit.** About 800-1,000 vectors per image means about 100 MB per 1,000 photos at 128-d int8, versus about 0.8 MB single-vector. MaxSim scoring is about two orders of magnitude slower than a dot product (DistilVDR). The only sub-1B multi-vector model with a full ViDoRe table (ColModernVBert) is far behind on v2/v3.
- **Single-vector visual embedding is the feasible class:** EG2 vision, DistilVDR, MobileCLIP2. EG2 wins for MemoryVault because of the shared space, Apache licence and the same runtime.
- **Where it helps.** Recall gains apply to low-text photos ("passport photo", "red car", whiteboards, map screenshots). For receipts and bills, OCR text still carries the answer facts, so visual vectors complement OCR rather than replace it.
- No published recall gain for personal photos exists.

### How to measure
- Tag questions whose gold item has fewer than 30 OCR chars. Add EG2-vision vectors as a sixth RRF ranking and report recall@5 on that slice and overall.

### Gaps
- No Android latency or memory for ColSmol, ModernVBERT, NanoVDR or DistilVDR.
- No receipt, screenshot or personal-photo benchmark was found.
- MobileCLIP2 Android numbers are not available.
- No head-to-head of EG2 vs MobileCLIP2/SigLIP 2.

---

## 3. On-device rerankers, late interaction and learned sparse retrieval

### Takeaway
- 2025-2026 rerankers improved a lot at 0.6B. Licences and size rule most out next to a 2.6 GB LLM, and no phone latency or personal-document gain was found.
- The realistic options:
  - (a) mxbai-edge-colbert-v0-32m (Apache-2.0, English) on the top 20-30 candidates.
  - (b) the loaded Gemma 4 E2B as a pointwise YES/NO judge on a few candidates. The app already does this for dated lists.
- Inference-free learned sparse (OpenSearch doc-v3) now matches query-encoded SPLADE at zero query cost. It is English and adds an ingest-time encoder.

### Cited Findings
- Reranker results (nDCG@10). The first-stage setup differs between the two cards:

| Model | Size | BEIR | MIRACL | MKQA | CoIR | Licence |
|---|---|---|---|---|---|---|
| jina-reranker-v3 | 0.6B | 61.94 | 66.83 | 67.92 | 70.64 | CC BY-NC 4.0 |
| bge-reranker-v2-m3 | 0.6B | 56.51 | 69.32 | 67.88 | 36.28 | |
| mxbai-rerank-base-v2 | 0.5B | 58.40 | 55.32 | 64.24 | 65.71 | |
| Qwen3-Reranker-0.6B | 0.6B | 56.28 | 57.70 | 65.34 | 65.18 | |

  Source: [HF jinaai/jina-reranker-v3](https://huggingface.co/jinaai/jina-reranker-v3); [arXiv 2509.25085](https://arxiv.org/abs/2509.25085)
- jina-reranker-v3.5 (0.6B, CC BY-NC 4.0), top-100 over jina-v5-small: BEIR 63.20, MIRACL 74.11. Comparisons: v3 62.10 / 72.20; Qwen3-Reranker-0.6B 56.94 / 67.12; mxbai-rerank-base-v2 59.58 / 64.90. — [HF jinaai/jina-reranker-v3.5](https://huggingface.co/jinaai/jina-reranker-v3.5)
- Qwen3-Reranker-0.6B: 28 layers, 32K context, instruction-aware. — [Qwen3 Embedding series table](https://huggingface.co/Qwen/Qwen3-Embedding-0.6B)
- Late interaction, BEIR-subset averages (7 datasets): mxbai-edge-colbert-v0-32m 0.521, answerai-colbert-small-v1 0.534, ColBERTv2 0.488, bge-small-en-v1.5 0.517. — [HF mxbai-edge-colbert-v0-32m](https://huggingface.co/mixedbread-ai/mxbai-edge-colbert-v0-32m); [arXiv 2510.14880](https://arxiv.org/abs/2510.14880)
- LLM-logit reranking: FIRST ranks candidates from the logits of the first generated identifier, about 50% faster with BEIR quality kept. — [arXiv 2406.15657 (2024)](https://arxiv.org/abs/2406.15657)
- Learned sparse (OpenSearch, Apache-2.0):
  - doc-v3-gte (133M, inference-free: queries need only a tokenizer and a weight lookup) averages NDCG@10 0.546 on 13 BEIR datasets.
  - Comparisons: doc-v3-distill (67M) 0.517; doc-v2-mini (23M) 0.497; query-encoded v1 (133M) 0.524.
  - Documents become 30,522-dim sparse vectors.
  - Source: [HF opensearch-neural-sparse-encoding-doc-v3-gte](https://huggingface.co/opensearch-project/opensearch-neural-sparse-encoding-doc-v3-gte); [arXiv 2504.14839](https://arxiv.org/abs/2504.14839)
- SPLADE-v3 (2024) is significantly better than BM25 and SPLADE++ (MS MARCO dev MRR@10 > 40). — [arXiv 2403.06789](https://arxiv.org/abs/2403.06789)
- EdgeRAG (Dec 2024) prunes and regenerates IVF embeddings on demand. Not needed at MemoryVault's scale. — [arXiv 2412.21023](https://arxiv.org/abs/2412.21023)

### Inferences
- Top-5 recall is already about 98-99%, so a reranker mainly reorders within 5 chunks and supplies a gate score. Whether it separates "same document, fact absent" from "fact present" has no public evidence.
- **Feasibility:**
  - A 0.6B cross-encoder at int8 is about 600 MB RAM plus 20-30 prefills per query. Not credible next to Gemma 4 E2B on 6-8 GB phones.
  - mxbai-edge-colbert-32m (ONNX) is the only clearly feasible learned reranker; it is English-only.
  - A Gemma YES/NO judge on 5-8 candidates costs 5-8 prefills. Logit access in LiteRT-LM was not verified.
- Inference-free sparse could replace the hand-tuned word weights for English, at the cost of one 133M encoder pass per chunk. Lower priority than FTS5/BM25.

### How to measure
- Log the top-30 RRF candidates and the gold chunk for each question. Compare offline: current order vs mxbai-edge-colbert rerank vs Gemma YES/NO.
- Metrics: MRR@5, gold-in-top-5, and AUROC of the score for answerable vs the 41 near-miss questions.

### Gaps
- No phone latency for any reranker, ColBERT or SPLADE model.
- No personal-document reranking benchmark.
- Multilingual inference-free sparse models were not checked.

---

## 4. Chunking advances: late chunking, contextual retrieval, propositions/semantic, structure-aware

### Takeaway
- Measured gains from "smart" chunking are small and model-dependent:
  - Late chunking gave about +1.8-1.9 nDCG@10 with jina models, but lowered Stella-V5 NDCG@5 from 0.630 to 0.503 in an independent study.
  - Semantic chunking did not justify its cost.
  - Contextual retrieval helps but needs an LLM pass per chunk.
- Proposition units give large recall gains for weaker retrievers.
- For MemoryVault the high-value moves are token-safe chunks plus short field or fact keys that point back to the original chunk.

### Cited Findings
- Late chunking, average nDCG@10 over 4 BEIR tasks × 3 models:
  - Fixed 256-token chunks: naive 52.2 → late 54.0.
  - 5-sentence chunks: 52.4 → 54.3.
  - NFCorpus with jina-v2-small: 23.5 → 30.0.
  - Late chunking needs token-level outputs before pooling.
  - Source: [arXiv 2409.04701](https://arxiv.org/html/2409.04701)
- Independent comparison (Apr 2025):
  - Stella-V5, NFCorpus, 512-token chunks: early NDCG@5 0.630 vs late 0.503.
  - With jina-v3, contextual retrieval (Phi-3.5-mini context summaries, BM25 fusion, reranking) vs late chunking: NDCG@5 0.317 vs 0.309, NDCG@10 0.308 vs 0.294.
  - Contextual retrieval needs more compute.
  - Source: [arXiv 2504.19754](https://arxiv.org/html/2504.19754)
- Semantic chunking costs "are not justified by consistent performance gains" (Vectara). — [arXiv 2410.13070](https://arxiv.org/abs/2410.13070)
- Propositions (2023):
  - Recall@20 +10.1 for unsupervised and +2.7 for supervised retrievers.
  - Recall@5 +12.0 / +9.3 for SimCSE / Contriever.
  - 25% relative Recall@5 gain on EntityQuestions.
  - Source: [arXiv 2312.06648](https://arxiv.org/html/2312.06648)

### Inferences
- **Late chunking is not implementable on the current stack.** MediaPipe and LiteRT-LM `EmbeddingEngine` return pooled vectors only, and the evidence is mixed. Skip it.
- **Contextual retrieval via Gemma 4 E2B** costs one LLM call per chunk, similar to the rejected fact cards (3.7 s per chunk). Use a deterministic `title | type | date | sender` prefix within the token budget instead.
- **Bills and receipts:** one chunk per document, plus 1-line field keys (due date, total, biller, IDs) embedded separately and linked to the parent chunk.

### How to measure
- A/B on the three sets: (a) current; (b) token-safe chunks; (c) (b) plus field keys.
- Report dense-only and fused recall@5, end-to-end score, and the near-miss group.

### Gaps
- No chunking study on OCR'd receipts, screenshots or notes.
- No EmbeddingGemma-specific chunk-size ablation.

---

## 5. Benchmarks for personal-data retrieval and what wins there

### Takeaway
- The personal-memory benchmarks are conversation-based (LongMemEval, LoCoMo, PerLTQA).
- They favour three designs:
  1. Index extra keys (facts, keyphrases, timestamps) while returning the original text.
  2. Use explicit time narrowing.
  3. Keep the reader context small.
- No photo, screenshot or receipt benchmark was found.

### Cited Findings
- LongMemEval: 500 questions testing five abilities, including abstention. Commercial assistants and long-context LLMs show a 30% accuracy drop over sustained interactions. — [arXiv 2410.10813](https://arxiv.org/abs/2410.10813)
- LongMemEval findings:
  - Fact-key expansion raises recall@k by 9.4% and QA by 5.4%.
  - Time-aware indexing and query expansion raise temporal recall by 6.8-11.3%.
  - Replacing stored values with summaries or facts lowers QA "due to information loss".
  - The Llama 3.1 8B reader drops sharply beyond about 3k retrieved tokens.
  - Source: [arXiv 2410.10813 HTML](https://arxiv.org/html/2410.10813)
- LoCoMo: about 300 turns and 9K tokens over up to 35 sessions. RAG and long-context models still lag well behind humans. — [arXiv 2402.17753](https://arxiv.org/abs/2402.17753)
- Mem0 on LoCoMo (vendor-authored): 26% relative LLM-judge gain over OpenAI memory, 91% lower p95 latency, more than 90% token savings vs full context. — [arXiv 2504.19413](https://arxiv.org/abs/2504.19413)
- PerLTQA (2024): personal long-term memory QA dataset. — [arXiv 2402.16288](https://arxiv.org/abs/2402.16288)

### Inferences
- Keep chunks as the returned value and add keys. This is the opposite of the rejected fact cards.
- The `chunk_dates` table already implements the time pathway.
- The 4000-char budget fits the reader-capacity finding; a 2B reader may saturate even earlier.

### Gaps
- No 2025-2026 benchmark for screenshots, receipts or lifelogs was retrieved (search budget).

---

## 6. Which retrieval change would most reduce near-miss errors?

### Takeaway
- No published reranker or embedder targets attribute-absent questions.
- The best-supported change is a fact/field-level key index (multi-key, returning the parent chunk), with the best key score and a field-type match used as abstention-gate features.
- First fix the 512-token truncation, so that absent-from-vector is not mistaken for absent-from-document.

### Cited Findings
- Finer units raise Recall@5 and the density of question-relevant text. — [arXiv 2312.06648](https://arxiv.org/html/2312.06648)
- Fact-key expansion raises recall@k by 9.4% and QA by 5.4%; value replacement hurts. — [arXiv 2410.10813](https://arxiv.org/html/2410.10813)
- Small models (Gemma 2, Mistral 3) hallucinate or abstain often even with sufficient context. A sufficiency signal enables selective generation. — [arXiv 2411.06037](https://arxiv.org/abs/2411.06037)

### Inferences
- **Recommended: field/fact-key index.**
  - Deterministic keys per item: label: value OCR lines, dates, amounts, IDs, and names from notes.
  - Each key is embedded (20-60 tokens) with a `parentChunkId`, stored at 256-d (MRL) to bound memory.
  - The gate gains "best key score" and "field-type match" features.
  - Effort about 1-2 weeks for one developer.
  - Expected effect: fewer near-miss false answers and a small gain on answerable lookups. This is an inference to be measured.
- **Not recommended for near-miss:** a bigger embedder, late chunking, visual retrieval, or a 0.6B reranker.

### How to measure
- On the 41 near-miss questions plus all answerable questions, compare the gate with and without key features.
- Report correct-abstention rate, false-abstention rate (must rise by less than about 1 point on the locked set), and per-feature AUROC.

### Gaps
- No published system or benchmark measures attribute-absent retrieval on personal documents.

---

### Source reliability notes
- Primary sources: Google docs/cards, HF model cards, arXiv.
- Vendor benchmark claims (jina, mixedbread, OpenSearch, Qwen, Mem0) are self-reported.
- Token measurements used synthetic text and should be repeated on real items.
