"""Makes answerable questions that do not share their words with the saved text ("what do I owe for cooking fuel").

For each generated answerable example the base model rewrites the question in different words; the rewrite is kept
only if the base model, given the app's answer prompt with the new question, still finds the right value. So every
kept example is a question that can be answered from the text but does not look like it: the counterweight to the
refusal examples, so the tuned model does not learn to refuse whatever is worded differently.

usage: python paraphrase.py <pool.jsonl> <out.jsonl> [--limit=N]
"""
import json
import re
import sys

import torch
from transformers import AutoModelForCausalLM, AutoTokenizer

from common import contains, messages

MODEL = "D:/ft/models/gemma-4-E2B-it"
pool_path, out_path = sys.argv[1], sys.argv[2]
opts = dict(a[2:].split("=", 1) for a in sys.argv[1:] if a.startswith("--") and "=" in a)
limit = int(opts.get("limit", 0))

tok = AutoTokenizer.from_pretrained(MODEL)
model = AutoModelForCausalLM.from_pretrained(MODEL, dtype=torch.bfloat16, device_map="cuda").eval()


def generate(msgs, max_new=60, **kw):
    text = tok.apply_chat_template(msgs, tokenize=False, add_generation_prompt=True)
    ids = tok(text, return_tensors="pt", add_special_tokens=False).to("cuda")
    with torch.no_grad():
        out = model.generate(**ids, max_new_tokens=max_new, **kw)
    return tok.decode(out[0][ids["input_ids"].shape[1]:], skip_special_tokens=True).strip()


rows = [json.loads(l) for l in open(pool_path, encoding="utf-8")]
if limit:
    rows = rows[:limit]
kept = 0
with open(out_path, "w", encoding="utf-8") as out:
    for n, r in enumerate(rows):
        item = next((t for t in r["docs"] if r["value"] in t), r["docs"][0])
        ask = (
            "A person wants to find something in their saved notes and bills but does not remember how it was written. "
            "Rewrite their question so it means the same but uses different words: other nouns and verbs, a more everyday or roundabout way to say it. "
            "Do not reuse the content words of the original question or of the saved text. Keep it to one short question. Reply with only the question.\n"
            f"Saved text: {item}\nOriginal question: {r['question']}\nRewritten question:"
        )
        q2 = generate(messages(ask)[1:], do_sample=True, temperature=0.8, top_p=0.95).splitlines()[0].strip().strip('"')
        if not q2 or len(q2) > 140 or q2.lower().strip(" ?") == r["question"].lower().strip(" ?"):
            continue
        # the docs in the context, in the order the example had them
        docs = [dict(name=nm, text=tx, saved=sv) for nm, tx, sv in zip(r["names"], r["docs"], r["saved"])]
        ctx = "<context>\n" + "".join(f"[{i + 1}] (Source: {d['name']}, saved {d['saved'][0]} {d['saved'][1]})\n{d['text']}\n\n" for i, d in enumerate(docs)) + "</context>\n\n"
        head = r["prompt"][:r["prompt"].index("<context>")]
        new_prompt = head + ctx + "Question: " + q2
        reply = generate(messages(new_prompt), max_new=60, do_sample=False)
        if reply.startswith("NO_ANSWER") or not contains(reply, r["value"]):
            continue
        kept += 1
        out.write(json.dumps(dict(kind="paraphrase", question=q2, prompt=new_prompt, reply=r["reply"], original=r["question"]), ensure_ascii=False) + "\n")
        out.flush()
        if n % 50 == 0:
            print(f"{n}/{len(rows)} kept {kept}", flush=True)
print(f"kept {kept} of {len(rows)}")
