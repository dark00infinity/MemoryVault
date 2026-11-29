# Fix the embedder's blind spot, then verify answers

**MemoryVault's next accuracy gain probably does not come from a new model. It comes from two problems in the current pipeline and from runtime features that are already shipped but unused.** The first problem is a likely bug. The MediaPipe EmbeddingGemma task file the app downloads embeds at most **512 tokens**. Measured with the real tokenizer, that is only about **935 characters of bill-style text and about 1,200 of Hindi**, while the chunker makes 2,000-4,400-character chunks. The dense vector therefore probably never sees most of a bill. The keyword path and rank fusion hide this behind a 98-99% top-5 score. The second problem is measurement. On the Galaxy S24 the app answers **213 of 232** locked questions, with **35 of 41 near-misses** correct. With only six near-miss failures left, a change has to fix **all six and break nothing** before an exact paired test can call it an improvement, so nothing aimed at near-misses can be proven until that group grows to about 120.

Several fixes are within reach without a new model:

- The pinned LiteRT-LM 0.16.0 already ships grammar-constrained decoding. That lets the 2B model label pre-numbered values instead of writing them, which addresses the format drift that sank the fact-card spike.
- A small, independent, question-conditioned entailment checker is the best-supported fix for near-misses, which same-model checks failed to catch.
- Ingestion discards text the phone could read for free: PDF text layers, full-resolution pixels and Devanagari.

Three blockers for a launch users would love remain:

- There is no share-sheet capture.
- A 2.6 GB download fails the way peer apps' downloads fail.
- A security blind spot: `AnswerVerifier` cannot tell a hallucinated value from one planted by a hostile file.

"First of its kind" is defensible only as a combination on Android: offline, no account, answers proven at span level. Google's own Gallery app already ships on-device semantic search of photos.

**Evidence limits.** These apply to every claim below:

- Each research track was limited to roughly three web searches per turn.
- Many papers were read only as abstracts.
- Some sources could not be reached: Play Store reviews, Reddit/HN, RevenueCat, RAM-share data, NVD, Google Patents, and several product sites (Samsung, Apple, Nothing, wearables).
- **Nothing was timed on the developer's phones.** Every latency below comes from someone else's device, usually a Galaxy S26 Ultra, or is arithmetic.

Novelty statements are provisional throughout. Where the notes found nothing, this report says so as a gap, not as evidence of absence.

**Corrections applied to the notes:**

