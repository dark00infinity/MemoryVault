# On-device LLM and runtime layer for MemoryVault (state as of 30 Oct 2026)

Scope note and deviations (read first):
- The web-search tool allowed only 3 searches in this task. The rest of the research used direct fetches of primary sources: GitHub source, tags and issues; Hugging Face model cards and file lists; Google developer docs; and the arXiv API, which returns abstracts only. Full papers were not read, so every arXiv number below is from an abstract.
- Not covered or thinly covered: MediaTek NeuroPilot SDK direct use; MLC-LLM device benchmarks; Qualcomm AI Hub per-device latency tables (the site is not a static page, and the READMEs carry no numbers); FaithEval, RAGTruth or BRIGHT numbers for sub-4B 2025–26 models (none found); Phi-4-mini and Llama 3.2 IFEval (Phi card not parsed; Meta card gated, HTTP 401).
- One local measurement (the size of the fixed part of the per-item YES/NO prompt) was interrupted. That figure is marked as an estimate.

What is new compared with the earlier notes:
- `runtime_device_reliability.md` covered LiteRT-LM device crashes up to v0.18.0, memory behaviour, AICore quotas and foreground-only rules, the Nano device list, and 16 KB alignment.
- `abstention_grounding.md` covered FaithEval for 2024 models, llama.cpp GBNF, logprob confidence and DPO refusal training.

This file adds:
1. The v0.18.1 release.
2. A per-version audit of LiteRT-LM's Kotlin API: what the pinned 0.16.0 already exposes that the app does not use, `clone()` prefix caching (merged, not yet released) and the new C++ `DecisionEngine`.
3. The NPU model availability matrix (no Gemma 4 E2B NPU build for Snapdragon 8 Gen 3, Exynos 2400 or MediaTek).
4. Samsung NPU SoC support.
5. MTP/speculative-decoding numbers.
6. Nano prefix-caching numbers.
7. 2026 NPU-vs-CPU/GPU measurement papers.
8. Small-model IFEval and HHEM hallucination numbers for Qwen3.5, Qwen3, LFM3, SmolLM3, Granite 4, Gemma 3 and Llama 3.2.
9. llama.cpp Hexagon/OpenCL status.
10. ExecuTorch 1.5 and Qualcomm GenieX status.

Note on hardware: the Galaxy S24 ships with either Snapdragon 8 Gen 3 (SM8650, Hexagon v75) or Exynos 2400, depending on region. The earlier notes record the user's test phone as Exynos 2400. NPU conclusions differ sharply between the two (see Q1).

## Q1. Runtimes: what is state of the art for a small LLM on Android, and which is best for a RAG answerer on a Galaxy S24 and on a mid-range phone?

### Takeaway
LiteRT-LM remains the best fit for MemoryVault on both device classes. It now has, or is about to have, every feature the app needs: GPU/CPU/NPU backends, MTP speculative decoding, LLGuidance constrained decoding, runtime LoRA per conversation, a benchmark API, and (next release) `Conversation.clone()` prefix caching. The app on v0.16.0 uses none of these.

NPU is not a practical path for the S24 today. Google publishes Gemma 4 E2B NPU builds only for Tensor G5/G6, an IoT Qualcomm part and Intel. Samsung's LiteRT NPU path supports only Exynos 2500/2600. 2026 measurement papers also show NPUs often lose to CPU/GPU in practice.

llama.cpp (Hexagon/OpenCL), ExecuTorch, MLC-LLM and Qualcomm GenieX are viable engines, but each is vendor-specific or a large integration. None beats LiteRT-LM GPU on cost to benefit for one developer.

### Cited Findings

