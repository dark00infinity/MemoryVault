"""Synthetic training data for grounded answering and refusing.

Each example is what the app sends the model: the answer prompt (system rules, today's date, a few retrieved
chunks with their source names and save dates, the question) and the reply the app wants: one sentence that
states the value from the text, or NO_ANSWER when the text does not hold what is asked, including when it holds
only something related (the near-miss case the phone model gets wrong).

The documents, questions and answers come from templates with randomised names, amounts, dates and wording.
They are written independently of the test sets and share no text with them (checked by check_overlap.py).
"""
import json
import os
import random
import sys
from datetime import date, timedelta

TODAY = date(2026, 10, 18)

SYSTEM_PROMPT = (
    'Answer the question using ONLY the context below, speaking to the user as "you".\n'
    "Reply in one complete sentence that states the key detail from the context (the date, amount or name), even for yes or no questions. Never reply with just yes or no.\n"
    'Dates in the context are followed by how far they are from today, for example "(tomorrow)" or "(3 days ago)". A due date that is already in the past means overdue.\n'
    "If the context does not mention what is asked, reply with exactly NO_ANSWER and nothing else. A related item is not an answer: if the question asks about one thing and the context only has another (a different person, a different kind of document, a different detail), reply NO_ANSWER.\n"
    'Example: context "Piano class on Mondays with Ms Rao." Question "Who is my guitar teacher?" Reply: NO_ANSWER\n'
    'Example: context "Rent is Rs 20,000, due on the 1st." Question "How much is the rent?" Reply: Your rent is Rs 20,000.\n'
    "Write plain text only: no markdown, no asterisks, no em dashes."
)
CHAT_SYSTEM = "You are MemoryVault, a private memory assistant."

FIRST = ["Aarti", "Vikram", "Neha", "Rohan", "Kavita", "Sanjay", "Meera", "Arjun", "Pooja", "Imran", "Sunita", "Karan", "Divya", "Manish",
         "Farah", "Gaurav", "Lakshmi", "Nikhil", "Rekha", "Suresh", "Tanvi", "Yash", "Anjali", "Deepa", "Harsh", "Isha", "Jatin", "Komal",
         "Mohan", "Naina", "Omar", "Priyanka", "Rahul", "Shruti", "Tarun", "Uma", "Varun", "Zoya", "Alok", "Bhavna"]
LAST = ["Mehta", "Iyer", "Khan", "Patel", "Nair", "Verma", "Joshi", "Reddy", "Gupta", "Bose", "Menon", "Shah", "Das", "Kulkarni", "Chopra",
        "Malhotra", "Pillai", "Sethi", "Rao", "Banerjee"]
CITIES = ["Pune", "Jaipur", "Kochi", "Lucknow", "Indore", "Nagpur", "Surat", "Bhopal", "Chennai", "Kolkata", "Mysuru", "Patna", "Vadodara", "Goa"]
SHOPS = ["Metro Fresh", "City Pharmacy", "Star Electronics", "Daily Basket", "Blue Door Cafe", "Urban Wear", "Green Valley Foods", "Book Nook"]
SUBJECTS = ["maths", "physics", "chemistry", "english", "biology", "history"]


def person(r):
    return f"{r.choice(FIRST)} {r.choice(LAST)}"


def money(r, lo=200, hi=90000):
    n = r.randint(lo, hi)
    n = round(n, -1) if n > 1000 else n
    s = f"{n:,}"
    return r.choice([f"Rs {s}", f"Rs {s}", f"{s} rupees", f"INR {s}"])


def when(r, lo=-40, hi=120):
    d = TODAY + timedelta(days=r.randint(lo, hi))
    return d


def fmt(d, r=None):
    return f"{d.day} {d.strftime('%B %Y')}"


def rel(d):
    n = (d - TODAY).days
    if n == 0:
        return "today"
    if n == 1:
        return "tomorrow"
    if n == -1:
        return "yesterday"
    return f"in {n} days" if n > 0 else f"{-n} days ago"


def ref(r, prefix=None):
    p = prefix or "".join(r.choice("ABCDEFGHJKLMNPRSTUVWXYZ") for _ in range(r.choice([2, 3])))
    return f"{p}-{r.randint(1000, 99999)}"


def phone(r):
    return f"{r.choice(['98', '99', '70', '88', '91'])}{r.randint(10000000, 99999999)}"


