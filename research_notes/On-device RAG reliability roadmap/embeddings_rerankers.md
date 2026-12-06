# On-device text embedding models and rerankers for an offline Android personal-memory search app

Research date: 2026-10-12. All claims below come from pages fetched or search results seen in this session. "Inference" bullets are my reasoning, not sourced facts. Metric caveat that applies throughout: the "MTEB retrieval" numbers come from different MTEB versions and subsets (MTEB v1 15-dataset retrieval average, MTEB v2 English "Mean(Task)" across all task types, and the jina-v5 paper's MTEB-E retrieval column). They are NOT directly comparable across those families; compare only within a family.

## 1. How do the candidate models compare on MTEB retrieval, size (fp32/int8/int4), on-device latency, and license?

### Takeaway
EmbeddingGemma (300M v1, or the new EmbeddingGemma 2 with a 270M text tower, released Oct 2026) is the strongest model that has first-party Android tooling and a ~180-200 MB int4/int8 .tflite. bge-small-en-v1.5 and arctic-embed-s (33M) are the best tiny English-only options (about 51.7-52 MTEB retrieval, MIT/Apache-2.0). jina-embeddings-v5 is the best on paper but is CC BY-NC (non-commercial), so it fails the permissive-license preference.

### Cited Findings

**EmbeddingGemma 300M (v1, Sept 2025)**
- About 308M params, 768-d, 2,048-token context, Gemma license (gated on HF), Matryoshka to 512/256/128. MTEB (Mean task / TaskType mean): English v2 69.67 / 65.11; Multilingual v2 61.15 / 54.31; Code 68.76. — [HF model card](https://huggingface.co/google/embeddinggemma-300m)
- QAT checkpoints evaluated after quantization (768-d): Q4_0 English v2 69.31, Multilingual 60.62; Q8_0 69.49 / 60.93; mixed (int4 embeddings/FFN/projection, int8 attention) 69.32 / 60.69. So int4 loses about 0.4 point English, about 0.5 point multilingual. — [HF model card](https://huggingface.co/google/embeddinggemma-300m)
- Activations do not support float16 (use fp32 or bf16). — [HF model card](https://huggingface.co/google/embeddinggemma-300m)
- Google says it runs in under 200 MB RAM when quantized. — [HF blog](https://huggingface.co/blog/embeddinggemma)
- Fine-tuning blog on a domain retrieval set (MIRIAD, NDCG@10): base EmbeddingGemma 0.8340 vs bge-base-en-v1.5 0.7541, multilingual-e5-small 0.6852, multilingual-e5-base 0.7052, bge-large-en-v1.5 0.7727, snowflake-arctic-embed-m-v2.0 0.8467, Qwen3-Embedding-0.6B 0.8493. This is one third-party-ish domain benchmark, not MTEB. — [HF blog](https://huggingface.co/blog/embeddinggemma)
- LiteRT-community .tflite (mixed precision int4/int8) file sizes: 179 MB (CPU/GPU, seq 256/512), 183 MB (seq 1024), 196 MB (seq 2048); NPU builds 182-220 MB. Gated, "License: gemma". — [litert-community/embeddinggemma-300m](https://huggingface.co/litert-community/embeddinggemma-300m)
- Latency on Samsung S25 Ultra (flagship), XNNPACK CPU 4 threads: 66 ms (seq 256), 169 ms (seq 512), 549 ms (seq 1024), 2455 ms (seq 2048); RSS 110-333 MB; init 18-36 ms. GPU: 64 ms (seq 256), 119 ms (seq 512), but 762 MB RSS and 1.2-1.7 s init. NPU: 7.8 ms (seq 256), 18 ms (seq 512), 224-231 MB RSS. — [litert-community/embeddinggemma-300m](https://huggingface.co/litert-community/embeddinggemma-300m)
- MediaPipe Text Embedder doc lists Embedding Gemma 300m (mixed int4+int8, 512 max seq in the provided task file) and Universal Sentence Encoder (float32). Average CPU latency on Samsung S26 Ultra, 4 threads: USE 10 ms vs Embedding Gemma 300m 200 ms. — [MediaPipe Text Embedder](https://developers.google.com/edge/mediapipe/solutions/text/text_embedder)
- MediaTek lists EmbeddingGemma 300M among models run on its NPUs, claiming up to 12x faster than CPU (no absolute ms). — [Google Developers Blog (via search)](https://developers.googleblog.com/en/mediatek-npu-and-litert-powering-the-next-generation-of-on-device-ai/)

**EmbeddingGemma 2 (released ~Oct 6, 2026)**
- 740M total params, but text-only tower is 270M (130M transformer + 140M embedder); optional 170M vision and 300M audio encoders. Apache 2.0 (HF tag and Google blog). 8,192-token context. Quantized text-only needs about 191 MB active RAM on Pixel 11 Pro. — [Google blog](https://blog.google/innovation-and-ai/technology/developers-tools/embeddinggemma-2/), [HF model card](https://huggingface.co/google/embeddinggemma-2)
- MTEB by dimension (Mean task): English v2 68.46 / 68.41 / 67.78 / 65.68 at 768/512/256/128; Multilingual v2 61.36 / 61.17 / 60.41 / 57.89; Code 78.68 / 77.24 / 76.18 / 71.41. English v2 is 1.2 points BELOW v1 (69.67); multilingual is about equal (61.36 vs 61.15); code is much higher. — [HF model card](https://huggingface.co/google/embeddinggemma-2)
- Unsloth GGUF UD-Q4_K_XL for the text model is 176 MB. — [Unsloth docs](https://unsloth.ai/docs/models/embeddinggemma-2)
- MediaPipe "Universal Embedder" supports EmbeddingGemma V2 (text 270M / text-vision 440M / omnimodal 740M) and says "available under the Gemma license", which CONFLICTS with the Apache 2.0 on the HF card and Google blog. — [Universal Embedder guide](https://developers.google.com/edge/mediapipe/solutions/retrieval/universal_embedder); contradicted by [HF card](https://huggingface.co/google/embeddinggemma-2)

**bge-small-en-v1.5**
- 33.4M params, 384-d, MIT, 512 tokens, MTEB retrieval average 51.68 (15 datasets), ONNX available. — [HF card](https://huggingface.co/BAAI/bge-small-en-v1.5)
- Arm publishes an int8 LiteRT export of the larger bge-base-en-v1.5 with p50 34.6 ms on a vivo X300 (flagship) and 99.35% cosine similarity to FP32. — [Arm/bge-base-en-v1.5-int8-litert (via search)](https://huggingface.co/Arm/bge-base-en-v1.5-int8-litert)

**all-MiniLM-L6-v2**
- 22.7M params, 384-d, Apache-2.0, truncates at 256 word pieces (trained at 128). — [HF card](https://huggingface.co/sentence-transformers/all-MiniLM-L6-v2)
- MTEB retrieval NDCG@10 41.95 (vs 51.68 bge-small-en-v1.5, 51.98 arctic-embed-s, 49.04 e5-small-v2). — [Snowflake arctic-embed card](https://huggingface.co/Snowflake/snowflake-arctic-embed-xs)

**Snowflake arctic-embed**
- xs: 22M, 384-d, MTEB retrieval 50.15; s: 33M, 384-d, 51.98; m: 110M, 768-d, 54.90. Apache-2.0, 512 tokens, query prefix "Represent this sentence for searching relevant passages: ". — [HF card](https://huggingface.co/Snowflake/snowflake-arctic-embed-xs)

**nomic-embed-text-v1.5**
- About 0.1B (137M per another source), 768-d, Apache-2.0, 8,192 tokens, ONNX available. MTEB overall (not retrieval) 62.28 at 768-d. — [HF card](https://huggingface.co/nomic-ai/nomic-embed-text-v1.5)

**multilingual-e5-small**
- About 118M params per an aggregator; requires "query: " / "passage: " prefixes. No official overall MTEB retrieval figure found. — [PromptLayer listing / mirrored model card (via search)](https://www.promptlayer.com/models/multilingual-e5-small)

**bge-m3**
- 1024-d, MIT, 100+ languages, 8,192 tokens, no query instruction needed, ONNX tag. Parameter count and size not stated on the card. — [HF card](https://huggingface.co/BAAI/bge-m3)

**Gecko**
- Research Gecko (1.2B params): gecko-1b-256 retrieval avg 52.44, gecko-1b-768 55.70 (MTEB). This is the cloud-scale research model, not the on-device Gecko. — [Gecko paper](https://arxiv.org/html/2403.20327v1)
- The AI Edge RAG sample uses an on-device Gecko embedder (Gecko_256_f32.tflite = float, 256 tokens; Gecko_1024_quant.tflite = quantized, 1024 tokens), default on GPU, plus sentencepiece.model. — [AI Edge RAG Android guide (via search)](https://developers.google.com/edge/mediapipe/solutions/genai/rag/android)

**jina-embeddings-v5-text (2026)**
- nano: 239M params, 768-d, MRL (32...768), 8,192 tokens, MTEB English v2 average 71.0, MMTEB 65.5, license CC BY-NC 4.0 (commercial use requires contacting sales). small: 677M params (Qwen3-0.6B base), 1,024-d, MTEB English v2 71.7, MMTEB 67.7. — [nano HF card](https://huggingface.co/jinaai/jina-embeddings-v5-text-nano), [search summary of both cards](https://huggingface.co/jinaai/jina-embeddings-v5-text-small)
- Retrieval nDCG@10 (jina paper Table 4; dagger = partly self-evaluated): MTEB-E retrieval: small 60.07, nano 58.80, EmbeddingGemma-300M 55.69†, Qwen3-Embedding-0.6B 61.83, mE5-large-instruct 53.47. BEIR: small 56.67, nano 56.06, Gemma-300M 53.69†, Qwen3-0.6B 55.52. — [jina-v5 paper (arXiv HTML)](https://arxiv.org/html/2602.15547v2)

**Qwen3-Embedding-0.6B (LiteRT)**
- Apache-2.0, fp16 only, about 881 MB. Pixel 8a (mid-range): about 390 ms/embedding on GPU via CompiledModel at fixed 128 tokens, 2,077 ms on CPU XNNPACK 4 threads. Galaxy S26 NPU 25 ms. — [litert-community/Qwen3-Embedding-0.6B-LiteRT](https://huggingface.co/litert-community/Qwen3-Embedding-0.6B-LiteRT)

**Other new small models seen (unverified)**
- IBM granite-embedding-97m-multilingual-r2 (2026) is named as an edge candidate; license and retrieval scores were not confirmed. Bekko Embedding paper (2026) covers ultra-compact multilingual encoders; results not read. — [search summary](https://arxiv.org/pdf/2607.25180)

### Inferences
- Within MTEB v1 retrieval, bge-small / arctic-s (about 51.7-52) beat all-MiniLM-L6-v2 (41.95) by roughly 10 points, which is a bigger retrieval gap than anything else in the small-model class. all-MiniLM is a poor choice if switching anyway.
- EmbeddingGemma v1 vs bge-small: in the jina paper's table EmbeddingGemma-300M scores 55.69 on MTEB-E retrieval vs bge-small's 51.68 on the older MTEB v1 retrieval. These are different benchmarks so the gap is likely smaller than 4 points, but EmbeddingGemma should be at least as good and it is multilingual.
- Mid-range phones (CPU only, no usable NPU) will likely be 2-4x slower than the S25 Ultra figures: roughly 130-270 ms per short document at seq 256 for EmbeddingGemma on CPU. This is an extrapolation; no mid-range EmbeddingGemma benchmark was found.
- The MediaPipe doc's 200 ms (seq 512, S26 Ultra) is consistent with the HF card's 169 ms (seq 512, S25 Ultra), which suggests latency is dominated by the compiled sequence length, not actual text length. If the .tflite is fixed at seq 256 and notes are short, per-doc cost is about the seq-256 figure.
- Query-time cost (one short query) is fine for any of these (tens to low hundreds of ms); the real cost is bulk re-embedding.

### Gaps
- No measured latency for EmbeddingGemma 2 on any phone (only the 191 MB RAM claim on Pixel 11 Pro). The Google blog says on-device models are in LiteRT Community, but I did not find the repo/files.
- No mid-range Android latency numbers for bge-small, arctic-s, MiniLM, multilingual-e5-small (only flagship/NPU numbers for related models).
- No verified official overall MTEB retrieval for multilingual-e5-small or bge-m3; bge-m3 parameter count not verified on the card (about 568M from memory, unverified).
- int8 on-disk size for bge-small (about 34 MB expected from 33M params) is arithmetic, not a sourced figure.
- Could not verify the on-device Gecko model's size or MTEB score.

## 2. Which runtimes work on Android, and are there ready-made examples (EmbeddingGemma, bge, Google AI Edge RAG SDK)?

### Takeaway
The app already uses MediaPipe, and the MediaPipe Text Embedder now officially supports EmbeddingGemma 300M with the same API, so it is close to a drop-in swap. ONNX Runtime Mobile is the best route for bge/arctic/MiniLM (a maintained Android sample library exists); LiteRT is Google's path to NPU/GPU; llama.cpp (GGUF) and ExecuTorch work but have thinner Android embedding examples.

### Cited Findings
- MediaPipe Text Embedder (Android): dependency `com.google.mediapipe:tasks-text`; options `l2_normalize` and `quantize` (scalar to bytes); for EmbeddingGemma the input must be formatted per task by passing a `TextFormatContext` with `setTaskType(...)` to `embed()`; tokenization is handled inside the task. — [Text Embedder Android guide](https://developers.google.com/edge/mediapipe/solutions/text/text_embedder/android)
- Text Embedder supports Embedding Gemma 300m (mixed int4+int8, 512 max seq) and USE. — [Text Embedder guide](https://developers.google.com/edge/mediapipe/solutions/text/text_embedder)
- MediaPipe Universal Embedder supports EmbeddingGemma V2; config includes baseOptions (CPU/GPU/NPU), l2Normalize, activationDataType (FLOAT32/16, INT16, INT8), cacheDir, maxInputLength; integrates with SemanticRetriever. — [Universal Embedder guide](https://developers.google.com/edge/mediapipe/solutions/retrieval/universal_embedder)
- litert-community/embeddinggemma-300m points to the Google AI Edge RAG Library (GitHub + Maven + sample app), says use the SentencePiece tokenizer, a LiteRT semantic-similarity demo exists, and Google Tensor compilation guidance applies. — [HF litert-community card](https://huggingface.co/litert-community/embeddinggemma-300m)
- Google AI Edge RAG guide: sample app defaults to on-device Gecko embedder (GPU by default via USE_GPU_FOR_EMBEDDINGS), alternative cloud GeminiEmbedder (not usable offline). A third-party card says EmbeddingGemma can be tried in the AI Edge RAG library. — [AI Edge RAG Android guide (via search)](https://developers.google.com/edge/mediapipe/solutions/genai/rag/android)
- A community Tensor G4 (seq 256, 768-d) EmbeddingGemma build exists; its author noted loading on Android 17 was still being verified. — [xThr45hx/EmbeddingGemma-300M-Tensor-G4-A17 (via search)](https://huggingface.co/xThr45hx/EmbeddingGemma-300M-Tensor-G4-A17)
- ONNX Runtime Mobile on Android: `onnxruntime-android`; EPs CPU (default), NNAPI, XNNPACK; for quantized models start with CPU EP, for unquantized start with XNNPACK; int8 weights shrink model about 4x; custom reduced-op build cuts the AAR from 24.4 MB to 7.5 MB and libonnxruntime.so (arm64) from 16.3 MB to 4.0 MB (v1.18). — [ONNX Runtime mobile docs](https://onnxruntime.ai/docs/tutorials/mobile/)
- shubham0204/Sentence-Embeddings-Android (Apache-2.0): Kotlin library on Maven Central using ONNX Runtime plus a Rust HF tokenizer; supports all-MiniLM-L6-v2, bge-small-en-v1.5, snowflake-arctic-embed-s and Model2Vec static embeddings; needs NDK r27c, 16 KB page-size support added June 2025; no latency numbers. — [GitHub](https://github.com/shubham0204/Sentence-Embeddings-Android)
- ExecuTorch: no Android bge/MiniLM embedding example found; Software Mansion hosts a pre-exported multi-qa-MiniLM-L6-cos-v1 .pte (XNNPACK) for React Native ExecuTorch. — [HF Software Mansion repo (via search)](https://huggingface.co/software-mansion/react-native-executorch-multi-qa-MiniLM-L6-cos-v1/blob/refs%2Fpr%2F1/README.md?code=true)
- EmbeddingGemma 2 launch lists MediaPipe, LiteRT, transformers.js/WebGPU, llama.cpp (GGUF), Ollama, LM Studio, MLX, vLLM. — [Google blog](https://blog.google/innovation-and-ai/technology/developers-tools/embeddinggemma-2/)
- LiteRT accelerator caveats: Qwen3-Embedding page shows classic TFLite GPU delegate was slower than CPU (only 108/3264 nodes on GPU), while the newer CompiledModel API put all nodes on GPU and was much faster; NPU needs ahead-of-time compiled per-SoC artifacts (not distributed). — [Qwen3-Embedding LiteRT card](https://huggingface.co/litert-community/Qwen3-Embedding-0.6B-LiteRT)

### Inferences
- Lowest-effort migration: stay on MediaPipe TextEmbedder, swap the .task/.tflite asset for EmbeddingGemma, add `TextFormatContext` (query vs document task types), keep the Kotlin code path otherwise.
- For a tiny English-only fallback (bge-small / arctic-s), ONNX Runtime with int8 on CPU EP is the better-documented route; tokenizer (WordPiece) must be shipped and handled natively (the Sentence-Embeddings-Android library does this).
- NPU acceleration is attractive (about 8-18 ms) but fragmentation across SoCs makes CPU/XNNPACK the only portable baseline; GPU RSS (about 760 MB) is a memory risk.
- The 200 MB model asset roughly doubles-to-triples the APK/asset footprint vs today; consider on-demand asset delivery (Play Asset Delivery or first-run copy).

### Gaps
- Could not read the official AI Edge RAG SDK page directly (404 on one URL; details via search summary only), so SDK vector-store and license status are unverified.
- No sourced ExecuTorch or llama.cpp Android embedding latency numbers.
- MediaPipe Text Embedder deprecation status not stated on the pages read.

## 3. Matryoshka truncation and quantization: quality loss, and implications for storage and the Hamming prefilter

### Takeaway
EmbeddingGemma loses only about 1.3 points (English v2) at 256-d and about 3 points at 128-d; int8 scalar quantization of vectors costs about 3% relative retrieval (recoverable with rescoring), and binary costs about 4-8% relative (about 2-3 MTEB points in jina's test) and is well suited to a Hamming prefilter followed by rescoring.

### Cited Findings
- EmbeddingGemma v1 English v2 mean: 69.67 (768) / 69.18 (512) / 68.37 (256) / 66.66 (128); Multilingual v2: 61.15 / 60.71 / 59.68 / 58.23. — [HF card](https://huggingface.co/google/embeddinggemma-300m)
- EmbeddingGemma 2 English v2: 68.46 / 68.41 / 67.78 / 65.68; multilingual 61.36 / 61.17 / 60.41 / 57.89. Google claims up to 6x storage reduction. — [HF card](https://huggingface.co/google/embeddinggemma-2), [Google blog](https://blog.google/innovation-and-ai/technology/developers-tools/embeddinggemma-2/)
- nomic-embed-text-v1.5 MTEB overall: 62.28 (768), 61.96 (512), 61.04 (256), 59.34 (128), 56.10 (64). — [HF card](https://huggingface.co/nomic-ai/nomic-embed-text-v1.5)
- Embedding quantization on mxbai-embed-large-v1 (MTEB retrieval NDCG@10 baseline 54.39): int8 no rescoring 97% retained (52.79); int8 with rescoring about 99%; binary no rescoring 92.53%; binary with rescoring 96.45%. Binary gives 32x smaller storage and 15-46x faster search; int8 4x smaller and 3-4.8x faster. — [HF embedding-quantization blog](https://huggingface.co/blog/embedding-quantization)
- jina-v5 ablation (Qwen3-0.6B backbone): binary quantization costs 1.9 MTEB points (64.50 to 62.60) and 2.51 RTEB points with a spread-out (GOR) loss; 3.08 / 3.92 without it. The paper says retrieval declines noticeably below 256 dims. — [jina-v5 paper](https://arxiv.org/html/2602.15547v2)
- Weight quantization (separate from vector quantization): EmbeddingGemma QAT int4/mixed loses about 0.4-0.5 point vs bf16 baseline (see Q1). — [HF card](https://huggingface.co/google/embeddinggemma-300m)

### Inferences
- Storage math: 768-d float32 = 3 KB/doc (30 MB at 10k docs, 300 MB at 100k); 256-d int8 = 256 B/doc; 768-bit binary = 96 B/doc. Even full float32 at tens of thousands of docs is modest; truncation mainly helps brute-force search speed, not disk.
- Recommended storage: keep 256-d (or 512-d) truncated, re-normalized float/int8 for the final cosine score, and derive a binary (sign) code from the same vector for the existing Hamming prefilter, then rescore the survivors with int8/float. Note that sign-binarizing an MRL-truncated vector at 128-256 bits will be lossier than the 1024-d binary numbers above; test recall of the prefilter on your own held-out set.
- For corpora of 100 to ~50k short docs, a brute-force float scan (50k x 256 dims) is cheap; the Hamming prefilter may be unnecessary unless latency is measured to be a problem.

### Gaps
- No sourced numbers for binary quantization of EmbeddingGemma or bge-small specifically (the numbers above are from mxbai-large and a jina ablation).
- No sourced numbers for MRL truncation of bge-small (it is not MRL-trained).

## 4. Query/document prefix conventions and their effect

### Takeaway
Most modern retrievers are asymmetric and expect prefixes; the exact string differs per model, and the app must apply them (EmbeddingGemma through `TextFormatContext`). Missing prefixes degrade quality for e5, nomic and EmbeddingGemma; bge v1.5 and bge-m3 are tolerant.

### Cited Findings
- EmbeddingGemma v1: query `task: {task description} | query: {content}` (default `task: search result`); document `title: {title | "none"} | text: {content}`. — [HF card](https://huggingface.co/google/embeddinggemma-300m)
- EmbeddingGemma 2: query `task: search result | query: {query}`; document `title: {title} | text: {content}` or `title: none`. — [HF card](https://huggingface.co/google/embeddinggemma-2)
- bge-small-en-v1.5: query instruction "Represent this sentence for searching relevant passages:" recommended for short queries retrieving long docs; passages never need it; without it v1.5 degrades only slightly. — [HF card](https://huggingface.co/BAAI/bge-small-en-v1.5)
- bge-m3: no query instruction needed. — [HF card](https://huggingface.co/BAAI/bge-m3)
- arctic-embed: query prefix only ("Represent this sentence for searching relevant passages: "). — [HF card](https://huggingface.co/Snowflake/snowflake-arctic-embed-xs)
- multilingual-e5: "query: " and "passage: " prefixes; mirrored card says omitting them degrades performance. — [mirrored card (via search)](https://huggingface.co/maiyad/multilingual-e5-small)
- nomic-embed-text-v1.5: must include `search_query:` / `search_document:` prefix. — [HF card](https://huggingface.co/nomic-ai/nomic-embed-text-v1.5)
- jina-v5: "Query:" / "Document:" prefixes for asymmetric retrieval. — [jina-v5 paper](https://arxiv.org/html/2602.15547v2)
- all-MiniLM-L6-v2: no prefixes, symmetric sentence/short-paragraph encoder. — [HF card](https://huggingface.co/sentence-transformers/all-MiniLM-L6-v2)
- One search summary says skipping EmbeddingGemma prompts can hurt quality (no magnitude given). — [EmbeddingGemma overview (via search)](https://developers.googleblog.com/en/introducing-embeddinggemma/)

### Inferences
- Store raw text and the model/prefix version; a prefix change requires re-embedding the corpus just like a model change.
- For OCR'd docs with no real title, use `title: none`; passing a note title or filename when it exists may help (untested).

### Gaps
- No quantified before/after prefix ablation for these models was found.

## 5. On-device rerankers and late interaction: models, latency for top 20-30, and gains over hybrid retrieval

### Takeaway
No measured phone latency for any cross-encoder was found. Tiny cross-encoders (22-70M) are plausible on a phone for 20-30 pairs; bge-reranker-v2-m3 (0.6B) is not on mid-range CPU. Published gains from reranking over hybrid retrieval exist (Anthropic: 49% to 67% fewer failures) but with a large cloud reranker, so the gain from a tiny English reranker on personal notes is unproven.

### Cited Findings
- jina-reranker-v1-tiny-en: 33M params, Apache-2.0, 8,192 tokens, BEIR nDCG@10 48.54 vs ms-marco-MiniLM-L-6-v2 48.64, bge-reranker-base 47.89, jina-reranker-v1-turbo-en 49.60, jina-v1-base-en 52.45. — [HF card](https://huggingface.co/jinaai/jina-reranker-v1-tiny-en)
- mxbai-rerank-xsmall-v1: 70.8M params, Apache-2.0, BEIR (11 datasets, Pyserini) NDCG@10 43.9 vs Lucene BM25 38.0 and bge-reranker-base 41.6; ONNX tag and quantized variants. — [HF card](https://huggingface.co/mixedbread-ai/mxbai-rerank-xsmall-v1)
- cross-encoder/ms-marco-MiniLM-L6-v2: 22.7M params, Apache-2.0, TREC DL19 NDCG@10 74.30, MS MARCO dev MRR@10 39.01, 1,800 docs/s on a V100 GPU (no CPU figure). — [HF card](https://huggingface.co/cross-encoder/ms-marco-MiniLM-L6-v2)
- bge-reranker-v2-m3: 0.6B params (F32 safetensors), Apache-2.0, multilingual (based on bge-m3), max_length 512 in examples; benchmark results only as images; no ONNX mentioned. — [HF card](https://huggingface.co/BAAI/bge-reranker-v2-m3)
- Latency data points: a 0.6B cross-encoder reranking top-5 of 20 candidates took 5,754 ms and 1,184 MB peak on a Mac Mini (GRATING paper, via search). — [arXiv 2510.15620 (via search)](https://arxiv.org/html/2510.15620v1). A same-size embedding model, Qwen3-Embedding-0.6B, ran 2,077 ms per 128-token input on Pixel 8a CPU. — [LiteRT card](https://huggingface.co/litert-community/Qwen3-Embedding-0.6B-LiteRT). Qualcomm lists MiniLM-v2 (embedding model, not a reranker) at about 1.2 ms (8 Gen 3) on the NPU. — [Qualcomm MiniLM-v2 (via search)](https://huggingface.co/qualcomm/MiniLM-v2)
- A forum claim that the MiniLM cross-encoder runs in <5 ms on any phone has no device/quantization details and is unreliable. — [HF discussion (via search)](https://discuss.huggingface.co/t/on-device-sentence-embeddings-with-all-minilm-l6-v2-in-android/94841)
- Reranking gain evidence: top-20 chunk retrieval failure rate 5.7% (embeddings), contextual embeddings 3.7% (35% reduction), plus contextual BM25 hybrid 2.9% (49%), plus Cohere reranker (top 150 reranked to 20) 1.9% (67%). — [Anthropic contextual retrieval](https://www.anthropic.com/news/contextual-retrieval)
- Late interaction: answerai-colbert-small-v1 (33.4M, Apache-2.0, 96-d per token) BEIR average 53.79 vs bge-small-en 51.68 and ColBERTv2 50.02. — [HF card](https://huggingface.co/answerdotai/answerai-colbert-small-v1)
- mxbai-edge-colbert-v0: 17M and 32M variants, beats ColBERTv2 on BEIR per abstract, aimed at running locally; model license not stated on the page. — [arXiv 2510.14880](https://arxiv.org/abs/2510.14880)
- MUVERA: Fixed Dimensional Encodings turn multi-vector retrieval into single-vector MIPS; on BEIR about 10% higher recall with 90% lower latency than prior SOTA multi-vector implementations; no memory claims. — [arXiv 2405.19504](https://arxiv.org/abs/2405.19504)

### Inferences
- A 22-70M cross-encoder at about 128-256 tokens x 20-30 pairs is roughly in the range of 100-1000 ms on a mid-range CPU with int8; this is an estimate by analogy, not a measurement. A 0.6B reranker at 2 s per pair on a Pixel 8a-class CPU would take about 40-60 s for 20-30 pairs: infeasible.
- Tiny cross-encoders are English/web-search-trained (MS MARCO). On personal notes, bills and OCR text (domain shift, noisy OCR, future multilingual) the gain could be small or even negative; a better embedding model likely delivers more than adding a reranker.
- Late interaction (ColBERT-style) is feasible in storage terms for short docs (about 50 tokens x 96 dims x 1 byte is about 5 KB/doc, about 50 MB at 10k docs) but needs a custom MaxSim implementation and ONNX export; as a reranker over top-30 it avoids a full multi-vector index and MUVERA. It is English-only in the models found. This is more engineering than a drop-in embedding swap.
- The Anthropic result is the best evidence that rerank-after-hybrid helps, but it used a strong cloud reranker and large corpora; it should not be read as expected gain for MiniLM-class rerankers.

### Gaps
- No measured on-device (Android) latency found for any of: ms-marco MiniLM, jina-reranker-tiny/turbo, mxbai-rerank-xsmall, bge-reranker-v2-m3, ColBERT-small.
- No measured gain of tiny rerankers on top of hybrid (dense + BM25 + RRF) for personal-notes-style corpora.
- jina-reranker-v1-tiny/turbo are English-only (v1); no small permissive multilingual reranker was identified or verified.
- mxbai-edge-colbert model license and BEIR/LongEmbed numbers not verified.

## 6. How does the current USE 100-d model compare?

### Takeaway
No head-to-head benchmark of the MediaPipe USE against these models was found. The only on-device evidence is that USE is 20x faster than EmbeddingGemma (10 ms vs 200 ms) but is a dual encoder trained on question-answer data and designed for semantic similarity, which explains the paraphrase and asymmetric-query failures observed.

### Cited Findings
- MediaPipe lists USE as float32, three string inputs, "dual encoder architecture ... trained on various question-answer datasets"; documented purpose is similarity. CPU 10 ms (S26 Ultra, 4 threads) vs EmbeddingGemma 200 ms. — [Text Embedder guide](https://developers.google.com/edge/mediapipe/solutions/text/text_embedder)
- An earlier version of that page quoted 18.21 ms CPU on a Pixel 6 for USE. — [Text Embedder guide (via search)](https://developers.google.com/edge/mediapipe/solutions/text/text_embedder/index)
- The BEIR toolkit includes a USE-QA evaluation script, but I found no published USE-QA BEIR/MTEB retrieval numbers. — [BEIR PyPI (via search)](https://pypi.python.org/project/beir/1.0.0/)

### Inferences
- A 100-d vector (if it is indeed 100-d) has about 4-8x less capacity than 384-768-d retrievers and USE was not trained with hard-negative retrieval objectives or instruction/task prompts. Paraphrases that share no words ("sleeping near the beach" vs "Seaside Cottage, Goa Airbnb") and short-query-to-structured-doc matches are exactly where sentence-similarity dual encoders without retrieval fine-tuning fail, and with 150 distractors the correct doc is outranked. This is reasoning, not a measured result.
- The earlier local result ("who fixes leaking taps" finds Plumber Raju at rank 5) is consistent with this; a retrieval-trained model with a query prefix should rank it near 1, but this needs a local A/B on the 150-doc held-out set before committing.

### Gaps
- The "100-d" output size of the bundled USE model was not confirmed from the MediaPipe docs.
- No MTEB/BEIR score for the MediaPipe USE; to benchmark it, run the existing held-out suite against candidates directly.

## 7. Recommendation, expected gain, and migration cost

### Takeaway
Switch the single dense model to EmbeddingGemma (use v1 300M immediately via MediaPipe Text Embedder because its LiteRT artifacts and phone numbers are verified; evaluate EmbeddingGemma 2 text-270M, Apache 2.0, once its LiteRT files are confirmed), store 256-d truncated vectors, and do not add a reranker in the first step. Keep bge-small-en-v1.5 (ONNX int8, about 33M, MIT) as the low-end-device/English-only fallback.

### Cited Findings
- All figures behind this recommendation are cited above: EmbeddingGemma size/latency ([litert-community card](https://huggingface.co/litert-community/embeddinggemma-300m)), MediaPipe API support ([Text Embedder guide](https://developers.google.com/edge/mediapipe/solutions/text/text_embedder/android)), MRL/quant losses ([HF card](https://huggingface.co/google/embeddinggemma-300m)), bge-small ([HF card](https://huggingface.co/BAAI/bge-small-en-v1.5)), license issues (jina CC BY-NC: [HF card](https://huggingface.co/jinaai/jina-embeddings-v5-text-nano); EmbeddingGemma 1 Gemma license: [HF card](https://huggingface.co/google/embeddinggemma-300m); EmbeddingGemma 2 Apache 2.0: [HF card](https://huggingface.co/google/embeddinggemma-2)).
- Reranking gain evidence is from [Anthropic](https://www.anthropic.com/news/contextual-retrieval) (cloud reranker only).

### Inferences
- Why EmbeddingGemma: best-supported combination of (a) retrieval-trained 768-d embeddings with explicit query/document prompts, (b) multilingual coverage for the "multilingual later" requirement, so one model and no second migration, (c) ready-made MediaPipe/LiteRT path on top of the stack already in the app, (d) MRL 256-d at about 1.3 points loss, (e) about 180 MB asset and about 110-170 MB RSS on CPU.
- Gemma license (v1) is custom, not OSI-permissive; it permits commercial use with use-policy conditions, but that should be checked by the owner. EmbeddingGemma 2 would resolve this if its Apache 2.0 status holds (Google blog and HF card say Apache 2.0, MediaPipe page says Gemma license; check the actual LICENSE file in the repo you download).
- Expected gain: a large improvement on the paraphrase/asymmetric failures versus USE (the main failure mode here), most visible as the correct doc moving from rank 5 or missing into the top 1-3. A specific percentage cannot be sourced; measure on the existing held-out suite and 150-distractor set. Reranking would add a smaller increment on top and is not recommended until the new dense model is measured.
- Migration cost: every stored item must be re-embedded (different model, dimension and prefix scheme; vectors are not interchangeable). At about 66-170 ms per doc on a flagship CPU (seq 256-512) and maybe 2-4x that on mid-range, 10k docs is roughly 11-30 min flagship and up to about 1-2 hours mid-range; hundreds of docs take under a minute or two. Plan: run as a background/foreground-service job (WorkManager, charging/idle), tag each row with embedding model id + prefix version, dual-write while migrating, keep USE vectors and BM25/RRF until the new column is complete, then flip and drop the old column. These time figures are estimates from the cited flagship numbers.
- Reranker decision: if after the swap hybrid still misses on a measured set, add a small English cross-encoder (jina-reranker-v1-tiny-en or ms-marco-MiniLM-L6) over the top 20-30 behind a flag and gate on a device-measured latency budget; skip bge-reranker-v2-m3 (0.6B) on phones. Late-interaction (ColBERT-small) is a later option, not a first step.

### Gaps
- No measured numbers on this app's actual held-out suite; the real gain must be validated by running USE, EmbeddingGemma 300M (and optionally bge-small, EmbeddingGemma 2) through it.
- No mid-range Android device benchmark for any recommended model.
- Legal read of the Gemma license and the Apache vs Gemma conflict for EmbeddingGemma 2 is unresolved.
