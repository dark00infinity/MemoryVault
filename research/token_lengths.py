"""How many tokens are the app's chunks, by script and kind of text? (roadmap item 1 / task P2.1)

EmbeddingGemma through MediaPipe accepts at most 512 tokens. The chunker works in characters, so this counts the real
tokens of every chunk with the EmbeddingGemma tokenizer and prints, per group, the share of chunks over 512 tokens and
the characters per token (used to size chunks by estimated tokens in P4.1).

Input: the chunks_<set>.json files that ExportContextsTest writes on the phone
    adb shell am instrument -w -e class com.memoryvault.app.quality.ExportContextsTest -e set locked <runner>
    adb exec-out run-as com.memoryvault.app cat files/chunks_locked.json > chunks_locked.json
Each file is a JSON list of {"id", "file", "text"}.

The tokenizer is gated: accept the licence at https://huggingface.co/google/embeddinggemma-300m and log in once
(huggingface-cli login). No GPU is needed.

    python research/token_lengths.py chunks_locked.json chunks_heldout.json [--limit 512]
"""
import argparse
import json
import statistics
import sys
from collections import defaultdict


def group_of(text: str) -> str:
    """Hindi (Devanagari), digit-heavy text such as bills and IDs, or prose: the same split as EmbedderTruncationTest."""
    if not text:
        return "empty"
    devanagari = sum(1 for c in text if 0x0900 <= ord(c) <= 0x097F)
    digits = sum(1 for c in text if c.isdigit())
    if devanagari > len(text) / 10:
        return "hindi"
    if digits > len(text) / 8:
        return "numeric"
    return "prose"


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("files", nargs="+", help="chunks_<set>.json exported from the phone")
    parser.add_argument("--limit", type=int, default=512, help="the embedder's token limit (default 512)")
    parser.add_argument("--model", default="google/embeddinggemma-300m")
    args = parser.parse_args()

    try:
        from transformers import AutoTokenizer
    except ImportError:
        print("pip install transformers sentencepiece", file=sys.stderr)
        return 1
    tokenizer = AutoTokenizer.from_pretrained(args.model)

    rows = []
    for path in args.files:
        with open(path, encoding="utf-8") as handle:
            for chunk in json.load(handle):
                text = chunk["text"]
                tokens = len(tokenizer(text, add_special_tokens=True)["input_ids"])
                rows.append((group_of(text), len(text), tokens))

    by_group = defaultdict(list)
    for group, chars, tokens in rows:
        by_group[group].append((chars, tokens))
    by_group["ALL"] = [(chars, tokens) for _, chars, tokens in rows]

    print(f"{'group':8} {'chunks':>7} {'over ' + str(args.limit):>9} {'share':>7} {'chars/token':>12} {'median tokens':>14} {'max tokens':>11}")
    for group in sorted(by_group, key=lambda g: (g == "ALL", g)):
        items = by_group[group]
        over = sum(1 for _, tokens in items if tokens > args.limit)
        chars = sum(c for c, _ in items)
        tokens = sum(t for _, t in items)
        print(
            f"{group:8} {len(items):7d} {over:9d} {over / len(items):7.1%} {chars / max(tokens, 1):12.2f} "
            f"{statistics.median(t for _, t in items):14.0f} {max(t for _, t in items):11d}"
        )
    return 0


if __name__ == "__main__":
    sys.exit(main())
