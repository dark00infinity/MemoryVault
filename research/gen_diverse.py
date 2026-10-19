"""Training data from documents the model writes itself, so the kinds of items are as varied as a real person's.

Stages (each writes a file and is skipped when its file exists):
  1. kinds.json    - many kinds of short personal records, listed by the model
  2. docs.jsonl    - several realistic records of every kind, with dates around today's date
  3. qa.jsonl      - per record: questions answered by a phrase copied from it (checked), and questions about a
                     related detail it does not state (checked for the question's words being absent)
Then assemble.py builds app-style prompts with a few other records as distractors.
"""
import json
import os
import random
import re
import sys

import torch
from transformers import AutoModelForCausalLM, AutoTokenizer

from common import contains, messages

MODEL = "D:/ft/models/gemma-4-E2B-it"
OUT = "D:/ft/data/div"
os.makedirs(OUT, exist_ok=True)
tok = AutoTokenizer.from_pretrained(MODEL)
model = AutoModelForCausalLM.from_pretrained(MODEL, dtype=torch.bfloat16, device_map="cuda").eval()


def gen(text, max_new=200, temperature=None):
    t = tok.apply_chat_template([{"role": "user", "content": text}], tokenize=False, add_generation_prompt=True)
    ids = tok(t, return_tensors="pt", add_special_tokens=False).to("cuda")
    kw = dict(do_sample=True, temperature=temperature, top_p=0.95) if temperature else dict(do_sample=False)
    with torch.no_grad():
        out = model.generate(**ids, max_new_tokens=max_new, **kw)
    return tok.decode(out[0][ids["input_ids"].shape[1]:], skip_special_tokens=True).strip()


# 1. kinds ---------------------------------------------------------------------------------------------------
kinds_path = f"{OUT}/kinds.json"
if not os.path.exists(kinds_path):
    themes = ["money and bills", "health and medicine", "travel and tickets", "home and household", "family and friends", "work and career", "school and children",
              "vehicles", "shopping and warranties", "government papers and IDs", "hobbies and clubs", "pets", "food and recipes", "events and celebrations",
              "insurance and investments", "passwords and accounts", "gifts and wishlists", "repairs and services"]
    kinds = []
    for theme in themes:
        for seed in range(2):
            reply = gen(f"List 14 different kinds of short personal records a person in India might save on their phone about: {theme}. "
                        "Each is a kind of note, bill, ticket, receipt, reminder or message (for example 'milk delivery subscription note'). One per line, no numbering, no explanations.",
                        max_new=260, temperature=0.9)
            kinds += [re.sub(r"^[\-\*\d\.\)\s]+", "", l).strip() for l in reply.splitlines() if 4 < len(l.strip()) < 70]
    kinds = sorted({k.lower() for k in kinds})
    json.dump(kinds, open(kinds_path, "w", encoding="utf-8"), indent=1)
kinds = json.load(open(kinds_path, encoding="utf-8"))
print("kinds", len(kinds), flush=True)

# 2. documents -----------------------------------------------------------------------------------------------
docs_path = f"{OUT}/docs.jsonl"
if not os.path.exists(docs_path):
    r = random.Random(7)
    with open(docs_path, "w", encoding="utf-8") as f:
        for i, kind in enumerate(kinds):
            for v in range(4):
                text = gen(f"Write one realistic {kind} as the person would have saved it: one to three short sentences or lines, with specific details "
                           "(names, amounts in rupees, reference numbers, places, times). Any dates must be between 1 September 2026 and 31 March 2027, written like '5 November 2026'. "
                           "Plain text only, no title, no markdown, no quotation marks. Reply with only the record.",
                           max_new=110, temperature=0.95)
                text = re.sub(r"\*+", "", text).strip()
                if 25 < len(text) < 420:
                    f.write(json.dumps(dict(kind=kind, text=text, name=re.sub(r"[^a-z0-9]+", "_", kind)[:30].strip("_") + f"_{v}.txt", saved_days_ago=r.randint(0, 200)), ensure_ascii=False) + "\n")
            if i % 25 == 0:
                print("docs", i, len(kinds), flush=True)
docs = [json.loads(l) for l in open(docs_path, encoding="utf-8")]
print("docs", len(docs), flush=True)

# 3. questions -----------------------------------------------------------------------------------------------
qa_path = f"{OUT}/qa.jsonl"
STYLES = ["a short direct question", "a casual question as a person would type quickly", "a question that avoids the wording of the record and uses other words for the same thing"]
done = set()
if os.path.exists(qa_path):
    done = {json.loads(l)["doc"] for l in open(qa_path, encoding="utf-8")}
WORD = re.compile(r"[A-Za-z0-9\u0900-\u097F]{4,}")
with open(qa_path, "a", encoding="utf-8") as f:
    for n, d in enumerate(docs):
        if d["name"] + d["text"][:20] in done:
            continue
        key = d["name"] + d["text"][:20]
        answerable, absent = [], []
        for style in STYLES:
            reply = gen(f"Record: {d['text']}\n\nWrite {style} about this record, whose answer is a short phrase (a name, number, date, amount or place) copied exactly from the record. "
                        "Reply in this format on one line:\nQUESTION ||| EXACT PHRASE FROM THE RECORD", max_new=70, temperature=0.7)
            line = reply.splitlines()[0] if reply else ""
            if "|||" in line:
                q, ph = [x.strip().strip('"') for x in line.split("|||", 1)]
                if q and ph and ph.lower() in d["text"].lower() and len(q) < 150 and q.endswith("?"):
                    answerable.append(dict(question=q, phrase=ph))
        for _ in range(2):
            reply = gen(f"Record: {d['text']}\n\nWrite one question a person might ask about a closely related detail that this record does NOT state: for example another attribute of the same thing, "
                        "or the same detail for a different person or item. Reply with only the question.", max_new=50, temperature=0.9).splitlines()[0].strip().strip('"') if True else ""
            if reply.endswith("?") and len(reply) < 150:
                # the question's content words that the record does not contain must exist (it asks for something not there)
                words = [w.lower() for w in WORD.findall(reply)]
                missing = [w for w in words if w not in d["text"].lower()]
                if missing and all(w not in d["text"].lower() for w in missing[:2]):
                    absent.append(dict(question=reply))
        f.write(json.dumps(dict(doc=key, answerable=answerable, absent=absent), ensure_ascii=False) + "\n")
        f.flush()
        if n % 50 == 0:
            print("qa", n, len(docs), flush=True)
print("done")
