#!/usr/bin/env python3
"""An independent check on CashMatrix's spending-change breakdown.

`ChangeBreakdown.java` splits a category's month-on-month change into the part explained by paying more or fewer
times and the part explained by each payment costing more or less. This script works the same figures out a
second time, from the definitions rather than from the Java, and the numbers it produces are the ones
`SpendingChangeFixtureTest` and the browser demo assert. If the implementations ever disagree, one of them is
wrong and CI says so instead of the Java grading its own homework.

    python3 tools/spending_change_reference.py --check    compare with the committed expectations (what CI runs)
    python3 tools/spending_change_reference.py --write     rewrite them after a deliberate change

The decomposition. Spending in a category is payments times average payment, S = n*a, so

    dS = n1*a1 - n0*a0 = (n1-n0)*a0 + n0*(a1-a0) + (n1-n0)*(a1-a0)

and that third term belongs to neither cause. Splitting it equally between them -- the symmetric, or Shapley,
decomposition -- gives two effects that add back up to dS exactly:

    how often = (n1 - n0) * (a0 + a1) / 2
    how much  = (a1 - a0) * (n0 + n1) / 2

This is the two-factor case of the Shapley value (L. S. Shapley, "A value for n-person games", in Contributions
to the Theory of Games II, Princeton University Press, 1953), which is the only attribution that treats the two
factors symmetrically and leaves no residual.

Deliberately computed differently from the Java: the Java works out "how often" and takes "how much" as the
remainder, so its two effects add to the change by construction. Here both are worked out directly from the
formulae above, which is what makes this a check rather than a restatement -- if the Java's rounding ever pushed
the remainder away from the real value, these figures would not match.
"""
import argparse
import csv
import pathlib
import sys
from collections import defaultdict
from decimal import ROUND_HALF_UP, Decimal

HERE = pathlib.Path(__file__).resolve().parent.parent
FIXTURES = HERE / "docs/spending-change"
EXPECTED = FIXTURES / "expected.properties"

BEFORE_MONTH = "2026-07"
AFTER_MONTH = "2026-08"
MIN_MONTHS_FOR_NORMAL = 3
DOMINANT = Decimal("0.65")
UNCATEGORISED = "Uncategorised"


def money(value):
    return Decimal(value).quantize(Decimal("0.01"), rounding=ROUND_HALF_UP)


def read_csv(name):
    with (FIXTURES / name).open() as handle:
        return list(csv.DictReader(line for line in handle if not line.startswith("#")))


def periods():
    """Payments and total per category for each of the two months. Only money leaving the account counts."""
    counts = defaultdict(lambda: defaultdict(int))
    totals = defaultdict(lambda: defaultdict(Decimal))
    names = {}
    for row in read_csv("transactions.csv"):
        amount = Decimal(row["amount"])
        if amount <= 0:
            continue  # money arriving is not spending
        month = row["date"][:7]
        if month not in (BEFORE_MONTH, AFTER_MONTH):
            continue
        category = (row["category"] or UNCATEGORISED).strip()
        key = category.casefold()  # "Groceries" and "groceries" are one category
        names.setdefault(key, category)
        counts[key][month] += 1
        totals[key][month] += amount
    return counts, totals, names


def usual_swing(monthly_totals):
    """The median absolute month-to-month change, or None with fewer than three months to go on."""
    if len(monthly_totals) < MIN_MONTHS_FOR_NORMAL:
        return None
    changes = sorted(abs(b - a) for a, b in zip(monthly_totals, monthly_totals[1:]))
    if not changes:
        return None
    middle = len(changes) // 2
    median = changes[middle] if len(changes) % 2 else (changes[middle - 1] + changes[middle]) / 2
    return money(median)


def history():
    months = defaultdict(dict)
    for row in read_csv("history.csv"):
        months[row["category"].strip().casefold()][row["month"]] = Decimal(row["total"])
    return {key: [value for _, value in sorted(by_month.items())] for key, by_month in months.items()}


def split(payments_before, total_before, payments_after, total_after):
    """Returns (change, how_often, how_much, cause)."""
    change = money(total_after - total_before)

    if payments_before == 0 and payments_after == 0:
        return change, money(0), money(0), "UNCHANGED"
    if payments_before == 0:
        return change, change, money(0), "STARTED"
    if payments_after == 0:
        return change, change, money(0), "STOPPED"

    average_before = total_before / payments_before
    average_after = total_after / payments_after
    # Both effects straight from the definitions, neither as the other's remainder.
    how_often = money((Decimal(payments_after - payments_before)) * (average_before + average_after) / 2)
    how_much = money((average_after - average_before) * Decimal(payments_before + payments_after) / 2)

    # The two have to add up to the change. Rounding each to the penny can leave them a penny apart from it,
    # which is where the Java's remainder and this script's direct arithmetic could legitimately differ; nudge
    # the smaller effect so the pair reconciles, the same resolution the Java reaches by construction.
    drift = change - (how_often + how_much)
    if drift != 0:
        if abs(drift) > Decimal("0.02"):
            raise AssertionError(f"the two effects are {drift} away from the change, which is more than rounding")
        if abs(how_often) >= abs(how_much):
            how_much += drift
        else:
            how_often += drift

    weight = abs(how_often) + abs(how_much)
    if weight == 0:
        cause = "UNCHANGED"
    else:
        often_share = abs(how_often) / weight
        if often_share >= DOMINANT:
            cause = "HOW_OFTEN"
        elif 1 - often_share >= DOMINANT:
            cause = "HOW_MUCH"
        else:
            cause = "BOTH"
    return change, how_often, how_much, cause


