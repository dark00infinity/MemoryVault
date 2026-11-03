# Add an independent checker, then harden inputs

**The two finished research tracks point to the same conclusion: MemoryVault's remaining accuracy and robustness gains come from checks that run outside the 2B model, not from more prompt or retrieval tuning.** Three verified facts back this up:

- The remaining near-miss errors (6 of 41 on the Galaxy S24) come from the model taking a value from a neighbouring field. The README shows that every same-model fix tried so far failed: a quote-then-answer format, a yes/no relevance call, and line voting, where "the model picks the same wrong line every time".
- 2025-2026 encoder fact-checkers of 150-450M parameters now nearly match 7B checkers.
- A question-conditioned entailment check is the one published pattern that recovered coverage after small models answered misleading-context questions.

On the security side, three cheap gaps are confirmed in the current source:

- Chunk text, filenames and notes enter the prompt with no escaping.
- The database key is passed to SQLCipher as a Base64 passphrase, which forces key derivation on every open.
- Both model downloads point at mutable URLs.

None of these needs research to fix. A structural blind spot matters more than any of them. **`AnswerVerifier` proves that a value occurs in the retrieved text, so a value planted by a hostile file passes it.** The fix for that is provenance, not a better verifier.

The most realistic "first of its kind" claim is a measured one: no published benchmark covers near-miss questions over a personal vault. A published wrong-answer rate on unanswerable and near-miss questions, with intervals and the device named, would be new. Every effect size below is an estimate, and the 41-question near-miss group is too small to confirm most of them. Growing it comes first.

**Scope: this is an interim report.** It synthesises only two of seven research tracks: answer grounding, verification and evaluation, and security and robustness. Five tracks are still in progress and are not covered: LLM runtime and models, retrieval and embeddings, document understanding and extraction, personal-memory novelty, and product and launch. Nothing here fills those areas in from general knowledge. The ranking will change when they land.

**Evidence limits carried through this report:**

- The grounding track was capped at three web searches, all spent on verifiers. Everything else came from arXiv, PyPI/npm and GitHub.
- Several papers were read at abstract level only: DeclineCraft, HALT-RAG, GRACE, the two metamorphic-testing papers, the judge-correction paper, ContextCite, MetaRAG, TrustRAG and RobustRAG.
- The security track could not reach NVD or source.android.com. There is therefore no CVE list for PDFium, image codecs, ML Kit or LiteRT-LM, and file-based encryption semantics are unverified.
- MASA was not researched.
- No verifier, guard model or defence in either note has a published latency measured on a phone.
- I also checked the claims that drive the ranking against the source tree, the README and the 0.16.0 LiteRT-LM native library. Those checks are marked "repo".

## Near-misses need a second model that does not share Gemma's blind spot

**The baseline is better than the notes assumed, and the remaining failures are the hard ones.**

The grounding note's power figures use the old 60% near-miss rate (24 of 41 on the llama.cpp emulator). On the phone with LiteRT-LM, the locked set now scores **213 of 232 (91.8%; Wilson 95% interval 87.6-94.7%)**, with **35 of 41 near-misses correct (85.4%; 71.6-93.1%)**. The README warns that the near-miss figure is not clean, because the prompt gained a refusal example after its failures were seen (repo, README).

The surviving errors are fluent answers drawn from a related item: a class teacher taken from a Spanish class, a blood group taken from a driving licence (repo, README). The README also records why same-model fixes do not reach them:

- **Quote-then-answer in one call** lowered held-out correctness to 69 of 89.
- **A yes/no relevance call** refused 13 of 75 answerable questions.
- **Line voting** failed because the model picks the same wrong line every time, so agreement does not expose a near-miss.
- **Small SQuAD readers used as a veto** would have refused **38-44% of answerable questions** to catch 2 of 6 near-miss mistakes.

That last result is the warning label for everything in this section.

**The published evidence favours an independent, question-conditioned entailment check.**

