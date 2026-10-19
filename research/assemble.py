"""Builds app-style training examples from the model-written records and their questions.

Answerable question: the reply is the base model's own answer under the app prompt, kept only when it contains the
phrase copied from the record (so the reply style is the model's, and the value is right). Related-but-absent question:
the reply is NO_ANSWER. Each example has the record plus two to four records of other kinds as distractors, with the
relative-date notes the app adds.
"""
import json
import random
import re
import sys
from datetime import date, datetime, timedelta

import torch
from transformers import AutoModelForCausalLM, AutoTokenizer

from common import contains, messages

TODAY = date(2026, 10, 18)
SYSTEM = open("D:/ft/system_prompt.txt", encoding="utf-8").read().rstrip("\n")
MODEL = "D:/ft/models/gemma-4-E2B-it"
N_ANS, N_ABS = int(sys.argv[1]), int(sys.argv[2])
out_path = sys.argv[3]
dev_path = sys.argv[4]

docs = [json.loads(l) for l in open("D:/ft/data/div/docs.jsonl", encoding="utf-8")]
qa = {json.loads(l)["doc"]: json.loads(l) for l in open("D:/ft/data/div/qa.jsonl", encoding="utf-8")}
by_key = {d["name"] + d["text"][:20]: d for d in docs}
# Every seventh kind of record is kept out of training altogether (as the asked-about item and as a distractor): a development
# set of record kinds the model has never seen, which is what the first two rounds failed on.
all_kinds = sorted({d["kind"] for d in docs})
dev_kinds = {k for i, k in enumerate(all_kinds) if i % 7 == 0}
train_docs = [d for d in docs if d["kind"] not in dev_kinds]
dev_docs = [d for d in docs if d["kind"] in dev_kinds]
print("kinds", len(all_kinds), "dev kinds", len(dev_kinds), "train docs", len(train_docs), "dev docs", len(dev_docs), flush=True)
tq = set()
for name in ("english", "heldout", "locked"):
    for c in json.load(open(f"D:/ft/data/contexts2_{name}.json", encoding="utf-8")):
        tq.add(c["question"].lower().strip(" ?"))

DATE = re.compile(r"\b(\d{1,2}) (January|February|March|April|May|June|July|August|September|October|November|December) (\d{4})\b")


def rel(d):
    n = (d - TODAY).days
    return "today" if n == 0 else "tomorrow" if n == 1 else "yesterday" if n == -1 else f"in {n} days" if n > 0 else f"{-n} days ago"


def annotate(text):
    def sub(m):
        try:
            d = datetime.strptime(m.group(0), "%d %B %Y").date()
        except ValueError:
            return m.group(0)
        return f"{m.group(0)} ({rel(d)})"
    return DATE.sub(sub, text)


def build_prompt(question, picked, rnd):
    ctx = "<context>\n"
    for i, d in enumerate(picked):
        saved = TODAY - timedelta(days=d["saved_days_ago"])
        ctx += f"[{i + 1}] (Source: {d['name']}, saved {saved.day} {saved.strftime('%b %Y')})\n{annotate(d['text'])}\n\n"
    ctx += "</context>\n\n"
    return SYSTEM + f"\nToday is {TODAY.strftime('%A')}, {TODAY.day} {TODAY.strftime('%B %Y')}. Each source shows the date it was saved.\n\n" + ctx + "Question: " + question


rnd = random.Random(17)
answerable, absent = [], []
for key, rec in qa.items():
    d = by_key.get(key)
    if not d or d["kind"] in dev_kinds:
        continue
    for q in rec["answerable"]:
        if q["question"].lower().strip(" ?") not in tq:
            answerable.append((d, q))
    for q in rec["absent"]:
        if q["question"].lower().strip(" ?") not in tq:
            absent.append((d, q))
rnd.shuffle(answerable)
rnd.shuffle(absent)
print("available", len(answerable), len(absent), flush=True)


def distractors(d, source=None):
    pool = [x for x in (source or train_docs) if x["kind"] != d["kind"]]
    return rnd.sample(pool, rnd.randint(2, 4))


tok = AutoTokenizer.from_pretrained(MODEL)
model = AutoModelForCausalLM.from_pretrained(MODEL, dtype=torch.bfloat16, device_map="cuda").eval()


def reply_to(prompt):
    text = tok.apply_chat_template(messages(prompt), tokenize=False, add_generation_prompt=True)
    ids = tok(text, return_tensors="pt", add_special_tokens=False).to("cuda")
    with torch.no_grad():
        out = model.generate(**ids, max_new_tokens=70, do_sample=False)
    return tok.decode(out[0][ids["input_ids"].shape[1]:], skip_special_tokens=True).strip()


kept = 0
with open(out_path, "w", encoding="utf-8") as f:
    for d, q in absent[:N_ABS]:
        picked = [d] + distractors(d)
        rnd.shuffle(picked)
        f.write(json.dumps(dict(kind="div_absent", question=q["question"], prompt=build_prompt(q["question"], picked, rnd), reply="NO_ANSWER"), ensure_ascii=False) + "\n")
    for n, (d, q) in enumerate(answerable):
        if kept >= N_ANS:
            break
        picked = [d] + distractors(d)
        rnd.shuffle(picked)
        prompt = build_prompt(q["question"], picked, rnd)
        reply = reply_to(prompt)
        if reply.startswith("NO_ANSWER") or not contains(reply, q["phrase"]) or len(reply) > 300:
            continue
        kept += 1
        f.write(json.dumps(dict(kind="div_answer", question=q["question"], prompt=prompt, reply=reply), ensure_ascii=False) + "\n")
        f.flush()
        if kept % 100 == 0:
            print("answers", kept, "of tried", n + 1, flush=True)
# the development set: unseen kinds, all questions, distractors also from unseen kinds
dev = []
for key, rec in qa.items():
    d = by_key.get(key)
    if not d or d["kind"] not in dev_kinds:
        continue
    for q in rec["answerable"]:
        dev.append((d, dict(question=q["question"], expect="answer", phrase=q["phrase"])))
    for q in rec["absent"]:
        dev.append((d, dict(question=q["question"], expect="refuse", phrase="")))
rnd.shuffle(dev)
with open(dev_path, "w", encoding="utf-8") as f:
    for d, q in dev[:900]:
        picked = [d] + distractors(d, dev_docs)
        rnd.shuffle(picked)
        f.write(json.dumps(dict(question=q["question"], expect=q["expect"], phrase=q["phrase"], prompt=build_prompt(q["question"], picked, rnd), kind=d["kind"]), ensure_ascii=False) + chr(10))
print("done", kept, "dev", min(len(dev), 900))