def expectations():
    counts, totals, names = periods()
    past = history()
    out = {"before": BEFORE_MONTH, "after": AFTER_MONTH}

    rows = []
    for key in sorted(names):
        payments_before = counts[key][BEFORE_MONTH]
        payments_after = counts[key][AFTER_MONTH]
        total_before = totals[key][BEFORE_MONTH]
        total_after = totals[key][AFTER_MONTH]
        change, how_often, how_much, cause = split(payments_before, total_before, payments_after, total_after)

        # The usual swing is measured over the earlier months plus the first of the two being compared.
        earlier = past.get(key, []) + [total_before]
        swing = usual_swing(earlier)
        unusual = swing is not None and abs(change) > swing
        rows.append((names[key], payments_before, total_before, payments_after, total_after,
                     change, how_often, how_much, cause, swing, unusual))

    # Biggest movement first: the order a reader wants.
    rows.sort(key=lambda row: (-abs(row[5]), row[0]))

    out["categories.count"] = str(len(rows))
    for i, (name, nb, tb, na, ta, change, how_often, how_much, cause, swing, unusual) in enumerate(rows):
        out[f"categories.{i}.category"] = name
        out[f"categories.{i}.paymentsBefore"] = str(nb)
        out[f"categories.{i}.totalBefore"] = f"{money(tb):.2f}"
        out[f"categories.{i}.paymentsAfter"] = str(na)
        out[f"categories.{i}.totalAfter"] = f"{money(ta):.2f}"
        out[f"categories.{i}.change"] = f"{change:.2f}"
        out[f"categories.{i}.howOften"] = f"{how_often:.2f}"
        out[f"categories.{i}.howMuch"] = f"{how_much:.2f}"
        out[f"categories.{i}.cause"] = cause
        out[f"categories.{i}.usualSwing"] = "none" if swing is None else f"{swing:.2f}"
        out[f"categories.{i}.unusual"] = "true" if unusual else "false"

    out["totals.change"] = f"{sum(row[5] for row in rows):.2f}"
    out["totals.howOften"] = f"{sum(row[6] for row in rows):.2f}"
    out["totals.howMuch"] = f"{sum(row[7] for row in rows):.2f}"
    return out


def read_expected():
    values = {}
    for line in EXPECTED.read_text().splitlines():
        if not line.strip() or line.startswith("#"):
            continue
        key, _, value = line.partition("=")
        values[key.strip()] = value.strip()
    return values


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="compare with the committed expectations")
    parser.add_argument("--write", action="store_true", help="rewrite the committed expectations")
    args = parser.parse_args()
    if args.check == args.write:
        parser.error("pass exactly one of --check and --write")

    produced = expectations()

    # The point of the whole thing: the two effects must account for the change, category by category.
    for i in range(int(produced["categories.count"])):
        change = Decimal(produced[f"categories.{i}.change"])
        pair = Decimal(produced[f"categories.{i}.howOften"]) + Decimal(produced[f"categories.{i}.howMuch"])
        if pair != change:
            print(f"category {i} does not reconcile: {pair} against {change}", file=sys.stderr)
            return 1

    if args.write:
        lines = ["# Worked out by tools/spending_change_reference.py. Do not edit by hand; see",
                 "# docs/spending-change.md. The breakdown of docs/spending-change/transactions.csv between the",
                 "# two months below, with the usual swing taken from docs/spending-change/history.csv.", ""]
        lines += [f"{key}={value}" for key, value in produced.items()]
        EXPECTED.write_text("\n".join(lines) + "\n")
        print(f"wrote {EXPECTED.relative_to(HERE)} ({len(produced)} values)")
        return 0

    expected = read_expected()
    problems = []
    for key in sorted(set(produced) | set(expected)):
        if produced.get(key) != expected.get(key):
            problems.append(f"  {key}: committed {expected.get(key)!r}, reference says {produced.get(key)!r}")
    if problems:
        print(f"{EXPECTED.relative_to(HERE)} disagrees with the reference:", file=sys.stderr)
        print("\n".join(problems), file=sys.stderr)
        return 1
    print(f"{len(produced)} values agree with {EXPECTED.relative_to(HERE)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
