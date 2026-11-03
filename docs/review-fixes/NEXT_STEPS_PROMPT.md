# Next steps for Claude Code (round 2)

Paste into Claude Code from the repository root, on branch `review-fixes`.

---

Good work on round 1. The plan's ground rules still apply (`docs/review-fixes/IMPLEMENTATION_PLAN.md`): one commit per task, a green build before every commit, no co-author trailers, and `PROGRESS.md` kept current. The order changes as below. Do the steps in this order, and stop at each ⛔ for my numbers.

## 0. Process guard (do first)
- Add a pre-commit hook script, `scripts/pre-commit.ps1` plus a `.sh` twin, and document installing it in `PROGRESS.md`.
  - It refuses the commit unless `:app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest` passed on the current tree.
  - It also refuses when the commit message contains `Co-Authored-By`.
- Before any device test that touches my real vault (migrations, re-chunking, key changes), remind me to run **Settings → Export vault** first, and wait for my confirmation.

## 1. Long-document question set (new; highest priority)
The three quality sets cannot see the problem the round-1 fixes target: their longest chunk is 153 characters.

Build `app/src/androidTest/.../quality/LongDocCorpus.kt` and `LongDocQualityTest.kt`, using the existing `Doc`/`Kind`/`Corpus` helpers and `OutcomeLog`.

**Items:** 12–15 realistic, full-length documents with invented data. Give each 1–3 look-alikes (another month's statement, an earlier version of the policy). Cover:
- a 3–5 page bank statement as a PDF **with a text layer**;
- the same statement as a **scanned (image-only) PDF**, so both PDF paths run;
- an electricity bill and a mobile bill, each 2,500–4,000 characters, with tables and many digits;
- a 6–8 page insurance policy schedule;
- an 8–10 page rental agreement;
- a hospital discharge summary;
- a long forwarded screenshot (OCR'd image, about 1,500 characters);
- a **Hindi (Devanagari)** bill or notice of 1,500–3,000 characters;
- a mixed Hindi/English document.

**Questions:** 40–60.
- Tag every question with:
  - `position`: START, MIDDLE or END, by where the answer sits in the document;
  - `docType`;
  - `script`: LATIN, DEVANAGARI or MIXED;
  - `kind`: answerable or near-miss.
- At least a third must be END-position, i.e. past the first 1,200 characters, with digit-dense answers: account numbers, amounts in tables, policy clauses.
- Add 8–10 near-miss questions over the long documents: a related field exists, but not the one asked for.

**Report**, per position and per script:
- dense-only recall@5 (harness `-e retrieval dense`);
- fused recall@5;
- end-to-end correct, with Wilson intervals.
- Also print how many chunks of these items were stored with the fallback model id.

**A/B ⛔:** chunker V2 off vs on, and `truncateLongText` on in both runs. Run the long-document set, then L232/H89/F83.
- Turn chunker V2 **on by default** if END-position dense recall rises (McNemar on paired outcomes) and the three old sets stay in band.
- Then finish the re-chunk worker for existing items (`chunkerVersion` from migration 14).
- Verify it on my real vault after I have exported a backup: item count, chunk count and fallback-tagged chunk count before and after, plus the long-document set.

## 2. Make the near-miss review fast for me
I will review about 150 of the 267 drafts first, at least 20 per category.

- Write `research/nearmiss_review.py`. It produces `docs/review-fixes/nearmiss_review.csv`, ordered by category, with these columns: `id`, `category`, `question`, `relatedItem`, an excerpt of the related item's text (up to 300 characters), and empty `decision` (keep/drop/edit) and `edited_question` columns.
- Write `research/nearmiss_apply.py`. It reads my filled-in CSV and updates `NearMissCorpus.kt`: kept questions get `draft = false`, edited questions get the new text, and dropped ones are removed.
- Once I have reviewed, run the near-miss set ⛔. Then run the P2.3 rewriting ablation (`-e expansion off`, `-e correctedDense off`) on it and on L232.

## 3. Real run-to-run spread
- Run L232 **three times** on the final build: defaults, `-e embedder models/embedding_gemma.task`, phone charged and cool.
- Report the min, max and McNemar between each pair of runs, and replace the 212–214 band in `PROGRESS.md` and the plan with the measured one. All later A/B decisions use the new band.

## 4. Root cause of the missing letters
- At commit `c34f982`, locked-set answers lost text: "…due on 28 Decembe." (id `2eb44f4f5567`) and "You have coach B2, bert on the train." (id `a3045bbff673`). It happened in both embedder modes, so it is deterministic.
- On the final build (`diag_full.jsonl`) the same questions answer correctly, so a later commit fixed it or hid it. Do not close it as "not reproducible".
- Steps:
  1. Bisect with `explainOneQuestion` on those two ids.
  2. Log the raw generator stream before `NoAnswerDetector`, `AnswerVerifier`, `ResponseSanitizer` and the word-by-word `typed()`.
  3. Find the commit and the cause, and add a regression unit test for the exact text path that dropped characters.

## 5. Toolchain upgrade, then EmbeddingGemma 2 (P10.1, P10.2) ⛔
- Upgrade Kotlin to 2.4, with matching KSP, Hilt and coroutines, and LiteRT-LM to the current release (≥ 0.18; check 0.19.0's logit masking).
- Before and after, run L232/H89/F83 and the long-document set.
- Then A/B EmbeddingGemma 2 (released 6 October 2026; 8,192-token context, Apache 2.0) against the current embedder, on the long-document set and the three old sets:
  - prefix variants;
  - Matryoshka dimensions 768 vs 256;
  - with its long context, whether chunk sizes can grow.
- Check the real file size; the "~165 MB text model" figure is unverified.

## 6. Offline answer checker, step A (P5.4) — approved
- Download LettuceDetect-base (`KRLabsOrg/lettucedect-base-modernbert-en-v1`) and FactCG-DeBERTa to my PC.
- Score the exported outcome logs (L232, H89, the reviewed near-miss set, the long-document set), choosing thresholds on L232 and confirming them on H89.
- Report wrong answers caught versus correct answers blocked. ⛔ Port to the phone only if it catches at least half of the remaining near-miss failures while blocking ≤ 2% of correct answers.

## 7. Fact ledger (P11) — approved, after steps 1 and 2
Build it as the plan says:
- code extracts candidate values;
- a constrained JSON call assigns roles by `value_id`;
- the `facts` table (migration 15) is bi-temporal and points at spans;
- field keys feed the fusion;
- role-absent refusals stay behind a flag.

⛔ I will label the gold role file. Turn the refusal on only if false refusals on answerable questions stay ≤ 2 points. Reminders come only from dates I confirm.

## 8. Then
- **P9.4: remove llama.cpp.** Run the LiteRT-LM CPU quality run first; it must stay in band.
- **Docs:** the document scanner depends on Google Play services, so make the README and About text say that this one function uses Play services (the scanner module may be fetched on first use).
- **Release checklist:** keep the foreground-service download (P7.3 stays skipped). Add to the checklist in `PROGRESS.md` the Play Console foreground-service declaration with a video showing a user starting the model download.

## Not now
- **Model swap (Qwen3-4B, Granite, LFM2-RAG).** The README already shows Gemma 4 E2B beating Qwen3, SmolLM3 and Granite on these questions. A 4B model needs more memory than most target phones have. Without the long-document and reviewed near-miss sets, a swap cannot be judged anyway. Revisit after step 6.
- **Strong-vault mode.** It changes how background indexing works; after launch.

Start with step 0, then step 1. Show me the long-document corpus outline (items, question counts by position and script) before writing all the questions.
