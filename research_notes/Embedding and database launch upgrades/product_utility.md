# Product features and behaviours that make an offline personal-memory app a trusted daily-use utility (as of October 2026)

Scope note on evidence quality: Reddit was blocked to the fetch tool, Play Store / App Store review pages were not retrievable (404, JS-only, or only listing text), Android Authority returned 403 on several articles (only search-snippet summaries were available), and the search tool rate-limited once. So "real user voice" below comes mostly from tech press, HN submission metadata, vendor/aggregator pages, and academic studies, not from raw store reviews. Every such limit is flagged under Gaps. Items marked "(search summary)" come from the search tool's summary of the page, not from my reading of the page itself.

## 1. What users of scanning, bill-tracking, "second brain" and screenshot-search apps value and complain about

### Takeaway
The best-documented complaints are: AI search that is slower or less accurate than plain search (Ask Photos), AI features that do not match real habits or live in a separate app (Pixel Screenshots), paywalled or throttled free tiers (Evernote, CamScanner), and silent privacy changes (Pixel Screenshots moving to cloud, Rewind/Limitless shutdown). What is valued is automatic intake, offline use, scanning quality, and giving users control (toggle to classic results, export).

### Cited Findings
- Droid-Life's reviewer says he has not used Pixel Screenshots "with any sort of regularity", doubts typical users screenshot in order to extract information, and wants the features folded into Google Photos rather than a separate app — [Droid-Life, Apr 2025](https://www.droid-life.com/2025/04/10/another-unused-pixel-feature-pixel-screenshots/)
- Early Pixel Screenshots reviews: the app did not process new captures automatically, did not recognise which app a capture came from, and did not deep-link back to the source page; Android Authority loaded 1,800+ screenshots and only about 300 were processed, and warned about hallucinations (search summary, includes an Android Authority piece that returned 403 to me) — [Android Authority review](https://www.androidauthority.com/pixel-screenshots-review-3476772), [search summary of MobileSyrup/Droid-Life/AA coverage](https://mobilesyrup.com/2024/08/21/pixel-screenshots-hands-on/)
- Pixel Screenshots feature set (search summary): reminders set from a screenshot preview, suggested reminders/calendar events when dates are detected, manual collections plus a Suggestions carousel (approve/deny) added in a March 2025 update, a floating natural-language/voice search bar that shows the source screenshot — [9to5Google update coverage](https://9to5google.com/2024/11/04/pixel-screenshots-update/)
- Google paused the Ask Photos rollout in June 2025 after complaints about speed, result quality and UX; one user said it was "much slower with less obvious benefits than the traditional search" (search summary) — [Android Authority](https://www.androidauthority.com/google-photos-ask-photos-pause-3563859)
- March 2026: Google added a visible button on the search screen to switch Ask Photos off and see classic results, because users said it "still failed to find some of their photos" and was less accurate than before; the old opt-out was buried in settings. Google quote: users "want more control over the type of results you see" — [TechCrunch, 10 Mar 2026](https://techcrunch.com/2026/03/10/google-gives-in-to-users-complaints-over-ai-powered-ask-photos-search-feature/)
- Ask Photos is still US-only as of the latest result found (March 2026) (search summary) — [TechRadar](https://www.techradar.com/computing/cloud-computing/google-photos-is-rolling-out-ai-powered-search-now-and-it-could-be-its-biggest-upgrade-in-years)
- Evernote backlash: two-device cap on the free tier ("The device limit encourages people to leave, not to pay for premium"), note-count caps (50 notes/one notebook for free), price rises (Plus $2.99 to $3.99, Premium $4.99 to $7.99), "unlimited" storage replaced with a 10 GB/month cap; users cited OneNote and Apple Notes as destinations; app-store reviewers cite upgrade prompts and lag (search summary, dates not stated) — [AppleInsider forum](https://forums.appleinsider.com/discussion/193806), [TechRadar](https://www.techradar.com/pro/evernote-cuts-back-on-free-plans-pushing-users-to-upgrade), [Tom's Guide](https://tomsguide.com/news/evernotes-controversial-free-plan-limits-have-users-looking-for-alternatives)
- Evernote later behaviour that users did not object to: over-limit users can still view and export notes but cannot create new ones (search summary) — [iTWire](https://itwire.com/your-it-news/apps/evernote-kneecaps-free-accounts)
- CamScanner complaints: watermark on free exports, unskippable ads between scans, OCR locked behind premium, delays in emailing documents (up to a day), and a 2019 advertising-SDK malware incident that reviews still cite. The detailed claims come from a secondary editorial blog and I could not verify them against primary sources — [Capterra](https://www.capterra.co.uk/software/210426/camscanner), [Zoftwarehub](https://zoftwarehub.com/products/camscanner/reviews), [Unstar 2026 comparison](https://unstar.app/blog/adobe-scan-camscanner-microsoft-lens-genius-scan-swiftscan-pdf-scanner-apps-ranked-2026)
- Paperless-ngx client apps: the recurring feature themes are scanning/intake, offline access, biometric lock, multi-server support, privacy (no analytics, no third-party SDKs), custom fields; one AlternativeTo reviewer praised document-scanner feeds and mail ingestion (automated intake) (search summary) — [Paperless Mobile on GitHub](https://github.com/astubenbord/paperless-mobile), [Paperless Native on F-Droid](https://f-droid.org/packages/com.paperlessnative.mobile/), [AlternativeTo](https://www.alternativeto.net/software/paperless-ngx/about/)
- Bill-tracker listings converge on: no account, offline, recurring schedules, reminders at due date / 1 day / 3 days before, and home-screen widgets for the next due date. These are developer claims from store listings, not user reviews, and show the combination is now common — [NextDue](https://apps.apple.com/app/id6768552356), [BillPing](https://mwm.ai/apps/billping-bill-reminder/6759165984), [Bill Organizer](https://apps.apple.com/us/app/-/id6758636056)
- Open-source Android competitor Shots Studio (GPL-3.0, F-Droid): OCR, search, tagging/collections, duplicate detection, background monitoring of new screenshots, on-device AI plus optional cloud models via Gemini API; F-Droid flags "Non-Free Network Services" and "Tracking: telemetry is enabled by default"; APK about 155 MiB; broad storage permission — [F-Droid](https://f-droid.org/packages/com.ansah.shots_studio/)

### Inferences
- Users punish AI search when it is worse than the keyword search they already had. For MemoryVault, plain keyword/OCR search must stay instant and always reachable, with Ask as an additive layer (the Ask Photos toggle episode is the cautionary example). Evidence is strong for Photos, inferential for MemoryVault.
- The Pixel Screenshots critique ("doesn't match how I use screenshots", "separate app") implies MemoryVault's value is highest when capture is automatic or one tap (watched folders, share sheet) rather than requiring a new habit.
- Free-tier throttling that touches user data access (device limits, note caps, watermark) is the single most resented monetisation pattern; any paid tier should never hold the user's own data or exports hostage.
- Telemetry-on-by-default in a "private" app (Shots Studio) is an exploitable gap: MemoryVault's "no network after model download, no analytics" claim is differentiating if verifiable.

### Gaps
- No raw Play Store / App Store review text could be retrieved for Pixel Screenshots, Samsung Notes, Apple Notes, Notion, Google Keep, Adobe Scan, Tiny Scanner, or Money Manager; no star ratings or complaint frequencies. A direct pass over those review pages is needed before quoting user sentiment.
- No Reddit threads (r/androidapps, r/selfhosted, r/PrivacyGuides, r/productivity) retrieved (fetch blocked, search returned none).
- Hacker News: only submission metadata was reachable; the Rewind/Limitless threads had 1-4 comments each and little substance (see section 6).
- Adobe Scan, Tiny Scanner, Samsung Notes, Apple Notes, Notion: effectively no sourced complaint data found.

## 2. Reminders and proactive utility (dates, expiry, "coming up", calendar export, notification etiquette, Android 13+ permission)

### Takeaway
Pixel Screenshots already offers date-detected reminder and calendar suggestions, so detected-date reminders are table stakes among rivals, but notification research says relevance and timing decide whether people keep notifications on. Android's own guidance is to not ask for POST_NOTIFICATIONS at first launch but in context after a user action (e.g. tapping "remind me"), and to avoid exact-alarm permissions unless core to the app.

### Cited Findings
- Pixel Screenshots can set a reminder on a date from the screenshot preview and suggests reminders or Google Calendar events when it detects dates; users approve rather than being auto-scheduled (search summary) — [9to5Google](https://9to5google.com/2024/11/04/pixel-screenshots-update/)
- Android guidance: target API 33+ to control timing; do not request on first launch; trigger from a user action (e.g. tapping an "alert bell"), or delay until the 3rd/4th launch; show an explanation screen then the request; the explanation is required only if `shouldShowRequestPermissionRationale()` is true — [Android Developers: notification runtime permission](https://developer.android.com/develop/ui/views/notifications/notification-permission)
- Same page: on "Don't allow" notifications are blocked like turned off in system settings; swiping the dialog away leaves state unchanged; users can see how many notifications an app sends daily and can revoke at any time; check `areNotificationsEnabled()` before sending — [Android Developers](https://developer.android.com/develop/ui/views/notifications/notification-permission)
- Exact alarms: `SCHEDULE_EXACT_ALARM` is not pre-granted on fresh installs targeting Android 13+ (Android 14 default-denied; also denied after backup-restore); `USE_EXACT_ALARM` is auto-granted but limited to alarm-clock/calendar-type core use and subject to a Play policy; Google says use inexact alarms "whenever possible" (`set()` fires typically within an hour on Android 12+). Alarms are cleared on reboot and must be re-registered via BOOT_COMPLETED; alarms do not fire in Doze unless `setExactAndAllowWhileIdle`/`setAndAllowWhileIdle` is used — [Android Developers: schedule alarms](https://developer.android.com/develop/background-work/services/alarms/schedule)
- Reuters Institute: 79% of respondents get no news alerts in a typical week and 43% of those actively disabled them, because they got too many or found them not useful (search summary) — [WRAL/Reuters summary](https://www.wral.com/archive/22058016/)
- UBC eDAPT lab: participants underestimated notification volume; showing people their own notification data plus tailored setting suggestions led to accepted changes (search summary) — [UBC Ubyssey](https://ubyssey.ca/science/digital-spring-cleaning/)
- Braze (vendor survey, treat with caution): 30% opted out of push because it was not personalised or relevant — [Braze](https://www.braze.com/resources/articles/opt-out-of-push-notifications-why-users-do-it.md)
- Bill-tracker listings commonly offer reminder offsets on the due date, 1 day and 3 days before — [BillPing](https://mwm.ai/apps/billping-bill-reminder/6759165984)
- Viral vendor figures ("73% unsubscribe", "47% disable within a week") appear without primary sources and are not used here — [SuprSend](https://suprsend.com/post/alert-fatigue)

### Inferences
- A "Coming up" list inside the app (no permission needed) should ship first; notifications should be opt-in per item ("Remind me about this date") which is also the natural in-context trigger for the POST_NOTIFICATIONS prompt. This matches Android guidance and Pixel Screenshots' approve-don't-auto-schedule pattern.
- Because the model currently uses the saved date, not a detected due date, any auto-detected date shown must be labelled "detected from text — confirm" and editable; reminders should be created only from user-confirmed dates. A wrong auto-reminder for insurance/passport would burn trust faster than a missing one. (Reasoned from the stated 2-3 in 10 near-miss error rate; not from a cited source.)
- Inexact alarms (about an hour of slop) are fine for "insurance renews in 14 days" style reminders; avoid requesting SCHEDULE_EXACT_ALARM for launch (default-denied on 14+, extra Play scrutiny). Use WorkManager/AlarmManager inexact plus a boot receiver. A morning digest at a user-chosen time is lower-risk than per-item pings.
- Calendar export via an ICS share or the Calendar insert intent avoids needing calendar permissions; this is standard Android practice but I did not retrieve a source for it.

### Gaps
- No published research specifically on trust in AI-proactive suggestions (vs. general notification fatigue); the search returned only general notification studies.
- No evidence retrieved on how well date extraction performs on photographed bills/policies, or on user complaints about wrong auto-detected dates in Pixel Screenshots.
- Play Console policy text for `USE_EXACT_ALARM` criteria not read (linked section).

## 3. Capture friction and first-run experience

### Takeaway
Capture is where rivals differentiate: ML Kit Document Scanner is a near-free, no-camera-permission scanner already used by Google Drive and Pixel Camera; Quick Settings tiles can be added with an in-context system prompt on Android 13+. The model-download wait is the main first-run risk; there is no retrieved evidence on best practice, so recommendations are inference.

### Cited Findings
- ML Kit Document Scanner API: Google Play services supplies models and UI (about 300 KB app size impact), no camera permission needed in the app, automatic capture, edge/rotation detection, crop, filters, stain/shadow/finger removal, PDF or JPEG output, options for page limit and gallery import; used by Google Drive and Pixel Camera; first use may wait on a model download (search summaries; one doc says on-device processing) — [ML Kit docs](https://developers.google.com/ml-kit/vision/doc-scanner/android), [Android Developers Blog, Feb 2024](https://android-developers.googleblog.com/2024/02/ml-kit-document-scanner-api.html)
- Quick Settings tile: `requestAddTileService()` (API 33+) shows a system prompt to add the tile and should be called only in context; max 2 tiles per app recommended; label up to 18 characters; Google advises against tiles that only launch the app or do one-off actions (use shortcuts/launcher instead); on a locked device use `isSecure()`/`unlockAndRun()`; OEMs may ignore category metadata — [Android Developers: Quick Settings tiles](https://developer.android.com/develop/ui/views/quicksettings-tiles)
- Android on-device speech: `createOnDeviceSpeechRecognizer()` requires API 31+, `checkRecognitionSupport` should be called at runtime because supported languages vary by device; languages may need a download via `triggerModelDownload`; a developer's Hindi test with one real speaker showed mixed results ("dizzy" heard as the letters D-C until language-switching was enabled, which needs Android 14+); a call crashed on an Android 12 OnePlus 9R unless wrapped; author advises testing each language with a native speaker and giving users a way to reject transcripts — [Android RecognitionSupport reference](https://developer.android.com/reference/android/speech/RecognitionSupport.Builder), [HackerNoon Hindi test](https://hackernoon.com/testing-androids-on-device-speech-recognition-with-hindi-english-code-switching)
- Paperless clients treat automated intake (folder/mail watching, scanner feeds, inbox for new documents) as a headline feature — [Paperless Mobile](https://github.com/astubenbord/paperless-mobile), [AlternativeTo](https://www.alternativeto.net/software/paperless-ngx/about/)
- Pixel Screenshots criticism that new captures were not processed automatically (early beta) and that Android Authority had only about 300 of 1,800+ imports processed — [AA review summary](https://www.androidauthority.com/pixel-screenshots-review-3476772)
- Shots Studio's headline feature set includes background monitoring of new screenshots and duplicate detection — [F-Droid](https://f-droid.org/packages/com.ansah.shots_studio/)
- Gemma 4 E2B is advertised as multilingual (140+ languages pre-training coverage; 35+ "out of the box"); Android's AI Core preview positions E2B as the fast variant — [Android Developers Blog on Gemma 4 in AICore](https://developer.android.com/blog/posts/announcing-gemma-4-in-the-ai-core-developer-preview)

### Inferences
- Priority capture order (reasoned): (1) share-sheet target (every app, no UI cost), (2) ML Kit Document Scanner button (small effort, high perceived quality, no camera permission), (3) watched folders already exist, so make their progress visible (processed X of Y; the AA "300 of 1,800" experience is the failure mode), (4) Quick Settings tile prompted after the first manual add, (5) voice note via on-device SpeechRecognizer only after checking `checkRecognitionSupport` and fall back gracefully; Whisper-tiny/LiteRT later.
- Before the 2.6 GB model arrives: search (keyword/OCR) and capture should work immediately; Ask should show a clear "AI model downloading, N%, keyword search works now" state rather than a blocked screen. Offer 3-5 optional sample items (clearly labelled, deletable) so search/viewer can be tried on an empty install. These are design inferences; no cited study. Download should be Wi-Fi-aware and resumable.
- Permission requests: ask for notification and folder permissions only when the feature is first used (consistent with Android's guidance cited in section 2).
- Email/PDF import and WhatsApp media: no evidence retrieved on demand; treat as later. Share-sheet and file-picker already cover PDFs.

### Gaps
- No retrieved research on onboarding with large model downloads (completion rates, drop-off).
- No data on ML Kit scanner failure modes on low-end devices or on devices without Play services.
- Clipboard/screenshot auto-add: no sourced guidance; Android 10+ clipboard-access restrictions and Android 14+ screenshot-detection API not fetched.
- Whisper tiny on LiteRT for Hindi: not researched.

## 4. Trust and correction UX

### Takeaway
Academic evidence shows citations raise perceived trust even when random, but users who actually check sources trust answers less; only about a quarter click through. So showing the source passage by default (which MemoryVault does) is necessary but not sufficient: the UI should make verification effortless and make wrong answers cheap to recover from. Google PAIR guidance supports calibrated trust, graceful failure, and feedback loops.

### Cited Findings
- Study: AI chatbot answers with citations were rated more trustworthy than those without, one vs five citations made no significant difference, and the effect held even when citations were random; participants who hovered over/checked citations rated answers lower (search summary of arXiv paper) — [Citations and Trust in LLM Generated Responses](https://arxiv.org/pdf/2501.01303)
- A UK study reported by Brussels Times: only 26% of users click links in chatbot answers to verify (search summary, secondary press) — [Brussels Times](https://www.brusselstimes.com/2247625/only-25-of-ai-users-verify-source-from-chatbots-despite-hallucinations)
- A preregistered experiment: source citations and visible inconsistencies in incorrect explanations were associated with reduced overreliance (search summary) — [Hallucinations in organization-backed AI advisors (arXiv)](https://arxiv.org/pdf/2606.23491)
- Google PAIR Guidebook: trust should be calibrated (neither blind nor dismissive); decide deliberately whether/how to show confidence; errors are opportunities to build correct mental models and get feedback; plan for the error types users will meet (search summaries of Explainability + Trust and Errors + Graceful Failure chapters) — [PAIR Explainability + Trust](https://pair.withgoogle.com/chapter/People%20+%20AI%20Guidebook%20-%20Explainability%20+%20Trust.pdf), [PAIR Errors + Graceful Failure](https://pair.withgoogle.com/chapter/People%20+%20AI%20Guidebook%20-%20Errors%20+%20Graceful%20Failure.pdf)
- Pixel Screenshots shows the source screenshot beneath answers and lets users group items into collections, with suggested additions the user approves or denies — [9to5Google](https://9to5google.com/2024/11/04/pixel-screenshots-update/)
- Hindi speech example of plausible-but-wrong output being more dangerous than obvious errors, since it can go unnoticed — [HackerNoon Hindi test](https://hackernoon.com/testing-androids-on-device-speech-recognition-with-hindi-english-code-switching)
- Google Play's AI-Generated Content policy requires in-app reporting/flagging for generative apps where chatbots or AI-generated content from prompts are core; reports should inform filtering — see section 7 — [Play Console Help](https://support.google.com/googleplay/android-developer/answer/13985936)

### Inferences
- Answer card design (reasoned): lead with the extracted answer, then the source snippet with the matched span highlighted, item title/date/type, and one-tap "Open original". Show "2 other items could also match" when top-2 scores are close; this directly targets the known near-miss error class (answer from a related item). A coarse confidence cue (e.g. "Strong match / Possible match") based on retrieval score and whether the answer span is literally found in the source is better than a numeric percentage; the PAIR sources say whether/how to show confidence is a design decision, not a default.
- "This is wrong" on-device feedback: a thumbs-down that offers "show me other items" and stores locally (query, chosen correct item) can be used to re-rank locally and to power an opt-in "export feedback report" (see section 5). No cited evidence that local re-ranking works; treat as an experiment.
- Editable title/date/amount fields and pinning facts reduce the cost of AI errors because the user can fix the underlying record once; this is also the foundation for trustworthy due-date answers. No direct cited evidence; reasoned from the known "saved date vs due date" limitation.
- Do not cite "citations raise trust" as a reason to claim accuracy: that study shows citations can inflate trust unrelated to correctness, which raises a responsibility to show real, verifiable source spans (and the "can be wrong" label).
- Not-found messages: a recent commit in the repo already returns the saved-items list with a message that nothing matched; add "nearest items" and "did you mean" as incremental improvements. No cited evidence on effect size.

### Gaps
- No usability study specific to personal-document Q&A found.
- Nothing retrieved on how Apple Intelligence, Samsung or NotebookLM handle correction/feedback UI (not fetched).
- No evidence on whether on-device-only feedback measurably improves ranking.

## 5. Privacy and security features users expect

### Takeaway
Competitor events show privacy positioning is fragile and users react strongly to silent changes: Windows Recall was forced to be opt-in with Windows Hello and encryption after backlash, Pixel Screenshots quietly moved to cloud processing in mid-2026 with top comments objecting, and Rewind/Limitless users were given a short export window. Basic expectations for MemoryVault are app lock, hidden recents / secure flag, export, delete-all, and a verifiable "nothing leaves the device" statement.

### Cited Findings
- Windows Recall: Microsoft changed it after backlash from on-by-default to opt-in, required Windows Hello, added just-in-time decryption and encrypted search index; the original stored data unencrypted — [Windows Central](https://windowscentral.com/software-apps/windows-11/microsoft-addresses-windows-recall-backlash-promises-to-fix-security-issues-and-make-it-opt-in), [HotHardware](https://hothardware.com/news/microsoft-flips-off-ai-recall-privacy-backlash)
- Pixel Screenshots v1.26.134.11 (June 2026): the setting changed from "Search your screenshots with on-device AI" to "Search your screenshots with AI" with text saying data is protected "in a secure, isolated environment on your device or in the cloud"; linked to Google's Private AI Compute; no specifics on benefit; a top commenter who chose the app because it stayed fully on-device (28 likes) asked what future features would require the cloud; Android Authority reported Google did not clearly communicate the change and Play Store release notes omitted it; Magic Cue and Recorder have also moved to cloud — [9to5Google](https://9to5google.com/2026/06/17/pixel-screenshots-cloud-ai/), [MobileSyrup](https://mobilesyrup.com/2026/06/22/pixel-screenshots-cloud-based-ai/), [Android Authority headline "Google made me turn off Pixel Screenshots" (403, headline only)](https://androidauthority.com/google-made-me-turn-off-pixel-screenshots-3680197/)
- Rewind/Limitless: after Meta acquisition, the Rewind Mac app and screen/audio capture stopped 19 Dec 2025; users in EU, UK, Brazil, China, Israel, South Korea and Turkey lost service from 5 Dec 2025 and had until 19 Dec 2025 to export before deletion; Limitless added in-app export-all and delete-all tools; remaining users had to accept new terms; coverage describes users feeling "blindsided" (opinion piece) (search summary; one source is a rival's marketing blog and one billing claim was unverified) — [9to5Mac](https://9to5mac.com/2025/12/05/rewind-limitless-meta-acquisition/), [TechInformed](https://techinformed.com/meta-acquires-limitless-pendant-users-moved-to-free-unlimited-plan/), [Pascal's Chatbot Q&As](https://p4sc4l.beehiiv.com/p/limitless-ai-a-case-study-in-how-small-hardware-enabled-ai-companies-transition-their-products-user)
- HN threads on the Limitless acquisition are tiny (17 points/4 comments; 5/2; 3/1) and the comments concerned compression, not trust or export — [HN 46168519](https://hn.algolia.com/api/v1/items/46168519)
- Paperless Native states it collects no analytics and uses no third-party SDKs; Paperless Mobile ships biometric lock — [F-Droid Paperless Native](https://f-droid.org/packages/com.paperlessnative.mobile/), [Paperless Mobile](https://github.com/astubenbord/paperless-mobile)
- FLAG_SECURE keeps a window out of screenshots, screen recordings and Recents thumbnails (the fetch returned the general explanation, not the doc's own text for that entry) — [Android Developers: WindowManager.LayoutParams](https://developer.android.com/reference/android/view/WindowManager.LayoutParams#FLAG_SECURE)
- Shots Studio's F-Droid listing flags default-on telemetry — [F-Droid](https://f-droid.org/packages/com.ansah.shots_studio/)
- Pixel (2023) editing-tool privacy issues (Acropalypse) were submitted to HN, relevant as a precedent for leaving original data after "edits"/redaction; titles only, not read — [HN 35204109](https://hn.algolia.com/api/v1/items/35204109)

### Inferences
- Expected set for launch (reasoned): biometric lock (exists), FLAG_SECURE with a user toggle (default on for Viewer, since it holds IDs/medical docs; toggle needed because some users want to screenshot their own insurance number), blank recents thumbnail, local export (zip of originals plus a JSON/CSV index), delete-all with confirmation, per-item delete that removes the file, text, embeddings and thumbnails, and a plain-language "What stays on this device" screen. Rewind's export-before-deletion deadline is the standing example of why export has to exist before the user needs it.
- Make "offline" verifiable: ship with no INTERNET permission after model download is impossible if the model is downloaded in-app; instead, state exactly when the network is used (model download only), allow downloading via a separate step, and publish this in the Play Data safety form. A visible "Network used: model download only" line in Settings is cheap trust. Also commit publicly to never move processing to the cloud silently; the Pixel Screenshots episode shows that a mid-life change reads as betrayal.
- Learning from users without analytics: an opt-in "Send feedback report" that shows the user exactly what will be shared (counts, app version, device class, anonymised error categories; no content) and sends it by share-sheet/email intent rather than a network SDK. This is a design proposal; no cited precedent retrieved other than the Paperless apps' no-analytics stance.
- Sensitive docs: offer an optional per-item "Hide from search and Home" (Locked/Private) collection behind biometrics; reasoned, no cited source.

### Gaps
- No Play Data safety form guidance fetched.
- No user-survey data on which privacy features matter most for personal-memory apps.
- Android's current behaviour of FLAG_SECURE on screenshots from accessibility services or Circle to Search not verified.
- Apple Intelligence / Samsung Personal Data Engine privacy models not re-researched here (covered in the earlier study).

## 6. Accessibility, internationalisation and low-end devices

### Takeaway
Compose gives most accessibility behaviour by default but custom answer/highlight views need explicit semantics, live-region announcements and font-scale testing. Hindi/regional voice and answer quality is unverified for Gemma 4 E2B and Android on-device speech, so claims should be limited to what is tested.

### Cited Findings
- Compose accessibility overview topics: API defaults and extending for custom components, semantics, traversal order, user-scalable content, merging/clearing semantics, inspect/debug, testing — [Android Developers: Compose accessibility](https://developer.android.com/develop/ui/compose/accessibility)
- Guidance quoted by the fetch tool as general knowledge (not from the page; verify): 48dp touch targets via `minimumInteractiveComponentSize`, `contentDescription` for meaningful icons, `liveRegion = Polite` for dynamic status updates, `sp` for text, test with TalkBack and Accessibility Scanner — same page, flagged by the tool as not on the page
- Gemma 4: marketed as multilingual (140+ languages pre-training; 35+ out of the box); I found no Hindi benchmark for E2B; one anecdotal community report says the base E4B model slips into English on Hindi prompts (25-prompt comparison) — [search summary of Hugging Face/Qualcomm/Featherless pages](https://huggingface.co/qualcomm/Gemma-4-E2B-it)
- Qualcomm lists roughly 35 tokens/s for Gemma-4-E2B-it q4_0 on Snapdragon 8 Elite Gen 5 at 512-token context; no low-end device figures found — [Hugging Face Qualcomm page](https://huggingface.co/qualcomm/Gemma-4-E2B-it)
- On-device Hindi speech: see section 3; requires API 31+, check support at runtime, language switching needs Android 14+; anecdotal single-speaker test — [HackerNoon](https://hackernoon.com/testing-androids-on-device-speech-recognition-with-hindi-english-code-switching)
- Shots Studio supports 11 UI languages — [F-Droid](https://f-droid.org/packages/com.ansah.shots_studio/)

### Inferences
- Answers shown in a streaming/changing text area need a polite live region so TalkBack announces "Answer ready"; highlighted source spans need text-based (not colour-only) emphasis; swipe actions need button alternatives. Reasoned from Compose guidance; the page itself lacked the specifics.
- Hindi: retrieval can be multilingual if the embedding model is; generated answers in Hindi should be treated as beta, with source text (original language) always shown. Offer "Answer in: same language as question / English". Needs a native-speaker test set before claiming support.
- Low-end devices: gate Ask behind a RAM/SoC capability check; fall back to search-only with an honest message instead of a 30-second wait or crash. Reasoned from the 2.6 GB model size and the Ask Photos latency lesson (section 1); no low-end data retrieved.
- RTL: Compose mirrors layouts by default when `supportsRtl` is set; highlight spans in mixed-direction text need testing. Not sourced.

### Gaps
- No evidence on Gemma 4 E2B Hindi/regional answer quality or tokenisation efficiency.
- No data on RAM thresholds / observed behaviour on 4 GB phones.
- No sourced RTL guidance fetched; no evidence on Hindi voice search accuracy beyond one anecdotal test.

## 7. Monetisation, Play Store listing, staged rollout and AI-app review risk

### Takeaway
Comparable privacy tools monetise sync/storage, not core data access; Evernote's backlash is the counter-example. Play policy risks for an offline Q&A model are (a) possible in-app reporting requirements if classed as a gen-AI chatbot, (b) misleading-metadata rules, and (c) staged-rollout mechanics that only work for updates, not first publish.

### Cited Findings
- Obsidian: Sync Standard about $4/month billed annually (sources differ, $5 monthly), Plus about $8/month annually, optional; Catalyst license from $25 one-time is a donation unlocking no features; users often sync free via cloud folders (aggregator sources, partly conflicting) — [Eesel](https://www.eesel.ai/blog/obsidian-pricing), [Lindy](https://www.lindy.ai/blog/obsidian-pricing)
- Standard Notes: free plan with E2EE and device sync; paid tiers roughly $90-120/year; no one-time option found (aggregator sources) — [ToolQuestor comparison](https://toolquestor.com/it/vs/obsidian-vs-standard-notes)
- Ente Photos: free tier 10 GB per FAQ (a July 2024 blog post said 5 GB — sources conflict); paid plans from 50 GB to multi-TB, monthly/annual, one global price, family sharing for up to 5, 30% student discount; server and clients open source (AGPL-3.0), client-side encryption — [Ente FAQ](https://ente.com/help/photos/faq/storage-and-plans), [Ente pricing update](https://ente.com/blog/pricing-update/)
- Shots Studio is free and open source; the AlternativeTo entry for AKS Labs "Pixel Screenshots" lists a subscription of $5-50 per month with a limited free version (low reliability, unclear) — [AlternativeTo](https://alternativeto.net/software/pixel-screenshots--aks-labs/about)
- Evernote's free-tier cuts and price rises triggered migration to OneNote/Apple Notes/Notion — [Tom's Guide](https://tomsguide.com/news/evernotes-controversial-free-plan-limits-have-users-looking-for-alternatives)
- Google Play AI-Generated Content policy: apps that generate content from user prompts (examples: text chatbots where chatting is a core feature; AI images/video) must offer in-app reporting/flagging without leaving the app and use reports to improve filtering; must prevent Restricted Content and Deceptive Behavior. The page lists no explicit exclusions; a 2023 press report said summarising non-AI content and productivity-feature AI were excluded, which the current page does not state — [Play Console Help](https://support.google.com/googleplay/android-developer/answer/13985936), [MediaNama 2023](https://www.medianama.com/2023/10/223-google-play-content-reporting-policy-ai-apps/)
- Staged rollouts: updates only (not first publication), percentage raised manually, halt available (existing users stay on the release), users picked at random and not notified, country list cannot shrink after start, watch crashes and reviews — [Play Console Help: staged rollouts](https://support.google.com/googleplay/android-developer/answer/6346149)
- Store listing: short description max 80 characters, no "Best/#1/New/Discount", no emojis or call to action; minimum two screenshots, recommended at least four at 1080 px, up to eight per device type, show real in-app UI, prioritise the first three, text taglines no more than 20% of image, clean status bar; alt text up to 140 characters; misleading claims are not allowed — [Play Console Help: preview assets](https://support.google.com/googleplay/android-developer/answer/9866151)

### Inferences
- Pricing (reasoned from the comps): free core including search, Ask, export and local backup; optionally a one-time "supporter" unlock or an optional encrypted backup/sync subscription later (Obsidian/Ente pattern: charge for server-side cost, not for access to your own data). Ensure export always works for free users (Evernote lesson). A fully offline app has no per-user server cost, which supports a low-pressure one-time purchase.
- Play classification: MemoryVault's Ask output is generated text from prompts, so a reviewer could place it under the AI-Generated Content policy even though it summarises user-owned content. Cheap compliance: a visible "Report / this answer is wrong" control that stores locally and can be shared as a report. Verify against the current policy text and consider asking Play support if unsure; I did not find a ruling on retrieval-based Q&A apps.
- Because staged rollouts cannot be used for first publication, de-risk the first release via closed/open testing tracks (not fetched) and ship the 1.0.1 update as the first staged rollout.
- Store listing: screenshots 1-3 should be the loop (search to answer with highlighted source to "stays on your device"); avoid wording like "100% private" unless the network behaviour is exactly as stated (metadata policy bans misleading claims).

### Gaps
- No evidence on conversion rates or what Android users will pay for a local-only memory app.
- Ente's exact current paid prices and Standard Notes' official prices were not retrieved from primary pricing pages.
- No Play policy text on "AI features in non-chatbot apps" and no experience reports of AI-app rejections in 2026 were found.
- Closed-testing / open-testing documentation not fetched.

## 8. Competitor gaps as of late 2026 that MemoryVault can credibly own

### Takeaway
The clearest, best-evidenced gap is "genuinely offline, any phone, no account": Pixel Screenshots (Pixel-only) just made cloud processing part of its default, Ask Photos is US-only and replacing classic search, Rewind/Limitless is gone, and the open-source alternative ships default telemetry and optional cloud. An honest, verifiable, device-local memory with source-grounded answers is open territory, provided accuracy and speed hold.

### Cited Findings
- Pixel Screenshots is tied to Pixel devices (original coverage) and now processes on device or in the cloud; users who chose it for on-device privacy are questioning it — [9to5Google](https://9to5google.com/2026/06/17/pixel-screenshots-cloud-ai/), [MobileSyrup](https://mobilesyrup.com/2024/08/21/pixel-screenshots-hands-on/)
- Ask Photos: US-only as of the March 2026 report; classic search toggle added after accuracy complaints — [TechCrunch](https://techcrunch.com/2026/03/10/google-gives-in-to-users-complaints-over-ai-powered-ask-photos-search-feature/), [TechRadar](https://www.techradar.com/computing/cloud-computing/google-photos-is-rolling-out-ai-powered-search-now-and-it-could-be-its-biggest-upgrade-in-years)
- Rewind (Mac app and capture) ended Dec 2025 after Meta's acquisition of Limitless — [9to5Mac](https://9to5mac.com/2025/12/05/rewind-limitless-meta-acquisition/)
- Shots Studio: open source Android competitor with on-device AI but default telemetry and optional proprietary cloud API — [F-Droid](https://f-droid.org/packages/com.ansah.shots_studio/)
- No-account/offline bill trackers exist but are single-purpose (bills only) — [NextDue](https://apps.apple.com/app/id6768552356)
- Windows Recall required major changes to earn trust (opt-in, Hello, encryption) — [Windows Central](https://windowscentral.com/software-apps/windows-11/microsoft-addresses-windows-recall-backlash-promises-to-fix-security-issues-and-make-it-opt-in)

### Inferences
- Credible positions: (1) "Works on any Android phone, no account, no Google" (Pixel Screenshots is Pixel-only), (2) "Cross-app memory": photos, PDFs, notes and screenshots in one place with watched folders (vs. Photos-only Ask Photos), (3) "Answers that show their source" as a trust architecture, (4) "Won't silently change": a published commitment about network use. 
- Where MemoryVault is weaker: ~2-5 s latency on flagship GPUs only; 2.6 GB download; 2-3 in 10 near-miss wrong answers; no due-date model yet. Competitors with cloud models will out-answer it on hard questions, so the fair claim is trust and control, not "smarter".
- Not verified in this research: whether other offline AI memory apps launched in 2026 on Android (search found only Shots Studio); a final landscape sweep on Play before launch is needed.

### Gaps
- Systematic search of Play Store for 2026 competitors was not possible with the tools available.
- Samsung Personal Data Engine, Apple Intelligence developments in 2026 not re-checked.

## 9. Ranked feature list (value, effort, risk, metric)

### Takeaway
Launch should add a small set of trust and safety essentials (keyword search always available, source-first answers, edit fields, export/delete-all, secure flag, in-context reminder prompts via "Coming up", clear first-run model-download state), and defer anything that increases wrong-answer exposure (auto-reminders from AI-detected dates, voice in Hindi, proactive nudges). Effort estimates are my judgement for a Kotlin/Compose team; evidence level is noted per row.

### Cited Findings
The ranking below is built from the evidence in sections 1-8; evidence references are in the "Basis" column.

**Must-have for launch**

| # | Feature | Effort | User value | Risk | Metric to watch | Basis |
|---|---|---|---|---|---|---|
| 1 | Keyword/OCR search always instant, Ask additive, "search only" fallback; Ask on/off toggle | S | High | Low | % of sessions using Ask vs search; Ask-disable rate | Ask Photos toggle episode ([TechCrunch](https://techcrunch.com/2026/03/10/google-gives-in-to-users-complaints-over-ai-powered-ask-photos-search-feature/)) |
| 2 | Source-first answer card (highlighted passage, item title/date, Open original), "can be wrong" label, "other possible matches" row when scores are close | M | High | Low | % answers followed by source tap; thumbs-down rate; near-miss complaint rate | Citation studies, PAIR ([arXiv](https://arxiv.org/pdf/2501.01303)) |
| 3 | In-app "This answer is wrong" with local storage and optional share-out report (doubles as Play AI-content reporting hedge) | S | Med | Low | Reports per 100 answers; reports containing a corrected item | PAIR; [Play policy](https://support.google.com/googleplay/android-developer/answer/13985936) |
| 4 | Edit title/date/amount fields per item; "detected date" distinct from saved date | M | High | Med (needs data model) | % items edited; due-date answer correctness after edit | Inference from known due-date limit |
| 5 | Local export (zip + index) and delete-all; per-item delete that purges text, embeddings, thumbnails | M | High (trust) | Low | Export usage; delete-all completions; 1-star reviews mentioning data loss | Rewind/Limitless ([9to5Mac](https://9to5mac.com/2025/12/05/rewind-limitless-meta-acquisition/)) |
| 6 | FLAG_SECURE toggle + blank recents; app lock grace-time setting | S | High for sensitive docs | Low | Toggle adoption; lock-related crash/support reports | [Android docs](https://developer.android.com/reference/android/view/WindowManager.LayoutParams#FLAG_SECURE) |
| 7 | "What stays on this device" screen + network-use line (model download only); no analytics | S | High (differentiator) | Low (must be accurate) | Settings-screen views; reviews quoting privacy | Pixel Screenshots cloud shift ([9to5Google](https://9to5google.com/2026/06/17/pixel-screenshots-cloud-ai/)) |
| 8 | First-run: search and capture usable before model download completes; resumable Wi-Fi-aware download with honest ETA; optional deletable sample items | M | High | Med | % users who add first item in session 1; download completion rate; D1 retention | Inference; Pixel Screenshots processing gaps ([AA](https://www.androidauthority.com/pixel-screenshots-review-3476772)) |
| 9 | Share-sheet target (images, PDFs, text, links) | S | High | Low | Share of adds via share sheet | Pixel Screenshots "new habit" critique ([Droid-Life](https://www.droid-life.com/2025/04/10/another-unused-pixel-feature-pixel-screenshots/)) |
| 10 | Capability gating for low-RAM devices (search-only mode with clear message) | S-M | Med-High | Low | Ask success on devices by RAM tier; crash/ANR rate | Inference; Ask Photos latency lesson |
| 11 | TalkBack pass on Home/Viewer/answer card (live region, semantics, 200% font scale) | S-M | Med | Low | Accessibility scanner issues; font-scale layout bugs | [Compose a11y](https://developer.android.com/develop/ui/compose/accessibility) |
| 12 | Store listing and Data safety accuracy; no "100% private" overclaim | S | High | High if wrong | Policy warnings; listing conversion | [Play assets](https://support.google.com/googleplay/android-developer/answer/9866151) |

**Should-have within 30 days**

| # | Feature | Effort | Value | Risk | Metric | Basis |
|---|---|---|---|---|---|---|
| 13 | ML Kit Document Scanner button (PDF/JPEG, no camera permission) | S | High | Low (needs Play services) | Scanner share of new items; failure rate | [ML Kit](https://developers.google.com/ml-kit/vision/doc-scanner/android) |
| 14 | "Coming up" list of user-confirmed dates (renewals, expiries) plus per-item "Remind me" that triggers the notification-permission prompt in context | M | High | Med | Reminders created per active user; notification opt-out rate; permission grant rate | [Android notification guidance](https://developer.android.com/develop/ui/views/notifications/notification-permission) |
| 15 | Search filters (type, date range, source/folder), recent searches, 3-4 suggested questions based on actual content | M | Med-High | Low | Filter use; repeat-query rate; zero-result rate | Inference |
| 16 | Better "not found": nearest items + did-you-mean | S-M | Med | Low | Zero-result follow-up success | Inference (builds on recent commit) |
| 17 | Visible watched-folder progress ("processed X of Y") | S | Med | Low | Time to fully indexed; support questions | AA "300 of 1,800" ([AA review](https://www.androidauthority.com/pixel-screenshots-review-3476772)) |

**Should-have within 60 days**

| # | Feature | Effort | Value | Risk | Metric | Basis |
|---|---|---|---|---|---|---|
| 18 | Collections/tags with suggested adds (approve/deny) | M | Med | Low | Collections per user; suggestion accept rate | [9to5Google](https://9to5google.com/2024/11/04/pixel-screenshots-update/) |
| 19 | Calendar export (ICS / insert intent) for confirmed dates | S-M | Med | Low | Exports per user | Pixel Screenshots calendar suggestions |
| 20 | Pinned facts ("My car insurance policy no.") surfaced on Home | M | Med-High | Low | Pins per user; pin tap rate | Inference |
| 21 | Quick Settings tile "Add to MemoryVault" with in-context `requestAddTileService()` | S-M | Med | Low | Tile-add rate; adds from tile | [Tile docs](https://developer.android.com/develop/ui/views/quicksettings-tiles) |
| 22 | Opt-in feedback report export (shows contents before sharing; no content, no network SDK) | S-M | Med (for team) | Low | Reports received; share of reports with repro | Proposal |
| 23 | Local encrypted backup/restore file (user-chosen location) | M | High | Med (key mgmt, restore bugs) | Restore success; backup adoption | Rewind/Limitless |

**Should-have within 90 days**

| # | Feature | Effort | Value | Risk | Metric | Basis |
|---|---|---|---|---|---|---|
| 24 | Dated-events extraction (due/expiry dates with confirmation UI) feeding Coming up and answers | L | High | High (wrong dates) | Accept/edit/reject rate of suggested dates; wrong-date reports | Known limit; Pixel Screenshots suggests-not-auto pattern |
| 25 | Voice search via on-device SpeechRecognizer with runtime support check and user-visible transcript edit | M | Med | Med (language/device variance) | Voice query share; transcript edit rate | [HackerNoon](https://hackernoon.com/testing-androids-on-device-speech-recognition-with-hindi-english-code-switching), [API ref](https://developer.android.com/reference/android/speech/RecognitionSupport.Builder) |
| 26 | Hindi UI plus Hindi search tested with a native-speaker set; answers in Hindi labelled beta | M | High in India | Med-High | Hindi query success rate on test set; Hindi session retention | Gemma 4 Hindi unverified |
| 27 | Sensitive-document vault (hide from Home/search, extra biometric) | M | Med-High | Low | Items in vault; lock failures | Inference |
| 28 | Optional supporter purchase or paid encrypted sync/backup | M-L | Revenue | Med | Conversion; refund rate; reviews mentioning pricing | [Obsidian](https://www.eesel.ai/blog/obsidian-pricing), [Ente](https://ente.com/help/photos/faq/storage-and-plans) |

**Later**

| # | Feature | Effort | Value | Risk | Metric | Basis |
|---|---|---|---|---|---|---|
| 29 | Clipboard/screenshot auto-add (with visible opt-in) | M | Med | Med (privacy perception) | Auto-add keep rate vs deletes | Inference |
| 30 | Email import, WhatsApp media import, bulk-import wizard | M-L | Med | Med (formats/permissions) | Items imported/user | Paperless intake themes |
| 31 | Whisper-tiny/LiteRT voice notes (multilingual) | L | Med | Med-High | Note transcription correction rate | Gap in sources |
| 32 | Widgets ("Coming up", quick add) | M | Med | Low | Widget installs; opens from widget | Bill-tracker listings |
| 33 | Proactive suggestions beyond reminders ("you might want to look at...") | M | Low-Med | High (annoyance) | Suggestion dismiss rate | Notification-fatigue research |
| 34 | Cross-device sync | L | Med | High | n/a | Contradicts offline/no-account promise unless E2EE |

### Inferences
- Items 1-12 are the trust floor: each addresses a documented failure of a rival (Ask Photos worse than old search, Pixel Screenshots silent cloud shift and processing gaps, Rewind's export cliff, Evernote paywalls).
- The 30/60/90 ordering puts reminders first as a confirmed-date list and defers automated date extraction (item 24) because the two sources of wrongness (near-miss retrieval, extraction errors) compound on exactly the high-stakes items (insurance, passport).
- Staged rollout path (reasoned from Play docs): internal/closed testing, then production at a small percentage on the first update; watch crash rate, Ask error reports, download completion and reviews before widening.
- Top launch risks, in order: wrong high-stakes answers presented confidently; model-download drop-off; privacy-claim wording mismatching actual network use; Play AI-policy classification; low-end device performance.

### Gaps
- Effort and value ratings are judgement calls; no usage data from MemoryVault was available to calibrate them.
- Metric targets are not provided because no baseline data or benchmark values were found in the sources.
- Voice, Hindi and sensitive-vault rows rest on thin evidence and should be validated with a small user test.
