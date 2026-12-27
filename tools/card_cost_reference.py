#!/usr/bin/env python3
"""Works out where a credit card's payments went, independently of the app.

The Java (service/cards) and the JavaScript (frontend/src/cardCost.js) are both held to the answers
this writes, so neither marks its own homework. Standard library only.

It is written from the definitions and does things the slow, obvious way on purpose:
  * the balance is walked back one day at a time, where the app looks only at days with something on them;
  * sums are exact fractions rounded once, where the app uses whole-number arithmetic;
  * the smallest payment that is enough is found by trying every pound, where the app halves the gap;
  * a payoff is checked against the textbook annuity formula, which neither port knows.

    python3 tools/card_cost_reference.py --write   # make the examples again
    python3 tools/card_cost_reference.py           # check the committed ones still come out the same
"""
import calendar
import json
import math
import random
import sys
from datetime import date, timedelta
from fractions import Fraction
from pathlib import Path

HERE = Path(__file__).resolve().parent.parent / "docs" / "card-cost"
FILES = {"worked-example.json": "worked", "random-cases.json": "random"}


# --- the definitions -------------------------------------------------------------------------

def months_before(day, count):
    """The same day of an earlier month, or its last day when that month is shorter."""
    index = day.year * 12 + day.month - 1 - count
    year, month = divmod(index, 12)
    return date(year, month + 1, min(day.day, calendar.monthrange(year, month + 1)[1]))


def penny(value):
    """Nearest penny, halves up."""
    return math.floor(Fraction(value) + Fraction(1, 2))


def words(text):
    return "".join(c if c.isalnum() or c == "-" else " " for c in (text or "").lower()).split()


def has_phrase(text, phrase):
    padded = " " + " ".join(words(text)) + " "
    return f" {phrase} " in padded


FEE_NAMES = [f"{first}{middle} {last}"
             for first in ("late", "annual", "monthly", "account", "cash", "cash advance", "over limit", "overlimit",
                           "foreign", "non-sterling", "transaction", "returned", "balance transfer")
             for middle in ("", " payment", " usage", " transaction")
             for last in ("fee", "charge")]


def kind_of(line):
    category = (line["category"] or "").strip().upper()
    name = line["name"]
    if category in ("INTEREST", "INTEREST CHARGED", "BANK_FEES_INTEREST_CHARGE"):
        return "INTEREST"
    if category.startswith("BANK_FEES") or category in ("BANK FEES", "LATE PAYMENT", "FOREIGN TRANSACTION",
                                                        "CASH ADVANCE", "OVERDRAFT"):
        return "FEE"
    if not category:
        if has_phrase(name, "interest"):
            return "INTEREST"
        if any(has_phrase(name, fee) for fee in FEE_NAMES):
            return "FEE"
    labelled = category in ("CREDIT CARD", "PAYMENT") or category.startswith("LOAN_PAYMENTS")
    said = words(name)
    if line["pence"] < 0:
        thanked = "payment" in said and ("received" in said[said.index("payment"):] or has_phrase(name, "thank you"))
        if line["ownTransfer"] or labelled or category.startswith("TRANSFER_IN") or thanked \
                or has_phrase(name, "direct debit"):
            return "PAYMENT"
        return "CREDIT"
    for i, word in enumerate(said):
        if word in ("returned", "reversed", "unpaid"):
            rest = " ".join(said[i + 1:])
            if has_phrase(rest, "payment") or has_phrase(rest, "direct debit"):
                return "PAYMENT"
    return "PAYMENT" if labelled else "SPENDING"


def ledger(lines, balance, first, last):
    """The balance at the close of every day, walked back from today."""
    moved = {}
    later = 0
    for line in lines:
        on = date.fromisoformat(line["on"])
        if on > last:
            later += line["pence"]
        else:
            moved[on] = moved.get(on, 0) + line["pence"]
    closes, owed, day = {}, balance - later, last
    while day >= first:
        closes[day] = owed
        owed -= moved.get(day, 0)
        day -= timedelta(days=1)
    return closes


def pay_down(balance, rates, pay, limit=1200):
    """@param rates one rate, or one a month. @return (months, interest), or (None, None) if it never clears."""
    owed, cost = balance, 0
    for month in range(1, limit + 1):
        rate = rates[min(month - 1, len(rates) - 1)] if isinstance(rates, list) else rates
        interest = penny(Fraction(owed * rate, 1_000_000))
        payment = min(owed + interest, pay(owed, interest))
        cost += interest
        owed += interest - payment
        if owed == 0:
            return month, cost
        if cost > 10 ** 13:
            break
    return None, None


