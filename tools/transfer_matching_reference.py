"""An independent reference for CashMatrix's transfer matching.

Written before the Java, and deliberately in a different style: this builds a
full cost matrix and hands it to scipy's Hungarian solver
(scipy.optimize.linear_sum_assignment), while the Java walks each amount group
with its own assignment search. If the two agree on thousands of random cases,
the Java's search is doing what an off-the-shelf optimal solver does.

Run:
    python3 tools/transfer_matching_reference.py docs/transfers/worked-example.json
    python3 tools/transfer_matching_reference.py --fuzz 2000

Amount convention is Plaid's, as documented at
https://plaid.com/docs/api/products/transactions/: money leaving an account is
positive, money arriving is negative.
"""

from __future__ import annotations

import argparse
import json
import random
import sys
from dataclasses import dataclass
from datetime import date, timedelta
from decimal import Decimal

import numpy as np
from scipy.optimize import linear_sum_assignment

WINDOW_DAYS = 4
GAP_POINTS = {0: 40, 1: 30, 2: 20, 3: 10, 4: 5}
HINT_ONE_LEG = 30
HINT_BOTH_LEGS = 40
CARD_PAYMENT_SHAPE = 10
AMBIGUITY_PENALTY = 30
HIGH = 60
MEDIUM = 35

OUT_HINTS = ("TRANSFER_OUT", "LOAN_PAYMENTS_CREDIT_CARD_PAYMENT")
IN_HINTS = ("TRANSFER_IN", "LOAN_PAYMENTS_CREDIT_CARD_PAYMENT")


@dataclass(frozen=True)
class Leg:
    id: int
    account_id: int
    account_type: str
    currency: str
    amount: Decimal
    day: date
    category: str | None

    @property
    def outgoing(self) -> bool:
        return self.amount > 0


def _hint(category: str | None, hints: tuple[str, ...]) -> bool:
    if not category:
        return False
    upper = category.strip().upper()
    return any(upper.startswith(h) for h in hints)


def eligible(out: Leg, inn: Leg) -> bool:
    """The hard rules. Every one of these must hold for a pair to exist at all."""
    if out.account_id == inn.account_id:
        return False
    if out.currency != inn.currency:
        return False
    if out.amount != -inn.amount:
        return False
    return abs((inn.day - out.day).days) <= WINDOW_DAYS


def score(out: Leg, inn: Leg, ambiguous: bool) -> int:
    gap = abs((inn.day - out.day).days)
    points = GAP_POINTS[gap]
    hints = int(_hint(out.category, OUT_HINTS)) + int(_hint(inn.category, IN_HINTS))
    if hints == 2:
        points += HINT_BOTH_LEGS
    elif hints == 1:
        points += HINT_ONE_LEG
    if out.account_type == "depository" and inn.account_type == "credit":
        points += CARD_PAYMENT_SHAPE
    if ambiguous:
        points -= AMBIGUITY_PENALTY
    return points


def confidence(points: int) -> str:
    if points >= HIGH:
        return "HIGH"
    if points >= MEDIUM:
        return "MEDIUM"
    return "LOW"


def _components(outs: list[Leg], ins: list[Leg]) -> list[tuple[list[int], list[int]]]:
    """Split the legs into groups that could actually pair with each other."""
    parent: dict[tuple[str, int], tuple[str, int]] = {}

    def find(x):
        parent.setdefault(x, x)
        while parent[x] != x:
            parent[x] = parent[parent[x]]
            x = parent[x]
        return x

    def union(a, b):
        ra, rb = find(a), find(b)
        if ra != rb:
            parent[ra] = rb

    for i, out in enumerate(outs):
        find(("out", i))
    for j, inn in enumerate(ins):
        find(("in", j))
    for i, out in enumerate(outs):
        for j, inn in enumerate(ins):
            if eligible(out, inn):
                union(("out", i), ("in", j))

    buckets: dict[tuple[str, int], tuple[list[int], list[int]]] = {}
    for i in range(len(outs)):
        buckets.setdefault(find(("out", i)), ([], []))[0].append(i)
    for j in range(len(ins)):
        buckets.setdefault(find(("in", j)), ([], []))[1].append(j)
    return [part for part in buckets.values() if part[0] and part[1]]


