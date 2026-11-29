"""Offline answer checker, step A (task P5.4): would a small hallucination detector have caught the wrong answers?

Scores the answers recorded by the quality tests (outcomes_*.jsonl written with the saved text the answer was given) with
two detectors that run on the PC, and reports, for each threshold, how many WRONG answers it catches and how many CORRECT
answers it would wrongly block. Nothing here runs on the phone. Port a detector only if it catches at least half of the
remaining near-miss failures while blocking at most 2% of the correct answers (see docs/review-fixes/IMPLEMENTATION_PLAN.md).

    python research/offline_checker.py score  lettuce|factcg  outcomes.jsonl [...]  --out scores.csv
    python research/offline_checker.py choose scores_locked.csv                      # picks the threshold on this set
    python research/offline_checker.py confirm scores_heldout.csv --threshold 0.42   # applies it to another set

The detectors are read from the folder given by MV_CHECKER_MODELS (default C:\\Users\\pc\\offline_checker_models):
lettucedect-base (KRLabsOrg/lettucedect-base-modernbert-en-v1, token level: the share of the answer it calls unsupported)
and factcg-deberta (yaxili96/FactCG-DeBERTa-v3-Large: probability that the answer is supported by the text).
An answer that says nothing was found is not a claim and is not scored. The text a detector reads is the saved text
the answer was given (the "evidence" field).
"""
import csv
import json
import os
import sys

MODELS = os.environ.get("MV_CHECKER_MODELS", r"C:\Users\pc\offline_checker_models")
PACKAGES = os.environ.get("MV_CHECKER_PACKAGES", r"C:\Users\pc\offline_checker_pkgs")
NOT_FOUND = "couldn't find"


def read(paths):
    rows = []
    for path in paths:
        with open(path, encoding="utf-8") as handle:
            for line in handle:
                if line.strip():
                    r = json.loads(line)
                    r["_file"] = os.path.basename(path)
                    rows.append(r)
    return rows


def claim(row):
    """The answer text to check, or None when there is nothing to check."""
    answer = (row.get("answer") or "").strip()
    if not answer or NOT_FOUND in answer.lower() or not (row.get("evidence") or "").strip():
        return None
    return answer


class Lettuce:
    """Token classifier: score is the highest confidence of any span it marks as unsupported (0 when none)."""

    def __init__(self):
        sys.path.insert(0, PACKAGES)
        from lettucedetect.detectors.transformer import TransformerDetector
        self.detector = TransformerDetector(model_path=os.path.join(MODELS, "lettucedect-base"), max_length=4096)

    def score(self, evidence, question, answer):
        spans = self.detector.predict(context=[evidence], question=question, answer=answer, output_format="spans")
        return max((s.get("confidence", 1.0) for s in spans), default=0.0)


class FactCG:
    """Sequence classifier: score is 1 minus the probability that the text supports the answer (the best of its pieces)."""

    def __init__(self):
        import torch
        from transformers import AutoModelForSequenceClassification, AutoTokenizer
        path = os.path.join(MODELS, "factcg-deberta")
        self.torch = torch
        self.tokenizer = AutoTokenizer.from_pretrained(path, use_fast=True)
        self.model = AutoModelForSequenceClassification.from_pretrained(path).eval()

    def supported(self, premise, hypothesis):
        enc = self.tokenizer(premise, hypothesis, truncation="only_first", max_length=512, return_tensors="pt")
        with self.torch.no_grad():
            logits = self.model(**enc).logits[0]
        return float(self.torch.softmax(logits, dim=-1)[1])

    def score(self, evidence, question, answer):
        words = evidence.split()
        pieces = [" ".join(words[i:i + 300]) for i in range(0, max(len(words), 1), 220)] or [evidence]
        return 1.0 - max(self.supported(p, answer) for p in pieces)


def score(kind, paths, out):
    detector = Lettuce() if kind == "lettuce" else FactCG()
    rows = read(paths)
    written = 0
    with open(out, "w", encoding="utf-8", newline="") as handle:
        writer = csv.writer(handle)
        writer.writerow(["file", "id", "group", "correct", "score", "question"])
        for r in rows:
            answer = claim(r)
            if answer is None:
                continue
            s = detector.score(r["evidence"], r.get("question", ""), answer)
            writer.writerow([r["_file"], r["id"], r.get("group", ""), int(bool(r["correct"])), f"{s:.4f}", r.get("question", "")[:120]])
            written += 1
            if written % 25 == 0:
                print(f"  {written} scored", flush=True)
    print(f"{written} answers scored with {kind}, written to {out}")


def load_scores(path):
    with open(path, encoding="utf-8", newline="") as handle:
        return [(int(r["correct"]), float(r["score"]), r) for r in csv.DictReader(handle)]


def table(rows, thresholds):
    wrong = [s for c, s, _ in rows if not c]
    right = [s for c, s, _ in rows if c]
    print(f"{len(rows)} scored answers: {len(right)} correct, {len(wrong)} wrong")
    print(f"{'threshold':>10} {'wrong caught':>14} {'correct blocked':>17}")
    for t in thresholds:
        caught = sum(1 for s in wrong if s >= t)
        blocked = sum(1 for s in right if s >= t)
        print(f"{t:10.2f} {caught:6d}/{len(wrong):<6d}{100 * caught / max(len(wrong), 1):4.0f}% {blocked:6d}/{len(right):<6d}{100 * blocked / max(len(right), 1):4.1f}%")


def choose(path, max_blocked=0.02):
    """The lowest threshold that blocks at most max_blocked of the correct answers (it catches the most wrong ones)."""
    rows = load_scores(path)
    table(rows, [i / 20 for i in range(1, 20)])
    right = sorted((s for c, s, _ in rows if c), reverse=True)
    allowed = int(max_blocked * len(right))
    threshold = (right[allowed] + 1e-4) if allowed < len(right) else 0.0
    wrong = [s for c, s, _ in rows if not c]
    caught = sum(1 for s in wrong if s >= threshold)
    print(f"\nchosen threshold {threshold:.3f}: catches {caught} of {len(wrong)} wrong answers, blocks "
          f"{sum(1 for s in right if s >= threshold)} of {len(right)} correct ones (limit {max_blocked:.0%})")
    return threshold


def confirm(path, threshold):
    rows = load_scores(path)
    wrong = [s for c, s, _ in rows if not c]
    right = [s for c, s, _ in rows if c]
    caught = sum(1 for s in wrong if s >= threshold)
    blocked = sum(1 for s in right if s >= threshold)
    print(f"threshold {threshold:.3f} on {path}: catches {caught}/{len(wrong)} wrong answers, blocks {blocked}/{len(right)} correct ones "
          f"({100 * blocked / max(len(right), 1):.1f}%)")


if __name__ == "__main__":
    a = sys.argv[1:]
    if len(a) >= 4 and a[0] == "score" and "--out" in a:
        i = a.index("--out")
        score(a[1], a[2:i], a[i + 1])
    elif len(a) == 2 and a[0] == "choose":
        choose(a[1])
    elif len(a) == 4 and a[0] == "confirm" and a[2] == "--threshold":
        confirm(a[1], float(a[3]))
    else:
        print(__doc__)
        sys.exit(2)