**LiteRT-LM versions and features**
- The latest tag is v0.18.1 (20 Oct 2026). Its only change fixes an ABI incompatibility that broke EmbeddingGemma 2 when building from source. v0.18.0 (6 Oct) added EmbeddingGemma 2, the `ModelInfo` API, "dynamic on-demand KV cache growth on NPU" and GPU attention-mask pruning. v0.17.0 (9 Sep) reduced local-attention memory and added MTP for Gemma 4 12B. v0.16.0 (11 Aug) added C API prebuilts and an experimental YNNPACK delegate. — [LiteRT-LM releases](https://github.com/google-ai-edge/LiteRT-LM/releases); dates also on [PyPI litert-lm](https://pypi.org/project/litert-lm/).
- Prefix caching: the request "Expose `clone` to the Kotlin API to enable prefix caching" (#3824, opened 1 Oct 2026) was closed on 21 Oct 2026. The maintainer wrote that "The clone() API is added across language bindings and will be available in the next release." — [LiteRT-LM #3824](https://github.com/google-ai-edge/LiteRT-LM/issues/3824)
  - The matching C API `litert_lm_session_clone` and Python `clone()` are in [PR #4094](https://github.com/google-ai-edge/LiteRT-LM/pull/4094).
  - In Nov 2025 a maintainer had said there was no clone method and that it would come "when the native code support multi-session/conversation". A user there reported a long prompt taking 4 s to prefill and asked for llama.cpp-style prompt caching. — [LiteRT-LM #966](https://github.com/google-ai-edge/LiteRT-LM/issues/966)
- The Kotlin `Conversation.clone()` on main is documented as cloning "the current conversation into a new [Conversation] instance sharing the current history, KV cache state, and configuration". The commit is "feat: expose clone() API on Kotlin Conversation and Session" (20 Oct 2026). It is **not** in v0.16.0 or v0.18.1; I checked the tagged sources. — [Conversation.kt on main](https://github.com/google-ai-edge/LiteRT-LM/blob/main/kotlin/java/com/google/ai/edge/litertlm/Conversation.kt)
- Already present in the pinned v0.16.0 Kotlin API (from the tagged source; the app uses none of them):
  - `ConversationConfig.loraConfig` (a LoRA file per conversation)
  - `prefillPrefaceOnInit`
  - `enableResponseFormat` (documented as "Whether to enable response format (constrained decoding). If true, initializes the constraint provider LLGuidance.")
  - a per-message `responseFormat` argument on `sendMessage` (`ResponseFormat.json(schema)` or `ResponseFormat.regex(pattern)`)
  - `ExperimentalFlags.enableSpeculativeDecoding` and `ExperimentalFlags.enableBenchmark`
  - `Backend.NPU(nativeLibraryDir)` and `Backend.GOOGLE_TENSOR`
  - the low-level `Session.runPrefill` / `runDecode` / `generateContent`
  - `Conversation.getBenchmarkInfo()`
  - Sources: [Config.kt v0.16.0](https://github.com/google-ai-edge/LiteRT-LM/blob/v0.16.0/kotlin/java/com/google/ai/edge/litertlm/Config.kt), [ResponseFormat.kt v0.16.0](https://github.com/google-ai-edge/LiteRT-LM/blob/v0.16.0/kotlin/java/com/google/ai/edge/litertlm/ResponseFormat.kt), [Engine.kt v0.16.0](https://github.com/google-ai-edge/LiteRT-LM/blob/v0.16.0/kotlin/java/com/google/ai/edge/litertlm/Engine.kt), [Session.kt v0.16.0](https://github.com/google-ai-edge/LiteRT-LM/blob/v0.16.0/kotlin/java/com/google/ai/edge/litertlm/Session.kt)
- `BenchmarkInfo` exposes `initTimeInSecond`, `timeToFirstTokenInSecond`, `lastPrefillTokenCount`, `lastDecodeTokenCount`, `lastPrefillTokensPerSecond` and `lastDecodeTokensPerSecond`. It requires benchmark mode to be enabled. — [Benchmark.kt v0.16.0](https://github.com/google-ai-edge/LiteRT-LM/blob/v0.16.0/kotlin/java/com/google/ai/edge/litertlm/Benchmark.kt)
- On main, `EngineConfig`/`ConversationConfig`/`SessionConfig` gained `speculativeDecodingConfig` with modes OFF/ON/ADAPTIVE and a `lenience` value, replacing the deprecated experimental flag. The default is OFF. — [Config.kt on main](https://github.com/google-ai-edge/LiteRT-LM/blob/main/kotlin/java/com/google/ai/edge/litertlm/Config.kt)
- Google's Android guide says MTP "is universally recommended for all tasks on GPU backends" and is enabled through `ExperimentalFlags` before engine initialisation. The same guide lists `libvndksupport.so` and `libOpenCL.so` as `uses-native-library` entries for GPU. — [LiteRT-LM Android guide](https://ai.google.dev/edge/litert-lm/android)
- New on main (28 Oct 2026, "Add DecisionEngine C++ API"): a C++ `DecisionEngine` interface.
  - It handles Boolean, Choice and Score questions and returns "calibrated probability" distributions, `expected_score` and a normalised-entropy `confidence`.
  - All questions in one `Decide()` call "share a single prefill of `contents`", and the engine "retains the KV cache of the shared prefix across consecutive calls".
  - Only the header exists in the tree; I found no implementation file and no Kotlin binding. Treat it as an announced interface, not a usable feature. — [decision_engine.h](https://github.com/google-ai-edge/LiteRT-LM/blob/main/runtime/engine/decision_engine.h)
- Multimodal prefix reuse is still missing. `runPrefill` takes only text, and token-level prefix reuse does not skip the vision encoder. This is open as #4211 (Oct 2026). — [LiteRT-LM #4211](https://github.com/google-ai-edge/LiteRT-LM/issues/4211)

**NPU availability for Gemma-class models**
- The `litert-community/gemma-4-E2B-it-litert-lm` repo (updated 23 Oct 2026) contains: CPU/GPU/web builds, `_Google_Tensor_G5`, `_Google_Tensor_G6`, `_Qualcomm_QCS8275` (IoT, Hexagon v75), Intel LNL/PTL and `_NPU_Uncompiled`. There is no SM8650/SM8750/SM8850, Exynos or MediaTek build. — [HF file list](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/tree/main)
- The card adds that "The NPU context length is fixed at compilation and cannot be increased at runtime". It also says compatibility of the QCS8275 build with other Qualcomm chips "is not established". — [Gemma 4 E2B card](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm)
- The E4B repo has only CPU/GPU/web builds. — [HF Gemma 4 E4B](https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm/tree/main)
- Older or smaller models do have phone NPU builds:
  - Gemma 3 1B: `q4_ekv1280` builds for sm8550, sm8650, sm8750, sm8850, mt6989, mt6991, mt6993, and Tensor G5/G6. Note the context is fixed at 1,280 tokens. — [HF Gemma3-1B-IT files](https://huggingface.co/litert-community/Gemma3-1B-IT/tree/main)
  - Gemma 3 270M: Qualcomm sm8550–sm8850 and MediaTek mt6991/mt6993. — [HF gemma-3-270m-it](https://huggingface.co/litert-community/gemma-3-270m-it/tree/main)
  - Qwen3-0.6B: mt6993. — [HF Qwen3-0.6B](https://huggingface.co/litert-community/Qwen3-0.6B/tree/main)
- Samsung NPU in LiteRT: "Samsung Exynos AI LiteCore" lists supported SoCs as Exynos 2500 (E9955) and Exynos 2600 (E9965) only, with an Android API 36 SDK requirement. The page was updated 2026-06-16. — [LiteRT Samsung](https://ai.google.dev/edge/litert/next/samsung)
- LiteRT 2.3.0 (October release notes) contains:
  - "NPU Scaling - Samsung NPU (Exynos AI LiteCore) with LiteRT"
  - "MediaTek NPU - Support expanded to all Android S+ versions"
  - GPU and vendor NPU libraries shipped as separate Maven packages
  - fused GPU kernels with "~12% faster decode"
  - Source: [LiteRT October release](https://developers.google.com/edge/litert/releases/litert_oct)
- The NPU guide ships separate runtime library modules: `google_tensor_runtime`, `samsung_runtime`, `mediatek_runtime` and `qualcomm_runtime_v69/v73/v75/v79/v81`. These are delivered as Play dynamic feature modules and selected with `NpuCompatibilityChecker.<Vendor>.isDeviceSupported()`, with CPU/GPU fallback. — [LiteRT NPU guide](https://ai.google.dev/edge/litert/next/npu)

**Is NPU worth it? 2025–26 measurements (arXiv abstracts only)**
- "When NPUs Are Not Always Faster" (May 2026) studied a CPU–NPU SoC. It found that "CPUs outperform NPUs in the compute-intensive Prefill stage (up to 1.6x)", that NPUs give only 1.05–1.2x in decode, and that more NPU offloading can raise energy use by up to 51%. — [arXiv 2605.27435](https://arxiv.org/abs/2605.27435)
- "Is Your NPU Ready for LLMs?" (Jul 2026) compared five frameworks including llama.cpp and GENIE across CPU, GPU and NPU. Framework-induced gaps reach "up to 10x" on NPUs. NPUs excel at prefill, and CPUs beat all other backends in decode. — [arXiv 2607.05475](https://arxiv.org/abs/2607.05475)
- llm.npu (2024, older) reported 22.4x faster prefill and more than 1,000 tok/s prefill for a billion-parameter model using NPU offload with chunked prompts. — [arXiv 2407.05858](https://arxiv.org/abs/2407.05858)
- HeteroInfer (2025) reported a 1.34–6.02x end-to-end speedup from GPU+NPU co-execution over GPU-only or NPU-only engines. — [arXiv 2501.14794](https://arxiv.org/abs/2501.14794)
- KV reuse on mobile NPUs (Sep 2026) reported TTFT reduced by 40–60% versus no reuse and prefix-only caching. — [arXiv 2609.34727](https://arxiv.org/abs/2609.34727)

**Measured LiteRT-LM speeds (Google, S26 Ultra; 1,024 prefill / 256 decode / 2,048 context; load time excluded)**
- Gemma 4 E2B (2,583 MB file):
  - CPU: 557 tok/s prefill, 46.9 tok/s decode, TTFT 1.8 s, 1,733 MB.
  - GPU: 3,808 tok/s prefill, 52.1 tok/s decode, TTFT 0.3 s, 676 MB.
  - Source: [E2B card](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm)
- Gemma 4 E4B (3,654 MB file):
  - CPU: 195 tok/s prefill, 17.7 tok/s decode, TTFT 5.3 s, 3,283 MB.
  - GPU: 1,293 tok/s prefill, 22.1 tok/s decode, TTFT 0.8 s, 710 MB.
  - Source: [E4B card](https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm)
- Earlier notes recorded real Android process footprints of about 2.0–2.9 GB for E2B on GPU. That is larger than the "CPU memory" column (see `runtime_device_reliability.md`, issues #3507 and #2202).

**Other engines**
- llama.cpp (build b12012, 30 Oct 2026) has three Snapdragon backends: CPU, Adreno OpenCL and Hexagon NPU. The Hexagon backend is logged as "experimental" and ships HTP libraries for v73, v75, v79 and v81.
  - The doc's example run is gemma-2-2b Q4_0 on Hexagon v79 (Snapdragon 8 Elite class): prompt eval of 1,024 tokens in 320 ms (3,200 tok/s) and decode at 47.6 tok/s.
  - The round values suggest an illustrative log rather than a benchmark; treat it as unverified.
  - Source: [llama.cpp Snapdragon README](https://github.com/ggml-org/llama.cpp/blob/master/docs/backend/snapdragon/README.md), [llama.cpp releases](https://github.com/ggml-org/llama.cpp/releases)
- llama.cpp OpenCL supports Adreno 750 (8 Gen 3), 810, 830 and 840 on Android. Adreno 6xx phone GPUs are "likely not supported due to the outdated driver and compiler". It supports Q4_0, Q4_K, Q8_0, MXFP4 and other quantisations. — [llama.cpp OPENCL.md](https://github.com/ggml-org/llama.cpp/blob/master/docs/backend/OPENCL.md)
- ExecuTorch v1.5.0/1.5.1 (Sep 2026) added "LLM quantization-aware distillation and Gemma 4 text-model enablement" for the Qualcomm backend, int8 KV cache support and Vulkan quantised execution improvements. — [ExecuTorch releases](https://github.com/pytorch/executorch/releases)
- Qualcomm AI Hub lists Gemma-4-E2B-it, E4B, Llama 3.2 1B/3B, Phi-4-mini, Qwen3 0.6B/1.7B/4B and Qwen3.5 0.8B/2B. Deployment is now through "GenieX". The older Genie runtime "will be deprecated soon", and exports need a Qualcomm AI Hub account and API token. — [ai-hub-models README](https://github.com/quic/ai-hub-models), [Llama 3.2 3B model README](https://github.com/quic/ai-hub-models/blob/main/src/qai_hub_models/models/llama_v3_2_3b_instruct/README.md)
- MLC-LLM is actively maintained (commits on 30 Oct 2026, e.g. a Gemma 3 sliding-window fix) but publishes no versioned releases since 2023. — [mlc-llm repo](https://github.com/mlc-ai/mlc-llm)
- MediaPipe LLM Inference (tasks-genai) is deprecated in favour of LiteRT-LM (already in the earlier notes, via [mediapipe #6248](https://github.com/google-ai-edge/mediapipe/issues/6248)).
- Samsung's own stack: a 2026 paper deployed a LLaMA-based multilingual model on Galaxy S24 (SM8650) and S25 (SM8750). It feeds task LoRAs as runtime inputs to one frozen graph and uses Dynamic Self-Speculative Decoding (DS2D) for "up to 2.3x speedup in decode time". This is a research and OEM system, not a third-party SDK. — [arXiv 2604.18655](https://arxiv.org/abs/2604.18655)

### Inferences
- **Galaxy S24.** Stay on LiteRT-LM GPU. On an Exynos 2400 S24 there is no supported NPU path in LiteRT at all. On a Snapdragon S24, only Gemma 3 1B/270M NPU builds exist, with fixed 1,280-token context, which is a quality step down from E2B and too short for 5 chunks plus prompt. NPU work is therefore not worth it for this app in 2026.
- **Mid-range 6–8 GB phones.** E2B on GPU (about 2–2.9 GB real footprint) is feasible if OpenCL works. The CPU fallback (about 1.7 GB+ and 1.8 s TTFT even on an S26 Ultra CPU) is the case where prefill dominates. E4B is not viable there (3.3 GB on CPU and 5.3 s TTFT on a flagship).
- **Engines.** ExecuTorch/QNN and GenieX are Qualcomm-only, need per-SoC AOT compilation and account-bound tooling, and would duplicate the LiteRT-LM integration. Not recommended for a solo developer. MLC-LLM lacks releases. llama.cpp is covered in Q5.
- **Upgrade timing.** The highest-value runtime step is to upgrade to the next LiteRT-LM release (expected to contain `clone()`) after the device regression pass described in the earlier notes. Use the 0.16.0 features already available now (Q3/Q4).

### Gaps
- No public LiteRT-LM benchmark exists for the Galaxy S24 (Snapdragon or Exynos) or for any mid-range SoC (Dimensity 7xxx/8xxx, Snapdragon 7-series). All Google numbers are S26 Ultra.
- No measured Gemma 4 E2B numbers for llama.cpp Hexagon or ExecuTorch QNN on an S24.
- Qualcomm AI Hub per-device TTFT numbers could not be retrieved; the site is not a static page.
- MediaTek NeuroPilot direct use (outside LiteRT) was not researched.
- The mapping of SoC codes to products (sm8650 = Snapdragon 8 Gen 3; mt6989/6991/6993 = Dimensity 9300/9400/9500) is from my own knowledge, not a fetched source.

## Q2. Model choice: Gemma 4 E2B vs E4B and other sub-4B models for grounded QA, refusal and format following

### Takeaway
No 2025–26 source evaluates Gemma 4 E2B on grounded-QA or abstention benchmarks (FaithEval, RAGTruth, FACTS). Model choice therefore has to be settled on the app's own question sets.

Published numbers suggest:
1. E4B is clearly stronger than E2B on general benchmarks, but too slow and heavy for mid-range phones.
2. Qwen3-4B and Gemma 3 4B have low summarisation-hallucination rates.
3. Qwen3.5-2B is weak at instruction following in non-thinking mode.
4. Vendor-reported IFEval for LFM3-1.7B is very high, but unverified.

Keep E2B as the default. If anything, test E4B as an opt-in "accurate mode" on 8 GB+ phones with working GPU. Do not switch families without a locked-set A/B.

### Cited Findings
- Gemma 4 official instruction-tuned results, E4B vs E2B:

  | Benchmark | E4B | E2B |
  |---|---|---|
  | MMLU Pro | 69.4% | 60.0% |
  | GPQA Diamond | 58.6% | 43.4% |
  | BigBench Extra Hard | 33.1% | 21.9% |
  | Tau2 | 42.2% | 24.5% |
  | MRCR v2 8-needle 128k | 25.4% | 19.1% |
  | OmniDocBench edit distance (lower is better) | 0.181 | 0.290 |

  - E2B has 2.3B effective parameters (5.1B with embeddings); E4B has 4.5B (8B with embeddings).
  - Both use a 512-token sliding window and support 128K context.
  - Google recommends temperature 1.0, top_p 0.95, top_k 64. MemoryVault uses 0.3 / 0.9 / 40.
  - The card gives no IFEval or grounding benchmark.
  - Source: [Gemma 4 model card](https://ai.google.dev/gemma/docs/core/model_card_4)
- The E2B LiteRT card says that on supported devices Gemma 4 is available through AICore as Gemini Nano, "the recommended path for production applications". — [E2B card](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm)
- Qwen3.5 small models (Qwen's own table; columns Qwen3-4B-2507 / Qwen3-1.7B / Qwen3.5-2B / Qwen3.5-0.8B):
  - Non-thinking IFEval: 83.4 / 68.2 / 61.2 / 52.1.
  - Non-thinking MMLU-Pro: 69.6 / 40.2 / 55.3 / 29.7.
  - Thinking IFEval: 87.4 / 72.5 / 78.6 / 44.0.
  - Thinking IFBench: 50.4 / 26.7 / 41.3 / 21.0.
  - Thinking LongBench v2: 42.8 / 26.5 / 38.7 / 26.1.
  - Source: [Qwen3.5-2B card](https://huggingface.co/Qwen/Qwen3.5-2B)
- Qwen3.5-4B in thinking mode: IFEval 89.8, IFBench 59.2, LongBench v2 50.0, MMLU-Pro 79.1. — [Qwen3.5-4B card](https://huggingface.co/Qwen/Qwen3.5-4B)
- LFM3-1.7B (Liquid's own table) IFEval: LFM3-1.7B 96.66, LFM2.5-2.6B 95.39, MiniCPM5-2B 87.83, Gemma 4 E4B 90.02, Qwen3.5-4B 92.52, Qwen3.5-9B 92.08. Its IFBench is 73.03 vs 44.56 for Gemma 4 E4B. Vendor-measured; the Qwen3.5-4B figure differs from Qwen's own 89.8. — [LFM3-1.7B card](https://huggingface.co/LiquidAI/LFM3-1.7B)
- SmolLM3-3B IFEval: 76.7, against Qwen2.5-3B 65.6, Llama 3.1-3B 71.6, Qwen3-1.7B 74.0 and Qwen3-4B 68.9 (non-reasoning table). In the reasoning table it scores 71.2 vs Qwen3-4B 85.4. — [SmolLM3-3B card](https://huggingface.co/HuggingFaceTB/SmolLM3-3B)
- Granite-4.0-micro IFEval average: 82.31. — [granite-4.0-micro card](https://huggingface.co/ibm-granite/granite-4.0-micro)
- RAG-tuned small model: LFM2-1.2B-RAG was fine-tuned on "1M+ samples of multi-turn interactions and multi-document samples". It recommends greedy decoding (temperature 0). The card gives no benchmark numbers. — [LFM2-1.2B-RAG card](https://huggingface.co/LiquidAI/LFM2-1.2B-RAG)
- Vectara HHEM hallucination leaderboard, grounded summarisation, current version (updated 22 Oct 2026):

  | Model | Hallucination | Answer rate |
  |---|---|---|
  | Qwen3-4B | 5.7% | 99.9% |
  | Gemma 3 4B | 6.4% | 67.3% |
  | Ministral 3B (2410) | 7.3% | — |
  | Phi-4-mini-instruct | 23.5% | — |
  | Ministral-3-3B-2512 | 24.2% | — |

  It contains no Gemma 4 E2B/E4B, Qwen3.5 small, or other sub-3B models. — [Vectara leaderboard](https://github.com/vectara/hallucination-leaderboard)
- The archived HHEM-2.3 board (older dataset, last updated 16 Oct 2025; flagged as older) gives hallucination rates for small models:

  | Model | Hallucination |
  |---|---|
  | Qwen3-4B | 2.7% |
  | Phi-4-mini | 3.4% |
  | Gemma 3 4B | 3.7% |
  | Qwen3-0.6B | 3.7% |
  | Qwen3-1.7B | 4.4% |
  | Gemma 3 1B | 5.3% |
  | Granite-4.0-micro | 6.5% |
  | Gemma 2 2B | 7.0% |
  | Qwen2.5-3B | 7.0% |
  | Llama 3.2 3B | 7.9% |
  | Qwen2.5-1.5B | 15.8% |
  | Llama 3.2 1B | 20.7% |

  Source: [HHEM-2.3 old-dataset branch](https://github.com/vectara/hallucination-leaderboard/tree/hhem-2.3-old-dataset). Rankings changed between datasets (Phi-4-mini went from 3.4% to 23.5%), so these are not stable.
- Earlier notes already hold FaithEval (2024 models; Phi-3.x near 0.06–0.13 on unanswerable items) and the Llama 3.2 1B legal-RAG refusal study (`abstention_grounding.md`). No 2025–26 FaithEval/RAGTruth results for Gemma 4, Qwen3.5 or LFM were found.
- LiteRT conversions exist for many alternatives, including Qwen3 0.6B/1.7B/4B, Qwen3.5-4B, SmolLM3-3B, LFM3-1.7B, Granite 4.x, Phi-4-mini-reasoning and Ministral-3-3B. Most were uploaded in Oct 2026. — [litert-community on HF](https://huggingface.co/litert-community)

### Inferences
- **No family switch yet.** The near-miss weakness (24–37/41) is the target. The published evidence does not identify a sub-3B model that is better than E2B at refusing near-misses, because no benchmark covers E2B.
- **Candidates worth one A/B on the locked set**, in order of plausibility:
  1. Gemma 4 E4B (same tokenizer and prompt format, so near-zero porting cost, but about 2.5–3x slower decode).
  2. Qwen3-4B / Qwen3-4B-2507 non-thinking (best HHEM, IFEval 83.4, but about 4B parameters; mid-range CPU latency likely above 10 s, unmeasured).
  3. LFM3-1.7B (smallest with strong claimed IFEval; vendor numbers unverified).
- **Avoid** Qwen3.5-2B/0.8B in non-thinking mode (IFEval 61.2/52.1). Avoid thinking modes, because they add hundreds of output tokens.
- **Measurement:** run all three question sets (first 83, held-out 89, locked 232) per model with the same retrieval. Report total correct, near-miss group correct and false-answer count on unanswerable items. Log `BenchmarkInfo` TTFT and decode tok/s on the S24 and one 6–8 GB phone. Accept a model only if the locked set improves by more than about 4 questions (about 2 percentage points; the noise band between runs is already 212–214) without raising false answers.
- **Sampling:** consider testing temperature 0 (greedy), as LFM2-RAG recommends. At 0.3, the run-to-run spread (78–82, 212–214) is partly sampling noise, which also makes A/B tests harder to read.

### Gaps
- No grounded-QA or abstention benchmark for Gemma 4 E2B/E4B, Gemma 3n, Qwen3.5 small or LFM3.
- No IFEval figure for Gemma 4 E2B in Google's card.
- Phi-4-mini and Llama 3.2 IFEval were not retrieved (Meta card gated).
- No BRIGHT or LongBench numbers for the smallest models beyond the Qwen tables.

## Q3. Low-cost techniques that raise small-model grounded-QA accuracy (prefix caching, constrained decoding, logit confidence, speculative decoding, compression, reordering, runtime LoRA)

### Takeaway
Three are available in the pinned LiteRT-LM 0.16.0 and are cheap to try:
1. Constrained decoding (LLGuidance JSON schema or regex) for the per-item YES/NO judgements and for an evidence-quote contract.
2. Runtime LoRA per conversation, if a refusal adapter is ever trained.
3. MTP speculative decoding for faster decode on GPU.

Logit-based confidence is not exposed in the Kotlin API. The new C++ `DecisionEngine` (calibrated P(true) and a shared prefill) is exactly the right primitive for the item judgements, but it is header-only and not yet released. Prefix caching (`clone()`) is a latency tool, not an accuracy one; it arrives in the next release.

### Cited Findings
- **Constrained decoding.** `enableResponseFormat` initialises LLGuidance. `sendMessage(..., responseFormat = ResponseFormat.json(schema) | ResponseFormat.regex(pattern))` is per message, and a call throws if response format was not enabled on the conversation. The Python/C++ docs describe the same feature. — [ResponseFormat.kt v0.16.0](https://github.com/google-ai-edge/LiteRT-LM/blob/v0.16.0/kotlin/java/com/google/ai/edge/litertlm/ResponseFormat.kt), [Conversation.kt v0.16.0](https://github.com/google-ai-edge/LiteRT-LM/blob/v0.16.0/kotlin/java/com/google/ai/edge/litertlm/Conversation.kt), [C++ constrained-decoding doc](https://github.com/google-ai-edge/LiteRT-LM/blob/main/docs/api/cpp/constrained-decoding.md)
- **Runtime LoRA.** `LoraConfig(loraPath, audioLoraPath)` can be set on `ConversationConfig` or `SessionConfig`, so different adapters can serve different conversations on one engine. — [Config.kt v0.16.0](https://github.com/google-ai-edge/LiteRT-LM/blob/v0.16.0/kotlin/java/com/google/ai/edge/litertlm/Config.kt)
  - Samsung-device research (S24/S25, Qualcomm) used LoRAs as runtime inputs to a single frozen graph "without recompilation or memory overhead". — [arXiv 2604.18655](https://arxiv.org/abs/2604.18655)
  - Earlier notes: a LoRA refusal fine-tune gave no gain on the app's human sets.
- **Calibrated decision API (unreleased).** `DecisionEngine::Decide` returns per-option probabilities, `expected_score = P("true")` for Boolean questions, and `confidence = 1 − H(p)/log K`. All questions share one prefill of `contents`, and the KV cache of the shared prefix is retained across calls. Header committed 28 Oct 2026; no implementation or Kotlin binding found. — [decision_engine.h](https://github.com/google-ai-edge/LiteRT-LM/blob/main/runtime/engine/decision_engine.h)
- **No logprob access in Kotlin.** Searching v0.16.0, v0.18.1 and main Kotlin sources found no score or logprob API. The C++ tree has `runtime/components/scoring_cpu_util.*`, which is internal. — [LiteRT-LM tree](https://github.com/google-ai-edge/LiteRT-LM/tree/main/runtime/components)
- **MTP speculative decoding (S26 Ultra, Gemma 4 E2B).**
  - GPU decode: 51.5 tok/s baseline rises to 66.5 (free form), 84.4 (code), 87.4 (rewrite) and 91.7 tok/s (summarise), with memory 791 → 762–817 MB.
  - CPU: 40.7 baseline becomes 36.3–47.5 tok/s, with memory 1,362 → 1,408–1,582 MB. That is a slowdown for some tasks.
  - The model must have been downloaded after 5 May 2026.
  - Source: [E2B card](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm)
  - E4B GPU: 21.9 → 36.7–49.4 tok/s; CPU: 17.0 → 21.1–29.5 tok/s. — [E4B card](https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm)
  - Earlier notes: MTP slows decode on Tensor G6 (PowerVR), per issue #2566 and the issue list.
- **Sampling defaults.** Google's recommended Gemma 4 sampling is temperature 1.0 / top_p 0.95 / top_k 64. — [Gemma 4 model card](https://ai.google.dev/gemma/docs/core/model_card_4)
- **Context compression and chunk reordering.** I found no 2025–26 primary source measuring these for sub-4B on-device RAG. arXiv searches for on-device context compression returned nothing relevant (search log, not a citable finding).

### Inferences
- **Per-item YES/NO judgements (dated list questions).** Now (0.16.0): enable `enableResponseFormat` and pass `ResponseFormat.regex("(YES|NO)")`. This removes format drift and parsing failures at zero latency cost. When `DecisionEngine` reaches Kotlin, it replaces N generate calls with one prefill and N scored questions, and adds a calibrated P(YES) that can be thresholded on the held-out set.
- **Main answers.** Test a JSON-schema contract `{"evidence":"<verbatim quote>","answer":"…"}` or a NO_ANSWER enum, in the spirit of the quote-then-verify design in `abstention_grounding.md`. Check `evidence` against the chunks (substring or LCS), as AnswerVerifier already does for digits. Expect maybe +1–3 on near-miss questions (inference, unmeasured), at a cost of about 20–40 extra output tokens (about 0.4–0.8 s at 50 tok/s on GPU).
- **MTP.** Enable on GPU only (`ExperimentalFlags.enableSpeculativeDecoding = true` in 0.16.0). Answers are one sentence, about 25–40 tokens, so the saving is roughly 0.15–0.3 s per answer at 52→70–90 tok/s (estimate). Keep it off on CPU and PowerVR. Measure with `BenchmarkInfo.lastDecodeTokensPerSecond` and confirm on the locked set that answers do not change; MTP is lossless in principle.
- **Do not prioritise** context compression or reordering: retrieval top-5 is already 98–99% and the context is only 5 chunks.

### Gaps
- No public accuracy effect of LLGuidance constraints on Gemma 4 E2B grounded QA.
- No release date for `clone()` or `DecisionEngine` in Kotlin.
- Whether LoRA on Gemma 4 `.litertlm` files is supported by the public converter was not verified.

## Q4. Prefill / time-to-first-token: what reduces it on device, with numbers

### Takeaway
On a working GPU, prefill of MemoryVault's roughly 700–900-token prompt is a small share of latency. Google's flagship number is 3,808 tok/s, about 0.2 s; most of the 1.8 s is decode plus conversation setup. Prefill dominates only on the CPU fallback (557 tok/s on an S26 Ultra; slower on S24 and mid-range CPUs) and in the repeated per-item judgement calls.

The cheapest wins, in order:
1. Reuse instead of re-creating the conversation and system preface. Use `clone()` once released; meanwhile, put the static instructions first and the daily date after them.
2. Shorten the fixed preface.
3. Load only the prefill signatures needed (earlier notes: about 0.5 GB less memory).

NPU prefill and KV quantisation are research-grade for this app.

### Cited Findings
- **Own code (local read).**
  - `LiteRtGenerator.generate()` creates a new `Conversation` with `systemInstruction` for every call and closes it afterwards. Nothing is reused between questions or items.
  - The engine uses `maxNumTokens = 4096` and does not use `prefillPrefaceOnInit`.
  - `PromptBuilder` puts a static instruction block of about 1,115 characters (measured locally) first in the user prompt. Then comes "Today is …" (changes daily), then the context (up to a 4,000-char budget), then the question. `SYSTEM_PROMPT` is one short sentence.
  - The per-item judgement prompt repeats an instruction plus 4-example block (estimate about 600 characters; the measurement was interrupted) plus the question, for every item.
  - Source: local files `app/src/main/java/com/memoryvault/app/ml/llm/LiteRtGenerator.kt`, `ml/rag/PromptBuilder.kt`, `ml/rag/LlmService.kt` (repo; no URL).
- **Gemini Nano Prompt API prefix caching (experimental, Pixel 9).**
  - A 300-token fixed prefix plus 50-token suffix goes from 0.82 s to 0.45 s.
  - A 1,000-token prefix plus 100-token suffix goes from 2.11 s to 0.5 s.
  - Implicit caching stores cache files in app-private storage. It is text-only and available "only on a subset of the supported devices".
  - Source: [ML Kit prefix caching](https://developers.google.com/ml-kit/genai/prompt/android/prefix-caching)
  - Google's guidance is to use prefix caching for prompts "over 200 words". — [Prompt API optimisation guidance](https://developer.android.com/agents/skills/device-ai/ml-kit-genai-prompt-api/references/prompt-optimization)
- **LiteRT-LM prefix caching** via `Conversation.clone()` is in the next release (see Q1). — [#3824](https://github.com/google-ai-edge/LiteRT-LM/issues/3824)
- **Prefill throughput (S26 Ultra).** E2B GPU 3,808 tok/s and CPU 557 tok/s; E4B GPU 1,293 and CPU 195 tok/s. — [E2B card](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm), [E4B card](https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm)
- **Prompt-cache research.**
  - Distributed prompt caching on Raspberry Pi Zero 2W with Gemma 3 270M cut TTFT by 93.12% on average (MMLU prompts). — [arXiv 2602.22812](https://arxiv.org/abs/2602.22812)
  - Mobile-NPU KV reuse cut TTFT by 40–60% compared with no reuse and prefix-only caching. — [arXiv 2609.34727](https://arxiv.org/abs/2609.34727)
- **NPU prefill.**
  - llm.npu: 22.4x faster prefill on average (2024, older). — [arXiv 2407.05858](https://arxiv.org/abs/2407.05858)
  - Contradicted in 2026 by a stage-level study where CPUs beat the NPU in prefill by up to 1.6x on its SoC. — [arXiv 2605.27435](https://arxiv.org/abs/2605.27435)
  - Another 2026 study found framework gaps of up to 10x on NPU, with NPUs winning prefill. — [arXiv 2607.05475](https://arxiv.org/abs/2607.05475)
- **KV-cache quantisation.**
  - Adaptive 2/4/8/16-bit KV precision is reported to reduce memory and latency near FP16 accuracy (abstract gives no device TTFT numbers). — [arXiv 2604.04722](https://arxiv.org/abs/2604.04722)
  - ExecuTorch 1.5 added int8 KV cache support. — [ExecuTorch releases](https://github.com/pytorch/executorch/releases)
  - LiteRT-LM exposes no KV-quantisation option in its Kotlin config (checked `Config.kt`).
- **Signatures and memory.** Earlier notes: loading only `decode` and `prefill_128` signatures via `selected_signatures` cut E2B resident memory from about 2.57 GB to about 2.0 GB ([#3507](https://github.com/google-ai-edge/LiteRT-LM/issues/3507)).

### Inferences
- **Back-of-envelope estimates** (my estimates; about 4 chars per token; S26 Ultra rates as an upper bound for the S24):
  - The static preface of about 280 tokens costs about 0.07 s on GPU but about 0.5 s on CPU.
  - A list question with 8 items re-prefills about 150 tokens of instructions per item: about 1,200 tokens, or about 2.2 s on CPU and 0.3 s on GPU.
  - With `clone()` from a pre-filled instruction conversation, both costs mostly disappear. Expected TTFT savings are about 25–35% per answer on CPU and more on multi-item questions. On GPU the saving is small and mostly from avoided conversation setup (unmeasured).
- **Steps to do now, without waiting:**
  1. Move "Today is …" after the static instructions so the prefix is byte-identical across days; this is needed for any cache.
  2. Trim the preface: the two in-prompt examples include literal values that the earlier code review showed leaking into answers.
  3. Reduce `MAX_CONTEXT_TOKENS` from 4,096 to about 2,048 if the 4,000-char budget plus answer fits (estimate about 1,400 tokens). A smaller window speeds loading and reduces memory; the code comment already says so. Verify that no locked-set prompt is truncated.
  4. Reuse one conversation per item batch by sending items as follow-up messages, or wait for `clone()`.
- **Measuring:**
  - Enable `ExperimentalFlags.enableBenchmark` in a debug build.
  - Record `timeToFirstTokenInSecond`, `lastPrefillTokenCount` and `initTimeInSecond` for every locked-set question on GPU and forced CPU, on the S24 and one 6–8 GB phone.
  - Report the median and p90 of TTFT and total time before and after each change.
  - Accuracy must stay within the existing 212–214 band.
- **Prefill strategy.** Do not pursue NPU prefill or KV quantisation for MemoryVault. They are unsupported for E2B on the target SoCs, and 2026 results disagree on whether the NPU even wins.

### Gaps
- No measured LiteRT-LM TTFT for MemoryVault-sized prompts on an S24 or a mid-range phone. The app's own 1.8 s / 3.8 s figures are end-to-end and not split into prefill and decode.
- Exact token counts of the app's prompts were not measured (the tokenizer was not run).
- `clone()` cost (KV copy time and memory) is not documented.

## Q5. Should the app keep llama.cpp? Cost and benefit of Gemini Nano as a zero-download option

### Takeaway
**llama.cpp.** Drop it from the shipped app and keep it only as a desktop or research harness. On the app's own measurements it is 7–14x slower than LiteRT-LM CPU (25–53 s vs 3.8 s). LiteRT-LM's CPU backend initialises on devices where its GPU fails, and the extractive fallback already covers total failure. Its unique advantages (logits for confidence, GBNF, a mature prompt cache) are now partly available in LiteRT-LM: LLGuidance now, `clone()` next, `DecisionEngine` later.

**Gemini Nano.** It does not cover the Galaxy S24 at all. It does cover a meaningful set of 2025–26 phones, including some mid-range ones (e.g. POCO X7 Pro/X8 Pro, Reno 14/15 Pro). There it saves the 2.6 GB download and offers prefix caching. However, it brings model-version drift (nano-v2/v3/v4), foreground-only use, quotas and a Beta API. It is a post-launch option behind the existing `TextGenerator` interface, evaluated per Nano version.

### Cited Findings
- **Own measurements** (project context): LiteRT-LM about 1.8 s GPU and 3.8 s CPU on the S24; the patched llama.cpp .aar 25–53 s on CPU. The `LiteRtGenerator.kt` header comment states the same.
- **LiteRT-LM CPU still works where GPU init fails** (e.g. Exynos 2600 issues, where `Backend.CPU()` initialises). From earlier notes: [#2114](https://github.com/google-ai-edge/LiteRT-LM/issues/2114), [#1864](https://github.com/google-ai-edge/LiteRT-LM/issues/1864).
- **llama.cpp status.** Hexagon NPU is "experimental". OpenCL supports Adreno 7xx/8xx, not Mali, Xclipse or PowerVR per its support table. Exynos S24 phones (Xclipse 940) therefore gain no GPU path from llama.cpp OpenCL. — [Snapdragon README](https://github.com/ggml-org/llama.cpp/blob/master/docs/backend/snapdragon/README.md), [OPENCL.md](https://github.com/ggml-org/llama.cpp/blob/master/docs/backend/OPENCL.md)
- **Nano device list.** Prompt API ("Custom generation and agent") devices are listed by Nano version (fetched Oct 2026):
  - nano-v2: e.g. Honor Magic 7/V5, OnePlus 13/13s, POCO F7 Ultra, F8 Pro/Ultra, X7 Pro and X8 Pro, Galaxy Z Fold7 and Z TriFold, Xiaomi 15/17 series.
  - nano-v3: Pixel 9/10 series, Galaxy S26/S26+/S26 Ultra, OPPO Find X8/X9, Reno 14 Pro/15 Pro, vivo X200/X300, OnePlus 15/15R, and others.
  - nano-v4: Pixel 11 series, Galaxy Z Flip8/Fold8.
  - The Galaxy S24 is absent. The S25 series appears only in the summarisation/proofreading/rewriting task list.
  - Source: [ML Kit GenAI overview](https://developers.google.com/ml-kit/genai)
- **Prompt API feature maturity labels:** Direct model access (Beta), system instructions (Beta), prefix caching (Experimental), structured output (Alpha), thinking (Beta), function calling (Preview). — [Prompt API get started](https://developers.google.com/ml-kit/genai/prompt/android/get-started)
- **Prefix caching on Nano:** see Q4 (Pixel 9: 2.11 → 0.5 s for a 1,000-token prefix). — [ML Kit prefix caching](https://developers.google.com/ml-kit/genai/prompt/android/prefix-caching)
- **Earlier notes** (not repeated in detail): inference only while the app is the top foreground app; `BUSY` and `PER_APP_BATTERY_USE_QUOTA_EXCEEDED` quotas; input under about 4,000 tokens; different outputs per Nano version. — [ML Kit GenAI overview](https://developers.google.com/ml-kit/genai), `runtime_device_reliability.md` §5.

### Inferences
- **Removing llama.cpp:**
  - Benefits: removes a locally patched native .aar, which means less 16 KB-alignment and ABI maintenance (see the earlier notes' 16 KB deadline) and a smaller APK. It also removes a code path that, at 25–53 s, is not a usable answer time.
  - Cost: loss of a fallback for devices where LiteRT-LM fails on both GPU and CPU. The extractive answer already covers that case.
  - Keep a desktop llama.cpp or llama-cpp-python harness on the RTX 3060 PC for logprob and grammar experiments on the question sets. These are research tasks the phone runtime cannot yet do.
  - Effort: about 0.5–1 day. Verify by running the locked set with llama.cpp disabled and forcing CPU on the S24 to confirm the fallback chain (GPU → CPU → extractive).
- **Gemini Nano:**
  - Benefits: only for new installs on supported phones. Users skip the 2.6 GB download and get faster first use, and possibly better speed via prefix caching.
  - Costs: three model variants to evaluate (each must be run on the 83/89/232 sets on a real device of that version); answer-style drift breaking AnswerVerifier assumptions; foreground-only use; quotas; a Beta API.
  - Effort: about 3–5 days for integration and an eval harness, plus ongoing re-evaluation when AICore updates the model silently.
  - Verdict: defer until after launch. If done, gate on `checkStatus()==AVAILABLE`, user-initiated foreground queries and a prompt under about 3k tokens. Fall back to LiteRT-LM on any `GenAiException`, and log `getBaseModelName()` with each answer for analysis.
  - An inference to test, not a fact: since Google says Gemma 4 is served as Nano on supported devices, the app's E2B prompt may transfer reasonably to nano-v3/v4.

### Gaps
- No published quality comparison between Nano versions and Gemma 4 E2B on grounded QA.
- AICore quota numbers are unpublished.
- The Nano device list changes; there is no "last updated" date for the list section itself.
- Share of the app's target users (Indian market, mid-range) on Nano-supported devices is unknown.
