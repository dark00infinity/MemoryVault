"""Scores a model on the development set of record kinds it has never seen: answerable questions must be answered with the
right phrase, absent ones must be refused. usage: python evaluate_dev.py <out.json> [adapter] [--scale=] [--model=] [--nf4=1] [--limit=]"""
import json, sys, time
import torch
from transformers import AutoModelForCausalLM, AutoTokenizer
from common import contains, messages, refused

MODEL = "D:/ft/models/gemma-4-E2B-it"
args = [a for a in sys.argv[1:] if not a.startswith("--")]
out_path = args[0]
adapter = args[1] if len(args) > 1 else None
opts = dict(a[2:].split("=", 1) for a in sys.argv[1:] if a.startswith("--") and "=" in a)
MODEL = opts.get("model", MODEL)
limit = int(opts.get("limit", 600))
tok = AutoTokenizer.from_pretrained(MODEL)
if opts.get("nf4"):
    from transformers import BitsAndBytesConfig
    q = BitsAndBytesConfig(load_in_4bit=True, bnb_4bit_quant_type="nf4", bnb_4bit_compute_dtype=torch.bfloat16)
    model = AutoModelForCausalLM.from_pretrained(MODEL, quantization_config=q, device_map="cuda", dtype=torch.bfloat16)
else:
    model = AutoModelForCausalLM.from_pretrained(MODEL, dtype=torch.bfloat16, device_map="cuda")
if adapter:
    from peft import PeftModel
    model = PeftModel.from_pretrained(model, adapter)
    f = float(opts.get("scale", 1))
    if f != 1:
        for m in model.modules():
            sc = getattr(m, "scaling", None)
            if isinstance(sc, dict) and "default" in sc:
                sc["default"] *= f
model.eval()
rows = [json.loads(l) for l in open("D:/ft/data/dev3.jsonl", encoding="utf-8")][:limit]
res = []
t0 = time.time()
for r in rows:
    text = tok.apply_chat_template(messages(r["prompt"]), tokenize=False, add_generation_prompt=True)
    ids = tok(text, return_tensors="pt", add_special_tokens=False).to("cuda")
    with torch.no_grad():
        out = model.generate(**ids, max_new_tokens=70, do_sample=False)
    reply = tok.decode(out[0][ids["input_ids"].shape[1]:], skip_special_tokens=True).strip()
    ok = refused(reply) if r["expect"] == "refuse" else (not refused(reply) and contains(reply, r["phrase"]))
    res.append(dict(question=r["question"], expect=r["expect"], kind=r["kind"], reply=reply, ok=ok))
json.dump(res, open(out_path, "w", encoding="utf-8"), indent=1)
a = [x for x in res if x["expect"] == "answer"]; b = [x for x in res if x["expect"] == "refuse"]
print(f"dev3 {opts.get('tag', adapter or MODEL)}: answerable {sum(x['ok'] for x in a)}/{len(a)}  refused-correctly {sum(x['ok'] for x in b)}/{len(b)}  ({time.time()-t0:.0f}s)")
