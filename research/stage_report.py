"""Where a wrong answer came from, from the stages the outcome logs carry (OutcomeLog.stageSource).

    python research/stage_report.py outcomes_longdoc.jsonl [--all]

For every wrong answer it prints the question, what the model wrote ("model": the text the generator streamed, before any of
the app's handling), what the no-answer check released ("answer"), the verifier's decision and what was shown, and puts the
failure in one class:

    model refused         the model said the context does not have it
    garbled digits        the verifier rejected a value that is a near copy of a value in the saved text (same digits but
                          one to three changed, added or dropped)
    invented value        the verifier rejected a value with no near copy in the saved text
    accepted, wrong       the verifier passed the answer but the judge failed it (a right-looking value from the wrong field)
    pointer: ...          value-pointer answers (-e pointers on): not found, filled, or fell back

For "garbled digits" it also says whether the garbled value is already in the model's own text (then it is the model) or
appears only after the app's text handling (then it is the app's text path).
"""
import json
import re
import sys

VALUE = re.compile(r"[A-Za-z0-9][A-Za-z0-9,.:/_-]*[A-Za-z0-9]|\d")


def digits(s):
    return re.sub(r"\D", "", s)


def edit(a, b):
    prev = list(range(len(b) + 1))
    for i, ca in enumerate(a, 1):
        cur = [i]
        for j, cb in enumerate(b, 1):
            cur.append(min(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + (ca != cb)))
        prev = cur
    return prev[-1]


def near_copy(value, evidence):
    """The value of the saved text this one is a garbled copy of, or None."""
    d = digits(value)
    if len(d) < 3:
        return None
    best = None
    for m in VALUE.finditer(evidence):
        e = digits(m.group())
        if len(e) < 3 or e == d:
            continue
        dist = edit(d, e)
        if dist <= 3 and dist <= max(1, len(e) // 3) and (best is None or dist < best[0]):
            best = (dist, m.group())
    return best[1] if best else None


def unsupported(verifier):
    m = re.search(r"values not in the evidence: \[(.*)\]", verifier or "")
    return [v.strip() for v in m.group(1).split(",")] if m and m.group(1).strip() else []


def classify(row):
    st = row.get("stages") or {}
    verifier = st.get("verifier", "")
    pointer = st.get("pointer-result")
    if pointer is not None:
        return "pointer: " + pointer.split(":")[0], None
    if not verifier:
        return "model refused", None
    if verifier == "accepted":
        return "accepted, wrong", None
    values = unsupported(verifier)
    copies = [(v, near_copy(v, row.get("evidence", ""))) for v in values]
    if copies and all(c for _, c in copies):
        model = st.get("model", "")
        where = "model" if all(v in model.replace(",", "") or v in model for v, _ in copies) else "text path"
        return "garbled digits", (copies, where)
    return "invented value", copies


def main():
    # Saved texts hold Hindi and emoji; a Windows console cannot print them all.
    sys.stdout.reconfigure(errors="replace")
    path = sys.argv[1]
    show_all = "--all" in sys.argv
    rows = [json.loads(l) for l in open(path, encoding="utf-8") if l.strip()]
    wrong = [r for r in rows if not r["correct"]]
    counts = {}
    sources = {"model": 0, "text path": 0}
    for r in wrong:
        cls, extra = classify(r)
        counts[cls] = counts.get(cls, 0) + 1
        st = r.get("stages") or {}
        if cls == "garbled digits":
            sources[extra[1]] += 1
        if show_all or cls == "garbled digits":
            print(f"[{cls}] {r['question']}")
            print(f"    model:    {st.get('model', '').strip()[:220]}")
            if st.get("answer", "").strip() != st.get("model", "").strip():
                print(f"    answer:   {st.get('answer', '').strip()[:220]}")
            print(f"    verifier: {st.get('verifier', '')[:220]}")
            print(f"    shown:    {r['answer'][:220]}")
            if cls == "garbled digits":
                print("    copies:   " + "; ".join(f"{v} <- {c}" for v, c in extra[0]) + f"   (garbled in the {extra[1]})")
    print()
    print(f"{len(rows)} questions, {len(rows) - len(wrong)} right, {len(wrong)} wrong")
    for cls, n in sorted(counts.items(), key=lambda kv: -kv[1]):
        print(f"  {cls:24s} {n}")
    if counts.get("garbled digits"):
        print(f"  garbled digits: {sources['model']} already in the model's own text, {sources['text path']} only after the app's text handling")


if __name__ == "__main__":
    main()