def _all_matchings(outs: list[Leg], ins: list[Leg]) -> list[list[tuple[int, int]]]:
    """Every one-to-one pairing of eligible legs, as index pairs. Groups are tiny."""
    results: list[list[tuple[int, int]]] = []

    def walk(i: int, used: frozenset, acc: list[tuple[int, int]]) -> None:
        if i == len(outs):
            results.append(list(acc))
            return
        walk(i + 1, used, acc)  # leave this outgoing leg unmatched
        for j in range(len(ins)):
            if j not in used and eligible(outs[i], ins[j]):
                acc.append((i, j))
                walk(i + 1, used | {j}, acc)
                acc.pop()

    walk(0, frozenset(), [])
    return results


def _best_matching(outs: list[Leg], ins: list[Leg]) -> list[tuple[int, int]]:
    """The pairing the spec asks for.

    Most pairs first, then the smallest total date gap, then — where several
    pairings still tie — the one that reads smallest as a list of
    (outgoing id, incoming id) pairs. That last rule is what makes the answer
    reproducible when two legs are equally good candidates.
    """
    best = None
    best_key = None
    for m in _all_matchings(outs, ins):
        gap = sum(abs((ins[j].day - outs[i].day).days) for i, j in m)
        ids = sorted((outs[i].id, ins[j].id) for i, j in m)
        key = (-len(m), gap, ids)
        if best_key is None or key < best_key:
            best, best_key = m, key
    return best or []


def _scipy_optimum(outs: list[Leg], ins: list[Leg]) -> tuple[int, int]:
    """The same optimum from an off-the-shelf Hungarian solver, as a cross-check
    on the brute-force search above: (number of pairs, total date gap)."""
    big = 1_000_000
    cost = np.full((len(outs), len(ins)), big, dtype=float)
    for i, out in enumerate(outs):
        for j, inn in enumerate(ins):
            if eligible(out, inn):
                cost[i, j] = abs((inn.day - out.day).days)
    rows, cols = linear_sum_assignment(cost)
    chosen = [(i, j) for i, j in zip(rows, cols) if cost[i, j] < big]
    return len(chosen), int(sum(cost[i, j] for i, j in chosen))


def match(legs: list[Leg], cross_check: bool = True) -> list[dict]:
    """Pair outgoing legs with incoming ones. Amounts must be exactly equal and
    opposite, so the problem splits into one independent assignment per
    (currency, amount), and each is solved on its own."""
    pairs: list[dict] = []
    groups: dict[tuple[str, Decimal], list[Leg]] = {}
    for leg in legs:
        groups.setdefault((leg.currency, abs(leg.amount)), []).append(leg)

    for _, group in sorted(groups.items(), key=lambda kv: (kv[0][0], kv[0][1])):
        outs = sorted([l for l in group if l.outgoing], key=lambda l: (l.day, l.id))
        ins = sorted([l for l in group if not l.outgoing], key=lambda l: (l.day, l.id))
        if not outs or not ins:
            continue

        chosen = []
        for out_part, in_part in _components(outs, ins):
            # Legs further apart than the window share no candidate, so each piece is
            # solved on its own. Without this a monthly transfer of a round amount
            # puts years of legs into one search.
            part = _best_matching([outs[i] for i in out_part], [ins[j] for j in in_part])
            if cross_check:
                sub_outs = [outs[i] for i in out_part]
                sub_ins = [ins[j] for j in in_part]
                mine = (len(part), sum(abs((sub_ins[j].day - sub_outs[i].day).days) for i, j in part))
                theirs = _scipy_optimum(sub_outs, sub_ins)
                if mine != theirs:
                    raise AssertionError(f"brute force got {mine}, scipy's Hungarian got {theirs}")
            chosen.extend((out_part[i], in_part[j]) for i, j in part)
        chosen.sort()

        for i, j in chosen:
            out, inn = outs[i], ins[j]
            gap = abs((inn.day - out.day).days)
            # Ambiguous when some other leg is an equally close candidate for
            # either side of this pair, so the choice between them is arbitrary.
            rival = any(
                k != j and eligible(out, other) and abs((other.day - out.day).days) == gap
                for k, other in enumerate(ins)
            ) or any(
                k != i and eligible(other, inn) and abs((inn.day - other.day).days) == gap
                for k, other in enumerate(outs)
            )
            points = score(out, inn, rival)
            level = confidence(points)
            pairs.append(
                {
                    "outgoingId": out.id,
                    "incomingId": inn.id,
                    "gapDays": gap,
                    "points": points,
                    "confidence": level,
                    "ambiguous": rival,
                    "linked": level != "LOW" and not rival,
                }
            )
    return sorted(pairs, key=lambda p: (p["outgoingId"], p["incomingId"]))


