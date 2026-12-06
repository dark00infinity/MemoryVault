# Write-time intelligence, read-time determinism: where MemoryVault's accuracy and robustness can still grow

Date: 18 October 2026. Built on the two earlier reports in this folder; it does not repeat them (SQLCipher, versioned embeddings, flat index, FTS5, export and the launch checklist are covered there).

## Where the app stands

Retrieval is no longer the weak part: the locked set finds the right item in the top five 99% of the time (167 of 168) and ranks it first 91% of the time. The remaining errors come after retrieval:

- Wrong item or wrong field chosen among related items (a bike policy for a car question, a booking reference for a flight number, "who owns X").
- Answerable questions refused ("what is my insurance policy number" with "policy HDFC-7788" in the retrieved text).
- Near-miss answers that are fluent and wrong.

A 2-billion-parameter model judging evidence at question time is the common cause, and an earlier attempt to constrain it with a text contract regressed because the model drifted from the format. The research below points to one theme: **move judgement from question time (small model, slow, unverifiable) to indexing time (can be slow, can be checked, is cached), and keep the question-time path as deterministic as possible.**

## Ideas, ranked for this app

Evidence levels: **Documented** means a source describes the technique; **Measured elsewhere** means a source reports numbers on other data; **Unmeasured for us** means it must be tested on the locked corpus before it is trusted.

### 1. Fact cards written at indexing time, with a verbatim guard (highest value)

During background indexing, the on-device model reads each chunk and writes short `label: value` pairs ("policy number: HDFC-7788"). A pair is kept only if its value occurs word for word in the chunk. The kept pairs are stored with a pointer to their source and embedded as extra searchable lines. A question about a field then matches the label, and the answer is the stored value with its source, with no model judging evidence at question time.