def eighteen_months_on(balance, rate, payment):
    owed, cost, paid = balance, 0, 0
    for _ in range(18):
        interest = penny(Fraction(owed * rate, 1_000_000))
        now = min(owed + interest, payment)
        owed, cost, paid = owed + interest - now, cost + interest, paid + now
    return paid - cost >= cost  # principal repaid is at least what it cost


def first_pound(limit_pence, enough):
    pounds = 0
    while not enough(pounds * 100):
        pounds += 1
        assert pounds * 100 <= limit_pence + 100, "no payment is enough"
    return pounds * 100


def report(case):
    today = date.fromisoformat(case["today"])
    lines, balance, terms = case["lines"], case["balance"], case["terms"]
    start = months_before(today, 18)
    dated = [(date.fromisoformat(line["on"]), kind_of(line), line["pence"]) for line in lines]
    inside = [(on, kind, pence) for on, kind, pence in dated if start < on <= today]
    total = lambda *kinds: sum(pence for _, kind, pence in inside if kind in kinds)
    paid, credits, interest, fees = -total("PAYMENT"), -total("CREDIT"), total("INTEREST"), total("FEE")

    edges = [months_before(today, back) for back in range(18, -1, -1)]
    months = [{"from": a.isoformat(), "until": b.isoformat(),
               "paid": -sum(p for on, kind, p in inside if a < on <= b and kind == "PAYMENT"),
               "cost": sum(p for on, kind, p in inside if a < on <= b and kind in ("INTEREST", "FEE"))}
              for a, b in zip(edges, edges[1:])]
    earliest = min((on for on, _, _ in dated), default=today)
    seen = sum(1 for a in edges[:-1] if a >= earliest)

    lowest = None
    if balance is not None:
        lowest = min(ledger(lines, balance, start, today).values())

    cost = interest + fees
    if cost <= 0:
        verdict = "NO_COST"
    elif seen < 18:
        verdict = "TOO_SOON"
    else:
        # Principal is what is left of the payments after the cost. Each way of reading the credits
        # gets its own answer, straight from the rule.
        answers = {p - cost < cost for p in (paid, paid + credits)}
        if paid - cost >= cost:
            verdict = "NOT_PERSISTENT"
        elif lowest is not None and lowest < 20_000:
            verdict = "SMALL_BALANCE"
        elif lowest is None or len(answers) == 2:
            verdict = "CANNOT_TELL"
        else:
            verdict = "PERSISTENT"

    rate = None
    if terms["ratePpm"] is not None:
        rate = {"low": terms["ratePpm"], "high": terms["ratePpm"], "charges": 0, "yours": True}
    elif balance is not None:
        by_day = {}
        for on, kind, pence in dated:
            if kind == "INTEREST" and on <= today:
                by_day[on] = by_day.get(on, 0) + pence
        days = sorted(by_day)
        found = []
        closes = ledger(lines, balance, min([earliest, today]), today)
        for a, b in zip(days, days[1:]):
            length = (b - a).days
            if not 20 <= length <= 45 or by_day[b] <= 0:
                continue
            average = Fraction(sum(max(0, closes[a + timedelta(days=i)]) for i in range(length)), length)
            if average == 0:
                continue
            monthly = Fraction(by_day[b]) / average / length * Fraction(365, 12)
            ppm = penny(monthly * 1_000_000)
            if 0 < ppm <= 100_000:
                found.append(ppm)
        found = found[-6:]
        if len(found) >= 3:
            rate = {"low": min(found), "high": max(found), "charges": len(found), "yours": False}

    plans = []
    if rate and balance is not None and balance > 0:
        def add(kind, payment, pay):
            low, high = (pay_down(balance, rate[end], pay) for end in ("low", "high"))
            plans.append({"kind": kind, "payment": payment,
                          "low": {"months": low[0], "interest": low[1]},
                          "high": {"months": high[0], "interest": high[1]}})

        fixed = lambda amount: (lambda owed, interest: amount)
        minimum = lambda owed, interest: max(terms["floor"], interest + penny(Fraction(owed * terms["basisPoints"], 10_000)))
        top = penny(Fraction(balance * rate["high"], 1_000_000))
        first = min(balance + top, minimum(balance, top))
        add("MINIMUM", first, minimum)
        same = math.ceil(Fraction(first, 100)) * 100
        add("SAME_EVERY_MONTH", same, fixed(same))
        middle = sorted(month["paid"] for month in months[-6:])
        usual = max(0, math.floor(Fraction(middle[2] + middle[3], 2)))
        if usual > 0:
            add("USUAL", usual, fixed(usual))
        leaves = first_pound(balance + top, lambda p: eighteen_months_on(balance, rate["high"], p))
        if leaves > 0:  # with no interest there is nothing to leave
            add("LEAVES_PERSISTENT_DEBT", leaves, fixed(leaves))

        def in_three_years(p):
            taken = pay_down(balance, rate["high"], fixed(p), 36)[0]
            return taken is not None
        clears = first_pound(balance + top, in_three_years)
        add("THREE_YEARS", clears, fixed(clears))
        if terms["payment"] is not None:
            add("YOURS", terms["payment"], fixed(terms["payment"]))
        for plan in plans[1:]:
            check_against_annuity(balance, rate["high"], plan["payment"], plan["high"]["months"])

    return {"verdict": verdict, "from": start.isoformat(), "monthsSeen": seen, "paid": paid, "credits": credits,
            "interest": interest, "fees": fees, "lowestBalance": lowest, "months": months, "rate": rate, "plans": plans}


