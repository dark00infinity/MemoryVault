"""Applies a reviewed docs/review-fixes/nearmiss_review.csv to NearMissCorpus.kt.

    python research/nearmiss_apply.py [--csv path] [--kotlin path] [--dry-run]

For each row with a decision:
    keep   the question is wrapped as ok("...") (reviewed, so it is scored: draft = false)
    edit   the question text is replaced by edited_question and wrapped as ok("...")
    drop   the question is removed
Rows with an empty decision are left as drafts. Run it again after more rows are filled in; questions already marked
ok("...") are found by their text, so a second pass can still edit or drop them.
"""
import argparse
import csv
import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import nearmiss_review as review  # noqa: E402

LINE = re.compile(r'^(\s*)q\(NearMissCategory\.(\w+), "((?:[^"\\]|\\.)*)", (.*)\),(\s*)$')
ARG = re.compile(r'(ok\(\s*)?"((?:[^"\\]|\\.)*)"\s*\)?')


def kotlin_string(text):
    return '"' + text.replace("\\", "\\\\").replace('"', '\\"') + '"'


def read_decisions(path):
    decisions = {}
    with open(path, encoding="utf-8-sig", newline="") as f:
        for row in csv.DictReader(f):
            decision = (row.get("decision") or "").strip().lower()
            if not decision:
                continue
            if decision not in ("keep", "drop", "edit"):
                raise ValueError(f"row {row['id']}: decision must be keep, drop or edit, not '{decision}'")
            edited = (row.get("edited_question") or "").strip()
            if decision == "edit" and not edited:
                raise ValueError(f"row {row['id']}: decision edit needs edited_question")
            decisions[row["id"]] = (decision, edited)
    return decisions


def apply(source, decisions):
    """Returns the new source text and the counts of what was done."""
    done = {"keep": 0, "edit": 0, "drop": 0}
    out = []
    for line in source.splitlines(keepends=True):
        stripped = line.rstrip("\r\n")
        newline = line[len(stripped):]
        if "q(NearMissCategory." not in stripped:
            out.append(line)
            continue
        m = LINE.match(stripped)
        if not m:
            raise ValueError(f"cannot read this q(...) line: {stripped.strip()[:100]}")
        indent, category, item, args, tail = m.groups()
        kept = []
        for am in ARG.finditer(args):
            reviewed = bool(am.group(1))
            question = am.group(2).replace('\\"', '"')
            decision, edited = decisions.get(review.outcome_id(question), ("", ""))
            if decision == "drop":
                done["drop"] += 1
                continue
            if decision == "edit":
                question = edited
                reviewed = True
                done["edit"] += 1
            elif decision == "keep":
                reviewed = True
                done["keep"] += 1
            literal = kotlin_string(question)
            kept.append(f"ok({literal})" if reviewed else literal)
        if kept:
            out.append(f'{indent}q(NearMissCategory.{category}, "{item}", {", ".join(kept)}),{tail}{newline}')
    return "".join(out), done


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--csv", default=review.OUTPUT)
    parser.add_argument("--kotlin", default=review.NEARMISS)
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args()
    decisions = read_decisions(args.csv)
    with open(args.kotlin, encoding="utf-8", newline="") as f:
        source = f.read()
    new_source, done = apply(source, decisions)
    unmatched = len(decisions) - sum(done.values())
    print(f"{len(decisions)} decisions read: kept {done['keep']}, edited {done['edit']}, dropped {done['drop']}"
          + (f", {unmatched} not found in the Kotlin file (already applied or the text changed)" if unmatched else ""))
    if not args.dry_run:
        with open(args.kotlin, "w", encoding="utf-8", newline="") as f:
            f.write(new_source)
        print(f"updated {args.kotlin}")


if __name__ == "__main__":
    main()
