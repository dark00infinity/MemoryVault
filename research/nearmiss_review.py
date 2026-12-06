"""Makes the near-miss drafts easy to review: one CSV, ordered by category, to be filled in and applied.

    python research/nearmiss_review.py            # writes docs/review-fixes/nearmiss_review.csv

For every draft question in app/src/androidTest/.../quality/NearMissCorpus.kt the CSV has:

    id               the id used in outcomes_nearmiss.jsonl (stable for the question text)
    category         why it is a near miss (WRONG_ATTRIBUTE, LOOKALIKE_ITEM, FALSE_PREMISE, SIMILAR_NAME, UNDERSPECIFIED, WRONG_PERIOD)
    question         the question as it is asked
    relatedItem      the saved item that tempts a wrong answer
    relatedText      the start of that item's text (300 characters), so the question can be judged without opening anything
    batch            "first" for the suggested first batch (the first 25 per category, spread over the related items), else "later"
    decision         EMPTY: keep, drop or edit
    edited_question  EMPTY: the new text when the decision is edit

A question is KEPT when nothing saved answers it and "I couldn't find that" is the only right reply. DROP it when a specific
answer would be fine (for example "which policy do you mean?") or when the saved text does answer it. EDIT it to fix wording.
Then run research/nearmiss_apply.py.
"""
import csv
import hashlib
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
QUALITY = os.path.join(ROOT, "app", "src", "androidTest", "java", "com", "memoryvault", "app", "quality")
NEARMISS = os.path.join(QUALITY, "NearMissCorpus.kt")
LOCKED = os.path.join(QUALITY, "LockedCorpus.kt")
OUTPUT = os.path.join(ROOT, "docs", "review-fixes", "nearmiss_review.csv")
FIRST_BATCH_PER_CATEGORY = 25
EXCERPT = 300


def outcome_id(question):
    """The same id as OutcomeLog.id("nearmiss", question) on the phone."""
    return hashlib.sha1(f"nearmiss|{question.strip()}".encode("utf-8")).hexdigest()[:12]


def string_literals(text):
    """The Kotlin string literals in text, in order (escaped quotes are unescaped; templates are left as written)."""
    return [m.replace('\\"', '"') for m in re.findall(r'"((?:[^"\\]|\\.)*)"', text)]


def split_call(source, start):
    """The text between the parentheses of the call that opens at source[start] == '(' and the index after its ')'."""
    depth = 0
    in_string = False
    i = start
    while i < len(source):
        c = source[i]
        if in_string:
            if c == "\\":
                i += 1
            elif c == '"':
                in_string = False
        elif c == '"':
            in_string = True
        elif c == "(":
            depth += 1
        elif c == ")":
            depth -= 1
            if depth == 0:
                return source[start + 1:i], i + 1
        i += 1
    raise ValueError("unbalanced parentheses")


def drafts(source):
    """(category, relatedItem, question, reviewed) for every question in the q(...) calls of NearMissCorpus.kt."""
    out = []
    for m in re.finditer(r"\bq\(NearMissCategory\.(\w+),", source):
        body, _ = split_call(source, m.end() - len(m.group(0)) + 1)
        parts = re.sub(r"^NearMissCategory\.\w+\s*,\s*", "", body.strip())
        item = string_literals(parts)[0]
        rest = parts[parts.index('"', parts.index('"') + 1) + 1:]
        # ok("...") marks a reviewed question; a bare "..." is a draft
        for qm in re.finditer(r'(ok\(\s*)?"((?:[^"\\]|\\.)*)"', rest):
            out.append((m.group(1), item, qm.group(2).replace('\\"', '"'), bool(qm.group(1))))
    return out


def item_texts(source):
    """file name -> its text, from the text(...), image(...) and pdf(...) items of LockedCorpus.kt."""
    texts = {}
    for m in re.finditer(r'\b(text|image|pdf)\("([^"]+)",', source):
        body, _ = split_call(source, m.end() - len(m.group(0)) + len(m.group(1)))
        lits = string_literals(body)
        texts[lits[0]] = " / ".join(lits[1:])
    return texts


def build():
    with open(NEARMISS, encoding="utf-8") as f:
        near = f.read()
    with open(LOCKED, encoding="utf-8") as f:
        locked = f.read()
    texts = item_texts(locked)
    by_category = {}
    for category, item, question, reviewed in drafts(near):
        if not reviewed:
            by_category.setdefault(category, []).append((item, question))
    rows = []
    for category in sorted(by_category):
        entries = by_category[category]
        # the first batch: take the questions round-robin over the related items so that it is not 25 about the same item
        by_item = {}
        for item, question in entries:
            by_item.setdefault(item, []).append(question)
        first = set()
        while len(first) < min(FIRST_BATCH_PER_CATEGORY, len(entries)):
            for item in list(by_item):
                if by_item[item] and len(first) < FIRST_BATCH_PER_CATEGORY:
                    first.add((item, by_item[item].pop(0)))
        for item, question in entries:
            text = re.sub(r"\$\{day\((-?\d+)\)\}", lambda d: f"<date {d.group(1)} days from today>", texts.get(item, "(item text not found)"))
            rows.append({
                "id": outcome_id(question), "category": category, "question": question, "relatedItem": item,
                "relatedText": text[:EXCERPT], "batch": "first" if (item, question) in first else "later",
                "decision": "", "edited_question": "",
            })
    return rows


def main():
    rows = build()
    os.makedirs(os.path.dirname(OUTPUT), exist_ok=True)
    with open(OUTPUT, "w", encoding="utf-8-sig", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=["id", "category", "question", "relatedItem", "relatedText", "batch", "decision", "edited_question"])
        writer.writeheader()
        writer.writerows(rows)
    counts = {}
    for r in rows:
        key = (r["category"], r["batch"])
        counts[key] = counts.get(key, 0) + 1
    print(f"wrote {len(rows)} drafts to {OUTPUT}")
    for category in sorted({c for c, _ in counts}):
        print(f"  {category:16} first batch {counts.get((category, 'first'), 0):3d}   later {counts.get((category, 'later'), 0):3d}")


if __name__ == "__main__":
    sys.exit(main())
