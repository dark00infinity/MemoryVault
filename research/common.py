import json
import re

CHAT_SYSTEM = "You are MemoryVault, a private memory assistant."
GROUPING = re.compile(r"(?<=\d),(?=\d)")


def norm(t):
    return GROUPING.sub("", t.lower().replace(" ", " "))


def words(t):
    return [(w.lstrip("0") or "0") if w.isdigit() else w for w in re.split(r"[^\w]+", t) if w]


def contains(answer, expected):
    a, e = norm(answer), norm(expected)
    if e in a:
        return True
    ew = words(e)
    return bool(ew) and set(ew) <= set(words(a))


def refused(reply):
    t = reply.strip()
    return t.startswith("NO_ANSWER") or "couldn't find" in t.lower()


def judge(case, reply):
    """Same rules as the on-phone harness: refusals for not-found questions, the right words for the rest."""
    said = refused(reply)
    text = reply.lower()
    if case["notFound"]:
        return said
    if case["emptyDay"]:
        return None
    if said:
        return False
    if case["any"] and not any(contains(text, e) for e in case["any"]):
        return False
    if not all(contains(text, e) for e in case["all"]):
        return False
    if any(n.lower() in text for n in case.get("none", [])):
        return False
    return len(text) <= 600


def messages(prompt, reply=None):
    m = [{"role": "system", "content": CHAT_SYSTEM}, {"role": "user", "content": prompt}]
    if reply is not None:
        m.append({"role": "assistant", "content": reply})
    return m
