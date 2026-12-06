# Product, competitors and Google Play launch for MemoryVault (as of 2026-10-30 / fetched 2026-11-03)

**Scope and method note (read first).** This pass builds on `On-device RAG reliability roadmap/competitors_ux.md` and `Embedding and database launch upgrades/product_utility.md` plus `runtime_device_reliability.md` and `database_security_durability.md`. Those notes already cover: Pixel Screenshots (Pixel 9+ only, 3 languages, moved to "on-device or in the cloud" in June 2026), Ask Photos (paused, then classic-search toggle, US-only), Recall backlash, Rewind/Limitless shutdown, Evernote paywall backlash, Ente pricing, target API 36 (31 Aug 2026, extension to 1 Nov 2026), 16 KB page size (1 Feb 2027 for updates; LiteRT-LM issue #3891), `dataSync` FGS 6 h/24 h cap, Data safety "on-device processing need not be declared", AI-content in-app reporting, Play for On-device AI packs (1.5 GB/pack, 4 GB cumulative, alpha library), Gemma Terms flow-down, in-context POST_NOTIFICATIONS, ML Kit Document Scanner, Quick Settings tile add-prompt. **They are not repeated here except where re-verified or contradicted.**

**Deviations / limits of this pass.** The web-search tool was rate-limited to very few calls per turn and the session was interrupted; only page *titles/URLs* of six searches survived (not their text). Reachable for full text: Play Console Help (support.google.com), GitHub, Hugging Face. **Not reachable** (blocked by the sandbox allowlist; per coordinator instruction no further access was requested): Google Play store listings and reviews, Reddit, Hacker News, Android Authority, RevenueCat, IDC/Counterpoint/Digitimes/Deccan Herald, developer.android.com, Wikipedia. Therefore: no Play-review mining, no Reddit/HN threads, no RevenueCat numbers, no RAM-share statistics were read in full. Claims that rest only on a search-result headline are marked **[headline only]**. Code facts about MemoryVault come from reading the repo on 2026-11-03.

---

## 1. What users love and hate in competing apps; top jobs-to-be-done (India focus)

### Takeaway
New this pass: GitHub issue trackers of the two most visible on-device AI apps (Google AI Edge Gallery, PocketPal) show the dominant failure users report is not answer quality but **"crash or silent failure after a multi-GB download"** and **"download fails on a flaky network"**; both projects shipped fixes in 2026. For memory/screenshot apps I could not read Play reviews or Reddit this pass; the only new competitor signal is Nothing Essential Space's **monthly AI-processing limit** [headline only]. JTBD ranking remains inference.

### Cited Findings
- Nothing Essential Space (Nothing's capture-and-recall app) is on Google Play as `com.nothing.ntessentialspace`; an Android Authority article is titled "Nothing's new Essential Space feature has an essential catch users didn't see coming", about a monthly usage limit [headline only; article ~April 2025, older source] — [Android Authority](https://www.androidauthority.com/nothing-essential-space-monthly-limit-3542042/); [Play listing](https://play.google.com/store/apps/details?id=com.nothing.ntessentialspace&hl=en_IN)
- A second Android Authority piece argues Essential Space "didn't need a button" (dedicated hardware Essential Key) [headline only, ~2025] — [Android Authority](https://www.androidauthority.com/nothing-essential-space-button-3538866/)
- Google AI Edge Gallery, issue #668 (2026-04-13, open): after downloading Gemma E4B on a Vivo S1 Pro (Android 12), "the app fails to open and crashes immediately"; clearing cache did not fix it — [GitHub #668](https://github.com/google-ai-edge/gallery/issues/668)
- AI Edge Gallery issue #543 (2026-04-03, open): on unsupported hardware the app shows a raw "session code 2. OpenCL library was not found" error or force-closes with SIGILL; request is a graceful "device unsupported" message — [GitHub #543](https://github.com/google-ai-edge/gallery/issues/543)
- AI Edge Gallery GPU crash reports were the most-reacted crash issues in 2025 (e.g. Gemma-3n-E4B int4 crashing on Pixel 9 with GPU, #41; "crashes when using gpu", #157) — [GitHub #41](https://github.com/google-ai-edge/gallery/issues/41), [GitHub #157](https://github.com/google-ai-edge/gallery/issues/157)
- AI Edge Gallery open PR #1376 (2026-10-19) "Report model download cancellations separately from failures" and PR #1353 removing a HEAD probe so Hugging Face downloads are not double-counted — [PR #1376](https://github.com/google-ai-edge/gallery/pull/1376), [PR #1353](https://github.com/google-ai-edge/gallery/pull/1353)
- PocketPal's most-reacted crash issue of 2026 is a crash right after downloading a model (#658, 7 reactions); a December 2025 report blamed 16 KB page size on a Snapdragon 8 Gen 5 / Android 16 phone with 24 GB RAM (#512; maintainer replied 16 KB "should already be supported") — [GitHub #658](https://github.com/a-ghorbani/pocketpal-ai/issues/658), [GitHub #512](https://github.com/a-ghorbani/pocketpal-ai/issues/512)
- PocketPal markets "No account, no cloud, no internet required" and says the only data leaving the device is opt-in benchmark results and feedback — [PocketPal README](https://github.com/a-ghorbani/pocketpal-ai)
- AI Edge Gallery markets "100% On-Device Privacy" and needs Android 12+; latest release adds EmbeddingGemma 2 on-device multimodal semantic search — [Gallery README](https://github.com/google-ai-edge/gallery)

### Inferences
- Google's own Gallery now demos on-device semantic search with EmbeddingGemma 2. "Search my stuff offline" is becoming a commodity demo, so MemoryVault's edge must be **capture convenience + reliable dated answers + trust**, not "it runs offline".
- Top 5 jobs-to-be-done (inference from MemoryVault's own question sets plus prior notes; no India survey found): (1) "find that bill/receipt/ticket screenshot again"; (2) "what is due this week" (electricity, phone recharge, EMI, insurance); (3) "find an ID/document number (PAN, Aadhaar, policy, PNR) fast"; (4) "who is this person / what did I note about them"; (5) "warranty / expiry / appointment dates I'll otherwise forget". Jobs 2, 3 and 5 depend on correct dates and identifiers, which is exactly where AnswerVerifier and chunk_dates already help.
- In India, items 1-3 are often WhatsApp-forwarded images and PDFs, so a **share-sheet target** matters more than folder scans (inference; no source retrieved).

### Gaps
- No Play Store review text (Pixel Screenshots, Essential Space, Keep, screenshot organisers) and no Reddit/HN threads were read: domains blocked this pass.
- No India-specific survey of personal-document jobs-to-be-done found.
- Galaxy AI gallery/notes search and Google Keep complaints: not researched this pass.

---

## 2. Capture and retention UX; onboarding around a 2.6 GB model download

### Takeaway
Re-verified from the code: MemoryVault today has **no share-sheet target (no `ACTION_SEND` filter), no Quick Settings tile, no widget, no notifications, and no foreground/user-initiated download job**. New: peer apps converged in 2026 on resumable `.part` downloads with size/ETag checks and, on Android 14+, a **user-initiated data transfer (UIDT) job**. MemoryVault already has the policy half of this (Range resume, SHA-256, space margin). New: Google's LiteRT-LM repo now has a **2.01 GB `gemma-4-E2B-it-gpu.litertlm`** next to the 2.59 GB file, which might cut the download by about 0.58 GB; its purpose is undocumented.

### Cited Findings
- MemoryVault manifest (read 2026-11-03): only `MAIN` intent filter, `USE_BIOMETRIC` and `INTERNET` permissions, FileProvider; no `ACTION_SEND`, `TileService`, AppWidget, POST_NOTIFICATIONS, AlarmManager or `setForeground`/`ForegroundInfo` anywhere in `app/src/main` — repo files `app/src/main/AndroidManifest.xml` and source grep (local, not a URL)
- MemoryVault `DownloadPolicy.kt`: resume on 206, restart on 200, 416 handling, 256 MB free-space margin, SHA-256 verification; `DeviceSupport.kt` blocks the LLM below 4.5 GB reported RAM or without 64-bit ABI ("search works either way") — local repo `ml/model/`
- PocketPal PR #954 (merged ~2026-10): downloads failed on flaky networks because a 10 s stall hit OkHttp's default read timeout; fix uses a 60 s read timeout, retries 408/429/5xx with `Range` and 2-30 s backoff, gives up after 2 minutes without a byte, writes to `.part` and renames only after size verification, checks that each 206 matches the partial length and strong ETag, and **on Android 14+ uses a user-initiated data transfer job** to survive background/Doze — [PocketPal PR #954](https://github.com/a-ghorbani/pocketpal-ai/pull/954)
- PocketPal issue #450: "Model download restarts when not in foreground" (2025-10) — [GitHub #450](https://github.com/a-ghorbani/pocketpal-ai/issues/450)
- PocketPal onboarding: pick a model "that fits your phone", download, tap Load; a built-in benchmark page shows tokens/sec and memory — [PocketPal README](https://github.com/a-ghorbani/pocketpal-ai)
- Play Console FGS declaration: Google contrasts UIDT jobs ("designed to simplify over-the-network data transfers", with constraint tracking and automatic wakelocks) with `dataSync` (local or network); each declared FGS needs a video showing the user-initiated trigger — [Play Console Help: FGS requirements](https://support.google.com/googleplay/android-developer/answer/13392821?hl=en)
- `litert-community/gemma-4-E2B-it-litert-lm` file sizes (HF API, 2026-11-03): `gemma-4-E2B-it.litertlm` 2.59 GB, `gemma-4-E2B-it-gpu.litertlm` 2.01 GB, `-web` 2.01 GB, Tensor G5 3.11 GB, Tensor G6 3.31 GB; Apache-2.0, ungated, 1.41 M downloads; repo modified 2026-11-02 — [HF model page](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm)
- The same repo deleted and re-uploaded Snapdragon SM8750/SM8850 NPU files on 2026-10-19 (commit log), so file names and URLs there change — [HF commits](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/commits/main)

### Inferences
- **Share-sheet target is the largest capture gap** (S effort, about 1-2 days: `ACTION_SEND`/`SEND_MULTIPLE` for `image/*`, `application/pdf`, `text/plain`, then the existing FileProcessingWorker). It is how Indian users move WhatsApp images and PDFs. Measure: items saved per active user per week; share of new items arriving via share. It does not change accuracy on existing question sets.
- Quick Settings tile ("save last screenshot" / "new note") and a 1x1 widget are secondary (S each). Defer the widget until share-sheet usage is measured.
- Onboarding: make search work from minute one (USE + keyword search already work without the LLM), and present the 2.6 GB download as an optional "Ask answers" upgrade with an explicit Wi-Fi default and size label. Move the download to a UIDT job on API 34+ (WorkManager on older); this matches the PocketPal fix and the Play FGS guidance. M effort (2-3 days). Measure: download completion rate and number of restarts per completed download (log locally, show in a debug screen).
- **Test the 2.01 GB `-gpu` file** on the S24 GPU path: if it loads under LiteRT-LM 0.16 and scores the same on the locked 232-question set (212-214) and held-out 89 set, GPU-capable devices could download about 22% less. It is **unverified** what the file contains (it may require a newer runtime or be GPU-only, with no CPU fallback).
- Reminders from extracted due dates: keep as user-confirmed suggestions ("Remind me?" chip on items with a future date in chunk_dates) and request POST_NOTIFICATIONS at that tap (prior note's guidance). Measure: suggestion accept/edit/reject rate, wrong-date reports.

### Gaps
- No retrieved data on how Private LLM or Layla handle first-run downloads (not reached).
- No published completion-rate data for multi-GB in-app model downloads.
- What the `-gpu.litertlm` variant is and which LiteRT-LM version it requires: model card does not say.

---

## 3. Google Play requirements for 2026 that affect the tech

### Takeaway
Re-verified from primary Play Help pages: target API 36 (MemoryVault already targets 36 ✓); the 12-testers × 14-days closed test applies to personal accounts created after 13 Nov 2023; the AI-generated content rule requires in-app reporting "without needing to exit the app"; Data safety exempts on-device-only processing. **New and important for licensing:** EmbeddingGemma 2 (Sept 2026) is **Apache-2.0 and ungated**, and its 270M text LiteRT-LM file is 164.6 MB. Switching to it would remove the Gemma Terms flow-down obligation that the current EmbeddingGemma 300M still carries.

### Cited Findings
- Target API: "Starting August 31, 2026: New apps and app updates must target Android 16 (API level 36)"; extension to 1 Nov 2026 can be requested — [Play Console Help: target API](https://support.google.com/googleplay/android-developer/answer/11926878?hl=en). MemoryVault `app/build.gradle.kts`: `targetSdk = 36`, `minSdk = 29` (local repo) ✓. This corrects the prior note, which assumed targetSdk 35.
- Closed testing: personal accounts created after 13 Nov 2023 "must run a closed test for their app with a minimum of 12 testers who have been opted in continuously for at least 14 days"; when applying you answer questions about recruitment, whether testers used all features, whether usage matched expected production behaviour, and a feedback summary — [Play Console Help 14151465](https://support.google.com/googleplay/android-developer/answer/14151465?hl=en)
- Several 2026 blog posts state the number dropped from 20 to 12 testers and that organisation accounts are exempt [secondary, headline/snippet] — [PrimeTestLab](https://primetestlab.com/blog/google-play-changed-20-to-12-testers), [ontest.app](https://ontest.app/blog/google-play-12-testers-14-days-requirement-explained)
- AI-generated content: defined as "content that is created by generative AI models based on user prompts"; examples are text-to-text chatbots "in which interacting with the chatbot is a central feature" and AI image/video; apps "must contain in-app user reporting or flagging features ... without needing to exit the app" — [Play Console Help 13985936](https://support.google.com/googleplay/android-developer/answer/13985936?hl=en)
- Data safety: "User data accessed by your app that is only processed locally on the user's device and not sent off device does not need to be disclosed"; data handled by third-party SDKs counts — [Play Console Help 10787469](https://support.google.com/googleplay/android-developer/answer/10787469?hl=en)
- FGS declaration: each FGS type needs a description, impact if deferred and a video link; `dataSync` "Local processing: Import or export" requires the video to show direct user-initiated action, "not automatic background tasks" — [Play Console Help 13392821](https://support.google.com/googleplay/android-developer/answer/13392821?hl=en)
- Developer verification: Help Net Security (2026-06-19) reported Google's enforcement timeline. Per the search snippet seen before the session reset: enforcement begins 30 Sep 2026 in Brazil, Indonesia, Singapore and Thailand, globally in 2027, plus a limited-distribution account for up to about 20 devices [snippet, not re-fetched; verify]. Play Console Help now has an "Android developer verification" section (seen in its navigation) — [Help Net Security](https://www.helpnetsecurity.com/2026/06/19/android-developer-verification-rollout-markets/), [Android Authority timeline](https://www.androidauthority.com/android-sideloading-changes-timeline-3679204/)
- Licences (HF API, 2026-11-03): `google/gemma-4-E2B-it` and `litert-community/gemma-4-E2B-it-litert-lm` are `apache-2.0`, not gated; `google/embeddinggemma-300m` is `license:gemma`, gated "manual"; `litert-community/embeddinggemma-300m` is `license:gemma`, gated "auto"; `google/embeddinggemma-2` (created 2026-09-14) is `apache-2.0`, not gated; `litert-community/embeddinggemma-2-text-270m-litert-lm` is `apache-2.0`, 164.6 MB generic file (SoC-specific variants 166-416 MB) — [EmbeddingGemma 2](https://huggingface.co/google/embeddinggemma-2), [EG2 text 270m LiteRT-LM](https://huggingface.co/litert-community/embeddinggemma-2-text-270m-litert-lm), [EmbeddingGemma 300m](https://huggingface.co/google/embeddinggemma-300m)
- MemoryVault build: `jniLibs { useLegacyPackaging = true }` and ABI filters (local repo), consistent with the prior 16 KB note.

### Inferences
- **AI-content policy:** MemoryVault's Ask is not a chatbot as its central feature, but a reviewer may still apply the rule. A one-tap "Report this answer" on every answer card (stored locally; optional share via an email intent) is S effort and also produces the near-miss failures (the weakest group, 24-37/41) for the question sets. Measure: reports per 100 answers; add each reported case to the held-out set.
- **Closed test as a product test:** the 12×14 requirement doubles as the first real-user evaluation. Ask testers to run 10 fixed task scripts mirroring the jobs-to-be-done in section 1, so the production-access answers ("did testers use all features") are true.
- **Licence simplification:** if EmbeddingGemma 2 text-270M matches or beats EmbeddingGemma 300M on retrieval top-5 (currently about 98-99%) and runs in MediaPipe/LiteRT-LM, switching removes the Gemma Terms flow-down and cuts about 20 MB. It is a `.litertlm` (LiteRT-LM embedding API), not a MediaPipe `.task`, so the embedder code path changes (M effort, plus a full re-embed migration). Evaluate on the existing retrieval sets before deciding. Coordinate with the embeddings note; whether it is text-only 768-d or another dimension was not checked.
- Data safety: "no data collected" stays defensible only if the release build sends nothing besides the model download. Re-check after any new SDK (for example a billing library).

### Gaps
- Primary text of developer verification rules for Play-distributed apps (support.google.com article ID unknown; developer.android.com blocked).
- Whether the target-API extension form was used is irrelevant now (targetSdk 36), but the 16 KB status of the actual release AAB still needs a device check (prior note).
- AI packs and Play for On-device AI: no new 2026 information beyond the prior note (developer.android.com blocked).

---

## 4. Device reality: RAM share in India and globally; the low-RAM experience

### Takeaway
I could not obtain a RAM-tier share statistic. Headlines from IDC, CMR, Digitimes and Deccan Herald (Q2-Q3 2026) agree that **India's 2026 market is shrinking sharply because of a memory-chip shortage pushing prices up** [headline only]. That makes 4-6 GB phones a larger share of the installed base for longer, not smaller. Google's own Gemma 4 E2B benchmark needs about 0.7-1.7 GB of CPU memory on top of a 2.58 GB model file (Galaxy S26 Ultra).

### Cited Findings
- "IDC: India's smartphone shipments fall 11.1% in Q2 2026 amid deepening memory chip shortage" [headline only] — [MarketScreener/IDC](https://www.marketscreener.com/news/idc-india-s-smartphone-shipments-fall-11-1-in-q2-2026-amid-deepening-memory-chip-shortage-ce7859d9da8fff2c)
- "RAMageddon effect: India's smartphone market suffers a 20% decline, steepest fall in a decade" (~late Oct 2026) [headline only] — [Deccan Herald](https://www.deccanherald.com/business/companies/ramageddon-effect-indias-smartphone-market-suffers-a-20-decline-steepest-fall-in-a-decade-4192713)
- "India's smartphone shipments hit a decade low in 3Q26 amid rising prices" [headline only] — [Digitimes](https://www.digitimes.com/news/a20261027VL207/shipments-smartphone-2026-market-price.html)
- CMR forecast India 2026 shipments down 10-12% on rising memory costs [headline only] — [Deccan Herald/CMR](https://www.deccanherald.com/business/india-smartphone-supplies-to-decline-10-12-in-2026-vivo-tops-q1-chart-says-cmr-3991875)
- Counterpoint: one in five smartphones shipped in India in 2025 were premium models [headline only] — [GSMArena](https://m.gsmarena.com/counterpoint_1_in_5_smartphones_shipped_in_india_in_2025_were_premium_models-amp-71366.php)
- Gemma 4 E2B LiteRT-LM model card (1024 prefill / 256 decode tokens, 2048 context): Galaxy S26 Ultra CPU 557 tok/s prefill, 46.9 tok/s decode, TTFT 1.8 s, peak CPU memory 1733 MB; GPU 3,808 / 52.1 tok/s, TTFT 0.3 s, 676 MB CPU memory; model 2583 MB. Speculative decoding raises S26 Ultra GPU decode from 51.5 to 66.5-91.7 tok/s depending on task. A generic "Arm 2.3 & 2.8 GHz" CPU gets 35.0 tok/s decode, TTFT 4.0 s, 1628 MB. The card says Gemma 4 via Android AICore / Gemini Nano is "the recommended path for production applications" on supported devices. No mid-range phone is listed — [HF model card](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm)
- MemoryVault threshold: LLM disabled below 4.5 GB reported RAM ("6 GB" phones report about 5.5 GB) — local `DeviceSupport.kt`

### Inferences
- On a 6 GB phone, 2.58 GB file plus about 0.7-1.7 GB working memory plus the app's int8 vectors (46 MB at 50k chunks) and the embedder leaves little headroom, and the low-memory killer may evict the app in the background. The 4.5 GB gate admits these phones. Recommend a **three-tier experience**: (a) <4.5 GB: search-only, with structured "Coming up" and date/identifier lookup (no LLM); (b) 4.5-7 GB: Ask allowed, CPU or GPU, model loaded only on demand and released after 60 s idle, with a "first answer takes a few seconds" hint; (c) ≥7 GB: keep the model warm while the app is open. Effort S-M. Measure: per-tier crash/ANR count, answer latency p50/p90, and run the locked 232 set on one 6 GB device to confirm no quality drop on CPU.
- Search-only quality matters for the low tier: report retrieval top-5 with the LLM off on the existing sets (about 98-99% top-5 already).
- The card's AICore recommendation is a strategic signal. On Gemini Nano v3 devices, an optional AICore backend would avoid the 2.6 GB download entirely (prior note: tiny device share; keep it optional).

### Gaps
- Share of Android phones with ≥6 GB / ≥8 GB RAM in India and globally in 2026: no statistic retrieved (Counterpoint/IDC pages blocked). Do not cite a number in the report.
- No Gemma 4 E2B benchmark on any 6-8 GB mid-range phone in the official card.

---

## 5. Monetisation evidence for offline utility apps

### Takeaway
Little new primary data could be read. RevenueCat published a 2026 State of Subscription Apps report (about 115,000 apps per a SaaStr headline), and 9to5Mac reported that annual subscribers rarely return after cancelling [headlines only]. Play policy text read in full requires clear trial-to-paid disclosure and a visible dismiss for subscription offers. For a no-account, no-server app the evidence still favours a **one-time unlock** over a subscription. That is an inference: nothing ongoing is delivered beyond updates, and the prior note found that Evernote-style paywalls on core data cause churn.

### Cited Findings
- RevenueCat "State of Subscription Apps 2026" exists; summary blog "lessons, trends, and benchmarks for 2026" [headline only] — [RevenueCat report](https://www.revenuecat.com/state-of-subscription-apps), [RevenueCat blog](https://www.revenuecat.com/blog/growth/subscription-app-trends-benchmarks-2026)
- SaaStr summary headline: "how 115,000 mobile apps deliver $16B in revenue" [headline only] — [SaaStr](https://saastr.com/the-top-10-learnings-from-revenuecats-state-of-subscription-apps-how-115000-mobile-apps-deliver-16b-in-revenue-whats-working-whats-quietly-killing-growth)
- 9to5Mac (2026-05-27): "annual app subscribers rarely return after they cancel" [headline only] — [9to5Mac](https://9to5mac.com/2026/05/27/new-report-shows-annual-app-subscribers-rarely-return-after-they-cancel/)
- Play Developer Program Policy (subscriptions): developers must make clear how and when a free trial converts, the price, and how to cancel; a missing or unclear dismiss button is a listed violation — [Play Developer Program Policy](https://support.google.com/googleplay/android-developer/answer/18258653?hl=en)

### Inferences
- Suggested model (inference, not evidence-backed): free tier with unlimited save + keyword/semantic search + reminders (no caps on core data, per the Evernote lesson); one-time "Ask Pro" unlock for LLM answers, Hindi UI when ready, and encrypted export/backup. Use Play Billing regional pricing for India (local price points well below the US price). Add a "tip/support" in-app product. Effort: M (Play Billing library plus Data safety re-check). Billing adds a Google dependency but not data collection by the app.
- Do not paywall data export or delete. Trust is the differentiator (prior notes).

### Gaps
- No RevenueCat numbers (conversion by category, India price elasticity, one-time vs subscription) were read: domain blocked.
- No source on Indian willingness to pay for offline utility apps.

---

**Summary of what is new versus the earlier notes**
1. MemoryVault already targets API 36, so the earlier note's "you are below the API 36 requirement" is obsolete.
2. EmbeddingGemma 2 (Apache-2.0, ungated, 164.6 MB text-270M LiteRT-LM) could remove the Gemma Terms flow-down; it needs an evaluation on the retrieval sets.
3. A 2.01 GB `gemma-4-E2B-it-gpu.litertlm` variant exists; it is untested and undocumented.
4. Peer apps' top 2026 user pain is crashes and failed downloads after multi-GB model downloads; PocketPal fixed this with a resumable engine plus a UIDT job on Android 14+.
5. MemoryVault has no share-sheet target, tile, widget, or notifications today.
6. India's market shrank in 2026 amid a memory shortage [headline only], so plan for 4-6 GB phones.
7. Primary-text re-verification of the 12×14 closed test, the AI-content reporting wording, Data safety on-device exemption, and FGS video requirements.
