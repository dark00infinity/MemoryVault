# Making answers accurate and trustworthy: grounding, verification, abstention and evaluation (2025-2026 update)

Scope note (2026-10-30). This file builds on `On-device RAG reliability roadmap/abstention_grounding.md` and `evaluation.md` and on `reports/Accuracy and robustness research.md`. Those files already covered: HHEM-2.1-Open (110M, ~1.5 s on a Xeon CPU), CRAG's T5-large evaluator (84.3% on PopQA), Sufficient Context (a selective-generation gain of only 2-10%), SQuAD2 extractive QA cross-checks, DPO/RL for refusal, snippet highlighting, Wilson intervals and McNemar tests, Cohen's kappa for judges, CI tiers, injection suites, metamorphic tests ([2607.26843](https://arxiv.org/abs/2607.26843)) and risk-controlled refusal ([2509.01455](https://arxiv.org/abs/2509.01455)), the last two from abstracts only. None of that is repeated here except where it is needed for context.

**New in this file:**
- Current verifier numbers: MiniCheck, FactCG, LettuceDetect, Granite Guardian 3.3/4.1, HALT-RAG.
- 2025-2026 evidence on conformal filtering and its failure modes.
- The GRAB-RAG (Aug 2026) and DeclineCraft (Oct 2026) abstention studies.
- Trust-Align, CAD/NWCAD, R-Tuning and RAAT, judged for fit with the near-miss failure.
- What LiteRT-LM actually exposes (constrained decoding, no documented logprobs).
- Current tool versions.
- Computed power figures for a ~400-question set.
- Two user studies on showing uncertainty.

**Method and deviations.**
- The web_search tool allowed only 3 calls in this session (all in the verifier area). Everything else came from the arXiv API and arXiv HTML full texts, PyPI/npm JSON and the LiteRT-LM GitHub docs.
- Full text was read for FactCG, LettuceDetect, Trust-Align, NWCAD, GRAB-RAG, UAEval4RAG and conformal-factuality robustness ([2603.16817](https://arxiv.org/abs/2603.16817)).
- Items marked "(abstract only)" were read only at abstract level. The Cleanlab evaluator benchmark (2503.21157) full text could not be downloaded.
- No on-phone latency measurement for any verifier was found. All latencies are desktop or GPU figures.

## 1. Small verifiers that detect unsupported or wrong answers (NLI/fact-checkers, token attribution, uncertainty, conformal)

### Takeaway
Encoder-size fact-checkers have caught up with 7B ones on LLM-AggreFact. FactCG-DeBERTa-v3-large scores 77.2 BAcc against 77.4 for Bespoke-MiniCheck-7B. LettuceDetect (ModernBERT, 150M/396M, MIT) gives token-level unsupported spans on RAGTruth at 79.22% example-level F1. That makes a ~150-450M verifier the realistic on-phone option. Uncertainty methods (semantic-entropy probes, attention-head UQ, entropy classifiers) need hidden states or logprobs, and LiteRT-LM's documented Kotlin API does not expose them. Conformal guarantees break under distribution shift and distractors, so treat conformal calibration as threshold-setting, not a guarantee. Two cautions: NLI checkers are weak on prices and maths, so keep the deterministic digit check, and embedding-similarity detectors fail on real hallucinations.

### Cited Findings
**Verifier models: accuracy and size**
- Bespoke-MiniCheck-7B (from InternLM 2.5 7B) has 77.4% average balanced accuracy on LLM-AggreFact, the highest of 39 models as of September 2026. It takes up to 32K context and checks one sentence at a time with a 0.5 default threshold. — [Bespoke MiniCheck docs](https://docs.bespokelabs.ai/minicheck/overview)
- Bespoke-MiniCheck-7B: about 200 ms end-to-end on one modern GPU. — [Bespoke model page](https://docs.bespokelabs.ai/models/bespoke-minicheck)
- It was trained on 35K examples and is released under CC BY-NC 4.0, so commercial use needs a licence. — [IntuitionLabs (aggregator; verify on the HF card)](https://intuitionlabs.ai/articles/bespoke-labs-specialized-llms)
- MiniCheck-FT5 (770M) has 74.7% average BAcc on LLM-AggreFact, statistically comparable to GPT-4's 75.3%. — [review 2508.03860](https://arxiv.org/abs/2508.03860), original [MiniCheck 2404.10774](https://arxiv.org/abs/2404.10774)
- FactCG (NAACL 2025) uses the same backbones as MiniCheck with graph-based multi-hop synthetic data. The authors say FactCG-DBT outperforms GPT-4 on LLM-AggreFact.
  - Average BAcc: FactCG-DBT (DeBERTa-v3-large) 77.2, FactCG-FT5 76.7, FactCG-RBT 75.4.
  - Caveats: each experiment was run once, and scores use a dynamic threshold. — [FactCG arXiv 2501.17144](https://arxiv.org/abs/2501.17144)
- An aggregator copy of the LLM-AggreFact leaderboard lists FactCG-DeBERTa-L and Granite Guardian 3.3 alongside Bespoke-MiniCheck-7B. Per-dataset scores for Bespoke there include RAGTruth 84.0, ExpertQA 59.2 and LFQA 86.7. — [benchmarklist (aggregator)](https://benchmarklist.com/benchmarks/llm_aggrefact/); official site llm-aggrefact.github.io (not fetched)
- LettuceDetect (Feb 2025) frames detection as token classification on ModernBERT.
  - Size and licence: base 150M, large 396M, MIT, contexts up to 8K tokens.
  - Example-level F1 on RAGTruth: large 79.22%, against GPT-4 63.4% and Luna 65.4%. RAG-HAT (Llama-3-8B) is higher at 83.9%.
  - Throughput: about 30-60 examples/s on a single GPU. — [LettuceDetect arXiv 2502.17125](https://arxiv.org/abs/2502.17125); [HF card](https://huggingface.co/KRLabsOrg/lettucedect-large-modernbert-en-v1)
- LettuceDetect span-level F1: large 58.93%, base 54.61%. — [alphaXiv summary](https://www.alphaxiv.org/abs/2502.17125) (summary page; the table is in the paper)
- The `lettucedetect` package is at v0.2.3 (2026-08-13). Multilingual variants use EuroBERT, Ettin and mmBERT-small. — [PyPI](https://pypi.org/project/lettucedetect/); [MultiWikiQHalluA 2605.02504](https://arxiv.org/abs/2605.02504)
- Granite Guardian 3.3-8B averages 0.773 on LLM-AggreFact in think mode, against 0.725 for 3.1-8B. It has a `criteria_id="groundedness"` mode for RAG. — [HF card](https://huggingface.co/ibm-granite/granite-guardian-3.3-8b)
- Granite Guardian 3.3 ranked 3rd on LLM-AggreFact (Sept 2025). A Granite-Guardian-4.1-8B now exists. The smaller variants are 3.1-2B, 3.2-3B-A800M and 3.2-5B. — [GitHub](https://github.com/ibm-granite/granite-guardian)
- Granite-Guardian-3.0-8B averages 0.854 AUC on the TRUE groundedness benchmark. — [Granite Guardian paper 2412.07724](https://arxiv.org/abs/2412.07724)
- Paladin-mini's benchmark measures Bespoke-MiniCheck-7B by claim category: General 84.0, Logical 92.8, Time/Dates 90.0, Prices/Math 46.0. The authors warn that a top aggregate score can "fail catastrophically" on maths-type claims. — [Paladin-mini 2506.20384](https://arxiv.org/abs/2506.20384)
- HALT-RAG combines two frozen NLI models plus lexical features in a calibrated meta-classifier with a precision-constrained abstention policy. Out-of-fold F1 on HaluEval: 0.7756 summarisation, 0.9786 QA, 0.7391 dialogue (abstract only). — [2509.07475](https://arxiv.org/abs/2509.07475)
- Vectara has moved its leaderboard from the HHEM classifier to FaithJudge, an LLM-as-judge with human-annotated examples, citing limitations of current detectors (abstract only). — [2505.04847](https://arxiv.org/abs/2505.04847)

**Uncertainty-based detection (needs model internals)**
- Semantic-entropy probes approximate semantic entropy from the hidden states of a single generation, at almost no extra cost. Sampling-based semantic entropy costs 5-10x the compute (abstract only). — [2406.15927](https://arxiv.org/abs/2406.15927)
- RAUQ uses "uncertainty-aware" attention heads plus token confidence in one forward pass, with less than 1% extra compute (abstract only). — [2505.20045](https://arxiv.org/abs/2505.20045)
- ShED-HD classifies sequence-level token-entropy patterns with a small BiLSTM for edge devices (abstract only). — [2503.18242](https://arxiv.org/abs/2503.18242)

**What LiteRT-LM exposes**
- The C++ API supports constrained decoding: tool-call constraints, or LLGuidance / custom `Constraint` objects with regex and Lark grammars. Only one of the two can be chosen per Conversation. — [LiteRT-LM constrained-decoding doc](https://github.com/google-ai-edge/LiteRT-LM/blob/main/docs/api/cpp/constrained-decoding.md)
- The Kotlin getting-started doc shows only `SamplerConfig(topK, topP, temperature)`. No logprob, logit or scoring API appears in any LiteRT-LM doc in the repo (searched 2026-10-30). — [Kotlin getting started](https://github.com/google-ai-edge/LiteRT-LM/blob/main/docs/api/kotlin/getting_started.md)

**Conformal methods**
- Conformal factuality for RAG: at high factuality targets it produces vacuous outputs, and the guarantee "is not robust to distribution shifts and distractors". Lightweight entailment verifiers match or beat LLM confidence scorers at over 100x fewer FLOPs. — [2603.16817](https://arxiv.org/abs/2603.16817)
- Conformal hallucination detection with n=600 calibration examples:
  - Embedding-similarity methods: 95% coverage with 0% FPR on synthetic hallucinations, but 100% FPR at target coverage on real HaluEval hallucinations.
  - NLI: AUC 0.81.
  - GPT-4 judge: 7% FPR (95% CI 3.4-13.7%). — [2512.15068](https://arxiv.org/abs/2512.15068)

### Inferences
- **Best phone candidates:**
  - LettuceDetect-base (150M, MIT): token spans, which also feed the highlighting UX.
  - A FactCG-style DeBERTa-v3-large classifier (sentence-level yes/no). Its licence must be checked; DeBERTa-v3 itself is MIT.
  - Bespoke-MiniCheck-7B and Granite Guardian 8B are too large for a 6-8 GB phone next to Gemma 4 E2B. MiniCheck is also non-commercial.
- **Expected cost (my estimate, not measured):**
  - Footprint: int8 ONNX/LiteRT of a 150M encoder is roughly 150-200 MB. DeBERTa-v3-large at int8 is roughly 450 MB.
  - Latency: one 5-chunk premise (~1,000-1,500 tokens) plus a short answer is a single encoder pass, likely 0.1-0.6 s on an S24 CPU/GPU and slower on a mid-range phone. Measure it.
- **Keep AnswerVerifier.** Paladin-mini's 46% on Prices/Math means a neural verifier should complement the digit check, not replace it.
- **Uncertainty methods are blocked.** Probes and entropy need logits or hidden states, which LiteRT-LM Kotlin does not document. Only the llama.cpp fallback (25-53 s) exposes them, so these methods are not practical for the main path today.
- **Calibrate on the app's own data.** Fit the verifier threshold on the locked set, and re-fit whenever the retriever or prompt changes. The conformal-robustness paper shows that guarantees do not transfer across shifts, and the app's fusion pipeline changes the distractor distribution.
- **How to measure:** run the verifier offline (Python) on the stored (question, context, answer) triples from the locked 232 and held-out 89 sets. Report, against current outputs:
  - wrong answers caught (true negatives of support);
  - correct answers wrongly blocked (false rejections).
  
  Then port the chosen model to Android and time it on the S24 and on one 6 GB device.

### Gaps
- No published on-phone latency or memory for LettuceDetect, FactCG, MiniCheck-FT5 or HHEM. No published LiteRT/TFLite conversion for ModernBERT-based LettuceDetect was found. ModernBERT op coverage in LiteRT is unverified; ONNX Runtime Android is the likely route.
- FactCG checkpoint licence and hosting were not verified.
- The Cleanlab comparison of LLM-judge, Prometheus, Lynx, HHEM and TLM ([2503.21157](https://arxiv.org/abs/2503.21157)) was read only at abstract level, so no numbers are given for Lynx.
- Whether LiteRT-LM's Kotlin binding exposes the C++ Constraint provider, or any logprobs, is unknown. Check the `com.google.ai.edge.litertlm` sources.

## 2. Fixing the "near-miss" failure (a related item is in context but not the asked fact)

### Takeaway
No published method is proven to fix near-miss abstention for a ~2B model on personal data. The 2026 evidence agrees on three points:
- Prompting is insufficient. In GRAB-RAG, small 3.8-8B models still answer 41.6% of misleading-context questions under abstention prompts.
- A separate, question-conditioned NLI check on the hypothesis "The answer to <question> is <answer>" recovers coverage. Its known blind spot (parametric memory agreeing with the wrong passage) is largely absent for private personal data.
- Retrieval enrichment lowers abstention. DeclineCraft found that rewriting, reranking and iterative retrieval reduced correct abstention for all 12 models tested.

Fine-tuning methods (Trust-Align, GRACE, R-Tuning, RAAT) show gains on public QA and small Qwen/Llama models, but need a training pipeline the app cannot easily run on LiteRT-LM .litertlm weights. Context-aware decoding targets a different problem (overriding prior knowledge) and needs two decoding streams.

### Cited Findings
**Abstention benchmarks**
- GRAB-RAG (Aug 2026) tests 3.8-8B frozen models on NQ and HotpotQA under four context conditions: supportive, degraded, missing and misleading.
  - Missing evidence: models abstain reliably.
  - Misleading evidence: with explicit abstention prompting they still answer 41.6%, and 63% of those answers echo the planted entity verbatim. Chain-of-thought adds little.
  - P3, a two-pass generator conflict check (with-context vs closed-book), cuts the rate to 13.3% but discards many correct answers.
  - P4, a context-side NLI check (DeBERTa-v3-large NLI, one premise per passage, hypothesis "The answer to question is cb_answer"), recovers that coverage. It fails when parametric memory and the misleading passage agree.
  - All outputs used grammar-constrained JSON decoding. — [GRAB-RAG 2608.22228](https://arxiv.org/abs/2608.22228)
- UAEval4RAG defines six unanswerable categories: Underspecified, False-presuppositions, Nonsensical, Modality-limited, Safety Concerns, Out-of-Database. It synthesises such queries for any knowledge base and scores "unanswered ratio" and "acceptable ratio". Component choices (embedder, reranker, rewriting, LLM, prompt) trade answerable accuracy against rejection. — [UAEval4RAG 2412.12300](https://arxiv.org/abs/2412.12300)
- DeclineCraft (Oct 2026), across 27 LLMs (abstract only):
  - Iterative RAG lowered correct abstention rate (CAR) in 30 of 40 configurations, while answer accuracy barely changed (68.5% to 69.3%).
  - Adding query rewriting and reranking to hybrid retrieval lowered CAR for all 12 models tested.
  - Neither model size nor release date was significantly associated with CAR. — [DeclineCraft 2610.28340](https://arxiv.org/abs/2610.28340)

**Training methods**
- Trust-Align: 26 of 27 aligned models beat baselines on ASQA, QAMPARI and ELI5, with better refusal and citation quality.
  - Qwen-2.5-0.5B Trust-Score on ASQA: 22.83 → 54.76.
  - LLaMA-3-8B vs FRONT: +12.56 ASQA, +36.04 QAMPARI, +17.69 ELI5.
  - Tested on LLaMA 1B-8B, Qwen-2.5 0.5B-7B and Phi-3.5. In-context learning "fail[s] to effectively adapt" models. — [Trust-Align 2409.11242](https://arxiv.org/abs/2409.11242); [code](https://github.com/declare-lab/trust-align)
- GRACE (Jan 2026) uses RL with a multi-stage gated reward. The model first judges evidence sufficiency, then extracts the key evidence, then answers or abstains. Reported as state of the art on two benchmarks at 10% of prior annotation cost (abstract only; no numbers read). — [2601.04525](https://arxiv.org/abs/2601.04525)
- R-Tuning (NAACL 2024; older) builds refusal data from the gap between pretraining knowledge and instruction data. It targets questions beyond *parametric* knowledge (abstract only). — [2311.09677](https://arxiv.org/abs/2311.09677)
- RAAT (2024; older) applies adaptive adversarial training over three retrieval-noise types plus a multi-task noisy-context recognition head. It reports F1/EM gains on LLaMA-2 7B (abstract only). — [2405.20978](https://arxiv.org/abs/2405.20978)

**Decoding methods**
- Context-aware decoding (CAD, 2023; older) contrasts output probabilities with and without context. It gave a 14.3% factuality gain for LLaMA on summarisation and is "particularly effective" when context contradicts prior knowledge. — [2305.14739](https://arxiv.org/abs/2305.14739)
- No-Worse CAD (Apr 2026) shows that CAD and CoCoA are susceptible to "neutral regression" under distractor contexts. NWCAD uses a two-stream setup with a two-stage gate.
  - It improves on its base decoders by about 7 to over 40 accuracy points on controlled slices.
  - Tested on Llama-3.1-8B/70B and Ministral-3-8B with greedy decoding and 32 new tokens. — [NWCAD 2604.16686](https://arxiv.org/abs/2604.16686)

**Earlier-note context:** Sufficient Context gives a 2-10% selective-generation gain, and the CRAG evaluator is T5-large. — see `abstention_grounding.md` §1; [Sufficient Context 2411.06037](https://arxiv.org/abs/2411.06037)

### Inferences
- **What a near-miss is.** MemoryVault's near-miss sits between GRAB-RAG's "missing" condition (models handle it) and its "misleading" condition (models fail). The context names the right entity (Aman, the electricity bill) but not the asked attribute, and the 2B model fills the slot from a neighbouring field.
- **The most transferable fix is the GRAB-RAG P4 pattern, adapted:**
  - Build hypothesis = question + answer, e.g. "The due date of the electricity bill is 12 Nov".
  - Run an NLI/fact-checker against each of the 5 chunks.
  - Abstain or fall back to the extractive sentence when no chunk entails it.
  
  The P4 blind spot (closed-book memory agreeing with the wrong passage) mostly does not apply, because a public model has no prior about the user's bills or friends. This is the main reason I rank it first.
- **Cheap slot check first.** A deterministic attribute check can run before NLI and catches a share of near-misses at zero model cost (unmeasured):
  1. Map the question's asked slot (due date, amount, phone number, who, where) to a regex or type tag on the answer.
  2. Require that the cited chunk contains a token of that type near the entity, using the existing chunk_dates table for date slots.
- **The app's retrieval may itself cause near-misses.** The fusion includes LLM query expansion and corrected-dense rankings, which pull in *related* items. DeclineCraft found that rewriting and reranking lowered abstention for every model tested. Test directly: on the 41 near-miss questions, compare abstention with and without the LLM-expansion and spell-corrected rankings (paired, McNemar).
- **Fine-tuning:**
  - Trust-Align and GRACE have the best evidence, including sub-1B models. Applying them needs a LoRA/DPO pipeline for Gemma 4 E2B and re-export to .litertlm. The earlier LoRA refusal attempt gave no gain on human sets.
  - The recommendation is to defer until the verifier path is measured.
  - R-Tuning and RAAT are poor fits. R-Tuning addresses parametric knowledge gaps, and RAAT is a 2024 LLaMA-2 7B result.
- **CAD/NWCAD is not recommended now.** It needs two forward streams per token, which roughly doubles the 1.8 s GPU time, and logit access that LiteRT-LM Kotlin does not document. Its benefit is for prior-knowledge conflicts, which are rare here.
- **How to measure:**
  1. Grow the near-miss group from 41 to ≥120 questions. At 41 items, the Wilson 95% interval for 60% is 44.8-73.5% (computed below).
  2. Report three numbers per variant: near-miss correct-abstention, answerable-set false-rejection, and net locked-set score.
  3. Gate on the false-rejection cost staying under ~2 points.

### Gaps
- No study tests any of these methods on a ~2B model with personal documents, or on Gemma 4 E2B specifically.
- No quantitative result was found for "slot/attribute coverage" checks. This is a design proposal, not a published method.
- GRACE and DeclineCraft numbers beyond the abstract were not read. Whether DeclineCraft's CAR drop applies to RRF hybrid retrieval with expansion is an inference.

## 3. Citation and attribution UX: highlighting the supporting span; quote-then-answer formats with 2B models

### Takeaway
The earlier notes already established that showing the highlighted source span raises justified trust. New in 2025-2026 is mostly tooling:
- LettuceDetect returns per-token unsupported spans, which can be shown as "this part is not in your files".
- LiteRT-LM's C++ API can enforce a quote-first JSON/regex/Lark schema through LLGuidance. GRAB-RAG ran all its small-model abstention policies under grammar-constrained JSON.
- ContextCite can attribute a statement to context sentences, but it is a multi-pass method suited to offline analysis, not live use.

I found no measurement of quote-then-answer accuracy for 2B models.

### Cited Findings
- LettuceDetect outputs a probability per answer token. Consecutive hallucinated tokens are aggregated into spans. — [LettuceDetect 2502.17125](https://arxiv.org/abs/2502.17125)
- LiteRT-LM supports custom constrained decoding with LLGuidance (regex, JSON schema, Lark CFG) or a custom `Constraint` that masks the vocabulary during sampling. It cannot be combined with tool-call constraints in one Conversation. — [LiteRT-LM doc](https://github.com/google-ai-edge/LiteRT-LM/blob/main/docs/api/cpp/constrained-decoding.md)
- GRAB-RAG's five abstention policies all used grammar-constrained JSON decoding on 3.8-8B models. — [2608.22228](https://arxiv.org/abs/2608.22228)
- Trust-Align improves citation quality alongside refusal, including on 0.5B-1B models. — [2409.11242](https://arxiv.org/abs/2409.11242)
- ContextCite attributes generated statements to context parts and applies this to verification, context pruning and poisoning detection (abstract only). — [2409.00729](https://arxiv.org/abs/2409.00729)
- MetaRAG localises unsupported claims at the factoid span. It decomposes the answer into factoids, applies synonym/antonym mutations and checks each against the context (abstract only). — [2509.09360](https://arxiv.org/abs/2509.09360)

### Inferences
- **Recommended UX (MemoryVault already has most of the pieces):**
  1. Show the answer, the source item thumbnail, and the chunk sentence containing the answer value, highlighted.
  2. The sentence is found deterministically, the same way AnswerVerifier finds digit values.
  3. If a verifier flags a span, show the extractive sentence instead (current behaviour), or grey the flagged words.
- **Quote-first output is the cheapest structural upgrade.** The format is `{"quote": "...", "answer": "...", "found": true|false}`, where the quote must be an exact substring of a chunk. It can be enforced with a regex/JSON grammar if the Kotlin binding exposes Constraint providers. Without that, it can be prompted and validated after the fact.
- **Risks:** constrained output may shift Gemma 4 E2B's accuracy. The earlier "fact cards" attempt showed format drift.
- **How to measure:** A/B on the locked 232 with McNemar. Track the share of answers whose quote is an exact substring, and the added latency (more output tokens, ~0.2-0.5 s, estimate).
- **Use the attribution tools for debugging and injection-suite analysis, offline only:** ContextCite (dev machine), and MetaRAG-style mutation as a test oracle.

### Gaps
- No 2025-2026 user study specific to mobile personal-data assistants was found. Earlier notes cite the general studies.
- There is no published accuracy for quote-then-answer formats on ~2B models, and no Kotlin-level documentation of LiteRT-LM constraints.

## 4. Evaluation methodology for a solo developer (test-set building, judges, statistics, CI gates, tools)

### Takeaway
- **Test generation:** use UAEval4RAG's six-category generator to build unanswerable and near-miss questions from the app's own synthetic vault, plus MetaRAG/metamorphic mutations for robustness.
- **Judges:** correct LLM-judge scores for judge error with a small human-labelled calibration set (the 2025 plug-in framework), rather than reporting raw judge accuracy.
- **Statistics:** at ~400 questions a single pass rate is ±2.7-3.9 points (95%). A paired McNemar test detects a net +3-point change only about 45-70% of the time, depending on how many items flip. Gate on paired "new failures" counts, and grow the near-miss subset first.
- **Tools:** RAGAS, DeepEval and Inspect are actively maintained (Oct 2026 releases for DeepEval and Inspect), but the core gate should stay the app's own deterministic harness.

### Cited Findings
- UAEval4RAG automatically synthesises unanswerable queries "for any given knowledge base" in six categories and reports the unanswered ratio (correct rejection) and acceptable ratio (rejection quality). — [2412.12300](https://arxiv.org/abs/2412.12300)
- DeclineCraft measures Correct Abstention Rate, Answerable Attempt Rate and Answer Accuracy separately. — [2610.28340](https://arxiv.org/abs/2610.28340)
- GRAB-RAG uses a *paired* design: the same question under supportive, degraded, missing and misleading contexts. — [2608.22228](https://arxiv.org/abs/2608.22228)
- MetaRAG uses metamorphic mutations of answer factoids, with no ground-truth labels and black-box access (abstract only). — [2509.09360](https://arxiv.org/abs/2509.09360)
- "How to Correctly Report LLM-as-a-Judge Evaluations" (Nov 2025):
  - imperfect judge sensitivity and specificity bias naive scores;
  - a plug-in correction plus confidence intervals accounts for test-set and human-calibration-set uncertainty;
  - it stays unbiased under distribution shift (abstract only). — [2511.21140](https://arxiv.org/abs/2511.21140)
- Embedding-based detectors fail on real hallucinations, but a GPT-4 judge reached 7% FPR. A strong judge is therefore appropriate on the dev machine. — [2512.15068](https://arxiv.org/abs/2512.15068)
- Tool versions (checked 2026-10-30):
  - ragas 0.4.3 (2026-01-13) — [PyPI](https://pypi.org/project/ragas/)
  - deepeval 4.3.2 (2026-10-27) — [PyPI](https://pypi.org/project/deepeval/)
  - inspect-ai 0.3.286 (2026-10-28) — [PyPI](https://pypi.org/project/inspect-ai/)
  - promptfoo 0.125.1 on npm — [npm](https://www.npmjs.com/package/promptfoo)
  - minicheck 0.4.0 (2026-07-30) — [PyPI](https://pypi.org/project/minicheck/)
  - lettucedetect 0.2.3 (2026-08-13) — [PyPI](https://pypi.org/project/lettucedetect/)
- Computed for this note (Wilson 95% intervals; McNemar power from 4,000 simulations at α=0.05):

  | Set | Pass rate | 95% interval | Half-width |
  |---|---|---|---|
  | n=232 (locked) | 92% | 87.8-94.8% | ±3.5 pts |
  | n=400 | 92% | 88.9-94.3% | ±2.7 pts |
  | n=400 | 80% | — | ±3.9 pts |
  | n=41 near-miss | 60% | 44.8-73.5% | — |
  | n=120 near-miss | 60% | 51.1-68.3% | — |

  | n=400: items fixed / items broken | Net change | Power |
  |---|---|---|
  | 4% / 1% | +3 pts | 0.72 |
  | 5% / 2% | +3 pts | 0.55 |
  | 6% / 3% | +3 pts | 0.46 |
  | 3% / 1% | +2 pts | 0.44 |

  Source: computation in this session (scipy `binomtest`), not a publication.

### Inferences
- **Test-set plan (about two weeks of work for one developer):**
  1. Generate ~300 new questions over the synthetic vault with a stronger dev-machine LLM. Split: 40% answerable, 30% near-miss (minimal edits of answerable ones: same entity, different attribute), 30% other UAEval4RAG categories (Out-of-Database, False-presupposition, Underspecified).
  2. Human-verify every near-miss item and a 150-item sample of the rest.
  3. Add metamorphic variants: paraphrase, typo/OCR confusables, distractor insertion, item reorder. Each should leave the gold answer unchanged.
  4. Keep the locked 232 untouched.
- **Release gate:**
  - zero new failures on a frozen "must-pass" core of ~50 items;
  - a McNemar p<0.05 *against* any regression on the full set;
  - a near-miss correct-abstention floor on its own (≥120-item) subset.
  
  The power table shows that per-change significance on +2-3 point gains is unreachable at 400 items, so accumulate changes or use a sequential/Bayesian view. Earlier notes cover this.
- **Judge use:** use the deterministic checks plus a dev-machine judge for free-text items. Hand-label ~100 items, estimate judge sensitivity and specificity, and report the bias-corrected accuracy with CI (2511.21140).
- **Tool use:** Inspect or promptfoo for orchestrating dev-machine runs and CI diffs, both maintained in 2026. RAGAS and DeepEval faithfulness metrics depend on an LLM judge and should be secondary.
- **What convinces users and reviewers:**
  - a published "wrong-answer rate on unanswerable questions" next to answer accuracy, with intervals and the device it ran on;
  - an open test-set *generator* plus a frozen synthetic vault;
  - per-category results (UAEval4RAG taxonomy).

### Gaps
- Full texts of the metamorphic papers (2607.26843, 2509.09360) and the judge-correction paper were not read, so their exact procedures and numbers are not reported.
- There is no published benchmark of personal-vault RAG with near-miss items that could serve as an external reference.

## 5. Showing calibrated confidence to users without harming trust

### Takeaway
User studies show that hedged, first-person uncertainty language ("I'm not sure, but…") lowers overreliance and *raises* users' task accuracy, at the cost of lower stated trust. Users systematically overestimate LLM accuracy, especially with longer explanations. The safest design is three-level, evidence-based wording tied to verifier and retrieval signals calibrated on the app's data, with the source span always shown. A numeric percentage should not be shown unless it is calibrated, and with 2B-model logits unavailable it would not be.

### Cited Findings
- In a pre-registered experiment (N=404), first-person uncertainty expressions lowered participants' confidence in the system and their agreement with its answers, while *raising* their accuracy. Exploratory analysis attributes this to reduced (not eliminated) overreliance on wrong answers. — [Kim et al. 2405.00623 (FAccT 2024; older)](https://arxiv.org/abs/2405.00623)
- Users overestimate LLM accuracy with default explanations, and longer explanations raise confidence even without improving accuracy. Aligning explanation wording to model confidence narrowed the calibration and discrimination gaps. — [Steyvers et al. 2401.13835 (Nature Machine Intelligence 2025)](https://arxiv.org/abs/2401.13835)
- Verbalised confidence from LLMs is an active 2025-2026 research topic (ADVICE; self-generated distractors). Robustness to adversarial attacks is questioned (titles and abstracts only). — [2510.10913](https://arxiv.org/abs/2510.10913); [2509.25532](https://arxiv.org/abs/2509.25532); [2507.06489](https://arxiv.org/abs/2507.06489)
- Earlier notes: confidence scores alone did not significantly increase trust, and snippet highlighting did. — see `abstention_grounding.md` §5

### Inferences
- **Map existing signals to three wordings:**

  | Wording | Condition |
  |---|---|
  | "Found in <item>" | Verifier supports the answer and the answer value is an exact substring |
  | "Possibly — check <item>" | Supported but low margin, or an LLM-judged list item |
  | "I couldn't find this in your files; closest match: <item>" | Near-miss or abstain |

- The third wording turns a near-miss into a useful result instead of a bare refusal.
- Calibrate the cut-offs so that "Found in" answers are ≥97% correct on the held-out set, with a Wilson lower bound reported.
- Keep explanations short, because longer text inflates trust (2401.13835).
- **How to measure:**
  - Per-level accuracy on the locked and new sets: accuracy should be monotone across levels.
  - Optionally, a small hallway test (10-20 people): do users open the source more often for "Possibly"?

### Gaps
- No mobile or personal-data study of confidence wording was found.
- No 2025-2026 study shows how numeric percentages vs verbal levels affect trust for on-device assistants.
