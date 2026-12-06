# Competitive landscape and trust factors for "search and ask questions about your own saved content" products (as of Oct 2026)

Method note: research done 2026-10-12. Several pages (Android Authority, GeekWire, Tom's Guide, Digital Trends) returned 403 or empty on fetch, so claims drawn from them are from search-result summaries only and are tagged [secondary summary]. Items fetched directly are tagged [fetched]. Reddit and Play Store review text were NOT retrievable via the search tool; no direct user quotes from those are included (see Gaps). Nothing here is invented; anything uncertain is in Gaps.

## 1. Google ecosystem: Pixel Screenshots, Ask Photos, Gemini Nano/AICore, EmbeddingGemma, AI Edge Gallery

### Takeaway
Google's closest analog (Pixel Screenshots) is on-device, scope-limited to user-taken screenshots, limited to Pixel 9+ and only three languages, and shows search plus action chips rather than a rich Q&A. Google's cloud-based Ask Photos was paused in 2025 for latency, quality and UX, which is the clearest public admission that "ask your own content" is hard to make reliable. Google is also publishing the exact building blocks (EmbeddingGemma, LiteRT-LM, Gemma 4) MemoryVault uses, so the technical moat is not the model but reliability and UX.

### Cited Findings
- Pixel Screenshots official help page: natural-language search across screenshots with action chips; notes and reminders; Collections; AI-generated titles and summaries; Gboard autofill suggestions from screenshots. [fetched] — [Google Pixel Help](https://support.google.com/pixelphone/answer/15312581?hl=en)
- Supported devices on that page: Pixel 9 and Pixel 10 families, and Pixel 11 families. Supported languages: English, German, Japanese only. Supported countries: Australia, Canada, Germany, India, Ireland, Japan, Malaysia, Singapore, UK, US. [fetched] — [Google Pixel Help](https://support.google.com/pixelphone/answer/15312581?hl=en)
- Limitations listed by Google: AI features require an eligible Google Account (disabled otherwise); model downloads only over Wi-Fi and AI features remain limited until it finishes; screenshots are processed in the background only if Background app usage is allowed, otherwise only while charging and "idle is not guaranteed"; backup/restore works only device to device; deleting a screenshot from the file system also deletes it from the app. [fetched] — [Google Pixel Help](https://support.google.com/pixelphone/answer/15312581?hl=en)
- The help page describes search and action chips but does not describe a question-and-answer feature; the page offers "Delete all AI summaries and metadata" as a privacy control. [fetched] — [Google Pixel Help](https://support.google.com/pixelphone/answer/15312581?hl=en)
- At launch (Aug 2024) it was described as using on-device multimodal Gemini Nano, Pixel 9 only, processing only manually taken screenshots (contrast with Recall); keyword searches like "bikes" pull matching screenshots; voice search accepted. [secondary summary] — [AlternativeTo](https://alternativeto.net/news/2024/8/google-launches-pixel-screenshots-an-ai-powered-on-device-search-for-user-captured-images); [Slashdot/Verge](https://tech.slashdot.org/story/24/08/13/208224/google-makes-your-pixel-screenshots-searchable-with-recall-like-ai-feature)
- Reader reactions to the launch: some praised on-device processing; others said they do not trust phones' opaque encrypted traffic, worried the same infrastructure could later capture screenshots automatically, and noted Google Photos backup could send images to cloud. One asked what the AI adds beyond existing on-device image/text search. [fetched, comments] — [Slashdot](https://tech.slashdot.org/story/24/08/13/208224/google-makes-your-pixel-screenshots-searchable-with-recall-like-ai-feature)
- Hands-on: 9to5Google reported captures can sit unprocessed by Gemini Nano until the user opens one and taps "Process now"; library still works without AI (browse, collections, notes, reminders). [secondary summary] — [9to5Google](https://9to5google.com/?p=640659)
- Android Authority review tested ~1,800 screenshots; headline warns about AI hallucinations; only ~300 got processed; "rough edges". Could not fetch full text (403) so specific wrong answers are unknown. [secondary summary] — [Android Authority](https://www.androidauthority.com/pixel-screenshots-review-3476772)
- MobileSyrup hands-on: "imperfect but surprisingly helpful", foundation strong but not fully reliable. [secondary summary] — [MobileSyrup](https://mobilesyrup.com/2024/08/21/pixel-screenshots-hands-on/)
- Google Photos Ask Photos: Google paused rollout in June 2025 "at very small numbers". PM Jamie Aspinall wrote that "Ask Photos isn't where it needs to be, in terms of latency, quality and ux" and promised an improved version in about two weeks that restores speed and recall of the original search. Engadget notes it uses the Gemini chatbot and began limited early access in Sept 2024. [fetched] — [Engadget](https://engadget.com/ai/google-has-paused-the-ask-photos-rollout-182409437.html)
- A user who asked to turn Ask Photos off said it was much slower with less obvious benefit than traditional search (user complaint that prompted the PM reply). [secondary summary] — [Android Authority](https://www.androidauthority.com/google-photos-ask-photos-pause-3563859)
- EmbeddingGemma (announced 2025-09-04): 308M parameters (~100M model + ~200M embedding), under 200MB RAM with quantization-aware training, 100+ languages, 2K token context, Matryoshka outputs 768 truncatable to 512/256/128, under 15ms for 256 tokens on EdgeTPU, same tokenizer as Gemma 3n, designed for on-device RAG with Gemma 3n; supported in LiteRT, llama.cpp, sentence-transformers, etc. [fetched] — [Google Developers Blog](https://developers.googleblog.com/introducing-embeddinggemma/)
- Google AI Edge Gallery (open source, Beta): Android 12+; Gemma 4 family with Thinking Mode; "EmbeddingGemma 2" powers Instant Media Search and Video Moment Finder (natural-language photo/video search); FunctionGemma 270m for Mobile Actions; Audio Scribe; Ask Image; Agent Skills; built-in model benchmarking. The page does not mention RAG over documents. [fetched] — [GitHub google-ai-edge/gallery](https://github.com/google-ai-edge/gallery)
- LiteRT-LM (Google blog): Gemma 4 E2B decode "52 tokens/sec" on Android GPU (OpenCL) on Samsung S26 Ultra, 56 on iPhone 17 Pro, multi-token prediction up to 2.2x decode speedup; model ~2.58GB; function calling and constrained decoding for JSON schemas are supported; Kotlin and C++ APIs on Android. [fetched] — [Google Developers Blog](https://developers.googleblog.com/blazing-fast-on-device-genai-with-litert-lm/)

### Inferences
- Google itself ships on-device image search (Edge Gallery) but has not shipped a trusted document-QA-with-abstention product; this space is still open for a rigorous player.
- Pixel Screenshots' limits (3 languages, Google-account gating, Pixel only, processing "not guaranteed", device-to-device-only backup) are exactly where MemoryVault can be better: any-device, no account, multilingual, guaranteed indexing status visibility, real export/backup.
- The "unprocessed until you tap Process now" and "only 300 of 1,800 processed" reports show that incomplete indexing silently produces "missing item" failures. A visible index-coverage indicator is a trust feature.
- Ask Photos' pause shows that even Google with cloud compute traded recall and speed for LLM answers and lost; a retrieval-first design (fast classic search results shown first, LLM answer layered on top) is the safer pattern.

### Gaps
- Could not read the Android Authority review body (403): specific hallucination examples unavailable.
- No Reddit/Play Store text retrievable for Pixel Screenshots complaints; search tool surfaced none. Whether Pixel Screenshots has a true Q&A answer mode at Pixel 10/11 (Magic Cue relationship) not verified.
- Whether the Ask Photos "improved version" fully shipped and its present state in Oct 2026 was not verified.
- Circle to Search and Pixel Recorder were not researched (low relevance to personal-content Q&A).

## 2. Apple, Microsoft, Rewind/Limitless, Samsung, notes/knowledge tools

### Takeaway
The pattern across big vendors is that "personal context" assistants either slip their launch dates (Apple Siri), trigger privacy backlash (Recall), or get shut down/acquired (Rewind/Limitless). Trust is lost via over-collection and unreliable answers; products that stay scoped, user-controlled, and verifiable survive.

### Cited Findings
- Apple: Bloomberg-sourced reporting (Feb 2026) said the Gemini-powered Siri including "personal context" slipped from iOS 26.4 toward 26.5 and iOS 27 because of reliability problems: Siri not consistently processing queries, slow responses, accuracy issues. Apple signed a multi-year deal with Google in Jan 2026 for Gemini in Apple Intelligence. [secondary summary] — [iGeeksBlog](https://www.igeeksblog.com/apple-delays-gemini-powered-siri-features-ios-26-4-ios-27/); [ChannelNews](https://www.channelnews.com.au/apples-ai-powered-siri-upgrade-hits-new-delays-ahead-of-ios-26-4/)
- Apple iOS 27: public release date set for 2026-09-14 per MacRumors; Siri AI with personal context, on-screen awareness and a rebuilt semantic Spotlight/Photos/Mail index is described in previews; some outlets say Siri AI is beta and English-only at launch with other languages following in October and not available in EU/China at first. Post-launch reliability not confirmed. [secondary summary] — [MacRumors](https://macrumors.com/2026/09/09/apple-announces-ios-27-release-date/); [Digital Trends](https://www.digitaltrends.com/phones/finding-photos-is-so-much-easier-with-siri-ai-in-ios-27-that-i-no-longer-scroll/)
- Microsoft Recall: withdrew from broad release in 2024 after security criticism; returned opt-in in April 2025 on Copilot+ PCs requiring Windows Hello. One year on (2026), GeekWire reports experts have repeatedly shown attackers can reach the stored data; Microsoft says it is safe. [secondary summary] — [GeekWire](https://www.geekwire.com/2026/one-year-after-its-rocky-launch-microsofts-windows-recall-still-raises-security-red-flags/)
- Recall reliability: The Register's testing (via Tom's Guide) found the sensitive-data filter fails "in many cases"; a document with passwords was fully captured. TotalRecall Reloaded researcher says authentication prompts can be forced to extract data; Microsoft denies a flaw. Tweaktown reported snapshot delays causing timeline gaps. [secondary summary] — [Tom's Guide](https://www.tomsguide.com/computing/online-security/microsofts-windows-recall-is-reportedly-still-capturing-passwords-and-social-security-numbers-even-after-its-relaunch); [TechRadar](https://www.techradar.com/computing/windows/microsofts-recall-tool-is-back-and-still-has-major-security-concerns-but-the-company-denies-any-data-risk); [TweakTown](https://www.tweaktown.com/news/101877/microsoft-confirms-fix-for-windows-recalls-biggest-problem-is-try-turning-it-on-and-off/index.html)
- Rewind / Limitless: Meta acquired Limitless on 2025-12-05; the Rewind Mac app's final update disabled all screen and audio capture from 2025-12-19; Pendant sales ended; service ended in EU, UK, Brazil, China, Israel, South Korea, Turkey with data deleted after Dec 19 unless exported; an all-data export tool was added; continuing users had to accept an updated privacy policy. [fetched] — [9to5Mac](https://9to5mac.com/2025/12/05/rewind-limitless-meta-acquisition/)
- Samsung: Personal Data Engine (Galaxy S25 onward) runs on device, encrypted with Knox Vault, learns habits to power Now Brief and voice photo search in Gallery; works only while the "Personal Data Intelligence" menu is on, and analysed data is deleted when switched off. Now Brief needs a Samsung account, varies by country/language/model and requires One UI 8+. No Perplexity linkage verified. [secondary summary] — [Samsung Croatia newsroom](https://www.samsung.com/hr/news/local/vasa-privatnost-osigurana-tehnologija-koja-pokrece-sigurna-i-personalizirana-galaxy-ai-iskustva); [Samsung Czech newsroom](https://news.samsung.com/cz/samsung-galaxy-ai-nabizi-zabezpecene-personalizovane-sluzby-bez-naruseni-vaseho-soukromi)
- NotebookLM (cloud, source-grounded, inline citations): reviewers stress a citation is not proof of correctness, and that it can over-extend source content; one secondary guide reports "source blindness" ("not found" though material visible) after a Feb 2026 model change and that on unanswerable questions it sometimes uses training knowledge instead of saying "I don't know" (unverified). A Dec 2025 Zenodo preprint claims grounding does not eliminate hallucination (not peer reviewed). [secondary summary] — [UD HK](https://ud.hk/en/blogs/insight/article/2026-07-07-notebooklm-no-hallucination); [Zenodo](https://zenodo.org/records/18043672); [st-hakky guide](https://book.st-hakky.com/en/service/how-to-use-notebooklm-and-information-about-hallucination)
- Notion AI: a hallucination guide notes it is an LLM without a verified fact database and recommends asking for citations and cross-checking original pages. No independent error-rate data found. [secondary summary] — [WiseChecker](https://wisechecker.com/?p=6505)
- Mem: reviews say Mem Chat queries personal notes effectively but no free tier, and one 2026 review reports sync conflicts in heavy multi-device use; Reflect: E2E encryption, manual linking, one user found its search weaker than Mem's (single anecdote). Marketing-style sources. [secondary summary] — [AI Agent Rank](https://aiagentrank.io/blog/mem-ai-review-2026); [Aloa](https://aloa.co/ai/comparisons/ai-note-taker-comparison/mem-vs-reflect)
- Obsidian Smart Connections / Copilot: both can use local Ollama models/embeddings; Smart Connections strong for related-note discovery, Copilot for chat; embedding generation is desktop-only on mobile; indexing can slow the vault; Copilot's advanced Vault QA is a paid tier. [secondary summary] — [Smart Connections GitHub issue 559](https://github.com/brianpetro/obsidian-smart-connections/issues/559); [PromptQuorum](https://www.promptquorum.com/de/power-local-llm/local-llm-with-obsidian-2026)
- Khoj (AGPL-3.0): self-host or hosted cloud; sources PDFs, Markdown, Notion, Word, org-mode, images; works with local or cloud LLMs; no Android app described. [fetched] — [GitHub khoj-ai/khoj](https://github.com/khoj-ai/khoj)

### Inferences
- Big vendors' personal-context features have repeatedly missed on reliability (Apple, Google Ask Photos) or trust (Recall). A product that publishes its own accuracy and abstention numbers would be unusual.
- Rewind's shutdown with a short export window is a lesson: users in this category fear lock-in and vanishing data; a documented, open export format and local-only storage directly addresses this.
- Recall shows that sensitive-content filtering is unreliable; MemoryVault's user-selected folder scope (not passive capture) plus a way to exclude/hide sensitive items and an app lock is the safer posture.

### Gaps
- Not covered with evidence: Honor/Xiaomi/Huawei assistants, Evernote/OneNote search, Dropbox Dash, Apple Notes search, Heptabase, Reflect pricing, Mem.ai current status, Notion AI pricing. No reliable sources found in this pass.
- Prices for Apple/Samsung/Recall (free as part of OS/hardware) not explicitly sourced.
- Whether Apple's personal-context Siri actually works reliably after 2026-09-14 release is unverified.
- Recall facts rely on secondary summaries (GeekWire and Tom's Guide pages 403/truncated).

## 3. Open-source local RAG and Android apps; retrieval and abstention techniques

### Takeaway
Most open-source local RAG tools are desktop/server oriented and say little about abstention; the only concrete abstention mechanism found is a retrieval-similarity threshold. Android apps with document RAG are few and immature, so a rigorous on-device Android RAG with explicit "not found" behaviour is a genuine gap.

### Cited Findings
- PrivateGPT: README lists retrieval with citations and agentic RAG, uses an external OpenAI-compatible inference/embedding endpoint (example embedding model mxbai-embed-large via Ollama); the page says nothing about hallucination checks or abstention; "fully offline" was a description of the 2023 version, not the current one. [fetched] — [GitHub zylon-ai/private-gpt](https://github.com/zylon-ai/private-gpt)
- A blog says PocketPal (popular Android/iOS local-LLM runner) lacks PDF/document processing and that mobile RAG is hard because it needs an embedding model and vector DB alongside the LLM (may be outdated). [secondary summary] — [St-Hakky Book](https://book.st-hakky.com/en/news/offline-smartphone-ai-no-cloud-uploads)
- Vecy is listed as an Android app for chatting with local files/photos using 0.5B-3.5B models (directory listing only; unverified). [secondary summary] — [Neura Market](https://neura.market/directories/ai-tools/vecy-on-device-ai-llm-app-for-rag)
- An iOS app developer (LatentChat) explained on Reddit that if the model cannot reference an added document the similarity with the prompt was too low, and said a threshold setting was planned: the one concrete abstention approach found (similarity cutoff). [secondary summary] — [r/reactnative mirror](https://redlib.hbubli.cc/r/reactnative/comments/1hvs3of/react_native_local_ai)
- Google AI Edge Gallery ships local embedding-based media search but no document-RAG feature on its README. [fetched] — [GitHub google-ai-edge/gallery](https://github.com/google-ai-edge/gallery)
- AnythingLLM, Msty, LocalGPT, MLC Chat, Layla, llama.cpp Android demos: not retrieved in this pass.

### Inferences
- Retrieval-score thresholds, plus a prompt that forces "answer only from the excerpts or say not found", is the common baseline; none of the sources show verification (e.g., checking that the answer span appears in retrieved text), which MemoryVault could add.
- Because Gallery has the pieces (EmbeddingGemma, Gemma 4, LiteRT-LM) but no document QA, the category is not crowded on Android.

### Gaps
- No evidence on Layla, MLC Chat, AnythingLLM, Msty, LocalGPT retrieval/abstention techniques; no benchmark of abstention in any of them.
- No Play Store review data was retrievable.

## 4. User complaints in the category

### Takeaway
Documented complaints cluster into: slow answers and weaker-than-keyword-search results (Ask Photos), silent incomplete processing (Pixel Screenshots), over-trusted citations and "answers from outside the sources" (NotebookLM), privacy and over-capture fear (Recall, Pixel launch comments), geographic/language gating (Pixel Screenshots, Siri AI), and thermal/throttling limits (mobile LLM benchmarks).

### Cited Findings
- Slow and worse than classic search: Ask Photos user feedback and Google PM admission on latency, quality, UX. [fetched/secondary] — [Engadget](https://engadget.com/ai/google-has-paused-the-ask-photos-rollout-182409437.html); [Android Authority](https://www.androidauthority.com/google-photos-ask-photos-pause-3563859)
- Missing items due to incomplete processing: Pixel Screenshots needs "Process now"; only ~300 of 1,800 screenshots processed in Android Authority's test. [secondary summary] — [9to5Google](https://9to5google.com/?p=640659); [Android Authority](https://www.androidauthority.com/pixel-screenshots-review-3476772)
- Language/region gating: Pixel Screenshots English/German/Japanese in 10 countries; Siri AI reportedly English-only initially, EU/China excluded. [fetched/secondary] — [Google Pixel Help](https://support.google.com/pixelphone/answer/15312581?hl=en); [Digital Trends](https://www.digitaltrends.com/phones/finding-photos-is-so-much-easier-with-siri-ai-in-ios-27-that-i-no-longer-scroll/)
- Privacy fear and distrust of vendor claims: Recall backlash (UK ICO investigated per CNN coverage), reader comments on Pixel launch. [secondary summary] — [Reclaim The Net](https://reclaimthenet.org/microsofts-recall-returns-with-privacy-concerns-looming); [Slashdot](https://tech.slashdot.org/story/24/08/13/208224/google-makes-your-pixel-screenshots-searchable-with-recall-like-ai-feature)
- Wrong-but-grounded answers: reviewers warn that a citation does not guarantee correctness and that NotebookLM can over-extend source content. [secondary summary] — [UD HK](https://ud.hk/en/blogs/insight/article/2026-07-07-notebooklm-no-hallucination)
- HN demand signal: people ask for open-source, local, plain-English photo search because they do not want to upload to the cloud. [secondary summary] — [HN item 27080549](https://hn.nuxtjs.org/item/27080549)
- Thermal/battery: arXiv study (Mar 2026) found thermal management, not peak compute, is the main constraint on mobile LLM inference; throughput on one flagship iPhone fell by nearly half within two iterations and on Galaxy S24 Ultra the OS imposed a GPU frequency floor that ended inference. [secondary summary] — [arXiv 2603.23640](https://arxiv.org/html/2603.23640v1)
- Storage/sync: Pixel Screenshots backup only device to device; Smart Connections embeddings need regeneration per device on some sync setups. [fetched/secondary] — [Google Pixel Help](https://support.google.com/pixelphone/answer/15312581?hl=en); [PromptQuorum](https://www.promptquorum.com/de/power-local-llm/local-llm-with-obsidian-2026)

### Inferences
- The two worst failure modes for MemoryVault's use cases (insurance due date, "what did I save yesterday") are a confidently wrong date and a silently missing item. Both are verifiable with rule-based checks (date extraction from the cited span; showing count/list of items for a day from metadata, not from the LLM).
- OCR failures and non-English quality are widely implied but no direct complaint source was retrieved.

### Gaps
- No directly quoted Reddit, Play Store, or HN user reviews retrieved; no verified OCR-failure complaints; no verified non-English accuracy complaints beyond language gating; battery-drain figures for indexing not found.

## 5. Features that increase trust

### Takeaway
Evidence supports: scoped capture the user controls, visible sources, honest status/coverage, explicit delete/export controls, reminders and collections that work without AI, and verifiable (checkable) citations. Direct evidence for confidence indicators, correction loops and highlighted spans is limited; those recommendations are inferences.

### Cited Findings
- Pixel Screenshots keeps non-AI functions (browse, collections, notes, reminders) usable when AI is off or unprocessed, and gives a "Delete all AI summaries and metadata" control. [fetched/secondary] — [Google Pixel Help](https://support.google.com/pixelphone/answer/15312581?hl=en)
- Pixel Screenshots reminder on a screenshot, and Collections (three ways to create). [fetched] — [Google Pixel Help](https://support.google.com/pixelphone/answer/15312581?hl=en)
- Samsung PDE provides an on/off switch that deletes analysed data when turned off; Knox Vault encryption. [secondary summary] — [Samsung Croatia](https://www.samsung.com/hr/news/local/vasa-privatnost-osigurana-tehnologija-koja-pokrece-sigurna-i-personalizirana-galaxy-ai-iskustva)
- Recall's redesign: opt-in, Windows Hello required, app/site exclusion, sensitive-content filtering (which testers found unreliable). [secondary summary] — [TechRadar](https://www.techradar.com/computing/windows/microsofts-recall-tool-is-back-and-still-has-major-security-concerns-but-the-company-denies-any-data-risk)
- Limitless added an all-data export tool at shutdown. [fetched] — [9to5Mac](https://9to5mac.com/2025/12/05/rewind-limitless-meta-acquisition/)
- Inline source links let reviewers verify NotebookLM answers, but reviewers stress opening the cited passage to confirm. [secondary summary] — [UD HK](https://ud.hk/en/blogs/insight/article/2026-07-07-notebooklm-no-hallucination)
- LiteRT-LM supports constrained decoding to JSON schemas and function calling, which enables structured answers (value, source id, quote). [fetched] — [Google Developers Blog](https://developers.googleblog.com/blazing-fast-on-device-genai-with-litert-lm/)

### Inferences
- Show the cited excerpt with the answer span highlighted and the original image/page, and refuse to display an answer whose quoted span is not found verbatim in the retrieved OCR text.
- Offer calibrated tiers instead of a number: "Found in document X" / "Possible matches" / "I could not find this", driven by retrieval score thresholds and span verification.
- Provide an index status screen (indexed N of M, failed OCR list, re-run), because Pixel Screenshots' silent non-processing is a documented pain.
- Add thumbs/"this is wrong" correction that lets the user fix an extracted field (e.g. due date) which then becomes authoritative metadata, plus manual tags, reminders from extracted dates, home widget, share-sheet capture, timeline view, and open-format export/backup. None of these were directly validated in a source beyond the cited ones.

### Gaps
- No source quantifying how confidence indicators or correction loops change user trust. Widgets, share-sheet capture, timeline view and export/backup in competitors not verified except Limitless export and Pixel Screenshots reminders/collections.

## 6. Differentiation opportunities and Play Store table stakes

### Takeaway
Offline/no-account/no-cloud plus any-device-and-language support, verified citations with abstention, and open export are defensible against Pixel Screenshots (Pixel-only, 3 languages, Google account) and against vendor assistants that slip or get withdrawn. Table stakes: reliable indexing status, app lock, backup/restore, data-safety disclosure, graceful low-RAM mode.

### Cited Findings
- Pixel Screenshots restricts to Pixel 9-11, English/German/Japanese, ten countries, eligible Google Account, Wi-Fi model download. [fetched] — [Google Pixel Help](https://support.google.com/pixelphone/answer/15312581?hl=en)
- Samsung Now Brief needs Samsung account, One UI 8+, varying by country/language/model. [secondary summary] — [Samsung Croatia](https://www.samsung.com/hr/news/local/vasa-privatnost-osigurana-tehnologija-koja-pokrece-sigurna-i-personalizirana-galaxy-ai-iskustva)
- Rewind users lost the product when the company was acquired; EU/UK users had two weeks to export. [fetched] — [9to5Mac](https://9to5mac.com/2025/12/05/rewind-limitless-meta-acquisition/)
- Prompt API in ML Kit GenAI is beta without an SLA or deprecation policy (third-party report). [secondary summary] — [Capgo](https://capgo.app/blog/gemini-nano-capacitor-app/)

### Inferences
- Differentiators: (1) works on Samsung/Xiaomi/mid-range devices that Google's features exclude; (2) multilingual OCR + EmbeddingGemma's 100+ languages (needs verification on MemoryVault's own eval set); (3) answer verification and "not found" behavior; (4) no account; (5) open export and local backup so the product is not vulnerable to Rewind-style loss; (6) transparent coverage/status.
- Table stakes for Play Store (inferred from competitor gaps, not a Google policy citation): app lock/biometric, encrypted local DB, backup/restore of index, Data Safety form saying no data collected, onboarding with storage permission explanation (scoped storage), delete-all, battery-aware indexing (charging/idle, like Pixel Screenshots), clear storage usage readout, model download over Wi-Fi with resume.

### Gaps
- Play Store policy specifics (Data Safety, photo/video permission policy) not researched here.

## 7. Device feasibility: 2B model on Android, AICore / Gemini Nano

### Takeaway
A 2B-class model (Gemma 3n E2B / Gemma 4 E2B) is comfortable on 2024-26 flagships (16 to 50+ tokens/s) but marginal on older/mid-range devices and subject to thermal throttling; AICore/Gemini Nano v3+ is available on only a tiny share of phones, so it can only be an optional accelerator, not a foundation.

### Cited Findings
- Gemma 3n E2B LiteRT-LM model-card numbers (preview): Vivo X300 Pro NPU 1671 prefill / 28.4 decode tok/s; Samsung S24 Ultra CPU 110.5 / 16.1; S24 Ultra GPU 816 / 15.6. Gemma 3n E4B on S24 Ultra: CPU 73.5 / 9.2; GPU 548 / 9.4. [secondary summary] — [HF gemma-3n-E2B-it-litert-lm](https://huggingface.co/google/gemma-3n-E2B-it-litert-lm/blob/refs%2Fpr%2F2/README.md); [HF E4B card](https://huggingface.co/google/gemma-3n-E4B-it-litert-lm)
- Gemma 4 E2B on Samsung S26 Ultra GPU: 52 tok/s decode; up to 2.2x faster with MTP; model ~2.58GB. [fetched] — [Google Developers Blog](https://developers.googleblog.com/blazing-fast-on-device-genai-with-litert-lm/)
- Community Pixel 9 Pro XL runs of Gemma 3n via Edge Gallery (HN): ~5.7 to 11.9 tok/s decode, ~35 to 135 tok/s prefill, first token 7.5s in one run; Galaxy Z Fold 4 Gemma-3n-E4B ~7 to 8 tok/s decode. Backend/model variant unclear. [secondary summary] — [HN item 44044199 mirror](https://hn.matthewblode.com/item/44044199)
- AICore/Gemini Nano: ML Kit GenAI Prompt API is beta; models downloaded and updated by AICore; Nano v2 devices include Pixel 9, Galaxy Z Fold7, OnePlus 13 and others; Pixel 10 and Galaxy S26 etc. have Nano v3 (sources inconsistent on Pixel 9 version). [secondary summary] — [Google ML Kit GenAI](https://developers.google.com/ml-kit/genai); [Ninetwothree](https://www.ninetwothree.co/blog/gemini-nano-4-device-support)
- Google's "Gemini Intelligence" (Ubergizmo, 2026-05-15) requires flagship chip, at least 12GB RAM, AICore with Nano v3+, 5+ OS updates and 6+ years of security updates; preliminary list: Pixel 10, Galaxy S26, OnePlus 15/15R, Honor Magic 8 Pro, iQOO 15, Vivo X200/X300 and select Oppo; Pixel 9, Galaxy S25 and Z Fold 7, OnePlus 13 excluded. [fetched] — [Ubergizmo](https://www.ubergizmo.com/2026/05/gemini-intelligence-min-req/)
- Third-party author estimates Nano 4-compatible devices at roughly 1-3% of the active Android base (an estimate, not measured); recommends runtime feature detection with fallback. [fetched] — [Ninetwothree](https://www.ninetwothree.co/blog/gemini-nano-4-device-support)
- Counterpoint (via Gadget Hacks): average global smartphone DRAM 8.4GB in Dec 2025, premium about 11GB (all smartphones including iPhone, not Android-only); 8GB is the mainstream baseline in 2026 commentary. [secondary summary] — [Gadget Hacks](https://smartphones.gadgethacks.com/news/how-much-ram-do-you-need-in-a-phone-8gb-vs-12gb/)
- Thermal: 2026 arXiv benchmark (1.5B model) found throttling halves throughput quickly; peak tokens/s overstates sustained. [secondary summary] — [arXiv 2603.23640](https://arxiv.org/html/2603.23640v1)

### Inferences
- Minimum comfortable target: about 8GB RAM and a Snapdragon 8-series/Dimensity 9000-class or recent mid-high SoC for a 2B int4 model (~1.5 to 2.6GB resident); 6GB devices likely need a smaller model or extractive-only mode. These thresholds are my inference from the cited numbers, not a measured spec.
- Because answers here are short and grounded (prefill-heavy over retrieved snippets), prefill speed and time-to-first-token matter more than decode; keep context to a few hundred tokens.
- AICore as optional path: reasonable only as runtime-detected acceleration on Nano v3+ devices (about 1-3% of devices per the unverified estimate) while the app must remain fully functional without it; beta Prompt API has no SLA. A fallback design should keep deterministic extractive answers (date/amount from cited span, no LLM) so low-end devices still work.

### Gaps
- No verified Android-wide share of devices by RAM/SoC; no Counterpoint/IDC Android-only figure. The 1-3% figure is an unverified single-blog estimate.
- No Snapdragon 7-series/Dimensity 7000 mid-range measurements for Gemma E2B found; Pixel numbers are anecdotal.
- Whether Gemma 3n and Gemma 4 licensing/terms permit MemoryVault distribution not checked.
