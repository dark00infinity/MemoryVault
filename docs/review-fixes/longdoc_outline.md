# Long-document question set: outline (for review before the questions are written)

Round 2, step 1. All data is invented. Nothing below is built yet except this outline.

## Items (14)

Each main item has the look-alike the plan asks for; a look-alike has the same layout and different numbers, so the
right answer is only in one of the two.

| # | File | Kind | Length | Look-alike of it |
|---|---|---|---|---|
| 1 | `bank_statement_2026_08.pdf` | PDF **with text layer**, 4 pages | ~6,500 chars | #2 (July) |
| 2 | `bank_statement_2026_07.pdf` | PDF with text layer, 4 pages | ~6,500 | (look-alike) |
| 3 | `bank_statement_scan_2026_08.pdf` | **image-only PDF** (no text layer), 3 pages | ~4,000 | #1, #2 (same layout) |
| 4 | `electricity_bill_2026_09.pdf` | PDF with text layer, 2 pages, tables | ~3,500 | #5 (August) |
| 5 | `electricity_bill_2026_08.pdf` | PDF with text layer | ~3,500 | (look-alike) |
| 6 | `mobile_bill_2026_09.pdf` | PDF with text layer, 3 pages, itemised calls/data | ~3,800 | #7 (August) |
| 7 | `mobile_bill_2026_08.pdf` | PDF with text layer | ~3,800 | (look-alike) |
| 8 | `insurance_schedule_2026.pdf` | PDF with text layer, 7 pages, clauses and tables | ~14,000 | #9 (2025 version) |
| 9 | `insurance_schedule_2025.pdf` | PDF with text layer, 7 pages | ~14,000 | (look-alike) |
| 10 | `rental_agreement_2026.pdf` | PDF with text layer, 9 pages | ~20,000 | none (a 15th item, the 2025 agreement, is optional) |
| 11 | `discharge_summary.pdf` | PDF with text layer, 3 pages | ~5,000 | none |
| 12 | `forwarded_screenshot.png` | **image** (OCR) | ~1,500 | none |
| 13 | `bijli_notice_hi.png` | **Hindi (Devanagari) image** (OCR with the Devanagari recogniser) | ~2,200 | none |
| 14 | `notice_mixed_hi_en.txt` | **mixed Hindi/English text** | ~2,500 | none |

Paths covered: PDF text layer (1, 2, 4-11), scanned PDF through page rendering and OCR (3), plain OCR (12), Devanagari
OCR (13), Devanagari/Latin text without OCR (14).

## Questions: 60 (50 answerable, 10 near-miss)

Position is **computed, not guessed**: the test finds the answer text in the document and assigns
START (offset < 600), MIDDLE (600-1,199) or END (offset >= 1,200). A unit check fails the build of the corpus if a
declared position does not match.

Answerable questions per item (S = START, M = MIDDLE, E = END):

| Item | S | M | E | Total | What the END questions ask for |
|---|---|---|---|---|---|
| 1 bank statement Aug (text) | 2 | 1 | 3 | 6 | a transaction amount in the table, closing balance, an IFSC/account number in the footer |
| 2 bank statement Jul | 0 | 0 | 2 | 2 | "in the July statement ..." (the look-alike must win only when asked for) |
| 3 bank statement Aug (scan) | 1 | 1 | 3 | 5 | table amounts and the reference number on page 3 |
| 4 electricity Sep | 1 | 1 | 2 | 4 | units per slab, meter number, late fee clause |
| 5 electricity Aug | 0 | 0 | 1 | 1 | "in August ..." |
| 6 mobile Sep | 1 | 1 | 2 | 4 | roaming charge line, data used, plan code |
| 7 mobile Aug | 0 | 0 | 1 | 1 | "in August ..." |
| 8 insurance 2026 | 1 | 2 | 2 | 5 | sum insured, waiting period clause, nominee, policy number |
| 9 insurance 2025 | 1 | 0 | 1 | 2 | "in the 2025 policy ..." |
| 10 rental agreement | 1 | 2 | 2 | 5 | notice period clause, deposit refund clause, lock-in months, PAN of the owner |
| 11 discharge summary | 1 | 1 | 2 | 4 | discharge medication dose, follow-up date, bill total |
| 12 forwarded screenshot | 1 | 0 | 2 | 3 | the booking number and amount at the bottom |
| 13 Hindi notice | 2 | 1 | 1 | 4 | consumer number, due amount, last date |
| 14 mixed Hindi/English | 1 | 1 | 2 | 4 | a figure that appears only in the Hindi paragraph |
| **Total** | **13** | **11** | **26** | **50** | |

Half of the answerable questions (26 of 50) are END-position, and with the 10 near-miss questions END is still well above one third overall, as required.

By script (answerable): **LATIN 42, DEVANAGARI 4 (item 13), MIXED 4 (item 14)**. Hindi is small on purpose: it is the
same failure (a long text cut short) with a different tokeniser, and the intervals will say so.

Near-miss questions (10): a related field exists in the document, the one asked for does not. Examples of the pattern:
"What is the IFSC code of the *beneficiary* bank?" when only the sender's IFSC is printed; "What is the *maximum* late
fee?" when only the rate is stated; "What is the sum insured for *dental*?" when dental is excluded without an amount.
Spread: items 1, 3, 4, 6, 8 (x2), 10, 11, 12, 13/14 (one each in Hindi and in mixed text); positions S 2, M 4, E 4.
`kind = near-miss` expects "not found" and fails if a related value is given as the answer.

Every question carries: `position`, `docType` (BANK_STATEMENT, ELECTRICITY, MOBILE, INSURANCE, RENTAL, DISCHARGE,
SCREENSHOT, NOTICE), `script` (LATIN, DEVANAGARI, MIXED), `kind` (ANSWERABLE, NEAR_MISS), the expected value(s), and the
expected item. They go into `outcomes_longdoc.jsonl` through `OutcomeLog`, so `research/stats.py` groups by any of them.

## What the report prints

Per position and per script, with Wilson 95% intervals:

1. dense-only recall@5 (new harness switch `-e retrieval dense`: nearest-vector search only, no keyword channel, no rewriting);
2. fused recall@5 (the full pipeline's retrieval);
3. end-to-end correct (the answer, as the other sets score it).

Plus: how many chunks of these 14 items were stored under `fallback-trigram-hash` (the stand-in used when the real
embedder rejected a text), the chunk count, and the longest and median chunk length. Two runs go side by side for the
A/B: chunker V2 off and on, `truncateLongText` on in both.

## Decisions I need from you (defaults chosen if you say "go")

1. **Scanned PDF = same layout, different bank, account and numbers** (item 3), so every question has exactly one right
   item. If you want the *same* statement scanned, I can make item 3 an image-only copy of item 1 and accept either file
   as the answer, but then the two PDF paths cannot be told apart per question.
2. **Position cut-offs** START < 600, MIDDLE 600-1,199, END >= 1,200 characters (your rule for END; the 600 split is mine).
3. **The Hindi bill is an image** (exercises the Devanagari OCR path); the mixed document is a text file (no OCR). The PDF
   fixture's built-in font cannot draw Devanagari, so a Hindi PDF with a text layer is not part of this set.
4. **14 items**; the optional 15th (the 2025 rental agreement as a look-alike of item 10) is left out unless you want it.
5. The PDF fixture gets a font-size option so a page holds a realistic ~50 lines instead of 25; scanned pages are drawn
   as bitmaps into an image-only PDF with `android.graphics.pdf.PdfDocument`.