def timestr(r):
    h = r.randint(7, 20)
    m = r.choice([0, 15, 30, 45])
    return r.choice([f"{h:02d}:{m:02d}", f"{(h - 1) % 12 + 1}:{m:02d} {'AM' if h < 12 else 'PM'}"])


# --- templates ---------------------------------------------------------------------------------------------
# A template builds a doc: (filename, fields) where fields is a dict key -> (value text, is_date). The text is
# rendered from the fields that are present; dropping a field gives the near-miss version of the same item.
# q[key] lists question phrasings; a[key] lists answer sentences using {v}.

def T(name, make, render, q, a):
    return dict(name=name, make=make, render=render, q=q, a=a)


def build_templates():
    t = []

    def bill(kind, company_pool, unit):
        def make(r):
            c = r.choice(company_pool)
            return f"{kind}_{c.split()[0].lower()}.txt", dict(
                company=(c, False), amount=(money(r, 150, 9000), False), due=(fmt(when(r, -10, 30)), True), acct=(str(r.randint(10000, 99999)) + " " + str(r.randint(1000, 9999)), False))
        def render(f, r):
            parts = [f"{kind.capitalize()} from {f['company'][0]}."]
            if "acct" in f: parts.append(f"Account number {f['acct'][0]}.")
            if "amount" in f: parts.append(f"Amount due {f['amount'][0]}.")
            if "due" in f: parts.append(f"Due date {f['due'][0]}.")
            return " ".join(parts)
        q = dict(amount=[f"how much is my {kind} bill", f"what do I owe for {kind}", f"what is the {kind} amount due", f"how much should I pay for the {kind}"],
                 due=[f"when is my {kind} bill due", f"what is the due date of the {kind} bill", f"by when do I have to pay the {kind}"],
                 acct=[f"what is my {kind} account number", f"which account number is on the {kind} bill"],
                 company=[f"who sends me the {kind} bill", f"which company is my {kind} with"])
        a = dict(amount=["Your {k} amount due is {v}.".replace("{k}", kind)], due=["Your {k} bill is due on {v}.".replace("{k}", kind)],
                 acct=["Your {k} account number is {v}.".replace("{k}", kind)], company=["Your {k} bill is from {v}.".replace("{k}", kind)])
        return T(f"bill_{kind}", make, render, q, a)

    t.append(bill("electricity", ["Bright Power Ltd", "Shakti Energy", "City Electric Board"], "kWh"))
    t.append(bill("water", ["Municipal Water Dept", "Jal Board", "AquaServe"], "kL"))
    t.append(bill("internet", ["FiberNet", "SkyBroadband", "Connectify"], "GB"))
    t.append(bill("gas", ["Indane Gas", "HP Gas Agency", "Bharat Gas"], "cyl"))

    def appointment():
        def make(r):
            who = r.choice(["Dr " + r.choice(LAST), "Dr " + r.choice(LAST)])
            kind = r.choice(["dentist", "dermatologist", "eye doctor", "physiotherapist", "cardiologist"])
            return f"{kind.replace(' ', '_')}_visit.txt", dict(kind=(kind, False), doctor=(who, False), day=(fmt(when(r, -5, 40)), True), time=(timestr(r), False),
                                                              place=(r.choice(["Apollo Clinic", "Care Hospital", "Sunrise Clinic", "City Medical Centre"]), False), room=(str(r.randint(2, 30)), False))
        def render(f, r):
            s = f"{f['kind'][0].capitalize()} appointment"
            if "doctor" in f: s += f" with {f['doctor'][0]}"
            if "day" in f: s += f" on {f['day'][0]}"
            if "time" in f: s += f" at {f['time'][0]}"
            s += "."
            if "place" in f: s += f" Location: {f['place'][0]}."
            if "room" in f: s += f" Room {f['room'][0]}."
            return s
        q = dict(doctor=["which doctor am I seeing for the {kind}", "who is my {kind}"], day=["when is my {kind} appointment", "what day is the {kind} visit"],
                 time=["what time is my {kind} appointment", "at what time do I see the {kind}"], place=["where is my {kind} appointment", "which clinic do I go to for the {kind}"],
                 room=["which room is the {kind} appointment in"])
        a = dict(doctor=["You are seeing {v}."], day=["Your appointment is on {v}."], time=["Your appointment is at {v}."], place=["Your appointment is at {v}."], room=["Your appointment is in room {v}."])
        return T("appointment", make, render, q, a)
    t.append(appointment())

    def subscription():
        def make(r):
            svc = r.choice(["Netflix", "Spotify", "Hotstar", "Prime", "YouTube Premium", "Audible"])
            return f"{svc.lower().replace(' ', '_')}_plan.txt", dict(service=(svc, False), price=(money(r, 99, 1500), False), renew=(fmt(when(r, -3, 60)), True), plan=(r.choice(["Family", "Individual", "Student", "Premium"]), False))
        def render(f, r):
            s = f"{f['service'][0]} subscription."
            if "plan" in f: s += f" Plan: {f['plan'][0]}."
            if "price" in f: s += f" Price {f['price'][0]} per month."
            if "renew" in f: s += f" Renews on {f['renew'][0]}."
            return s
        q = dict(price=["how much is my {service} subscription", "what do I pay for {service} each month"], renew=["when does my {service} renew", "when is the {service} renewal date"],
                 plan=["which {service} plan do I have", "what kind of {service} plan am I on"])
        a = dict(price=["You pay {v} per month."], renew=["Your subscription renews on {v}."], plan=["You have the {v} plan."])
        return T("subscription", make, render, q, a)
    t.append(subscription())

    def travel():
        def make(r):
            a, b = r.sample(CITIES, 2)
            mode = r.choice(["train", "flight", "bus"])
            return f"{mode}_ticket_{a.lower()}.txt", dict(mode=(mode, False), a=(a, False), b=(b, False), day=(fmt(when(r, 1, 90)), True), pnr=("".join(r.choice("ABCDEFGHJKLMNPQRSTUVWXYZ23456789") for _ in range(6)), False),
                                                        seat=(f"{r.randint(1, 60)}{r.choice('ABCDEF')}", False), dep=(timestr(r), False))
        def render(f, r):
            s = f"{f['mode'][0].capitalize()} ticket from {f['a'][0]} to {f['b'][0]}."
            if "day" in f: s += f" Departs {f['day'][0]}"
            if "dep" in f: s += f" at {f['dep'][0]}"
            s += "."
            if "seat" in f: s += f" Seat {f['seat'][0]}."
            if "pnr" in f: s += f" Booking reference {f['pnr'][0]}."
            return s
        q = dict(day=["when does my {mode} to {b} leave", "on what date is my {mode} to {b}"], dep=["what time does my {mode} to {b} depart", "at what time is the {mode} to {b}"],
                 seat=["what is my seat on the {mode} to {b}", "which seat do I have on the {mode} to {b}"], pnr=["what is the booking reference for the {mode} to {b}", "what is my {mode} booking reference for {b}"],
                 b=["where am I travelling by {mode}"], a=["where does my {mode} start"])
        a = dict(day=["Your {mode} departs on {v}."], dep=["It departs at {v}."], seat=["Your seat is {v}."], pnr=["Your booking reference is {v}."], b=["You are travelling to {v}."], a=["It starts from {v}."])
        return T("travel", make, render, q, a)
    t.append(travel())

    def lesson():
        def make(r):
            subj = r.choice(["piano", "guitar", "violin", "tabla", "swimming", "chess", "karate", "painting"])
            return f"{subj}_class.txt", dict(subject=(subj, False), teacher=(r.choice(["Mr", "Ms", "Mrs"]) + " " + r.choice(LAST), False), days=(r.choice(["Mondays", "Tuesdays", "Wednesdays", "Thursdays", "Saturdays"]), False),
                                           fee=(money(r, 500, 6000), False), kid=(r.choice(FIRST), False))
        def render(f, r):
            s = f"{f['subject'][0].capitalize()} class"
            if "kid" in f: s += f" for {f['kid'][0]}"
            if "days" in f: s += f" on {f['days'][0]}"
            if "teacher" in f: s += f" with {f['teacher'][0]}"
            s += "."
            if "fee" in f: s += f" Monthly fee {f['fee'][0]}."
            return s
        q = dict(teacher=["who is my {subject} teacher", "who teaches {subject}"], days=["which days is {subject} class", "when is the {subject} class"], fee=["how much is the {subject} class fee", "what is the monthly fee for {subject}"],
                 kid=["who goes to {subject} class"])
        a = dict(teacher=["Your {subject} teacher is {v}."], days=["The {subject} class is on {v}."], fee=["The {subject} fee is {v} per month."], kid=["{v} goes to {subject} class."])
        return T("lesson", make, render, q, a)
    t.append(lesson())

    def warranty():
        def make(r):
            item = r.choice(["refrigerator", "washing machine", "laptop", "air conditioner", "television", "microwave", "phone", "mixer grinder"])
            brand = r.choice(["Samsung", "LG", "Sony", "Whirlpool", "Dell", "Voltas", "Bosch"])
            return f"{item.replace(' ', '_')}_warranty.txt", dict(item=(item, False), brand=(brand, False), until=(fmt(when(r, -60, 700)), True), serial=(ref(r, "SN"), False), shop=(r.choice(SHOPS), False), price=(money(r, 3000, 90000), False))
        def render(f, r):
            s = f"{f['brand'][0]} {f['item'][0]} warranty"
            if "until" in f: s += f" valid until {f['until'][0]}"
            s += "."
            if "serial" in f: s += f" Serial number {f['serial'][0]}."
            if "shop" in f: s += f" Bought from {f['shop'][0]}."
            if "price" in f: s += f" Price paid {f['price'][0]}."
            return s
        q = dict(until=["when does the {item} warranty end", "until when is my {item} covered"], serial=["what is the serial number of my {item}", "what is my {item} serial number"],
                 shop=["where did I buy my {item}", "which shop sold me the {item}"], price=["how much did I pay for my {item}", "what was the price of the {item}"], brand=["which brand is my {item}"])
        a = dict(until=["The warranty is valid until {v}."], serial=["The serial number is {v}."], shop=["You bought it from {v}."], price=["You paid {v}."], brand=["Your {item} is a {v}."])
        return T("warranty", make, render, q, a)
    t.append(warranty())

    def loan():
        def make(r):
            kind = r.choice(["home loan", "car loan", "education loan", "personal loan"])
            bank = r.choice(["HDFC", "SBI", "ICICI", "Axis", "Kotak", "PNB"])
            return f"{kind.replace(' ', '_')}.txt", dict(kind=(kind, False), bank=(bank, False), emi=(money(r, 2500, 80000), False), day=(f"{r.randint(1, 28)}th", False), left=(f"{r.randint(6, 240)} months", False), acct=(str(r.randint(10**9, 10**10 - 1)), False))
        def render(f, r):
            s = f"{f['bank'][0]} {f['kind'][0]}."
            if "emi" in f: s += f" EMI {f['emi'][0]}"
            if "day" in f: s += f" debited on the {f['day'][0]} of every month"
            s += "."
            if "left" in f: s += f" {f['left'][0]} remaining."
            if "acct" in f: s += f" Loan account {f['acct'][0]}."
            return s
        q = dict(emi=["how much is my {kind} EMI", "what is the monthly instalment of my {kind}"], day=["on which day is my {kind} EMI debited", "when is the {kind} payment taken"], left=["how long is left on my {kind}", "how many months remain on the {kind}"],
                 acct=["what is my {kind} account number"], bank=["which bank gave me the {kind}"])
        a = dict(emi=["Your {kind} EMI is {v}."], day=["It is debited on the {v} of every month."], left=["You have {v} remaining."], acct=["Your loan account number is {v}."], bank=["Your {kind} is with {v}."])
        return T("loan", make, render, q, a)
    t.append(loan())

    def contact():
        def make(r):
            role = r.choice(["plumber", "electrician", "tutor", "driver", "carpenter", "dog walker", "tailor", "milkman"])
            return f"{role.replace(' ', '_')}_contact.txt", dict(role=(role, False), name=(person(r), False), phone=(phone(r), False), rate=(money(r, 100, 2500), False), area=(r.choice(CITIES), False))
        def render(f, r):
            s = f"My {f['role'][0]}"
            if "name" in f: s += f" is {f['name'][0]}"
            s += "."
            if "phone" in f: s += f" Phone {f['phone'][0]}."
            if "rate" in f: s += f" Charges {f['rate'][0]} per visit."
            if "area" in f: s += f" Works in {f['area'][0]}."
            return s
        q = dict(name=["who is my {role}", "what is my {role}'s name"], phone=["what is my {role}'s phone number", "how do I call my {role}"], rate=["how much does my {role} charge", "what is my {role}'s rate"], area=["where does my {role} work"])
        a = dict(name=["Your {role} is {v}."], phone=["Your {role}'s phone number is {v}."], rate=["Your {role} charges {v} per visit."], area=["Your {role} works in {v}."])
        return T("contact", make, render, q, a)
    t.append(contact())

    def note_fact():
        def make(r):
            kind = r.choice(["wifi", "locker", "alarm", "gate"])
            if kind == "wifi":
                return "wifi_note.txt", dict(kind=("wifi", False), name=(r.choice(["HomeNet", "Sunshine-5G", "Villa_WiFi", "BlueRouter"]), False), pw=("-".join(r.choice(["maple", "river", "stone", "cloud", "tiger", "amber"]) for _ in range(2)) + f"-{r.randint(10, 99)}", False))
            if kind == "locker":
                return "locker_note.txt", dict(kind=("locker", False), bank=(r.choice(["SBI", "HDFC", "Canara"]), False), num=(str(r.randint(100, 999)), False), branch=(r.choice(CITIES), False))
            if kind == "alarm":
                return "alarm_note.txt", dict(kind=("alarm", False), code=(str(r.randint(1000, 9999)), False), room=(r.choice(["hallway", "garage", "office"]), False))
            return "gate_note.txt", dict(kind=("gate", False), code=(str(r.randint(1000, 9999)), False), flat=(f"{r.choice('ABC')}-{r.randint(101, 1204)}", False))
        def render(f, r):
            k = f["kind"][0]
            if k == "wifi":
                return "Wifi network " + (f"{f['name'][0]}" if "name" in f else "at home") + ("." if "pw" not in f else f". Password {f['pw'][0]}.")
            if k == "locker":
                return "Bank locker " + (f"number {f['num'][0]}" if "num" in f else "") + (f" at {f['bank'][0]}" if "bank" in f else "") + (f", {f['branch'][0]} branch" if "branch" in f else "") + "."
            if k == "alarm":
                return f"Alarm panel in the {f['room'][0]}." + (f" Code {f['code'][0]}." if "code" in f else "")
            return f"Society gate for flat {f['flat'][0]}." + (f" Entry code {f['code'][0]}." if "code" in f else "")
        q = dict(name=["what is my wifi name", "which wifi network is at home"], pw=["what is the wifi password", "what is my wifi login"], num=["what is my locker number"], bank=["which bank has my locker"], branch=["which branch is my locker in"],
                 code=["what is the code", "what is the entry code"], room=["where is the alarm panel"], flat=["which flat is the gate note for"])
        a = dict(name=["Your wifi network is {v}."], pw=["The wifi password is {v}."], num=["Your locker number is {v}."], bank=["Your locker is at {v}."], branch=["It is at the {v} branch."], code=["The code is {v}."], room=["The alarm panel is in the {v}."], flat=["It is for flat {v}."])
        return T("note", make, render, q, a)
    t.append(note_fact())
    return t


