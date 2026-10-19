# Research scripts

Scripts behind the experiments recorded in the README and in `reports/paper/`. They run on a PC with a CUDA GPU (developed on an RTX 3060, 12 GB, Windows, Python 3.12) and work on text exported from the phone by `ExportContextsTest`; none of it is part of the app.

| Script | What it does |
|---|---|
| `gen_data.py` | Template-based synthetic examples (grounded answers, refusals, date reasoning) in the app's prompt format |
| `paraphrase.py` | Rewrites answerable questions in different words; keeps those the base model still answers correctly |
| `gen_diverse.py` | The model writes many kinds of personal records and questions about them (checked against a copied phrase / absent words) |
| `assemble.py` | Builds training examples and a development set of record kinds held out of training |
| `train_lora.py` | LoRA fine-tune (4-bit base, loss on the reply only) |
| `merge.py` | Applies an adapter at a chosen strength to the base weights |
| `evaluate.py`, `evaluate_dev.py` | Score a model or adapter (any strength, 16-bit or 4-bit) on the exported question sets and on the development set |
| `stats.py` | Paired bootstrap interval and exact McNemar test between two runs |
| `qa_eval.py` | Extractive question-answering models on the app's retrieved text |
| `hdc_retrieval.py` | Hyperdimensional character n-gram retrieval against word matching under typos and OCR noise |

The locked question set must not be used to choose settings; choose on the held-out or development sets and report the locked set once.
