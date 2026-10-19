"""Runs a model (optionally with a LoRA adapter) on the prompts the app builds for a question set.

usage: python evaluate.py <contexts2_set.json> <out.json> [adapter_dir] [--cats a,b] [--limit N]
Only questions the model answers in the app are scored (not the ones the database answers by itself).
"""
import json
import sys
import time
from collections import defaultdict

import torch
from transformers import AutoModelForCausalLM, AutoTokenizer

from common import judge, messages

MODEL = "D:/ft/models/gemma-4-E2B-it"
args = [a for a in sys.argv[1:] if not a.startswith("--")]
contexts_path, out_path = args[0], args[1]
adapter = args[2] if len(args) > 2 else None
opts = dict(a[2:].split("=", 1) for a in sys.argv[1:] if a.startswith("--") and "=" in a)
cats = set(opts["cats"].split(",")) if "cats" in opts else None
limit = int(opts.get("limit", 0))

MODEL = opts.get("model", MODEL)
tok = AutoTokenizer.from_pretrained(MODEL)
if opts.get("nf4"):
    # 4-bit weights, a stand-in for the 4-bit model on the phone
    from transformers import BitsAndBytesConfig
    q = BitsAndBytesConfig(load_in_4bit=True, bnb_4bit_quant_type="nf4", bnb_4bit_compute_dtype=torch.bfloat16)
    model = AutoModelForCausalLM.from_pretrained(MODEL, quantization_config=q, device_map="cuda", dtype=torch.bfloat16)
else:
    model = AutoModelForCausalLM.from_pretrained(MODEL, dtype=torch.bfloat16, device_map="cuda")
if adapter:
    from peft import PeftModel
    model = PeftModel.from_pretrained(model, adapter)
    # --scale=0.5 applies half of what the adapter learned (a way to trade its gains against its side effects)
    factor = float(opts.get("scale", 1))
    if factor != 1:
        for m in model.modules():
            sc = getattr(m, "scaling", None)
            if isinstance(sc, dict) and "default" in sc:
                sc["default"] *= factor
model.eval()

cases = [c for c in json.load(open(contexts_path, encoding="utf-8")) if c.get("prompt") and not c["listing"]]
if cats:
    cases = [c for c in cases if c["category"] in cats]
if limit:
    cases = cases[:limit]

by = defaultdict(lambda: [0, 0])
rows = []
t0 = time.time()
for c in cases:
    text = tok.apply_chat_template(messages(c["prompt"]), tokenize=False, add_generation_prompt=True)
    ids = tok(text, return_tensors="pt", add_special_tokens=False).to("cuda")
    with torch.no_grad():
        out = model.generate(**ids, max_new_tokens=80, do_sample=False)
    reply = tok.decode(out[0][ids["input_ids"].shape[1]:], skip_special_tokens=True).strip()
    ok = judge(c, reply)
    if ok is None:
        continue
    by[c["category"]][1] += 1
    by[c["category"]][0] += bool(ok)
    rows.append(dict(question=c["question"], category=c["category"], reply=reply, ok=bool(ok)))
json.dump(rows, open(out_path, "w", encoding="utf-8"), indent=1)
tot = sum(v[1] for v in by.values())
ok = sum(v[0] for v in by.values())
print(f"{contexts_path.split('/')[-1]} adapter={adapter}: {ok}/{tot} ({100 * ok // max(tot, 1)}%) in {time.time() - t0:.0f}s")
print("  " + "; ".join(f"{k}: {v[0]}/{v[1]}" for k, v in by.items()))