TEMPLATES = build_templates()
# fields every rendering needs; the near-miss version of an item drops one of the others
REQUIRED = {"company", "kind", "service", "item", "brand", "role", "mode", "a", "b", "subject", "kid"}


def annotate(text, fields_dates):
    """Adds the relative-date note after each date, as the app does."""
    for s, d in fields_dates:
        if s in text:
            text = text.replace(s, f"{s} ({rel(d)})", 1)
    return text


def make_doc(r, tpl, drop=None):
    name, fields = tpl["make"](r)
    # the date field values are text; keep the date objects to annotate
    dates = []
    for k, (v, is_date) in list(fields.items()):
        if is_date:
            d = _parse(v)
            dates.append((v, d))
    present = {k: v for k, v in fields.items() if k != drop}
    text = tpl["render"](present, r)
    text = annotate(text, [(s, d) for s, d in dates if s in text])
    saved = TODAY - timedelta(days=r.randint(0, 200))
    return dict(tpl=tpl, name=name, fields=fields, present=present, text=text, saved=saved)


def _parse(s):
    from datetime import datetime
    return datetime.strptime(s, "%d %B %Y").date()


def chunk_block(i, doc):
    return f"[{i}] (Source: {doc['name']}, saved {doc['saved'].day} {doc['saved'].strftime('%b %Y')})\n{doc['text']}\n\n"


