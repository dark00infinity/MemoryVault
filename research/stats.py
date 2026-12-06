"""Statistics for the quality runs.

Run files are either the old JSON list of {question, ok} or the JSONL that the phone writes (OutcomeLog.kt):
one {id, set, group, correct, question, answer, sources, flags} object per line.

    python stats.py summary outcomes_locked.jsonl [more files]
        correct / total per group with a Wilson 95% interval, and the same for everything together

    python stats.py compare a.jsonl b.jsonl [more pairs]
        paired comparison of two runs over the same questions: the difference in correct answers with a bootstrap 95%
        interval, and an exact McNemar test on the questions where exactly one run was right
        (the old form without the word "compare" still works: python stats.py a.json b.json)

    python stats.py freeze-core outcomes_english.jsonl outcomes_heldout.jsonl outcomes_locked.jsonl [--n 50] > must_pass_core.txt
        picks about 50 questions that passed, spread over the groups, for the must-pass core (see OutcomeLog.kt)
"""
import json
import random
import sys
from math import comb, sqrt


def read_rows(path):
    """Rows as dicts with id, group, correct, question. Accepts JSONL (the phone) and the old JSON list."""
    text = open(path, encoding="utf-8").read().strip()
    if not text:
        return []
    if text.startswith("["):
        return [
            {"id": r["question"], "set": "", "group": r.get("group", r.get("category", "all")), "correct": bool(r["ok"]), "question": r["question"]}
            for r in json.loads(text)
        ]
    rows = []
    for line in text.splitlines():
        if line.strip():
            r = json.loads(line)
            rows.append({"id": r["id"], "set": r.get("set", ""), "group": r.get("group", "all"), "correct": bool(r["correct"]), "question": r.get("question", r["id"])})
    return rows


def load(path):
    return {r["id"]: r["correct"] for r in read_rows(path)}


def wilson(successes, n, z=1.96):
    """The Wilson score interval for a proportion: (low, high) as fractions. A run of 41 questions with 35 right says
    85% but could be anywhere from about 71% to 94%."""
    if n == 0:
        return (0.0, 1.0)
    p = successes / n
    denominator = 1 + z * z / n
    centre = (p + z * z / (2 * n)) / denominator
    half = z * sqrt(p * (1 - p) / n + z * z / (4 * n * n)) / denominator
    return (max(0.0, centre - half), min(1.0, centre + half))


def mcnemar(b, c):
    """Exact two-sided McNemar p-value from the two kinds of disagreement (b: only A right, c: only B right)."""
    n = b + c
    if n == 0:
        return 1.0
    k = min(b, c)
    return min(1.0, 2 * sum(comb(n, i) for i in range(k + 1)) / 2 ** n)


def compare(pa, pb, boots=4000, seed=1):
    a, b = load(pa), load(pb)
    qs = [q for q in a if q in b]
    d = [int(b[q]) - int(a[q]) for q in qs]
    only_b = sum(1 for x in d if x > 0)
    only_a = sum(1 for x in d if x < 0)
    rnd = random.Random(seed)
    means = sorted(sum(rnd.choice(d) for _ in d) / len(d) for _ in range(boots))
    lo, hi = means[int(0.025 * boots)], means[int(0.975 * boots)]
    return len(qs), sum(a[q] for q in qs), sum(b[q] for q in qs), only_a, only_b, 100 * lo, 100 * hi, mcnemar(only_a, only_b)


def summary(paths):
    rows = [r for p in paths for r in read_rows(p)]
    groups = {}
    for r in rows:
        groups.setdefault(r["group"], []).append(r["correct"])
    print(f"{'group':24} {'correct':>8} {'total':>6} {'rate':>7}   95% interval (Wilson)")
    for name in sorted(groups):
        _line(name, groups[name])
    _line("ALL", [r["correct"] for r in rows])


def _line(name, values):
    ok, n = sum(values), len(values)
    lo, hi = wilson(ok, n)
    print(f"{name:24} {ok:8d} {n:6d} {100 * ok / max(n, 1):6.1f}%   {100 * lo:5.1f}% to {100 * hi:5.1f}%")


def freeze_core(paths, n=50, seed=1):
    """About n passed questions spread over the groups (as evenly as the groups allow, never more than they hold)."""
    rows = [r for p in paths for r in read_rows(p) if r["correct"]]
    by_group = {}
    for r in rows:
        by_group.setdefault((r["set"], r["group"]), []).append(r)
    rnd = random.Random(seed)
    for items in by_group.values():
        rnd.shuffle(items)
    chosen = []
    names = sorted(by_group)
    while len(chosen) < n and any(by_group[g] for g in names):
        for g in names:
            if by_group[g] and len(chosen) < n:
                chosen.append(by_group[g].pop())
    print(f"# Must-pass core: {len(chosen)} questions that passed in the baseline run, spread over {len(names)} groups.")
    for r in sorted(chosen, key=lambda r: r["id"]):
        print(f"{r['id']} {r['group']}: {r['question']}")


if __name__ == "__main__":
    args = sys.argv[1:]
    if args and args[0] == "summary":
        summary(args[1:])
    elif args and args[0] == "freeze-core":
        rest = args[1:]
        count = 50
        if "--n" in rest:
            i = rest.index("--n")
            count = int(rest[i + 1])
            rest = rest[:i] + rest[i + 2:]
        freeze_core(rest, count)
    else:
        files = args[1:] if args and args[0] == "compare" else args
        print("n   A  B   onlyA onlyB  diff(95% CI, points)   McNemar p")
        for i in range(0, len(files) - 1, 2):
            n, ca, cb, oa, ob, lo, hi, p = compare(files[i], files[i + 1])
            print(f"{n:3d} {ca:3d} {cb:3d}  {oa:3d}  {ob:3d}   {100 * (cb - ca) / n:+5.1f} [{lo:+5.1f}, {hi:+5.1f}]   {p:.3f}   {files[i].split('/')[-1]} -> {files[i + 1].split('/')[-1]}")