def check_against_annuity(balance, ppm, payment, months):
    """n = -ln(1 - rB/P) / ln(1 + r). Rounding to the penny each month can move it by one."""
    r = ppm / 1_000_000
    if r == 0:
        expected = balance / payment
    elif payment <= balance * r * 1.0005:
        return  # at the very edge of never clearing, a penny's rounding decides it
    else:
        expected = -math.log(1 - r * balance / payment) / math.log(1 + r)
    if expected > 300:
        return
    assert months is not None and abs(math.ceil(expected - 1e-9) - months) <= 1, (balance, ppm, payment, months, expected)


# --- the examples ----------------------------------------------------------------------------

DEFAULT = {"ratePpm": None, "basisPoints": 100, "floor": 2500, "payment": None}


def line(on, pence, name, category=None, own=False):
    return {"on": on.isoformat(), "pence": pence, "name": name, "category": category, "ownTransfer": own}


def steady(today, months, interest=4_800, paid=7_500, spent=2_700):
    """A card paid a little over its interest each month, with a little spent on it each month."""
    lines = []
    for back in range(months, -1, -1):
        base = months_before(today.replace(day=1), back)
        for day, pence, name, category, own in (
                (4, spent, "Shell Petrol", "Transport", False),
                (12, interest, "INTEREST CHARGED", None, False),
                (19, -paid, "PAYMENT RECEIVED THANK YOU", None, True)):
            if base.replace(day=day) <= today:
                lines.append(line(base.replace(day=day), pence, name, category, own))
    return lines


def worked():
    today = date(2026, 12, 27)
    cases = []

    def case(name, lines, balance=234_000, on=today, **terms):
        cases.append({"name": name, "today": on.isoformat(), "balance": balance,
                      "terms": {**DEFAULT, **terms}, "lines": lines})

    base = steady(today, 24)
    case("more to interest than to the debt", base)
    case("the same card with the rate and a payment typed in", base, ratePpm=18_703, payment=12_000)
    case("a payment smaller than the interest never clears it", base, payment=3_000)
    case("paid well over the interest", steady(today, 24, paid=15_000), balance=300_000)
    case("exactly twice the cost is not persistent: the rule says lower", steady(today, 24, paid=9_600))
    case("a penny a month under twice the cost is", steady(today, 24, paid=9_599))
    refund = line(date(2026, 8, 3), -50_000, "John Lewis", "Shopping")
    case("a refund big enough to change the answer, so there is not one", base + [refund])
    case("a refund too small to matter", base + [{**refund, "pence": -2_000}])
    case("under £200 once in the window",
         base + [line(date(2026, 1, 5), 215_000, "New boiler", "Home")])
    case("under £200, but only before the window opened",
         base + [line(date(2025, 6, 20), 215_000, "New boiler", "Home")])
    case("no balance from the bank", base, balance=None)
    case("eleven months of record", steady(today, 11))
    case("paid in full, never charged", steady(today, 24, interest=0, paid=2_700), balance=2_700)
    case("nothing on the card at all", [], balance=0)
    case("in credit", base, balance=-1_500)
    fees = [line(date(2026, 3, 14), 1_200, "LATE PAYMENT FEE"),
            line(date(2026, 5, 2), 299, "NON-STERLING TRANSACTION FEE"),
            line(date(2026, 5, 3), 500, "Card provider", "BANK_FEES_CASH_ADVANCE_FEES"),
            line(date(2026, 6, 1), 480, "TfL Travel Charge", "Transport"),
            line(date(2026, 6, 2), 480, "TfL Travel Charge"),
            line(date(2026, 6, 3), 1_599, "Special Interest Books", "Shopping"),
            line(date(2026, 6, 4), 2_500, "Pinterest Ads"),
            line(date(2026, 6, 5), -700, "INTEREST REFUND"),
            line(date(2026, 7, 19), 7_500, "RETURNED DIRECT DEBIT"),
            line(date(2026, 7, 23), -7_500, "DIRECT DEBIT", "Credit Card"),
            line(date(2026, 9, 9), -1_000, "FASTER PAYMENT", "TRANSFER_IN_ACCOUNT_TRANSFER")]
    case("every kind of line, and shops with misleading names", base + fees)
    case("a rate that went up", [
        {**one, "pence": 5_400} if one["name"] == "INTEREST CHARGED" and one["on"] > "2026-09-01" else one for one in base])
    case("only two usable interest charges", [one for one in base
         if one["name"] != "INTEREST CHARGED" or one["on"][5:7] in ("02", "03")])
    case("the 31st, over a short February", steady(date(2027, 8, 31), 24), on=date(2027, 8, 31))
    case("leap day", steady(date(2028, 2, 29), 24), on=date(2028, 2, 29))
    case("a 1% minimum with a £5 floor", base, floor=500)
    case("a 2.5% minimum", base, basisPoints=250)
    case("a very dear card", steady(today, 24, interest=11_500, paid=14_000, spent=2_500))
    case("an interest-free card", base, ratePpm=0)
    return cases