def prompt(question, docs):
    ctx = "<context>\n" + "".join(chunk_block(i + 1, d) for i, d in enumerate(docs)) + "</context>\n\n"
    return (SYSTEM_PROMPT + f"\nToday is {TODAY.strftime('%A')}, {TODAY.day} {TODAY.strftime('%B %Y')}. Each source shows the date it was saved.\n\n" + ctx + "Question: " + question)


def ask(doc, key, r):
    tpl = doc["tpl"]
    f = {k: v[0] for k, v in doc["fields"].items()}
    qs = tpl["q"].get(key)
    if not qs:
        return None
    q = r.choice(qs).format(**f)
    return q[0].upper() + q[1:] + r.choice(["", "", "?", "?"])


def answer(doc, key, r):
    f = {k: v[0] for k, v in doc["fields"].items()}
    return r.choice(doc["tpl"]["a"][key]).format(v=f[key], **f)


def example(r, kind):
    tpls = TEMPLATES
    gold = make_doc(r, r.choice(tpls))
    # other items are of other kinds, so the question has one clear answer (or none) in the text
    others = [make_doc(r, r.choice([t for t in tpls if t is not gold["tpl"]])) for _ in range(r.randint(2, 4))]
    keys = [k for k in gold["tpl"]["q"] if k in gold["fields"]]
    if kind == "answer":
        key = r.choice(keys)
        q, a = ask(gold, key, r), answer(gold, key, r)
        docs = [gold] + others
        value = gold["fields"][key][0]
    elif kind == "date_reason":
        bills = [t for t in tpls if t["name"].startswith("bill_")]
        gold = make_doc(r, r.choice(bills))
        d = _parse(gold["fields"]["due"][0])
        n = (d - TODAY).days
        kindname = gold["tpl"]["name"].split("_", 1)[1]
        if r.random() < 0.5:
            q = r.choice([f"Is my {kindname} bill overdue", f"Have I missed the {kindname} bill due date"])
            a = (f"Yes, your {kindname} bill was due on {gold['fields']['due'][0]} ({rel(d)})." if n < 0
                 else f"No, your {kindname} bill is due on {gold['fields']['due'][0]} ({rel(d)}).")
        else:
            q = r.choice([f"How many days until my {kindname} bill is due", f"How long do I have to pay the {kindname} bill"])
            a = (f"Your {kindname} bill was due {rel(d)}, on {gold['fields']['due'][0]}." if n < 0
                 else f"Your {kindname} bill is due {rel(d)}, on {gold['fields']['due'][0]}.")
        q += r.choice(["", "?"])
        docs = [gold] + others
    elif kind == "nearmiss_field":
        # the item is there but the asked-for detail was removed from it
        key = r.choice([k for k in keys if k not in REQUIRED])
        gold = make_doc(r, gold["tpl"], drop=key)
        q, a = ask(gold, key, r), "NO_ANSWER"
        docs = [gold] + others
    elif kind == "nearmiss_entity":
        # the question names another thing of the same kind than the one saved ("guitar teacher" for a piano class)
        tpl = gold["tpl"]
        key = r.choice(keys)
        other = make_doc(r, tpl)
        # make the asked-about entity differ from the saved one when the template has an entity word
        for ent in ("subject", "kind", "item", "role", "service", "mode"):
            if ent in gold["fields"] and gold["fields"][ent][0] != other["fields"][ent][0]:
                q, a = ask(other, key, r), "NO_ANSWER"
                docs = [gold] + others
                break
        else:
            return example(r, "nearmiss_field")
    else:  # far miss: nothing relevant at all
        asked = make_doc(r, r.choice(tpls))
        key = r.choice([k for k in asked["tpl"]["q"] if k in asked["fields"]])
        q, a = ask(asked, key, r), "NO_ANSWER"
        docs = [make_doc(r, r.choice([t for t in tpls if t is not asked["tpl"]])) for _ in range(r.randint(3, 5))]
    r.shuffle(docs)
    ex = dict(kind=kind, question=q, prompt=prompt(q, docs), reply=a, gold_names=[d["name"] for d in docs])
    if kind == "answer":
        ex["value"] = value
        ex["docs"] = [d["text"] for d in docs]
        ex["names"] = [d["name"] for d in docs]
        ex["saved"] = [[d["saved"].day, d["saved"].strftime("%b %Y")] for d in docs]
    return ex


def main():
    n = int(sys.argv[1]); seed = int(sys.argv[2]); out = sys.argv[3]
    r = random.Random(seed)
    mix = json.loads(os.environ["GEN_MIX"]) if "GEN_MIX" in os.environ else [("answer", 0.36), ("nearmiss_field", 0.20), ("nearmiss_entity", 0.16), ("farmiss", 0.18), ("date_reason", 0.10)]
    kinds = [k for k, w in mix for _ in range(int(w * 100))]
    with open(out, "w", encoding="utf-8") as f:
        for _ in range(n):
            while True:
                try:
                    ex = example(r, r.choice(kinds))
                    break
                except KeyError:  # a template that cannot be written without the dropped detail: try another
                    continue
            f.write(json.dumps(ex, ensure_ascii=False) + "\n")


if __name__ == "__main__":
    main()
