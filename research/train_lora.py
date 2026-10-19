"""LoRA fine-tune of Gemma 4 E2B on the synthetic grounded-answer data (loss on the reply only).

usage: python train_lora.py <train.jsonl> <out_dir> [--epochs=1] [--lr=1e-4] [--rank=16] [--max=N] [--bits=4|16]
"""
import json
import random
import sys
import time

import torch
from peft import LoraConfig, get_peft_model, prepare_model_for_kbit_training
from transformers import AutoModelForCausalLM, AutoTokenizer, BitsAndBytesConfig

from common import messages

MODEL = "D:/ft/models/gemma-4-E2B-it"
train_path, out_dir = sys.argv[1], sys.argv[2]
opts = dict(a[2:].split("=", 1) for a in sys.argv[1:] if a.startswith("--") and "=" in a)
epochs = float(opts.get("epochs", 1))
lr = float(opts.get("lr", 1e-4))
rank = int(opts.get("rank", 16))
limit = int(opts.get("max", 0))
bits = int(opts.get("bits", 4))
ACCUM = 8
MAX_LEN = 1400

tok = AutoTokenizer.from_pretrained(MODEL)
if bits == 4:
    q = BitsAndBytesConfig(load_in_4bit=True, bnb_4bit_quant_type="nf4", bnb_4bit_compute_dtype=torch.bfloat16, bnb_4bit_use_double_quant=True)
    model = AutoModelForCausalLM.from_pretrained(MODEL, quantization_config=q, device_map="cuda", dtype=torch.bfloat16)
    model = prepare_model_for_kbit_training(model, use_gradient_checkpointing=True)
else:
    model = AutoModelForCausalLM.from_pretrained(MODEL, dtype=torch.bfloat16, device_map="cuda")
    model.gradient_checkpointing_enable()
    model.enable_input_require_grads()

# only the text model: the vision and audio towers use a wrapper layer that LoRA does not support
targets = r".*language_model.*\.(q_proj|k_proj|v_proj|o_proj|gate_proj|up_proj|down_proj)"
model = get_peft_model(model, LoraConfig(r=rank, lora_alpha=2 * rank, lora_dropout=0.05, target_modules=targets, task_type="CAUSAL_LM"))
model.print_trainable_parameters()

rows = [json.loads(l) for l in open(train_path, encoding="utf-8")]
if limit:
    rows = rows[:limit]


def encode(row):
    prefix = tok.apply_chat_template(messages(row["prompt"]), tokenize=False, add_generation_prompt=True)
    full = tok.apply_chat_template(messages(row["prompt"], row["reply"]), tokenize=False)
    assert full.startswith(prefix), (prefix[-80:], full[len(prefix) - 80:len(prefix) + 80])
    p_ids = tok(prefix, add_special_tokens=False)["input_ids"]
    f_ids = tok(full, add_special_tokens=False)["input_ids"]
    labels = [-100] * len(p_ids) + f_ids[len(p_ids):]
    return f_ids[:MAX_LEN], labels[:MAX_LEN]


data = [encode(r) for r in rows]
print("examples", len(data), "longest", max(len(d[0]) for d in data))
opt = torch.optim.AdamW([p for p in model.parameters() if p.requires_grad], lr=lr, weight_decay=0.0)
steps = int(len(data) * epochs / ACCUM)
sched = torch.optim.lr_scheduler.LambdaLR(opt, lambda s: min(1.0, (s + 1) / 10) * max(0.0, 1 - s / max(steps, 1)))
model.train()
random.seed(0)
order = list(range(len(data)))
t0 = time.time()
done = 0
running = 0.0
for epoch in range(int(epochs + 0.999)):
    random.shuffle(order)
    for i in order:
        if done >= steps * ACCUM:
            break
        ids, labels = data[i]
        batch = dict(input_ids=torch.tensor([ids], device="cuda"), labels=torch.tensor([labels], device="cuda"), attention_mask=torch.ones(1, len(ids), dtype=torch.long, device="cuda"))
        loss = model(**batch).loss / ACCUM
        loss.backward()
        running += loss.item()
        done += 1
        if done % ACCUM == 0:
            torch.nn.utils.clip_grad_norm_(model.parameters(), 1.0)
            opt.step()
            sched.step()
            opt.zero_grad()
            if (done // ACCUM) % 10 == 0:
                print(f"step {done // ACCUM}/{steps} loss {running / 10:.4f} elapsed {time.time() - t0:.0f}s", flush=True)
                running = 0.0
model.save_pretrained(out_dir)
print("saved", out_dir)
