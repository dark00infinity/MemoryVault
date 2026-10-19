"""Hyperdimensional (HDC) character n-gram retrieval, tried against word matching under typos and OCR noise.

usage: python hdc_retrieval.py <contexts3_set.json> <chunks3_set.json>
Everything is built from the saved text itself (no model, no training). Items are bundled (summed) hypervectors of the
character n-grams of their words, weighted by how rare the word is in the vault; a question is encoded the same way and
compared by cosine similarity (or by Hamming distance after binarising, which is what a phone would store).
The characters that text recognition mixes up (I, l, 1, |; O, 0) get similar codes, so an identifier misread by OCR still
lands near its true spelling.
"""
import json
import math
import random
import re
import sys
from collections import Counter, defaultdict

import numpy as np

D = 8192
FOLD = {"i": "l", "1": "l", "|": "l", "0": "o"}


def char_hv(seed_key, rng_cache={}):
    if seed_key not in rng_cache:
        rng_cache[seed_key] = np.random.default_rng(abs(hash(("c", seed_key))) % (2**32)).choice([-1, 1], size=D).astype(np.int8)
    return rng_cache[seed_key]


import zlib


def stable_seed(s):
    return zlib.crc32(s.encode("utf-8"))


_cache = {}


def base_hv(key):
    if key not in _cache:
        _cache[key] = np.random.default_rng(stable_seed(key)).choice([-1, 1], size=D).astype(np.int8)
    return _cache[key]


def char_code(c, mix):
    """Hypervector of a character. With mix > 0 look-alike characters share most of their code."""
    c = c.lower()
    cls = FOLD.get(c, c)
    if mix == 0 or cls == c and c not in FOLD.values():
        return base_hv("c:" + (cls if mix else c))
    base = base_hv("c:" + cls)
    own = base_hv("own:" + c)
    # keep each bit of the class code with probability 1-mix, otherwise take the character's own code
    pick = np.random.default_rng(stable_seed("m:" + c)).random(D) < mix
    return np.where(pick, own, base).astype(np.int8)


def ngram_hv(chars, mix, cache={}):
    key = (chars, mix)
    if key not in cache:
        v = np.ones(D, dtype=np.int8)
        for i, c in enumerate(chars):
            v = v * np.roll(char_code(c, mix), i)
        cache[key] = v
    return cache[key]


def word_vec(word, mix, ns=(3, 4)):
    padded = f"_{word}_"
    acc = np.zeros(D, dtype=np.float32)
    for n in ns:
        for i in range(max(1, len(padded) - n + 1)):
            acc += ngram_hv(padded[i:i + n], mix)
    nrm = np.linalg.norm(acc)
    return acc / nrm if nrm else acc


TOKEN = re.compile(r"[\w\-\.\|]+", re.UNICODE)


def tokens(text):
    return [t.lower().strip("-.") for t in TOKEN.findall(text) if t.strip("-.")]


class Index:
    def __init__(self, chunks, mix, binary=False):
        self.mix, self.binary = mix, binary
        docs = [tokens(c["text"]) for c in chunks]
        df = Counter(w for d in docs for w in set(d))
        n = len(docs)
        self.idf = {w: math.log((n + 1) / (f + 0.5)) for w, f in df.items()}
        self.n, self.chunks = n, chunks
        mat = np.zeros((n, D), dtype=np.float32)
        for i, d in enumerate(docs):
            mat[i] = self.encode_words(d, use_idf=True)
        if binary:
            mat = np.sign(mat)
            mat[mat == 0] = 1
        self.mat = mat / (np.linalg.norm(mat, axis=1, keepdims=True) + 1e-9)

    def idf_of(self, w):
        return self.idf.get(w, math.log(self.n + 1))  # unseen words (typos) count as rare

    def encode_words(self, words, use_idf):
        acc = np.zeros(D, dtype=np.float32)
        for w in words:
            acc += (self.idf_of(w) if use_idf else 1.0) * word_vec(w, self.mix)
        return acc

    def rank(self, question):
        q = self.encode_words(tokens(question), use_idf=True)
        if self.binary:
            q = np.sign(q)
            q[q == 0] = 1
        q = q / (np.linalg.norm(q) + 1e-9)
        scores = self.mat @ q
        return [self.chunks[i]["id"] for i in np.argsort(-scores)]


