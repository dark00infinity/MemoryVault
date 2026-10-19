"""Paired comparison of two runs over the same questions: difference in correct answers with a bootstrap 95% interval and an
exact McNemar test on the questions where exactly one run was right.
usage: python stats.py <a.json> <b.json> [more pairs...]   (each json: list of {question, ok})"""
import json, random, sys
from math import comb


def load(p):
    return {r["question"]: bool(r["ok"]) for r in json.load(open(p, encoding="utf-8"))}


def mcnemar(b, c):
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


if __name__ == "__main__":
    files = sys.argv[1:]
    print("n   A  B   onlyA onlyB  diff(95% CI, points)   McNemar p")
    for i in range(0, len(files) - 1, 2):
        n, ca, cb, oa, ob, lo, hi, p = compare(files[i], files[i + 1])
        print(f"{n:3d} {ca:3d} {cb:3d}  {oa:3d}  {ob:3d}   {100*(cb-ca)/n:+5.1f} [{lo:+5.1f}, {hi:+5.1f}]   {p:.3f}   {files[i].split('/')[-1]} -> {files[i+1].split('/')[-1]}")
