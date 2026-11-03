"""Reports for the long-document set (app/src/androidTest/.../quality/LongDocQualityTest.kt).

    python research/longdoc_report.py summary outcomes_longdoc_dense.jsonl [more.jsonl]
    python research/longdoc_report.py compare  v1_dense.jsonl  v2_dense.jsonl

`summary` prints correct/total with a Wilson 95% interval for every value of each tag (cut, position, script, docType,
kind). `compare` pairs two runs on the question id and prints, for all questions and for each tag value, how many each run
got right, how many only one got right, the bootstrap interval of the difference and the exact McNemar p-value. The main
metric of the chunker A/B is the PAST_CUT line of the dense-only file. Hindi and mixed items are a smoke check: their
lines are printed, but nothing should be concluded from them.
"""
import json
import os
import random
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import stats  # noqa: E402

TAGS = ["cut", "position", "script", "docType", "kind"]


def read(path):
    """Rows with id, correct and tags (a missing tag is 'UNKNOWN')."""
    rows = []
    with open(path, encoding="utf-8") as handle:
        for line in handle:
            if line.strip():
                r = json.loads(line)
                rows.append({"id": r["id"], "correct": bool(r["correct"]), "tags": r.get("tags", {}), "question": r.get("question", "")})
    return rows


def tag_value(row, tag):
    return row["tags"].get(tag, "UNKNOWN")


def groups(rows, tag):
    out = {}
    for r in rows:
        out.setdefault(tag_value(r, tag), []).append(r)
    return out


def _line(name, rows):
    ok, n = sum(r["correct"] for r in rows), len(rows)
    lo, hi = stats.wilson(ok, n)
    print(f"  {name:26} {ok:4d}/{n:<4d} {100 * ok / max(n, 1):5.1f}%   [{100 * lo:5.1f}% to {100 * hi:5.1f}%]")


def summary(paths):
    rows = [r for p in paths for r in read(p)]
    print(f"{', '.join(os.path.basename(p) for p in paths)}: {len(rows)} questions")
    _line("ALL", rows)
    for tag in TAGS:
        print(f" by {tag}")
        for value, subset in sorted(groups(rows, tag).items()):
            _line(f"{tag}={value}", subset)


def _paired(a_rows, b_rows):
    a = {r["id"]: r for r in a_rows}
    b = {r["id"]: r for r in b_rows}
    return [(a[i], b[i]) for i in a if i in b]


def _compare_line(name, pairs, boots=4000, seed=1):
    if not pairs:
        return
    d = [int(pb["correct"]) - int(pa["correct"]) for pa, pb in pairs]
    only_b = sum(1 for x in d if x > 0)
    only_a = sum(1 for x in d if x < 0)
    rnd = random.Random(seed)
    means = sorted(sum(rnd.choice(d) for _ in d) / len(d) for _ in range(boots))
    lo, hi = means[int(0.025 * boots)], means[int(0.975 * boots)]
    ok_a = sum(pa["correct"] for pa, _ in pairs)
    ok_b = sum(pb["correct"] for _, pb in pairs)
    print(f"  {name:26} n={len(pairs):3d}  A={ok_a:3d}  B={ok_b:3d}  onlyA={only_a:2d} onlyB={only_b:2d}  "
          f"diff {100 * (ok_b - ok_a) / len(pairs):+5.1f} [{100 * lo:+5.1f}, {100 * hi:+5.1f}]  McNemar p={stats.mcnemar(only_a, only_b):.3f}")


def compare(path_a, path_b):
    pairs = _paired(read(path_a), read(path_b))
    print(f"A = {path_a}\nB = {path_b}\n{len(pairs)} questions in both")
    _compare_line("ALL", pairs)
    for tag in TAGS:
        print(f" by {tag}")
        values = sorted({tag_value(pa, tag) for pa, _ in pairs})
        for value in values:
            _compare_line(f"{tag}={value}", [(pa, pb) for pa, pb in pairs if tag_value(pa, tag) == value])
    print(" main metric: cut=PAST_CUT above; END-position and the smoke items are for reporting")


if __name__ == "__main__":
    if len(sys.argv) >= 3 and sys.argv[1] == "summary":
        summary(sys.argv[2:])
    elif len(sys.argv) == 4 and sys.argv[1] == "compare":
        compare(sys.argv[2], sys.argv[3])
    else:
        print(__doc__)
        sys.exit(2)
