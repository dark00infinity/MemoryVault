"""Applies the adapter at a chosen strength to the base weights and saves a plain model (what gets exported to the phone)."""
import sys
import torch
from peft import PeftModel
from transformers import AutoModelForCausalLM, AutoTokenizer

MODEL = "D:/ft/models/gemma-4-E2B-it"
adapter, scale, out = sys.argv[1], float(sys.argv[2]), sys.argv[3]
model = AutoModelForCausalLM.from_pretrained(MODEL, dtype=torch.bfloat16, device_map="cuda")
model = PeftModel.from_pretrained(model, adapter)
for m in model.modules():
    sc = getattr(m, "scaling", None)
    if isinstance(sc, dict) and "default" in sc:
        sc["default"] *= scale
model = model.merge_and_unload()
model.save_pretrained(out)
AutoTokenizer.from_pretrained(MODEL).save_pretrained(out)
print("saved", out)