- Evidence: [M-RAG](https://arxiv.org/pdf/2603.26667) describes a key-value index with provenance pointers where only values enter the answer context. Google's [LangExtract](https://github.com/google/langextract) grounds every extraction to its location in the source and sets the location to none for text it cannot find, so hallucinated extractions can be filtered out. Both are documented designs, not measurements on small phone models.
- A warning from the data: a [benchmark listing](https://benchmarking.nanonets.com/models/gemma-4-e4b-it) puts Gemma 4 E4B's key-information-extraction score at 11.1, its weakest task. The guard is what makes this safe despite weak extraction (a bad pair is dropped, not shown), but recall may be low. Unmeasured for us.
- It targets exactly the observed failures: policy number, field mix-ups, role mix-ups, and a deterministic extractive answer path.
- Cost to check: time per chunk on the GPU (a large library may need hours, so index only while charging, newest items first, and only chunks that look field-bearing).

### 2. Show candidates when the evidence is ambiguous (cheap, no model)

When the top items score close together (car, bike and health insurance for "insurance policy"), show or answer for each instead of choosing one.

- Evidence: a 2025 paper [detects ambiguity from the score distribution of top-ranked documents and shows a list of candidate titles](https://iceem2025.conferences.ekb.eg/paper?manu=12502), which matches this case. [Tree of Clarifications](https://arxiv.org/pdf/2310.14696) answers all interpretations instead of asking. [RAG-ConfusionQA](https://arxiv.org/html/2410.14567v1) is a benchmark for confusing questions. Documented.
- Needs two metrics: did it detect ambiguity when it should (and not when it should not), and was the final output right. No standard combined metric exists, so define one.

### 3. A deterministic consistency check after every answer

Every number, ID and date in the generated answer must occur in the retrieved text. If one does not, drop the answer and show the best matching passage. This was already on the release checklist as the number-consistency check. The searches found general claim-level faithfulness checking ([overview](https://arxiv.org/pdf/2605.14488)) but nothing specific to identifiers, so test it on our near-miss set. It cannot catch a correct-looking value taken from the wrong field, which is why idea 1 matters more.

### 4. An invariance test suite before more tuning

Measure robustness directly instead of through the accuracy sets:

- The answer should not change when the question is paraphrased or typos are injected ([query-level robustness study](https://arxiv.org/pdf/2507.06956)).
- It should not change when unrelated items are added to the vault or when item order changes ([metamorphic testing of RAG](https://arxiv.org/pdf/2607.26843)).
- A not-found question should stay not-found as distractors are added.

These need no ground-truth answers beyond the current ones and run as a device test. Do this first: it makes every other idea measurable.

### 5. Calibrated refusal with a bound on wrong answers

Choose the answer-or-refuse threshold on held-out data so that the error rate among answered questions stays under a target with a confidence bound, instead of a hand-set cutoff. Papers: [risk-controlled refusal](https://arxiv.org/html/2509.01455v1), [conformal certification for structured outputs](https://arxiv.org/pdf/2606.29054), and a warning that [entropy alone is insufficient](https://arxiv.org/pdf/2603.21172). Inputs available to us: retrieval margin, whether the answer is supported verbatim, and the model's own NO_ANSWER. I did not open the full texts. This needs far more than 46 answers to certify anything (see the statistics note below).

### 6. Constrained decoding or tool calling in LiteRT-LM (spike only)

[Google documents](https://developers.googleblog.com/bring-state-of-the-art-agentic-skills-to-the-edge-with-gemma-4/) tool calling and constrained decoding for Gemma 4, and the [Android guide](https://developers.google.com/edge/litert-lm/android) shows Kotlin tools via `ToolSet` and `@Tool`. If the model must emit a structured `(source, value)` result, the format drift that broke the text contract may go away, and the app can then verify the value against the source. Unverified: I found the constrained-decoding switch only in the Dart wrapper's docs, a community project claims native tool calling is broken, and I found no Kotlin documentation for logprobs. Run a one-day spike against version 0.16.0 before committing.

### 7. Hypothetical questions and context lines per chunk (lower priority)

[HyPE](https://arxiv.org/pdf/2410.15262)-style indexing (the HyQE paper is the re-ranking relative) embeds questions each chunk could answer, and [contextual retrieval](https://getcoai.com/news/anthropic-introduces-contextual-retrieval-to-boost-accuracy-of-rag-systems) prepends a short context line. The reported gains (up to 42 points in context precision for HyPE, a 35% to 49% cut in failures for contextual retrieval) are the authors' own, on other data, and with large models. Retrieval is already near the ceiling here, so the benefit is mostly in ranking first. The same background pass as idea 1 can produce them, so add them there only if idea 1 works.

### 8. Not worth it now

- **Small reranker:** I found no measured gain or latency on a phone. A 0.6B cross-encoder took 5.7 s for 20 candidates on a Mac in [one paper](https://www.arxiv.org/pdf/2510.15620); only very small ones such as a 17 MB [shallow cross-encoder](https://arxiv.org/pdf/2403.20222) look feasible, and retrieval is not the bottleneck.
- **Gemma 4 as an OCR fallback:** no comparison with ML Kit exists; the one document-parsing figure found (OmniDocBench 0.290 for E2B, worse than E4B) does not cover receipts. Try it only as an A/B on low-confidence pages.
- **Learned fusion weights:** reciprocal rank fusion is the documented low-maintenance baseline, and I found no result showing learned weights beating it on identifier queries ([overview](https://tianpan.co/blog/2026-04-12-hybrid-search-production-bm25-dense-embeddings)).

## The statistics problem

The locked set has 46 answer checks. At that size, one question is about two points, and a difference of ten points or less cannot be told from noise. A [practitioner example](https://pypi.org/project/rag-ci/) shows a six-question set failing to call a clear drop a regression. Before judging any idea:

- Compare variants on the same questions with a paired test (paired bootstrap or McNemar), not two accuracy numbers.
- Grow the set: generate questions from the corpus (the ARES approach in [this paper](https://arxiv.org/pdf/2311.09476)) and have a person check about 150 of them.
- Keep the locked set untouched; build the larger one separately.

## Proposed order

1. Invariance suite and paired statistics (enables the rest).
2. Candidate display on ambiguity (no model, direct hit on near-misses).
3. Consistency check on answers.
4. Fact-card spike on the corpus. Go only if gold values are recovered at least 85% of the time, at least 98% of kept pairs are correct after the guard, and indexing costs under about 2 s per chunk on the S24. Otherwise stop.
5. Constrained-decoding spike.
6. Calibrated refusal once the larger set exists.

## What is unverified

- All numbers above from papers and vendors are on other data and models; none were measured on this app.
- Small-model fact extraction accuracy on mobile is unknown, and idea 1 depends on it.
- I read search summaries, not full papers, for the refusal, ambiguity and metamorphic-testing work.
- The Gemma 4 licence should still be confirmed on its model page.
