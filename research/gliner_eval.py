"""Zero-shot NER used as a reader: the question itself is the entity label, the retrieved chunks are the text.

usage: python gliner_eval.py <model_dir_or_repo> <contexts2_set.json> <out.json> [gemma_log.txt] [--threshold=0.3] [--label=question]
A question is "answered" with the highest-scoring span over all chunks, and "refused" when no span reaches the threshold.
"""
import json
import re
import sys
import time
from collections import defaultdict

from gliner import GLiNER

sys.path.insert(0, "D:/ft")
from common import contains

args = [a for a in sys.argv[1:] if not a.startswith("--")]
model_name, contexts_path, out_path = args[:3]
gemma_log = args[3] if len(args) > 3 else None
opts = dict(a[2:].split("=", 1) for a in sys.argv[1:] if a.startswith("--") and "=" in a)
threshold = float(opts.get("threshold", 0.3))
label_mode = opts.get("label", "question")

model = GLiNER.from_pretrained(model_name)
cases = json.load(open(contexts_path, encoding="utf-8"))


def label_of(q):
    q = q.strip().rstrip("?").strip()
    return q if label_mode == "question" else q


t0 = time.time()
n_chunks = 0
results = []
for c in cases:
    best, best_score = "", 0.0
    for ctx in c["contexts"]:
        n_chunks += 1
        ents = model.predict_entities(ctx["text"], [label_of(c["question"])], threshold=0.01)
        for e in ents:
            if e["score"] > best_score:
                best, best_score = e["text"], e["score"]
    results.append(dict(question=c["question"], category=c["category"], notFound=c["notFound"], any=c["any"], all=c["all"], listing=c["listing"], answer=best, score=best_score))
ms = 1000 * (time.time() - t0) / max(n_chunks, 1)
json.dump(results, open(out_path, "w", encoding="utf-8"), indent=1)

gemma = {}
if gemma_log:
    for line in open(gemma_log, encoding="utf-8", errors="ignore"):
        m = re.search(r"(PASS|FAIL) \(\d+s\) \[(\w+)\] (.*)$", line.strip())
        if m:
            gemma[m.group(3).strip()] = m.group(1) == "PASS"


def evaluate(th):
    by = defaultdict(lambda: [0, 0])
    joint = defaultdict(int)
    for r in results:
        said = r["score"] >= th
        if r["notFound"]:
            key, ok = "refusal", not said
        elif r["category"] in ("date", "reasoning", "multi", "yesno") or r["listing"] or (not r["any"] and not r["all"]):
            continue
        else:
            has_any = (not r["any"]) or any(contains(r["answer"], e) for e in r["any"])
            has_all = all(contains(r["answer"], e) for e in r["all"])
            key, ok = "lookup", said and has_any and has_all
        by[key][1] += 1
        by[key][0] += ok
        g = gemma.get(r["question"])
        if g is not None:
            joint[(key, ok, g)] += 1
    return by, joint


print(f"{model_name} {contexts_path.split('/')[-1]}: {ms:.0f} ms per chunk (this PC's CPU)")
for th in (0.2, 0.3, 0.5, 0.7):
    by, joint = evaluate(th)
    line = f"  threshold {th}: " + "  ".join(f"{k} {v[0]}/{v[1]}" for k, v in sorted(by.items()))
    if th == threshold:
        for key in ("lookup", "refusal"):
            both = joint.get((key, True, True), 0); only_n = joint.get((key, True, False), 0); only_g = joint.get((key, False, True), 0); neither = joint.get((key, False, False), 0)
            line += f"\n    {key} NER vs Gemma: both right {both}, only NER {only_n}, only Gemma {only_g}, neither {neither}"
    print(line)