class Bm25:
    """Word matching baseline (what keyword search does): fails when a word is misspelt or misread."""

    def __init__(self, chunks):
        self.docs = [Counter(tokens(c["text"])) for c in chunks]
        self.chunks = chunks
        df = Counter(w for d in self.docs for w in d)
        n = len(chunks)
        self.idf = {w: math.log((n - f + 0.5) / (f + 0.5) + 1) for w, f in df.items()}
        self.avg = sum(sum(d.values()) for d in self.docs) / n

    def rank(self, question):
        qs = tokens(question)
        out = []
        for i, d in enumerate(self.docs):
            ln = sum(d.values())
            s = 0.0
            for w in qs:
                f = d.get(w, 0)
                if f:
                    s += self.idf.get(w, 0) * f * 2.2 / (f + 1.2 * (0.25 + 0.75 * ln / self.avg))
            out.append(s)
        order = np.argsort(-np.array(out))
        return [self.chunks[i]["id"] for i in order]


def rrf(rankings, k=60, top=5):
    score = defaultdict(float)
    for r in rankings:
        for pos, cid in enumerate(r):
            score[cid] += 1.0 / (k + pos + 1)
    return [c for c, _ in sorted(score.items(), key=lambda x: -x[1])][:top]


def metrics(cases, chunk_file, ranker, question_of):
    top5 = first = total = 0
    for c in cases:
        order = ranker(question_of(c))
        files = [chunk_file[i] for i in order[:5]]
        hit = next((j for j, f in enumerate(files) if f in c["docs"]), -1)
        total += 1
        top5 += hit >= 0
        first += hit == 0
    return top5, first, total


def ocr_noise(text, rate, rng):
    swap = {"l": "1", "1": "l", "I": "l", "i": "1", "O": "0", "o": "0", "0": "O", "S": "5", "s": "5", "5": "S", "B": "8", "8": "B"}
    return "".join(swap[c] if c in swap and rng.random() < rate else c for c in text)


def typo(question, rng):
    ws = [m for m in re.finditer(r"[A-Za-z]{5,}", question)]
    if not ws:
        return question
    m = rng.choice(ws)
    at = m.start() + 1 + rng.randrange(len(m.group()) - 2)
    ch = list(question)
    ch[at], ch[at + 1] = ch[at + 1], ch[at]
    return "".join(ch)


if __name__ == "__main__":
    contexts = json.load(open(sys.argv[1], encoding="utf-8"))
    chunks = json.load(open(sys.argv[2], encoding="utf-8"))
    chunk_file = {c["id"]: c["file"] for c in chunks}
    cases = [c for c in contexts if c["docs"]]
    rng = random.Random(1)
    print(f"{len(chunks)} chunks, {len(cases)} questions with a known item")

    for noise in (0.0, 0.04, 0.08):
        noisy = [dict(c, text=ocr_noise(c["text"], noise, random.Random(c["id"]))) if noise else c for c in chunks]
        bm25 = Bm25(noisy)
        for name, idx in (("HDC plain", Index(noisy, 0.0)), ("HDC look-alike aware", Index(noisy, 0.15)), ("HDC look-alike aware, binary", Index(noisy, 0.15, binary=True))):
            t5, f1, n = metrics(cases, chunk_file, idx.rank, lambda c: c["question"])
            print(f"document noise {int(noise * 100)}%  {name:30s} top5 {t5}/{n}  first {f1}")
        t5, f1, n = metrics(cases, chunk_file, bm25.rank, lambda c: c["question"])
        print(f"document noise {int(noise * 100)}%  {'word matching (BM25)':30s} top5 {t5}/{n}  first {f1}")

    print()
    clean_bm25 = Bm25(chunks)
    hdc = Index(chunks, 0.15)
    for label, q in (("as asked", lambda c: c["question"]), ("one typo", lambda c: c["typo"])):
        t5, f1, n = metrics(cases, chunk_file, hdc.rank, q)
        b5, bf, _ = metrics(cases, chunk_file, clean_bm25.rank, q)
        print(f"question {label:9s}  HDC top5 {t5}/{n} first {f1}   word matching top5 {b5}/{n} first {bf}")

    # fused with what the app does today (its own final top five and dense ranking, exported from the phone)
    print()
    for label, final_key, dense_key, q in (("as asked", "contexts", "dense", lambda c: c["question"]), ("one typo", "typoFinal", "typoDense", lambda c: c["typo"])):
        base_t5 = base_f1 = fus_t5 = fus_f1 = 0
        for c in cases:
            final = [x["id"] if isinstance(x, dict) else x for x in c[final_key]]
            fused = rrf([final, hdc.rank(q(c))], top=5)
            for lst, add in ((final[:5], "base"), (fused, "fused")):
                files = [chunk_file.get(i) for i in lst]
                hit = next((j for j, f in enumerate(files) if f in c["docs"]), -1)
                if add == "base":
                    base_t5 += hit >= 0; base_f1 += hit == 0
                else:
                    fus_t5 += hit >= 0; fus_f1 += hit == 0
        print(f"question {label:9s}  app top5 {base_t5}/{len(cases)} first {base_f1}   app + HDC (RRF) top5 {fus_t5}/{len(cases)} first {fus_f1}")