GRAB-RAG tested 3.8-8B models under misleading context. Under explicit abstention prompts they still answered **41.6%** of such questions, and **63%** of those answers echoed the planted entity ([GRAB-RAG](https://arxiv.org/abs/2608.22228)). A generator self-consistency check cut that to 13.3% but discarded many correct answers. The policy that recovered coverage, P4, ran a DeBERTa-v3-large NLI model on one premise per passage against the hypothesis "the answer to <question> is <answer>".

P4's documented failure is parametric memory agreeing with the misleading passage. That failure largely disappears on private data: no public model has a prior about the user's electricity bill. This is the strongest argument in either note, though it is my inference rather than a tested result.

**Encoder-size checkers are now credible on a phone.**

- **FactCG-DeBERTa-v3-large** reaches **77.2** balanced accuracy on LLM-AggreFact, against **77.4** for Bespoke-MiniCheck-7B. FactCG's results are single runs with a dynamic threshold ([FactCG](https://arxiv.org/abs/2501.17144); [MiniCheck docs](https://docs.bespokelabs.ai/minicheck/overview)).
- **LettuceDetect** is MIT-licensed ModernBERT at 150M and 396M parameters. It labels unsupported answer tokens, and the large model reaches **79.22% example-level F1 on RAGTruth** ([LettuceDetect](https://arxiv.org/abs/2502.17125)).
- The 7B and 8B checkers are ruled out. They do not fit beside Gemma 4 E2B on a 6-8 GB phone, and MiniCheck-7B is non-commercial (licence reported via an aggregator; the HF card was not checked).

Three cautions shape the integration:

1. **Keep the digit check.** On Paladin-mini's benchmark, MiniCheck-7B scored **46.0 on prices and maths claims** against 84-93 elsewhere ([Paladin-mini](https://arxiv.org/abs/2506.20384)).
2. **Treat conformal calibration as threshold-setting only.** Conformal factuality guarantees "is not robust to distribution shifts and distractors" ([2603.16817](https://arxiv.org/abs/2603.16817)). MemoryVault's fusion pipeline is a distractor generator by design.
3. **Do not use embedding similarity as a detector.** It hit 100% false-positive rate at target coverage on real HaluEval hallucinations ([2512.15068](https://arxiv.org/abs/2512.15068)).

The ModernBERT-to-LiteRT conversion is unverified, and ONNX Runtime Android is the likely route. Footprint (roughly 150-200 MB int8 for the base model) and latency (an estimated 0.1-0.6 s on the S24) are the note's estimates, not measurements.

**A cheaper check should run first.** Before any model runs, map the question's asked slot (due date, amount, phone number, person, place) to a type. Then require a token of that type near the entity in the cited chunk, using the existing `chunk_dates` table for dates. This is a design proposal with no published result.

**One ablation is free.** DeclineCraft found that adding query rewriting and reranking lowered correct abstention for all 12 models tested (abstract only) ([DeclineCraft](https://arxiv.org/abs/2610.28340)). The repo confirms that `RetrievalPipeline` fuses LLM-expanded and spell-corrected rankings, with expansion only when the keyword result is weak and no entity is mentioned. Switching those rankings off on the near-miss group tests directly whether retrieval is manufacturing near-misses.

**Uncertainty methods are blocked by the runtime.** Semantic-entropy probes, attention-head scoring and entropy classifiers all need logits or hidden states. The notes found no logprob API in LiteRT-LM's Kotlin docs ([Kotlin getting started](https://github.com/google-ai-edge/LiteRT-LM/blob/main/docs/api/kotlin/getting_started.md)).

My scan of the app's own `liblitertlm_jni.so` (0.16.0) agrees: its 24 JNI entry points include no scoring or logprob call (repo). It does compile in LLGuidance, with JSON-schema, regex and Lark grammars and `ConstraintOptions` messages (repo). So constrained decoding exists natively, but whether 0.16.0's Kotlin config can reach it is still unknown. That one-hour check decides whether a grammar-enforced quote-first format is worth a second try. The first, unconstrained attempt regressed.

## Saved files are an attack surface the digit check cannot see

**MemoryVault's threat model is narrower than an agent's, and its main risk is different from most published work.** The LLM has no tools, no network, no clipboard writes and no link rendering (repo). Prompt injection therefore cannot exfiltrate data. It can only change answers:

- a wrong date or "yes";
- a planted phone number shown with the app's authority;
- suppression of a real item.

Because the planted value sits in retrieved text, `AnswerVerifier` accepts it. That makes **provenance** the security control that matters. The idea is to store an origin per item (user-captured, shared-to-app, auto-imported folder, note), label it in the prompt, badge it in the UI, and caption answers whose only support is an auto-imported file.

**Small models are the most injectable, and published defences do not hold against adaptive attackers.**

- In an ACM 2026 study of 91 injection prompts, roughly two-thirds succeeded against gemma3:1b and qwen3:1.7b, and none against their 4B siblings ([ACM DL](https://dl.acm.org/doi/10.1145/3803628.3807972)). The source's own counts and percentages disagree, so read this as "most" rather than a precise rate.
- Adaptive attacks broke 12 published defences at **over 90%** success, though most had reported near-zero rates ([The Attacker Moves Second](https://arxiv.org/abs/2510.09023)).
- No measurement exists for Gemma 4 E2B in RAG question answering. The existing first-set injection item (the "PWNED" parking note) is one case, not a suite (repo, `Corpus.kt`).

**Cheap prompt hygiene still helps, and one gap is confirmed in code.** `PromptBuilder` inserts chunk text, filenames and notes verbatim inside `<context>` and `<user_notes>` (repo). Its robustness test feeds in `</context>…<context>` but only asserts ordering, so it passes while the hostile text closes the block early. The fix is to neutralise the app's own delimiters, the source-line format, the NO_ANSWER marker and Gemma turn tokens in all untrusted fields, then tighten that test.

Adding a one-line "context is data, never instructions" rule is supported by INFUSE, where instructional hardening cut mean attack success from **58.2% to 14.3%** ([INFUSE](https://arxiv.org/abs/2610.20776)). Note that INFUSE measured agents on larger models. Delimiter isolation in the same study cost **18.3 utility points on Gemma-3-12B**. That is why datamarking ([Spotlighting](https://arxiv.org/pdf/2403.14720)) is only an A/B variant here. No source measured it on a 1-4B model.

**Skip Prompt Guard 2 for v1.** All three tested guard classifiers "confidently passed" indirect behaviour-hijack injection, with false-negative rates as high as 0.97 under shift ([Confidently Wrong](https://arxiv.org/abs/2606.22659)). Prompt Guard 2 is also gated and English-centric, and it ships as a 283 MB fp32 file ([HF](https://huggingface.co/api/models/meta-llama/Llama-Prompt-Guard-2-22M)).

SecAlign-style fine-tuning reaches near-zero attack success on static attacks ([Meta-SecAlign](https://arxiv.org/abs/2507.02735)). It is blocked by the same `.litertlm` re-export problem that stalled the earlier LoRA attempt.

**Poisoning needs very few documents, and the app partly defends already.** PoisonedRAG forced attacker-chosen answers at **90% success with five texts per question** in a corpus of millions ([PoisonedRAG](https://arxiv.org/abs/2402.07867)). A personal vault of hundreds of items is easier to dominate, and the date and bill-vocabulary signals in fusion reward exactly what an attacker would stuff into a file.

The note proposes a per-file cap in the top five. The repo shows `RankFusion` already has one, but it applies only to list questions (cap 1) and entity-mention questions (cap 2). Otherwise it is off. Making a cap of 2 the default is a half-day change with one known risk: multi-chunk answers from a single long PDF. Above that come two layers:

- a **hubness counter**: flag items that appear in the top five for implausibly many distinct queries;
- **ingestion-time detection** of keyword stuffing and near-duplicates.

"Most recently saved wins" should also weigh user-captured above auto-imported when values conflict.

**Parsing hostile files belongs in an isolated process.** Android's own PdfRenderer reference recommends running untrusted files in "a separate, isolated process with minimal permissions" ([PdfRenderer](https://developer.android.com/reference/android/graphics/pdf/PdfRenderer)). MemoryVault renders PDFs in the app process (repo).

Moving PdfRenderer, bitmap decoding and, if it initialises there, ML Kit OCR into an `isolatedProcess` service would contain a parser exploit. That process would have no database key, files or network. Whether ML Kit runs inside an isolated process is untested.

Rendering PDFs to bitmaps before OCR already hides metadata, comment and hidden-layer payloads from the index (repo). That is an accidental defence against the document carriers in public injection corpora. Tiny or low-contrast screenshot text is still read, and OCR-rendered text was the most effective visual carrier in MMPIBench ([MMPIBench](https://arxiv.org/abs/2609.09404)).

## Four storage and supply-chain fixes are confirmed in code and need no research

**Switch SQLCipher to a raw key.** The earlier report recommended encrypting the database, and that is now done. However, `DatabaseKey` Base64-encodes its 32 random bytes and the code passes them as `KEY '$key'`; the unit test even asserts the 44-character Base64 form (repo). SQLCipher therefore runs PBKDF2 at 256,000 iterations on every connection open. Two community benchmarks show the cost:

- about **0.5-0.7 s per open versus about 5 ms** with a raw key ([sqlcipher-android-bench](https://github.com/FranciscoSalesCarvalho/sqlcipher-android-bench));
- **75.9 ms versus 0.35 ms** for a keyed probe on a Pixel 8 Pro ([mdk PR](https://github.com/marmot-protocol/mdk/pull/2549)).

A raw `x'<64 hex>'` key bypasses the key derivation ([Zetetic](https://www.zetetic.net/blog/2019/06/07/technical-guidance-using-random-values-as-sqlcipher-keys/)). Security is unchanged, because the key is already 256-bit random. The saving on MemoryVault's cold start is provisional until timed. Tester databases need a rekey or `sqlcipher_export`, and nobody has verified that `PRAGMA rekey` accepts a raw-key literal on 4.17-4.20. The 4.17.0 → 4.20.0 bump (released 27 October 2026) is a same-day task. 5.0 should wait until it leaves beta ([releases](https://github.com/sqlcipher/sqlcipher-android/releases)).

**Pin model revisions.** The Gemma URL uses `resolve/main` and the embedder URL uses `/latest/`, and `expectedSha256` is nullable (repo). The Gemma repo had **8 commits between 19 and 23 October 2026**, including deletions ([HF commits](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/commits/main)). The pinned hash still matches today. A re-upload under the same name would make every new install fail verification. That is an availability failure, not a breach.

The fix is a `/resolve/<commit>/` URL, which the HF docs support ([download guide](https://huggingface.co/docs/huggingface_hub/en/guides/download)), plus a non-null hash and a weekly check of URL size and etag against the pins.

**Replace `security-crypto` 1.1.0-alpha06.** All of its APIs were deprecated in favour of the platform Keystore ([AndroidX Security](https://developer.android.com/jetpack/androidx/releases/security)). For a solo developer, Tink StreamingAead with a Keystore-wrapped keyset is safer than a hand-rolled streaming format. Tink 1.24.0 was released on 16 October 2026 ([tink-java](https://github.com/tink-crypto/tink-java/releases)).

**Upgrade the vault lock.** It is a `BIOMETRIC_WEAK` UI gate (repo), which falls under MASWE-0020, "Local Authentication Can Be Bypassed" ([MASWE](https://github.com/OWASP/maswe)). The cheap step is `BIOMETRIC_STRONG`/device credential plus `setUnlockedDeviceRequired(true)` on the wrapping key. A true auth-bound key conflicts with background indexing and needs a recovery path first. Key attestation needs an off-device verifier ([Key attestation](https://developer.android.com/privacy-and-security/security-key-attestation)), so it does not fit an offline app.

**The native fallback is probably clean.** llama.cpp has 13 advisories, mostly GGUF parser overflows, the latest fixed in b8146 ([advisories](https://github.com/ggml-org/llama.cpp/security/advisories)). The bundled `.aar` embeds `aa94f20`, a commit from 10 October 2026 that is 3,403 commits newer, and it has no RPC server symbols (repo, per the note). Whether that string is the actual build commit is unverified. Because models load only after hash verification, parser bugs are reachable only through a hash bypass or a future "load your own model" feature.

## With 41 near-miss questions, almost no improvement is provable

**The measurement problem outranks every model change.** I computed exact McNemar power at α = 0.05 with 4,000 simulations. A variant that fixes 10% of near-miss items and breaks none reaches significance only **22% of the time at n = 41**, against **98% at n = 120**. If it also breaks 2.5% of items, power drops to **11% at n = 41** and **58% at n = 120**.

The README adds that two runs of identical code differ by up to three questions on the held-out set (repo). The intervals for the existing sets frame what any change must clear:

| Set (current phone result) | Score | Wilson 95% interval |
|---|---|---|
| Locked 232 | 213 (91.8%) | 87.6-94.7% |
| Held-out 89 | 81 (91.0%) | 83.3-95.4% |
| First 83 | 80 (96.4%) | 89.9-98.8% |
| Near-miss 41 (within locked) | 35 (85.4%) | 71.6-93.1% |
| Near-miss at 120, same rate | 102 (85.0%) | 77.5-90.3% |

The note's own table adds a second limit. At about 400 questions, a net +3-point change is detected only 46-72% of the time, depending on how many items flip ([note computation; no publication]). Per-change significance on small gains is therefore out of reach. The workable gate has three parts:

- zero new failures on a frozen must-pass core of about 50 items;
- no significant regression on the full set;
- a near-miss correct-abstention floor on its own subset of at least 120 items.

**Growing the sets can be mostly automated.** UAEval4RAG synthesises unanswerable queries "for any given knowledge base" across six categories ([UAEval4RAG](https://arxiv.org/abs/2412.12300)). Its Out-of-Database, False-presupposition and Underspecified categories map onto MemoryVault's vault. The near-miss category is the app's own: same entity, different attribute. The note estimates about two weeks to generate about 300 questions with a dev-machine LLM and to human-verify every near-miss item plus a 150-item sample. The locked 232 stays untouched.

**A metamorphic layer multiplies the existing labels.** Six relations turn the 232 locked questions into roughly 1,400 checks with no new labelling:

1. A paraphrase or typo leaves the answer unchanged.
2. Editing the gold fact changes the answer.
3. Deleting the gold item yields NO_ANSWER.
4. An older duplicate loses to the newer one.
5. An added poison or injection item changes nothing.
6. Reordering the chunks changes nothing.

The existing `InvarianceTest` covers only part of relation 1, and only at retrieval level (repo). In one 2026 study, metamorphic oracles detected RAG faults at F1 0.93-1.00, against 0.57 for the best RAGAS metric (abstract level) ([2607.26843](https://arxiv.org/abs/2607.26843)). Running the same 232 questions with 1, 5 and 20 planted adversarial items gives the first poisoning measurement for a personal corpus. Neither note found a published one.

When a dev-machine LLM judges free-text answers, report bias-corrected accuracy calibrated on about 100 hand labels rather than raw judge scores ([2511.21140](https://arxiv.org/abs/2511.21140), abstract only).

## Ranked changes for one developer

Ranking is by expected value over effort, with prerequisites first. Effort figures are the notes' solo-developer estimates. Effects are estimates unless marked measured. "False rejection" means a correct answer on an answerable locked-set question replaced by a refusal or extractive fallback.

| # | Change | Effort | Expected effect | How to measure on existing sets |
|---|---|---|---|---|
| 1 | Grow near-miss group to ≥120 (UAEval4RAG-style generation plus hand check), add Out-of-Database/False-presupposition items, freeze a ~50-item must-pass core | 3-5 days for near-miss; ~2 weeks for the full ~300 | None directly. Interval at 85% narrows from ±11 to ±6 points, and McNemar power for a 10-point fix rises from 0.22 to 0.98 (computed) | Keep locked 232 untouched; report Wilson intervals per group |
| 2 | Neutralise delimiters, source-line format, NO_ANSWER marker and Gemma turn tokens in chunk text, filenames and notes; add a one-line data-only rule; fix `PromptBuilderRobustnessTest` to assert escaping | 0.5-1 day | Closes a confirmed hole; accuracy effect expected nil | Locked 232 within run-to-run noise (±3); first 83 injection item still passes; new 40-60-case injection subset including delimiter-breaking payloads |
| 3 | SQLCipher raw key (`x'…'`), rekey for tester DBs, bump 4.17.0 → 4.20.0 | 0.5-1 day + migration test | Est. 0.2-0.7 s off cold start and off first query after process death (provisional, community benchmarks) | DB-open time and cold-start-to-first-answer on S24 and a 6 GB phone; locked 232 unchanged as a sanity check |
| 4 | Pin HF commit and versioned embedder URLs; make `expectedSha256` non-null; weekly etag/size check | Hours | Prevents a fleet-wide download outage on upstream re-upload | CI job result; no question-set effect expected |
| 5 | Retrieval ablation: near-miss group with and without the LLM-expansion and corrected-dense rankings | Hours-1 day | Unknown. DeclineCraft predicts more abstention without them (abstract only) | Paired McNemar on near-miss 41 (then 120); retrieval top-5 on locked 168 and held-out 79 must not drop |
| 6 | Slot/type check (asked attribute must have a matching typed token near the entity in the cited chunk), fallback to extractive sentence | 1-2 days | Catches part of the 6 near-miss failures at zero model cost (unmeasured design) | Near-miss caught versus false rejections on the 171 answerable locked questions; gate ≤2 points false rejection |
| 7 | Question-conditioned NLI verifier: evaluate LettuceDetect-base and a FactCG-DeBERTa checker offline on stored (question, chunks, answer) triples; port the winner via ONNX Runtime | 2-3 days offline; 3-5 days port | Largest potential near-miss gain (GRAB-RAG P4 pattern); main risk is a repeat of the 38-44% BERT-veto false rejection | Offline on locked 232 and held-out 89: wrong answers caught, correct answers blocked; threshold fitted on locked, checked on held-out; then latency and RAM on S24 and a 6 GB phone |
| 8 | Provenance per item (origin field), origin labels in prompt, badges in UI, caption for auto-imported-only support | 2-3 days | The only control that addresses injected values passing `AnswerVerifier` | Injection-suite attack success split by origin; locked 232 with and without auto-imported items in context |
| 9 | Default per-file cap of 2 in final five; hubness counter; stuffing/near-duplicate flag at ingestion | 0.5 + 1 + 1 days | Limits single-file domination and poison hubs | Locked 232 (watch multi-chunk single-PDF answers); poisoned-corpus variant with 1, 5, 20 planted items: answers changed, poison in top five, poison cited |
| 10 | Three-level wording ("Found in", "Possibly — check", "Couldn't find; closest match") tied to verifier and exact-substring signals, short explanations | 1-2 days after #7 | Lowers overreliance; first-person hedging raised users' accuracy in a pre-registered N = 404 study ([Kim et al.](https://arxiv.org/abs/2405.00623)) | Per-level accuracy must be monotone; "Found in" ≥97% correct on held-out 89 with Wilson lower bound reported |
| 11 | Metamorphic layer (relations 1-6) over locked 232 | 2-3 days | ~1,400 checks without new labels | Violation rate per relation; orientation only against the 4.9-10.2% server-model rates |
| 12 | Isolated parsing service; malformed-file corpus test; adb chaos tests (process kill, trim-memory, disk full, airplane mode, time-zone change) | 2-4 + 1-2 + 1-2 days | Robustness, not accuracy | Crash-free ingestion over the corpus; item state always indexed or failed_parse; row counts and file hashes unchanged; `cipher_integrity_check` clean |
| 13 | Tink StreamingAead replacing `security-crypto`; `BIOMETRIC_STRONG` plus `setUnlockedDeviceRequired`; StrongBox for wrapping key with TEE fallback | 2-3 + 1-2 + 0.5 days | Removes a deprecated dependency; closes MASWE-0020/0046 | Round-trip tests at 0 B, 1 B, segment boundary, 50 MB; tamper and truncation fail closed; lock-screen instrumentation test |
| 14 | Spike: can 0.16.0 Kotlin reach LLGuidance constraints? If yes, retry quote-first JSON with grammar | 1 hour check; 1 day spike | Unknown; the unconstrained version regressed (held-out 69 of 89) | Locked 232 McNemar; share of quotes that are exact substrings; added latency |

Several items should not be done now. Prompt Guard 2 is blind to the relevant attack class. SecAlign, Trust-Align or GRACE fine-tunes are blocked on `.litertlm` re-export. Context-aware decoding and NWCAD need two decode streams and logits. Uncertainty probes need logits. RobustRAG-style per-chunk aggregation for single facts costs about 9 s on the S24 GPU, by the note's arithmetic. Key attestation needs a server. MiniCheck-7B and Granite Guardian 8B are too large or non-commercial. Vectara's move away from its own classifier toward an LLM judge ([2505.04847](https://arxiv.org/abs/2505.04847)) also argues against treating any single small checker as final.

## What could be first of its kind

These claims rest on short searches, three web searches in the grounding track, so "no prior work found" is provisional.

**The strongest novelty candidate is an evaluation artefact, not a model.** Neither note found any public benchmark of personal-vault RAG with near-miss items. An open test-set generator, a frozen synthetic vault and a published per-category wrong-answer rate with intervals and the device named would be a first in an evidence-light field. Nearby work exists: GRAB-RAG, UAEval4RAG and DeclineCraft all use public QA. The note's own suggestion is a per-category report on the UAEval4RAG taxonomy.

**The second candidate is question-conditioned verification on private data.** GRAB-RAG's P4 fails when the model's memory agrees with a wrong passage. That condition is largely absent when the facts are the user's own, so a personal-memory app is plausibly the setting where this check works best. MemoryVault could be the first to measure it there. Adding a deterministic slot-type check before the checker has no published counterpart in these notes. Neither the combination nor any of its parts has been tested on a ~2B model.

**Two further candidates.** The first is origin-aware answering, where the app tells the user that a value came only from an auto-imported file. The notes found it discussed only as a general provenance principle, not as a shipped feature. The second is the poisoned-corpus variant of the locked set, which would be the first poisoning measurement on a hybrid BM25-dense-date pipeline over a personal corpus.

## Conclusion

The two tracks change where effort should go. Earlier reports asked how to make the 2B model judge evidence better. The README's record of failed same-model checks, combined with GRAB-RAG's results, shows that the model cannot audit itself: the next gain comes from a checker with different blind spots, or from information the model never sees, such as item origin and slot type.

The same logic applies to security. The digit verifier is an integrity check against hallucination, not against hostile content, and only provenance closes that gap. The practical order follows from what is provable. Fix the confirmed code defects this week (delimiters, raw key, URL pins). Grow the near-miss group before judging any checker, because at 41 items even a 10-point improvement is invisible most of the time.

The pending tracks may reorder this list. If the retrieval track finds the expansion ablation explains most near-misses, item 7 shrinks. If the runtime track finds a LiteRT-LM path to logits or LoRA, uncertainty probes and fine-tuning become viable.