- **EmbeddingGemma 2 was released on 6 October 2026.** The notes give September and 28 October, and both are wrong. Google describes it as a 740M-parameter, natively multimodal Gemma 4-architecture model under Apache 2.0, with an 8,192-token context and about 191 MB of active RAM for the text-only weights (about 567 MB for the full model on a Pixel 11 Pro) ([Gemma releases](https://ai.google.dev/gemma/docs/releases)). The notes' "270M text model, 164.6-165 MB file" figures are **unverified** and are reported only as the notes' claim.
- **Google AI Edge Gallery 1.0.20 (6 October 2026) already ships on-device photo search with EmbeddingGemma 2** ("Instant Media Search") ([Gallery](https://github.com/google-ai-edge/gallery)).

This report supersedes the interim version, which covered only the grounding and security tracks.

## Two defects sit underneath the 92% score

### The dense embedder probably reads less than half of a bill

Google's MediaPipe Text Embedder guide states that the provided EmbeddingGemma task file "uses a maximum sequence length of 512 tokens". The model weights accept 2,048 tokens ([MediaPipe text embedder](https://developers.google.com/edge/mediapipe/solutions/text/text_embedder); [EmbeddingGemma 300m](https://huggingface.co/google/embeddinggemma-300m)). MemoryVault downloads exactly that file from `.../embedding_gemma/int4int8/latest/embedding_gemma.task` (repo, `EmbeddingModelManager.kt`).

The retrieval track counted tokens with the real EmbeddingGemma tokenizer ([onnx-community tokenizer](https://huggingface.co/onnx-community/embeddinggemma-300m-ONNX)), including the document prefix. The texts were synthetic, not the user's corpus:

- English prose: 4.39 characters per token.
- A receipt-style bill full of numbers and IDs: **1.85**.
- Hindi: **2.35**.

At 512 tokens that is about 2,270, **935** and **1,200** characters respectively.

The chunker targets 2,000 characters and re-splits only pieces over 4,000. It also prepends the last 20% of the previous chunk to every later chunk (repo, `Chunker.kt`: `targetChars = 2000`, `minChars = 600`, `overlapRatio = 0.2`, re-split above `targetSize * 2`). The consequences depend on where the chunk falls:

- **A single-chunk 1,500-character bill:** the vector covers roughly the first 935 characters.
- **A later chunk:** about 400 of those 935 characters are the previous chunk's tail.
- **Where the answer often sits:** due dates and totals near the bottom of a bill are the text most likely to be cut. This is an inference about layout, not a measurement.

One open-source app hit the same silent truncation with EmbeddingGemma and recommends sizing chunks in tokens ([kenjaku #137](https://github.com/tpierrain/kenjaku/issues/137)). **It is unverified whether MediaPipe truncates silently or rejects long input**, so this is a likely bug, not a confirmed one.

The bug would not show in the headline numbers. The keyword path indexes the full text, and reciprocal rank fusion lets a keyword hit cover for a dense miss, so top-5 retrieval stays at 166-167 of 168. Where it hurts:

- **Paraphrase questions**, which have no keyword overlap.
- **The spell-corrected dense ranking.**
- **Abstention.** Content that is absent from the vector looks absent from the document.

**The diagnostic takes half a day.** For about 50 items, compare `embed(full chunk)` with `embed(first N characters)` for N = 800, 1,000, 1,500 and 2,000. A cosine plateau near 935 characters on bills confirms truncation. Also run the tokenizer offline over the exported chunk text to count how many indexed chunks exceed 512 tokens.

**The fix costs two to four days plus a background re-embed:**

1. Size chunks by script and digit density, at about 900 characters for digit-heavy OCR text, 1,100 for Devanagari and 2,000 for Latin prose. MediaPipe's Java API exposes no tokenizer.
2. Stop prepending overlap to the text that gets embedded, but keep it in the context given to the LLM.
3. Put a short deterministic `title | type | date` prefix inside the token budget.

The alternative, EmbeddingGemma 2's longer signatures, sits behind a toolchain upgrade (see the runtime section). It also costs more: the earlier embeddings notes recorded EmbeddingGemma v1 on a Galaxy S25 Ultra CPU at about **169 ms per chunk at 512 tokens and 549 ms at 1,024**, so 512-token chunks are also the cheaper ones to index.

Smaller chunks change what reaches the reader. Five 900-character chunks carry less than five 2,000-character ones. The right pattern is "embed small, return the parent", which also fits the field-key index below.

### The near-miss group can no longer show improvements

The surviving errors are fluent answers taken from a related item: a class teacher from a Spanish class, a blood group from a driving licence (repo, README). The README's phone figure of **35 of 41** comes with a warning. A refusal example was added to the prompt after its failures were seen, so it is not a clean measurement. The README also records why same-model fixes failed:

- Quote-then-answer in one call dropped the held-out set to 69 of 89.
- A yes/no relevance call refused 13 of 75 answerable questions.
- Line voting failed because "the model picks the same wrong line every time".
- Small SQuAD readers used as a veto would have refused 38-44% of answerable questions to catch 2 of 6 near-miss errors.

The published evidence agrees that prompting cannot close this gap. In GRAB-RAG, 3.8-8B models given explicit abstention prompts still answered **41.6%** of misleading-context questions, and **63%** of those answers echoed the planted entity ([GRAB-RAG](https://arxiv.org/abs/2608.22228)).

Exact McNemar arithmetic, computed for this report, shows the limit of the current set:

| Set (S24, LiteRT-LM) | Score | Wilson 95% interval |
|---|---|---|
| Locked 232 | 213 (91.8%) | 87.6-94.7% |
| Held-out 89 | 81 (91.0%) | 83.3-95.4% |
| First set 83 | 80 (96.4%) | 89.9-98.8% |
| Near-miss 41 (inside locked) | 35 (85.4%) | 71.6-93.1% |
| Near-miss at 120, same rate | 102 (85.0%) | 77.5-90.3% |

Fixing six of six with no new failures gives p = 0.031. Five of six gives p = 0.0625, and six fixed with one broken gives 0.125. A change that fixes 10% of near-miss items reaches significance 22% of the time at n = 41 and **98% at n = 120**. Run-to-run spread is already one to three questions on the held-out and locked sets (212-214 on the locked set), partly because sampling runs at temperature 0.3.

The order of work follows from this:

1. **Grow the near-miss group to at least 120.** Use same-entity, different-attribute edits of answerable questions, plus UAEval4RAG's Out-of-Database, False-presupposition and Underspecified categories ([UAEval4RAG](https://arxiv.org/abs/2412.12300)).
2. **Freeze a must-pass core of about 50 items.**
3. **Keep the locked 232 untouched.**

The grounding track sizes the full ~300-question build at about two weeks. The near-miss part alone takes three to five days.

## The runtime already holds the next accuracy tools

### Constrained decoding is in the pinned runtime, and the app does not use it

The runtime track checked the tagged LiteRT-LM v0.16.0 Kotlin source. It already contains:

- `ConversationConfig.enableResponseFormat`, which "initializes the constraint provider LLGuidance".
- A per-message `responseFormat` taking `ResponseFormat.json(schema)` or `ResponseFormat.regex(pattern)`.
- Per-conversation `loraConfig`.
- `ExperimentalFlags.enableSpeculativeDecoding` and `enableBenchmark`.
- `BenchmarkInfo`, which reports time-to-first-token and prefill/decode rates.

Sources: [ResponseFormat.kt v0.16.0](https://github.com/google-ai-edge/LiteRT-LM/blob/v0.16.0/kotlin/java/com/google/ai/edge/litertlm/ResponseFormat.kt); [Config.kt v0.16.0](https://github.com/google-ai-edge/LiteRT-LM/blob/v0.16.0/kotlin/java/com/google/ai/edge/litertlm/Config.kt). A search of the app found none of these in use (repo). This answers the interim report's open question about whether 0.16.0's Kotlin layer can reach LLGuidance. It still has to be exercised on the S24: the local Gradle cache could not be inspected to confirm the binary.

Two uses follow:

- **Per-item YES/NO judgements.** The app's dated-list answers depend on these. `ResponseFormat.regex("(YES|NO)")` removes format drift and parse failures at almost no cost.
- **Span-pointer fact extraction.** This is the more important use, covered in the next subsection.

What is *not* exposed matters as much. There is no logprob, logit or scoring call in the Kotlin sources of v0.16.0, v0.18.1 or main ([LiteRT-LM tree](https://github.com/google-ai-edge/LiteRT-LM/tree/main/runtime/components)). Semantic-entropy probes, attention-head uncertainty and context-aware decoding are therefore blocked on the phone. Google committed a C++ `DecisionEngine` header on 28 October 2026. It returns "calibrated probability" for Boolean and choice questions over a shared prefill. Only the header exists, with no implementation or Kotlin binding ([decision_engine.h](https://github.com/google-ai-edge/LiteRT-LM/blob/main/runtime/engine/decision_engine.h)), so it counts as an announcement, not a feature.

### A toolchain wall stands between the app and the next four features

The README records that LiteRT-LM 0.17 and later are built with Kotlin 2.4, which the project's Kotlin 2.3 and Hilt cannot read, and that is why the app is pinned at 0.16.0 (repo). Four features in the notes sit behind that wall:

- **Prefix caching via `Conversation.clone()`.** It was merged on 21 October with "available in the next release" ([LiteRT-LM #3824](https://github.com/google-ai-edge/LiteRT-LM/issues/3824)).
- **EmbeddingGemma 2 through the LiteRT-LM `EmbeddingEngine`**, which arrived in 0.18.0 ([releases](https://github.com/google-ai-edge/LiteRT-LM/releases)).
- **GPU logit masking for faster constrained decoding**, which v0.19.0 (2 November 2026) adds ([releases](https://github.com/google-ai-edge/LiteRT-LM/releases)).
- **Any future `DecisionEngine` binding.**

The runtime note recommends upgrading to the next release "after a device regression pass". The notes do not connect that advice to the Kotlin 2.4 block. **The upgrade is therefore a project of its own** with unknown effort. My estimate is about a week, and its risk includes the minor-version regressions the earlier runtime notes documented.

### Fact extraction can be made hallucination-proof by construction

The earlier fact-card spike produced 116 cards. 88 passed the verbatim guard, and the expected value was recovered for 51 of 54 questions. It ran at **3.7 s per chunk**, the model "often wrote label and value on separate lines", and label accuracy was never measured (repo, README). The document track's design fixes all three failures with the shipped grammar API:

1. Deterministic code finds candidate values (amounts, IDs, phone numbers, the dates already in `chunk_dates`) and numbers them inline as `[V1] 1,234.00`.
2. Gemma 4 E2B emits only `{doc_type enum, facts:[{role enum, value: "V1".."Vn"}]}` under a JSON schema whose `value` enum is generated per item.
3. Code copies the value verbatim.

Values cannot be invented, the format cannot drift, roles form a closed set with measurable accuracy, and output shrinks to about 8-10 tokens per fact. The prompt must still carry explicit null and no-reuse rules. In a strict 50-receipt CORD study, Qwen2.5-VL-3B with a naive prompt scored **49.5%, below a 54% always-null baseline**, and invented values for 88% of empty fields; field definitions plus null and no-reuse rules lifted it to **86.0%** ([llm-doc-extraction-eval](https://github.com/ricca200xx/llm-doc-extraction-eval), single non-peer-reviewed study).

The near-miss problem is the same failure mode: the model fills a slot that is absent. The resulting `facts` rows give "which bills are due this week" a typed `due_date` role, and give reminders a source line to show.

Leave vision models out of field extraction. On UNIKIE-BENCH, SmolVLM2-2.2B averaged **23.7** on constrained key-value extraction against 82.4 for Gemini-3-Pro ([UNIKIE-BENCH](https://arxiv.org/html/2602.07038)).

### Index facts as extra keys, not replacement text

LongMemEval is the most directly transferable personal-memory result. Indexing extra fact keys while still returning the original text raised recall@k by **9.4%** and QA by **5.4%**. Replacing stored values with extracted facts *lowered* QA "due to information loss" ([LongMemEval](https://arxiv.org/html/2410.10813)).

A September 2026 study found that the memory writers in mem0, Graphiti and Letta flatten tense. "I am driving a Peugeot" becomes "The user drives a Peugeot", and this held in all 11 configurations tested ([LAPSE](https://arxiv.org/abs/2609.36457)). MemoryVault already answers from original spans, which is the better design on this point.

The retrieval track's recommended near-miss change follows: a field-key index of short `label: value` keys pointing to the parent chunk, stored at 256-d. The best key score and a field-type match then become abstention features. Smart chunking is not worth it here:

- Late chunking cannot run on pooled-only APIs and *lowered* Stella-V5 NDCG@5 from 0.630 to 0.503 in an independent test ([2504.19754](https://arxiv.org/html/2504.19754)).
- Contextual summaries would cost one LLM call per chunk, the same cost that killed the fact cards.

### An independent checker is the best-supported near-miss fix

Encoder-size fact-checkers now nearly match 7B models:

- **FactCG-DeBERTa-v3-large:** 77.2 balanced accuracy on LLM-AggreFact, against 77.4 for Bespoke-MiniCheck-7B (single runs, dynamic threshold) ([FactCG](https://arxiv.org/abs/2501.17144)).
- **LettuceDetect (ModernBERT, MIT, 150M/396M):** flags unsupported answer tokens at **79.22%** example-level F1 on RAGTruth ([LettuceDetect](https://arxiv.org/abs/2502.17125)).

GRAB-RAG's P4 policy runs NLI over each passage against the hypothesis "the answer to <question> is <answer>". It recovered the coverage that self-consistency checks threw away. Its known failure, parametric memory agreeing with a misleading passage, largely disappears on private data, because no public model knows the user's electricity bill. That is my inference and the strongest argument in the grounding track.

Three cautions apply:

- **Keep the digit check.** MiniCheck-7B scored only **46.0 on prices and maths claims** ([Paladin-mini](https://arxiv.org/abs/2506.20384)).
- **Conformal guarantees break under distractors**, which fusion produces by design ([2603.16817](https://arxiv.org/abs/2603.16817)). Use calibration to set thresholds, not as a guarantee.
- **The 38-44% false-rejection result from the BERT-reader veto** is exactly the failure to watch for.

No verifier has a published phone latency. Footprint (about 150-450 MB int8) and latency (0.1-0.6 s on an S24) are estimates. ModernBERT's route to Android is probably ONNX Runtime and is unverified.

**A zero-cost check should run first.** Map the question's asked slot (due date, amount, phone, person) to a type, and require a token of that type near the entity in the cited chunk. **One ablation is free.** DeclineCraft found that adding query rewriting and reranking lowered correct abstention for all 12 models tested (abstract only) ([DeclineCraft](https://arxiv.org/abs/2610.28340)), and MemoryVault fuses LLM-expanded and spell-corrected rankings. Switching those off on the near-miss questions tests whether retrieval is manufacturing near-misses.

### Keep Gemma 4 E2B and tune the runtime around it

No 2025-2026 source evaluates Gemma 4 E2B on grounded QA or abstention, so model choice must be settled on the app's own sets. **E4B is clearly stronger**: MMLU-Pro 69.4% vs 60.0%, and OmniDocBench edit distance 0.181 vs 0.290 ([Gemma 4 card](https://ai.google.dev/gemma/docs/core/model_card_4)). It is also much heavier. On an S26 Ultra CPU it needs 3,283 MB with a 5.3 s TTFT, against 1,733 MB and 1.8 s for E2B ([E4B card](https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm); [E2B card](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm)). That limits it to an opt-in "accurate mode" on 8 GB+ phones with a working GPU.

Accept any model swap only if it gains more than about four locked-set questions without adding false answers. Avoid Qwen3.5-2B in non-thinking mode, which scores 61.2 on IFEval ([Qwen3.5-2B](https://huggingface.co/Qwen/Qwen3.5-2B)).

Several runtime steps are cheap:

- **Test temperature 0.** The app samples at 0.3, Google recommends 1.0/0.95/64 for general use, and a RAG-tuned small model recommends greedy decoding ([LFM2-1.2B-RAG](https://huggingface.co/LiquidAI/LFM2-1.2B-RAG)). Greedy decoding should also narrow the run-to-run noise that blurs every A/B test (inference).
- **Enable MTP speculative decoding on GPU only.** It raised E2B GPU decode from 51.5 to 66.5-91.7 tok/s on an S26 Ultra but slowed some CPU tasks ([E2B card](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm)).
- **Move "Today is …" after the static instructions** so the prefix stays byte-identical, which any future cache needs.
- **Trim the in-prompt examples** whose literal values leaked into answers.
- **Drop llama.cpp from the shipped APK.** At 25-53 s per answer against 3.8 s for LiteRT-LM CPU, it is not a usable fallback; the extractive answer already covers total failure. Keep it as a desktop harness on the RTX 3060.

**Do not pursue NPU work.** Google publishes no Gemma 4 E2B NPU build for Snapdragon 8 Gen 3, Exynos or MediaTek ([E2B files](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/tree/main)). Samsung's LiteRT NPU path supports only the Exynos 2500 and 2600 ([LiteRT Samsung](https://ai.google.dev/edge/litert/next/samsung)). A 2026 study found CPUs beating NPUs in prefill by up to 1.6x ([2605.27435](https://arxiv.org/abs/2605.27435)).

## Ingestion throws away text the phone could read for free

Three ingestion defects are confirmed in the code, and each fix is small:

- **PDFs.** `PdfTextExtractor` renders the first 20 pages at about 144 dpi and runs Latin OCR (repo), which discards exact digits and any non-Latin text in digital PDFs. Jetpack `androidx.pdf` reached 1.0.0-beta01 on 26 August 2026. Since alpha18 its read path is backported to minSdk 28, and `PdfDocument.getPageContent()` returns page text with bounding boxes ([androidx.pdf releases](https://developer.android.com/jetpack/androidx/releases/pdf)). PdfBox-Android, the earlier recommendation, has not released since January 2023. Use the text layer when it is substantial and OCR otherwise. This takes 2-4 days. Whether the backport behaves identically on API 29-34 is untested.
- **Downsampling.** `ImageSizing` uses power-of-two downsampling to a 3,000 px cap (repo). A 4,080 × 3,060 photo is halved to 2,040 px, which can push fine print below ML Kit's 16 px character-height guidance ([ML Kit v2](https://developers.google.com/ml-kit/vision/text-recognition/v2/android)). Re-decode at full resolution when the median box height is under about 16 px. This takes under a day.
- **Scripts.** The app loads only the Latin recognizer, yet ML Kit ships a Devanagari one (`text-recognition-devanagari`) ([ML Kit v2](https://developers.google.com/ml-kit/vision/text-recognition/v2/android)). Adding it is about a day.

Tamil and Telugu need PP-OCRv5 mobile models, which report 94.2% and 87.65% accuracy on PaddleOCR's own line-image test sets, not phone photos ([PP-OCRv5 languages](https://github.com/PaddlePaddle/PaddleOCR/blob/main/docs/version3.x/algorithm/PP-OCRv5/PP-OCRv5_multi_languages.en.md)). Bengali, Kannada, Malayalam and Gujarati have no mobile recognizer with published accuracy and should be declared unsupported.

Treat Indic scores from clean renders with suspicion. In a June 2026 test, most OCR systems scored 91-98 chrF++ on clean Devanagari renders, and nine of ten collapsed on 300 real scans ([Devanagari stress test](https://arxiv.org/html/2606.29213)). Use the ML Kit Document Scanner (GA since September 2025, about 300 KB) as the capture path for new paper documents ([Document Scanner](https://developers.google.com/ml-kit/vision/doc-scanner/android)).

Text-poor photos are a later step with two routes:

1. A Gemma 4 E2B caption at a 70-140-token visual budget, stored as a `kind=caption` chunk. Its cost is unmeasured, estimated at 1-3 s per photo on an S24.
2. EmbeddingGemma 2 image vectors in the same space as text queries.

The second route is no longer novel, because Gallery 1.0.20 ships it. It also needs the toolchain upgrade. Running the vision tower beside Gemma 4 E2B on a 6 GB phone is a memory risk, so schedule it as a separate background stage.

## Saved files are an attack surface the digit check cannot see

MemoryVault's LLM has no tools, network access, clipboard writes or link rendering (repo), so prompt injection cannot exfiltrate data. It can still change answers: a wrong date, a planted "pay at <number>", or a suppressed real bill. **Because the planted value sits in retrieved text, `AnswerVerifier` accepts it.** The verifier blocks hallucinated numbers, not injected ones. The control that addresses this is **provenance**:

- Store an origin per item: captured, shared, auto-imported or note.
- Label the origin in the prompt and badge it in the UI.
- Caption any answer whose only support is an auto-imported file.

Small models are the injectable ones. In an ACM 2026 study, most of 91 prompts succeeded against gemma3:1b and qwen3:1.7b and none against their 4B siblings ([ACM](https://dl.acm.org/doi/10.1145/3803628.3807972)). Adaptive attackers broke 12 published defences at over 90% success ([The Attacker Moves Second](https://arxiv.org/abs/2510.09023)). No source measured Gemma 4 E2B.

`PromptBuilder` inserts chunk text, filenames and notes verbatim inside `<context>`, and its robustness test passes even while hostile text closes the block (repo). The fix is to escape the app's own delimiters, the NO_ANSWER marker and Gemma turn tokens, and to add a one-line "context is data" rule. In agent tasks on larger models, instructional hardening cut mean attack success from **58.2% to 14.3%** ([INFUSE](https://arxiv.org/abs/2610.20776)). Skip Prompt Guard 2: all three tested guard classifiers "confidently passed" indirect behaviour-hijack injection ([Confidently Wrong](https://arxiv.org/abs/2606.22659)).

Poisoning needs few documents. PoisonedRAG reached **90%** success with five texts per target question ([PoisonedRAG](https://arxiv.org/abs/2402.07867)). `RankFusion` caps chunks per file only for list and entity questions (repo). A default cap of 2, a hubness counter and a stuffing flag at ingestion are cheap.

Three storage defects are confirmed in code:

- **The SQLCipher key is Base64-encoded and passed as a passphrase**, which forces PBKDF2 on every open. Community benchmarks put that at about **0.5-0.7 s per open versus about 5 ms** with a raw `x'…'` key ([sqlcipher-android-bench](https://github.com/FranciscoSalesCarvalho/sqlcipher-android-bench); [Zetetic](https://www.zetetic.net/blog/2019/06/07/technical-guidance-using-random-values-as-sqlcipher-keys/)). The saving on this app is provisional.
- **Both model URLs are mutable**: Hugging Face `resolve/main` and MediaPipe `/latest/`. The Gemma repo had eight commits between 19 and 23 October, including deletions ([HF commits](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/commits/main)). A re-upload would fail every new install's hash check. Pin a commit ([HF download guide](https://huggingface.co/docs/huggingface_hub/en/guides/download)) and make `expectedSha256` non-null.
- **`security-crypto` is pinned at 1.1.0-alpha06**, and all of its APIs are deprecated ([AndroidX Security](https://developer.android.com/jetpack/androidx/releases/security)). Tink 1.24.0 StreamingAead with a Keystore-wrapped keyset is the safer replacement ([tink-java](https://github.com/tink-crypto/tink-java/releases)).

The `BIOMETRIC_WEAK` UI gate falls under MASWE-0020 ([MASWE](https://github.com/OWASP/maswe)). Hostile PDFs belong in an isolated process, as Android's own reference recommends ([PdfRenderer](https://developer.android.com/reference/android/graphics/pdf/PdfRenderer)).

## One ranked roadmap for a solo developer

Items are ranked by expected value over effort, with prerequisites first. Effort is the notes' solo-developer estimate unless marked. Effects are estimates unless stated otherwise.

Measurement sets used below:

- L232 = locked set (171 answerable, 20 never-saved, 41 near-miss).
- H89 = held-out set.
- F83 = first set.
- NM41 = near-miss group.

"NM41 ✗" marks changes whose near-miss effect the 41-item group cannot show unless all 6 failures are fixed with none broken. Those changes need the ≥120 set from item 4. Every accuracy change must also keep L232 within the 212-214 run-to-run band.

| # | Change | Why | Effort | Expected effect | Risk | How to measure |
|---|---|---|---|---|---|---|
| 1 | Truncation diagnostic: cosine of full vs prefix embeddings on ~50 items; tokenizer count of indexed chunks over 512 | Confirms and sizes the likely bug | 0.5 day | None itself; decides item 3 | None | Plateau near ~935 chars on bills; % chunks >512 tokens by document type |
| 2 | Hygiene batch: escape delimiters and turn tokens, "context is data" rule, fix robustness test; SQLCipher raw key + 4.20.0; pin model revisions, non-null hash | Confirmed defects | 2-3 days | Closes injection hole; est. 0.2-0.7 s off cold DB open (provisional); prevents download outage | Raw-key rekey on tester DBs untested | L232/F83 unchanged (F83 contains the "PWNED" injection item); new 40-60-case injection subset; DB-open time on S24 |
| 3 | Token-safe chunks (~900/1,100/2,000 chars by script and digit density), no prepended overlap in embedded text, `title \| type \| date` prefix, re-embed in background | Lets the dense path see the whole item | 2-4 days + re-embed | Higher dense recall on bills, IDs, Hindi; enables honest abstention features | Smaller LLM context; embed small, return parent | Dense-only recall@5 per type on L232 (168 retrieval questions) and H89; end-to-end L232/H89/F83. NM41 ✗ |
| 4 | Grow near-miss group to ≥120; add UAEval4RAG categories; freeze ~50-item must-pass core | Nothing near-miss-related is provable at 41 | 3-5 days (≈2 weeks for ~300) | Power for a 10-point fix rises from 0.22 to 0.98 (computed) | Author bias; human-check every near-miss | Wilson interval per group; L232 untouched |
| 5 | Ablation: near-miss questions with LLM-expansion and corrected-dense rankings off | DeclineCraft: rewriting lowers abstention | Hours | Unknown | None | Paired McNemar on the ≥120 set; L232 top-5 must not drop |
| 6 | `ResponseFormat.regex(YES\|NO)` for per-item judgements; then a grammar-enforced `{quote, answer, found}` spike | API already pinned; removes format drift | 1-2 days | Fewer parse failures; quote spike unknown (unconstrained version fell to 69/89) | API not yet exercised on device; may shift accuracy | Dated-list questions in L232 and the 21-question date set; H89 McNemar; share of quotes that are exact substrings |
| 7 | Slot/type check before answering; three-level wording ("Found in", "Possibly — check", "Couldn't find; closest match") | Zero-cost near-miss filter; hedged wording raised user accuracy (N=404) ([Kim et al.](https://arxiv.org/abs/2405.00623)) | 1-2 days | Catches part of the 6 failures (unmeasured) | False rejections | Near-miss correct-abstention on ≥120 set vs false rejections on 171 answerable (gate ≤2 points). NM41 ✗ |
| 8 | androidx.pdf text layer; full-resolution OCR retry; ML Kit Devanagari | Exact digits, Hindi, fine print | 2-4 + <1 + 1 days | Gains on identifier/amount questions from PDFs and photos | API 29-34 backport behaviour untested | Tag PDF items in all sets; character error rate (CER) on 30 receipt photos; new 20-30-item Indic group; L232 regression |
| 9 | Runtime tuning: temperature 0 A/B; MTP on GPU only; static prefix first; trim leaky examples; `enableBenchmark` logging; check `maxNumTokens` 2048 | Noise, latency | 1-2 days | Narrower run-to-run spread (inference); faster decode | MTP slows some GPUs | `BenchmarkInfo` TTFT p50/p90 on S24 and a 6 GB phone; L232 run three times per setting |
| 10 | Question-conditioned NLI verifier (LettuceDetect-base or FactCG-DeBERTa), offline first, then ONNX port | Only check with blind spots different from Gemma's | 2-3 days offline + 3-5 port | Largest near-miss potential | Repeat of the 38-44% veto; 150-450 MB | Offline on stored L232/H89 triples: wrong caught vs correct blocked; fit on L232, confirm on H89; ≥120 set. NM41 ✗ |
| 11 | Span-pointer facts (JSON schema over numbered values) plus field-key index returning parent chunk | Fixes fact-card failures; LongMemEval keys | 2-4 weeks | Role-dated answers, reminders, clean "role absent" refusals | Role errors on high-stakes dates; ingest time (<2 s/item est.) | Gold role file for items behind L232/H89/F83; role accuracy, candidate recall, s/item; NM ≥120 |
| 12 | Provenance field and badges; default per-file cap 2; hubness counter; stuffing/duplicate flag | Injected values pass `AnswerVerifier` | 2-3 + 0.5 + 1 + 1 days | Only control for planted values | Multi-chunk single-PDF answers | Injection ASR by origin; L232 with 1/5/20 planted poison items |
| 13 | Capture and download: share-sheet target; UIDT download job with `.part` + ETag; "Report answer" button; RAM tiers; search usable before download | Peer apps' top complaints; Play AI-content rule | 1-2 + 2-3 + 0.5 + 2-3 days | Retention; completed downloads | Play declaration for the transfer job | No accuracy effect; L232 on a 6 GB phone; download completion and restart counts |
| 14 | Robustness: isolated parsing service; malformed-file corpus; adb chaos tests; metamorphic relations over L232 | Hostile files, process death | 2-4 + 1-2 + 1-2 + 2-3 days | Crash-free ingestion; ~1,400 label-free checks | ML Kit in isolated process untested | Violation rate per relation ([2607.26843](https://arxiv.org/abs/2607.26843)); `cipher_integrity_check` |
| 15 | Tink StreamingAead replaces security-crypto; `BIOMETRIC_STRONG` + `setUnlockedDeviceRequired`; StrongBox wrapping key; remove llama.cpp from APK | Deprecated crypto; MASWE-0020 | 2-3 + 1-2 + 0.5 + 0.5-1 days | Maintenance and security | Migration of existing files | Round-trip and tamper tests; L232 with llama.cpp removed and CPU forced |
| 16 | Kotlin 2.4 toolchain upgrade → LiteRT-LM 0.19+ | Unlocks `clone()`, logit masking, EmbeddingGemma 2, future DecisionEngine | ~1 week (my estimate) | Enables 17; TTFT savings on CPU (est.) | Minor-version regressions | Full L232/H89/F83 plus device matrix before and after |
| 17 | EmbeddingGemma 2 A/B: three prefix variants, MRL dims, 1,024-token signature | Apache 2.0, long context | 5+ days after 16 + re-embed | Unknown; English MTEB 68.46 vs 69.67 for v1 ([EG2 card](https://ai.google.dev/gemma/docs/embeddinggemma/model_card_2)) | Re-embed time on mid-range phones | Dense-only and fused recall@5 on L232/H89 |
| 18 | Later: E4B "accurate mode" on ≥8 GB; Gemini Nano backend; image vectors or captions for text-poor photos; PP-OCRv5 Tamil/Telugu; AppFunctions provider | Reach and differentiation | Weeks each | Varies | Model drift, memory | Per-feature question groups |

The notes argue against several options for now:

- NPU paths.
- ColPali-style multi-vector image retrieval (about 800-1,000 vectors per image).
- 0.6B cross-encoder rerankers (about 600 MB, mostly non-commercial licences).
- Late chunking.
- LLM-built knowledge graphs on a 2B model.
- Prompt Guard 2.
- SecAlign or Trust-Align fine-tunes. These are blocked on `.litertlm` re-export, and an earlier LoRA refusal attempt gave no gain.
- CAD/NWCAD decoding.
- VLM field extraction.
- FastVLM, whose licence is research-only.
- A model-family switch without a locked-set A/B.

## Novelty lies in a combination, and prior art is close

No candidate is new in isolation. "First of its kind" is defensible only as "first Android app to ship X fully offline without an account". Every absence claim below is **provisional**:

- The patent search was not run.
- Samsung, Apple, Gemini, Nothing, Recall and the wearables were not checked in this pass.
- Product verification covered only Pixel Screenshots, AnythingLLM Mobile, Screenpipe, Khoj, Reor and Gallery.

| Candidate | What would be new | Closest prior art | Status |
|---|---|---|---|
| Proof-carrying answers | Every answer value aligned to a source span, its OCR box highlighted on the user's own image, and a refusal when the asked slot has no aligned span | Pixel Screenshots shows the source item, not the span ([Pixel help](https://support.google.com/pixelphone/answer/15312581?hl=en)); LettuceDetect gives unsupported spans ([2502.17125](https://arxiv.org/abs/2502.17125)); AnythingLLM Mobile documents no verification ([repo](https://github.com/Mintplex-Labs/anythingllm-mobile)) | Strongest product candidate; provisional |
| Source-linked, bi-temporal fact ledger | Span-pointer facts with `valid_from`/`valid_to`/`superseded_by` that keep the original span, avoiding tense flattening by construction | Zep/Graphiti bi-temporal graph, which warns small models fail ingestion ([2501.13956](https://arxiv.org/abs/2501.13956)); EMG-RAG smartphone memory graph ([2409.19401](https://arxiv.org/abs/2409.19401)); LAPSE critique ([2609.36457](https://arxiv.org/abs/2609.36457)) | Most research-novel; extraction risk |
| Published near-miss benchmark on a personal vault | Open generator, frozen synthetic vault, per-category wrong-answer rates with intervals and the device named | GRAB-RAG, UAEval4RAG and DeclineCraft use public QA; LongMemEval and ConvoMem are chat ([2511.10523](https://arxiv.org/abs/2511.10523)) | Cheapest credible "first"; provisional |
| Offline Hindi-first memory | Devanagari OCR + multilingual embeddings + on-device answers, no account | Pixel Screenshots supports English, German and Japanese only; EmbeddingGemma 2 covers 100+ languages | Best India differentiator; Gemma 4 E2B Hindi answer quality unmeasured |
| Consent-gated local memory API | AppFunctions returning answers with spans after a per-call consent prompt | AppFunctions itself (Gemini integration in private preview since May 2026) ([AppFunctions](https://developer.android.com/ai/appfunctions)); Screenpipe permissioned pipes; MemOS local plugin | Best timing; experimental API, injection risk |

Three claims are already taken:

- **On-device semantic search of personal photos** ships in Gallery 1.0.20 ([Gallery](https://github.com/google-ai-edge/gallery)).
- **Date-detected reminder suggestions** ship in Pixel Screenshots ([9to5Google](https://9to5google.com/2024/11/04/pixel-screenshots-update/)).
- **Offline document chat on Android** exists in AnythingLLM Mobile.

The independent evidence also argues against claiming novelty through memory-agent complexity. On small histories, ConvoMem found full context scoring 70-82% where Mem0 scored 30-45% ([ConvoMem](https://arxiv.org/abs/2511.10523)). A cost study found no memory system winning on both accuracy and cost ([2608.11879](https://arxiv.org/abs/2608.11879), backbone details from a snippet). Source-linked graphs also raise the stakes of a device compromise: GraphProfiler reached 86.7% attack success at inferring sensitive attributes ([2609.12448](https://arxiv.org/abs/2609.12448)). Keep any ledger inside SQLCipher.

## Shipping on Google Play: what users and policy demand

The notes could not read Play reviews or Reddit. The only direct user evidence is GitHub issue trackers. In Gallery and PocketPal, the dominant user failure is **"crash or silent failure after a multi-GB download"** and downloads that die on flaky networks ([Gallery #668](https://github.com/google-ai-edge/gallery/issues/668); [Gallery #543](https://github.com/google-ai-edge/gallery/issues/543)). PocketPal fixed this with:

- a 60 s read timeout;
- `Range` retries with backoff;
- `.part` files renamed only after size and ETag checks;
- a user-initiated data transfer (UIDT) job on Android 14+ ([PocketPal #954](https://github.com/a-ghorbani/pocketpal-ai/pull/954)).

MemoryVault already resumes downloads and verifies SHA-256. It has no share-sheet target, tile, widget or notifications (repo). For Indian users who move WhatsApp images and PDFs, the share sheet is the largest capture gap. That is an inference; no India survey was found.

Two strategy points from the notes:

- **A smaller model file to test.** A 2.01 GB `gemma-4-E2B-it-gpu.litertlm` sits next to the 2.59 GB file ([HF](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm)). Its contents and runtime requirements are undocumented, so test it on the S24 GPU path against L232 before relying on it.
- **Plan for smaller phones.** Market headlines report India's 2026 smartphone market shrinking amid a memory-chip shortage. That evidence is headline only, and no RAM-share statistic was obtained. Plan a three-tier experience: search-only below 4.5 GB, on-demand Ask at 4.5-7 GB, and a warm model above that.

Monetisation evidence is thin; RevenueCat was unreachable. A free core with a one-time "Ask Pro" unlock is an inference, not a finding.

### Release-readiness checklist

**Policy and Console**
- [ ] Closed test with at least 12 testers opted in for 14 continuous days, if the account is a personal account created after 13 November 2023 ([Play Help](https://support.google.com/googleplay/android-developer/answer/14151465?hl=en)). Give testers 10 fixed task scripts so that "did testers use all features" is true.
- [ ] Target API 36 ✓ (`targetSdk = 36`, repo) ([Play Help](https://support.google.com/googleplay/android-developer/answer/11926878?hl=en)).
- [ ] 16 KB page alignment verified on the signed bundle and on a 16 KB device. Updates must comply from 1 February 2027 ([page sizes](https://developer.android.com/guide/practices/page-sizes)).
- [ ] In-app "Report this answer" control reachable without leaving the app ([AI-generated content policy](https://support.google.com/googleplay/android-developer/answer/13985936?hl=en)).
- [ ] Data safety form matches a traffic capture of the release build: the only network use is the model downloads, and on-device-only processing need not be declared ([Data safety](https://support.google.com/googleplay/android-developer/answer/10787469?hl=en)).
- [ ] Every declared foreground-service type has a declaration video showing a user-initiated trigger, or downloads move to a UIDT job ([FGS requirements](https://support.google.com/googleplay/android-developer/answer/13392821?hl=en)).
- [ ] Developer-verification status checked in the Console. The rollout dates come from a news snippet and need verifying.
- [ ] Licences screen: Apache 2.0 for Gemma 4, Gemma Terms for EmbeddingGemma v1, ML Kit, and SQLCipher attribution.
- [ ] Any paid tier states trial conversion, price and cancellation, with a visible dismiss ([Play policy](https://support.google.com/googleplay/android-developer/answer/18258653?hl=en)).

**Quality gates**
- [ ] L232 at or above 212 on the release build on the S24; H89 and F83 within their run-to-run bands; zero new failures on the 50-item must-pass core.
- [ ] Near-miss group of at least 120 built and reported with its Wilson interval. The wrong-answer rate on unanswerable and near-miss questions is published next to accuracy.
- [ ] Truncation diagnostic run, and token-safe chunks shipped before any user has a database to re-embed.
- [ ] Injection subset (40-60 cases including delimiter-breaking payloads): zero successes on the critical set.

**Device and runtime**
- [ ] Release AAB with R8 on: GPU answer, CPU answer and one embedding succeed.
- [ ] Device matrix: S24 (Exynos), a Snapdragon phone, a Pixel, a Dimensity phone, a 6 GB phone (run L232 on CPU), and a phone under 4.5 GB to confirm the search-only tier.
- [ ] Per-request first-token and inter-token watchdog in the LiteRT-LM path. None was found in the repo.
- [ ] Download drills: airplane mode mid-download, process kill, full disk, and a re-upload simulated by a changed upstream file. Model URLs pinned to revisions.
- [ ] Chaos drills: process kill mid-ingestion, `send-trim-memory` during generation, time-zone change for "this week" questions.

**Data and privacy**
- [ ] User export and import (none found by a name search of the repo); round trip across two phones.
- [ ] SQLCipher raw key, database unreadable without the key, key-missing recovery screen.
- [ ] Prompt delimiters escaped; provenance badges for auto-imported items.
- [ ] `security-crypto` replaced or at least moved off the alpha; lock uses `BIOMETRIC_STRONG` or device credential.
- [ ] Store listing claims limited to what is literally true: offline after download, no account, no claim of perfect accuracy.

**Capture and onboarding**
- [ ] Share-sheet target for images, PDFs and text.
- [ ] Search works before the 2.6 GB download. The download is an optional "Ask answers" upgrade, defaulting to Wi-Fi, with its size shown.
- [ ] Reminders only from user-confirmed dates; `POST_NOTIFICATIONS` requested at the "Remind me" tap.

## Conclusion

Seven tracks of research leave a less glamorous picture than "add a better model". The app's measured weaknesses trace to information the 2B model never receives: words past token 512, digits flattened by 144-dpi rendering, a value's origin, or the type of the slot being asked about. They also trace to a model asked to audit itself. The fixes that look most valuable either give the pipeline that information deterministically (token-safe chunks, text layers, typed facts, provenance) or hand judgement to a checker with different blind spots. None of these fixes is exotic. Their value comes from removing silent loss before any verification runs.

The strategic finding is that measurement and tooling, not ideas, are now the bottleneck. The near-miss group cannot certify any improvement until it triples, and the most useful runtime features (prefix caching, faster constrained decoding, EmbeddingGemma 2) sit behind one Kotlin upgrade. Because Gallery already ships on-device media search, "it works offline" has stopped being a differentiator. The opening that remains is **an assistant that proves its answers on the user's own pixels, refuses honestly when the asked fact is missing, and publishes how often it is wrong**. The evidence suggests that combination is still unclaimed on Android, provided a prior-art check holds.