def read_legs(raw: list[dict]) -> list[Leg]:
    return [
        Leg(
            id=int(r["id"]),
            account_id=int(r["accountId"]),
            account_type=r.get("accountType", "depository"),
            currency=r.get("currency", "GBP"),
            amount=Decimal(str(r["amount"])),
            day=date.fromisoformat(r["date"]),
            category=r.get("category"),
        )
        for r in raw
    ]


def fuzz(rounds: int, seed: int = 7) -> list[dict]:
    """Random cases, written out so the Java can be held to the same answers."""
    rng = random.Random(seed)
    cases = []
    for _ in range(rounds):
        legs, next_id = [], 1
        base = date(2026, 3, 1)
        for _ in range(rng.randint(1, 9)):
            amount = Decimal(rng.choice(["10.00", "25.50", "100.00", "250.00", "999.99"]))
            day = base + timedelta(days=rng.randint(0, 12))
            acc = rng.randint(1, 3)
            sign = rng.choice([1, -1])
            legs.append(
                {
                    "id": next_id,
                    "accountId": acc,
                    "accountType": rng.choice(["depository", "depository", "credit"]),
                    "currency": rng.choice(["GBP", "GBP", "GBP", "EUR"]),
                    "amount": str(amount * sign),
                    "date": day.isoformat(),
                    "category": rng.choice(
                        [None, "TRANSFER_OUT_SAVINGS", "TRANSFER_IN_SAVINGS",
                         "LOAN_PAYMENTS_CREDIT_CARD_PAYMENT", "FOOD_AND_DRINK_GROCERIES"]
                    ),
                }
            )
            next_id += 1
        cases.append({"legs": legs, "pairs": match(read_legs(legs))})
    return cases


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("fixture", nargs="?")
    ap.add_argument("--fuzz", type=int)
    ap.add_argument("--out")
    args = ap.parse_args()

    if args.fuzz:
        cases = fuzz(args.fuzz)
        text = json.dumps(cases, indent=2)
        if args.out:
            with open(args.out, "w") as fh:
                fh.write(text + "\n")
            print(f"wrote {len(cases)} cases to {args.out}")
        else:
            print(text)
        return 0

    if not args.fixture:
        ap.error("give a fixture file or --fuzz N")

    with open(args.fixture) as fh:
        doc = json.load(fh)

    failures = 0
    for case in doc["cases"]:
        got = match(read_legs(case["legs"]))
        want = case["pairs"]
        if got != want:
            failures += 1
            print(f"MISMATCH in case {case['name']!r}", file=sys.stderr)
            print(f"  reference: {json.dumps(got)}", file=sys.stderr)
            print(f"  fixture:   {json.dumps(want)}", file=sys.stderr)
    if failures:
        print(f"{failures} of {len(doc['cases'])} cases disagree", file=sys.stderr)
        return 1
    print(f"reference agrees with all {len(doc['cases'])} cases in {args.fixture}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