def random_cases(count=60, seed=20261227):
    rng = random.Random(seed)
    cases = []
    for number in range(count):
        today = date(2026, 1, 1) + timedelta(days=rng.randrange(900))
        lines = []
        rate = rng.uniform(0.008, 0.045)
        owed = rng.randrange(10_000, 600_000)
        history = rng.choice([8, 17, 18, 19, 24, 24, 24, 24])
        day = months_before(today, history)
        statement = rng.randrange(1, 29)
        style = rng.choice(["minimum", "steady", "generous"])
        while day <= today:
            if rng.random() < 0.12:
                pence = rng.randrange(150, 6_000)
                lines.append(line(day, pence, rng.choice(["Tesco", "Uber", "Amazon.co.uk", "TfL Travel Charge"]),
                                  rng.choice(["Shopping", "Transport", None])))
                owed += pence
            if rng.random() < 0.006:
                pence = rng.randrange(500, 40_000)
                lines.append(line(day, -pence, rng.choice(["Amazon.co.uk", "ASOS refund", "CREDIT"]), None))
                owed -= pence
            if day.day == statement and owed > 0:
                pence = penny(Fraction(owed * rate * rng.choice([1, 1, 1, 0.9])).limit_denominator(1000))
                lines.append(line(day, pence, "Purchase interest", rng.choice([None, "Interest Charged"])))
                owed += pence
            if day.day == statement % 28 + 1 and owed > 0:
                share = {"minimum": rate + 0.01, "steady": rate * 1.9, "generous": rate + 0.1}[style]
                pence = min(owed, max(2_500, round(owed * share)))
                lines.append(line(day, -pence, "PAYMENT RECEIVED THANK YOU", None, rng.random() < 0.5))
                owed -= pence
            if rng.random() < 0.002:
                lines.append(line(day, 1_200, "Late payment fee", None))
                owed += 1_200
            day += timedelta(days=1)
        terms = dict(DEFAULT)
        if rng.random() < 0.3:
            terms["ratePpm"] = rng.randrange(0, 45_000)
        if rng.random() < 0.3:
            terms["payment"] = rng.randrange(500, 30_000)
        terms["basisPoints"], terms["floor"] = rng.choice([(100, 2500), (100, 500), (250, 2500), (225, 2000)])
        cases.append({"name": f"random {number + 1}", "today": today.isoformat(),
                      "balance": None if rng.random() < 0.04 else owed, "terms": terms, "lines": lines})
    return cases


FIELDS = ("on", "pence", "name", "category", "ownTransfer")


def build(which):
    cases = worked() if which == "worked" else random_cases()
    # Lines are kept as bare lists, in the order of FIELDS: spelled out, they made the files five times the size.
    return [{**case, "lines": [[one[field] for field in FIELDS] for one in case["lines"]], "expected": report(case)}
            for case in cases]


def unpack(case):
    return {**case, "lines": [dict(zip(FIELDS, one)) for one in case["lines"]]}


def main():
    write = "--write" in sys.argv
    failed = 0
    for name, which in FILES.items():
        path = HERE / name
        if write:
            built = build(which)
            text = "[\n" + ",\n".join(json.dumps(case, separators=(",", ":"), ensure_ascii=False) for case in built) + "\n]\n"
            path.write_text(text, encoding="utf-8")
        cases = json.loads(path.read_text(encoding="utf-8"))
        wrong = [case["name"] for case in cases if report(unpack(case)) != case["expected"]]
        failed += len(wrong)
        verdicts = {}
        for case in cases:
            verdicts[case["expected"]["verdict"]] = verdicts.get(case["expected"]["verdict"], 0) + 1
        print(f"{name}: {len(cases)} cases, {len(wrong)} disagree {wrong[:5]} {verdicts}")
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main()
