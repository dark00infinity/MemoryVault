"""Runs an extractive question-answering model on the contexts the app hands its model.

usage: python -I qa_eval.py <model_dir> <contexts.json> <out.json> [gemma_log.txt]
For each question, every retrieved chunk is read by the model; the answer is the best span over the
chunks, or "no answer" when every chunk's no-answer score wins. Reports value-lookup accuracy and
how often it refuses questions that should be refused, and compares with Gemma's per-question
PASS/FAIL from a quality log when one is given.
"""
import json
import re
import sys
import time
from collections import defaultdict

import torch
from transformers import AutoModelForQuestionAnswering, AutoTokenizer

model_dir, contexts_path, out_path = sys.argv[1:4]
gemma_log = sys.argv[4] if len(sys.argv) > 4 else None

tok = AutoTokenizer.from_pretrained(model_dir)
model = AutoModelForQuestionAnswering.from_pretrained(model_dir).eval()
MAX_ANSWER_TOKENS = 30
cases = json.load(open(contexts_path, encoding="utf-8"))

GROUPING = re.compile(r"(?<=\d),(?=\d)")


def norm(t):
    return GROUPING.sub("", t.lower().replace(" ", " "))


def words(t):
    return [w.lstrip("0") or "0" if w.isdigit() else w for w in re.split(r"[^\w]+", t) if w]


def contains(answer, expected):
    a, e = norm(answer), norm(expected)
    if e in a:
        return True
    ew = words(e)
    return bool(ew) and set(ew) <= set(words(a))


def read_chunk(question, text):
    """Best span in one chunk and its margin over the model's own no-answer score (positive = it found an answer)."""
    enc = tok(question, text, return_tensors="pt", truncation="only_second", max_length=512, return_offsets_mapping=True)
    offsets = enc.pop("offset_mapping")[0]
    with torch.no_grad():
        out = model(**enc)
    start, end = out.start_logits[0], out.end_logits[0]
    seq = enc.sequence_ids(0)
    context_idx = [i for i, sid in enumerate(seq) if sid == 1]
    if not context_idx:
        return "", -1e9
    null = float(start[0] + end[0])
    best, best_span = -1e9, (0, 0)
    for i in context_idx:
        for j in context_idx:
            if j < i or j - i >= MAX_ANSWER_TOKENS:
                continue
            sc = float(start[i] + end[j])
            if sc > best:
                best, best_span = sc, (i, j)
    i, j = best_span
    span = text[int(offsets[i][0]):int(offsets[j][1])].strip()
    return span, best - null


def read(question, contexts):
    best, best_margin, best_source = "", -1e9, ""
    for c in contexts:
        span, margin = read_chunk(question, c["text"])
        if margin > best_margin:
            best, best_margin, best_source = span, margin, c["source"]
    if best_margin <= 0:  # the model prefers "no answer" in every chunk
        return "", best_margin, best_source
    return best, best_margin, best_source


results = []
t0 = time.time()
for case in cases:
    contexts = case["contexts"]
    answer, score, source = read(case["question"], contexts) if contexts else ("", 0.0, "")
    results.append({**{k: case[k] for k in ("question", "category", "any", "all", "notFound", "emptyDay", "docs", "listing")},
                    "answer": answer, "score": score, "source": source})
per_chunk_ms = 1000 * (time.time() - t0) / max(1, sum(len(c["contexts"]) for c in cases))
json.dump(results, open(out_path, "w", encoding="utf-8"), indent=1)

# Gemma's per-question result from a quality log: lines "PASS|FAIL (Ns) [category] question".
gemma = {}
if gemma_log:
    for line in open(gemma_log, encoding="utf-8", errors="ignore"):
        m = re.search(r"(PASS|FAIL) \(\d+s\) \[(\w+)\] (.*)$", line.strip())
        if m:
            gemma[m.group(3).strip()] = m.group(1) == "PASS"

by = defaultdict(lambda: [0, 0])
joint = defaultdict(int)
for r in results:
    if r["notFound"]:
        ok = r["answer"] == ""
        key = "refusal"
    elif r["category"] in ("date", "reasoning", "multi", "yesno") or r["listing"] or not r["any"] and not r["all"]:
        continue
    else:
        has_any = (not r["any"]) or any(contains(r["answer"], e) for e in r["any"])
        has_all = all(contains(r["answer"], e) for e in r["all"])
        ok = bool(r["answer"]) and has_any and has_all
        key = "lookup"
    by[key][1] += 1
    by[key][0] += ok
    g = gemma.get(r["question"])
    if g is not None:
        joint[(key, "qa" if ok else "noqa", "gemma" if g else "nogemma")] += 1

print(f"model {model_dir.split(chr(92))[-1].split('/')[-1]}: {per_chunk_ms:.0f} ms per chunk on this laptop CPU")
for key, (ok, total) in by.items():
    print(f"  {key}: {ok}/{total} ({100 * ok // max(total, 1)}%)")
for key in ("lookup", "refusal"):
    rows = {k[1:]: v for k, v in joint.items() if k[0] == key}
    if rows:
        print(f"  {key} QA vs Gemma (both right / only QA / only Gemma / neither): "
              f"{rows.get(('qa', 'gemma'), 0)} / {rows.get(('qa', 'nogemma'), 0)} / {rows.get(('noqa', 'gemma'), 0)} / {rows.get(('noqa', 'nogemma'), 0)}")
