#!/usr/bin/env python3
"""An independent check on the scam-claim maths in the Java and the TypeScript.

Nothing here imports from the app. Bank holidays come from the published rules using
dateutil's Easter, working-day arithmetic comes from numpy's business-day offset, and the
thirteen-month window comes from dateutil's relativedelta. Three different libraries, all
written by other people, so a mistake in our own date handling shows up as a mismatch
rather than being quietly agreed with.

    python3 tools/app_scam_reference.py            # check the committed worked examples
    python3 tools/app_scam_reference.py --write    # regenerate them

The same file, docs/app-scam/worked-examples.json, is what the Java test and the
front-end test assert against, so all three are held to these answers.
"""

from __future__ import annotations

import argparse
import calendar
import json
import pathlib
import sys
from datetime import date

import numpy as np
from dateutil.easter import easter
from dateutil.relativedelta import relativedelta

FIXTURE = pathlib.Path(__file__).resolve().parent.parent / "docs" / "app-scam" / "worked-examples.json"

RULES_START = date(2024, 10, 7)
MAXIMUM_CLAIM = 85000
MAXIMUM_EXCESS = 100
CLAIM_WINDOW_MONTHS = 13
REIMBURSE_BUSINESS_DAYS = 5
OUTCOME_BUSINESS_DAYS = 35


def nth_weekday(year: int, month: int, weekday: int, last: bool = False) -> date:
    """The first or last given weekday of a month, counted off the calendar itself."""
    days = [
        day
        for week in calendar.monthcalendar(year, month)
        if (day := week[weekday])
    ]
    return date(year, month, days[-1 if last else 0])


def bank_holidays(year: int) -> list[date]:
    """Bank holidays in England and Wales, from the published rules."""
    e = easter(year)
    holidays = [
        e - relativedelta(days=2),   # Good Friday
        e + relativedelta(days=1),   # Easter Monday
        nth_weekday(year, 5, calendar.MONDAY),
        nth_weekday(year, 5, calendar.MONDAY, last=True),
        nth_weekday(year, 8, calendar.MONDAY, last=True),
    ]
    # New Year, Christmas and Boxing Day each move to the next free working day.
    for fixed in (date(year, 1, 1), date(year, 12, 25), date(year, 12, 26)):
        moved = fixed
        while moved.weekday() >= 5 or moved in holidays:
            moved += relativedelta(days=1)
        holidays.append(moved)
    return sorted(holidays)


def holiday_array(lo: int, hi: int) -> np.ndarray:
    dates = [d for year in range(lo, hi + 1) for d in bank_holidays(year)]
    return np.array([d.isoformat() for d in dates], dtype="datetime64[D]")


def is_business_day(d: date, holidays: np.ndarray) -> bool:
    return bool(np.is_busday(np.datetime64(d.isoformat(), "D"), holidays=holidays))


def plus_business_days(start: date, count: int) -> date:
    """The count-th working day strictly after start, by numpy's business-day offset.

    numpy rolls an invalid start date to a valid one before adding the offset, so a claim
    made on a Saturday needs one fewer step: rolling forward to Monday has already landed
    on the first working day after it.
    """
    if count == 0:
        # "No working days after" is the day itself, weekend or not: a deadline of none
        # is the moment it was set. numpy would roll a weekend forward instead.
        return start
    holidays = holiday_array(start.year - 1, start.year + 2)
    start64 = np.datetime64(start.isoformat(), "D")
    offset = count if is_business_day(start, holidays) else count - 1
    if offset < 0:
        offset = 0
    shifted = np.busday_offset(start64, offset, roll="forward", holidays=holidays)
    return shifted.astype("O")


def plus_business_days_by_hand(start: date, count: int) -> date:
    """The same thing one day at a time, to catch a misread of numpy's rolling rules."""
    holidays = {d for year in range(start.year - 1, start.year + 3) for d in bank_holidays(year)}
    moved, counted = start, 0
    while counted < count:
        moved += relativedelta(days=1)
        if moved.weekday() < 5 and moved not in holidays:
            counted += 1
    return moved


def claim_deadline(last_payment: date) -> date:
    return last_payment + relativedelta(months=CLAIM_WINDOW_MONTHS)


def both_ways(start: date, count: int) -> date:
    """Insist numpy and the hand-rolled loop agree before trusting either."""
    by_numpy = plus_business_days(start, count)
    by_hand = plus_business_days_by_hand(start, count)
    if by_numpy != by_hand:
        raise AssertionError(
            f"{count} working days after {start}: numpy says {by_numpy}, by hand {by_hand}")
    return by_numpy


def assess(case: dict) -> dict:
    payment_dates = sorted(date.fromisoformat(d) for d in case["paymentDates"])
    claimed_on = date.fromisoformat(case["claimedOn"])
    amount = case["amount"]
    rail = case["rail"]
    last_payment = payment_dates[-1]
    deadline = claim_deadline(last_payment)
    in_time = claimed_on <= deadline

    blockers: list[str] = []
    if payment_dates[-1] < RULES_START:
        blockers.append("before-the-rules")
    if rail == "UNKNOWN":
        blockers.append("rail-unknown")
    elif rail == "CARD":
        blockers.append("rail-card")
    elif rail in ("CASH", "CHEQUE"):
        blockers.append("rail-cash-or-cheque")
    elif rail == "INTERNATIONAL_TRANSFER":
        blockers.append("rail-international")
    elif rail == "CRYPTOCURRENCY":
        blockers.append("rail-crypto")
    if case["destination"] == "OWN_ACCOUNT":
        blockers.append("own-account")
    if case["nature"] == "CIVIL_DISPUTE":
        blockers.append("civil-dispute")
    if case["claimant"] == "LARGER_BUSINESS":
        blockers.append("larger-business")
    if not case["sendingFirmCovered"]:
        blockers.append("firm-outside")
    if not in_time:
        blockers.append("out-of-time")

    excess = 0 if case["vulnerable"] else MAXIMUM_EXCESS
    within_cap = min(amount, MAXIMUM_CLAIM)
    above_cap = max(amount - within_cap, 0)
    payout = max(within_cap - excess, 0)

    return {
        "covered": not blockers,
        "blockers": blockers,
        "lastPayment": last_payment.isoformat(),
        "claimDeadline": deadline.isoformat(),
        "daysLeftToClaim": (deadline - claimed_on).days,
        "inTime": in_time,
        "maximumPayout": payout,
        "amountAboveCap": above_cap,
        "excessThatMayApply": excess,
        "reimburseBy": both_ways(claimed_on, REIMBURSE_BUSINESS_DAYS).isoformat(),
        "outcomeBy": both_ways(claimed_on, OUTCOME_BUSINESS_DAYS).isoformat(),
    }


def build() -> dict:
    years = list(range(2024, 2031))
    return {
        "note": (
            "Generated by tools/app_scam_reference.py, which computes these independently of "
            "the application code. The Java and front-end tests assert against this file. "
            "Bank holidays are derived from the published rules and have NOT been checked "
            "against the official list at gov.uk/bank-holidays; one-off or moved holidays are "
            "not represented."
        ),
        "bankHolidays": {
            str(year): [d.isoformat() for d in bank_holidays(year)] for year in years
        },
        "cases": [dict(case, expected=assess(case)) for case in CASES],
    }


CASES: list[dict] = [
    {
        "name": "a straightforward covered claim, made in good time",
        "paymentDates": ["2026-03-10"],
        "amount": 4200,
        "rail": "UK_BANK_TRANSFER",
        "claimant": "INDIVIDUAL",
        "nature": "SCAM",
        "destination": "SOMEONE_ELSE",
        "vulnerable": False,
        "sendingFirmCovered": True,
        "claimedOn": "2026-03-16",
    },
    {
        "name": "a vulnerable customer pays no excess",
        "paymentDates": ["2026-03-10"],
        "amount": 4200,
        "rail": "UK_BANK_TRANSFER",
        "claimant": "INDIVIDUAL",
        "nature": "SCAM",
        "destination": "SOMEONE_ELSE",
        "vulnerable": True,
        "sendingFirmCovered": True,
        "claimedOn": "2026-03-16",
    },
    {
        "name": "above the cap: the excess comes off the capped figure, not the loss",
        "paymentDates": ["2026-01-05"],
        "amount": 120000,
        "rail": "UK_BANK_TRANSFER",
        "claimant": "INDIVIDUAL",
        "nature": "SCAM",
        "destination": "SOMEONE_ELSE",
        "vulnerable": False,
        "sendingFirmCovered": True,
        "claimedOn": "2026-01-09",
    },
    {
        "name": "a run of payments: the thirteen months run from the last one",
        "paymentDates": ["2025-11-03", "2025-11-04", "2025-12-19"],
        "amount": 9000,
        "rail": "UK_BANK_TRANSFER",
        "claimant": "INDIVIDUAL",
        "nature": "SCAM",
        "destination": "SOMEONE_ELSE",
        "vulnerable": False,
        "sendingFirmCovered": True,
        "claimedOn": "2026-12-27",
    },
    {
        "name": "one day past thirteen months",
        "paymentDates": ["2025-06-30"],
        "amount": 500,
        "rail": "UK_BANK_TRANSFER",
        "claimant": "INDIVIDUAL",
        "nature": "SCAM",
        "destination": "SOMEONE_ELSE",
        "vulnerable": False,
        "sendingFirmCovered": True,
        "claimedOn": "2026-07-31",
    },
    {
        "name": "the last day of the window still counts",
        "paymentDates": ["2025-06-30"],
        "amount": 500,
        "rail": "UK_BANK_TRANSFER",
        "claimant": "INDIVIDUAL",
        "nature": "SCAM",
        "destination": "SOMEONE_ELSE",
        "vulnerable": False,
        "sendingFirmCovered": True,
        "claimedOn": "2026-07-30",
    },
    {
        "name": "a payment on 31 January lands on the end of February",
        "paymentDates": ["2026-01-31"],
        "amount": 500,
        "rail": "UK_BANK_TRANSFER",
        "claimant": "INDIVIDUAL",
        "nature": "SCAM",
        "destination": "SOMEONE_ELSE",
        "vulnerable": False,
        "sendingFirmCovered": True,
        "claimedOn": "2026-02-02",
    },
    {
        "name": "a card payment is somebody else's protection",
        "paymentDates": ["2026-05-02"],
        "amount": 300,
        "rail": "CARD",
        "claimant": "INDIVIDUAL",
        "nature": "SCAM",
        "destination": "SOMEONE_ELSE",
        "vulnerable": False,
        "sendingFirmCovered": True,
        "claimedOn": "2026-05-06",
    },
    {
        "name": "money moved to the user's own account is outside the rules",
        "paymentDates": ["2026-05-02"],
        "amount": 7500,
        "rail": "UK_BANK_TRANSFER",
        "claimant": "INDIVIDUAL",
        "nature": "SCAM",
        "destination": "OWN_ACCOUNT",
        "vulnerable": False,
        "sendingFirmCovered": True,
        "claimedOn": "2026-05-06",
    },
    {
        "name": "a supplier who never delivered is a dispute, not a scam",
        "paymentDates": ["2026-05-02"],
        "amount": 650,
        "rail": "UK_BANK_TRANSFER",
        "claimant": "INDIVIDUAL",
        "nature": "CIVIL_DISPUTE",
        "destination": "SOMEONE_ELSE",
        "vulnerable": False,
        "sendingFirmCovered": True,
        "claimedOn": "2026-05-06",
    },
    {
        "name": "a payment made the day before the rules began",
        "paymentDates": ["2024-10-06"],
        "amount": 1000,
        "rail": "UK_BANK_TRANSFER",
        "claimant": "INDIVIDUAL",
        "nature": "SCAM",
        "destination": "SOMEONE_ELSE",
        "vulnerable": False,
        "sendingFirmCovered": True,
        "claimedOn": "2024-10-20",
    },
    {
        "name": "the first day the rules applied",
        "paymentDates": ["2024-10-07"],
        "amount": 1000,
        "rail": "UK_BANK_TRANSFER",
        "claimant": "INDIVIDUAL",
        "nature": "SCAM",
        "destination": "SOMEONE_ELSE",
        "vulnerable": False,
        "sendingFirmCovered": True,
        "claimedOn": "2024-10-21",
    },
    {
        "name": "a claim made over Christmas, when the working days thin out",
        "paymentDates": ["2026-12-18"],
        "amount": 2000,
        "rail": "UK_BANK_TRANSFER",
        "claimant": "INDIVIDUAL",
        "nature": "SCAM",
        "destination": "SOMEONE_ELSE",
        "vulnerable": False,
        "sendingFirmCovered": True,
        "claimedOn": "2026-12-23",
    },
    {
        "name": "a claim made over Easter",
        "paymentDates": ["2027-03-20"],
        "amount": 2000,
        "rail": "UK_BANK_TRANSFER",
        "claimant": "INDIVIDUAL",
        "nature": "SCAM",
        "destination": "SOMEONE_ELSE",
        "vulnerable": False,
        "sendingFirmCovered": True,
        "claimedOn": "2027-03-25",
    },
    {
        "name": "a larger business is outside the requirement",
        "paymentDates": ["2026-05-02"],
        "amount": 40000,
        "rail": "UK_BANK_TRANSFER",
        "claimant": "LARGER_BUSINESS",
        "nature": "SCAM",
        "destination": "SOMEONE_ELSE",
        "vulnerable": False,
        "sendingFirmCovered": True,
        "claimedOn": "2026-05-06",
    },
    {
        "name": "a credit union sits outside the arrangements",
        "paymentDates": ["2026-05-02"],
        "amount": 900,
        "rail": "UK_BANK_TRANSFER",
        "claimant": "INDIVIDUAL",
        "nature": "SCAM",
        "destination": "SOMEONE_ELSE",
        "vulnerable": False,
        "sendingFirmCovered": False,
        "claimedOn": "2026-05-06",
    },
    {
        "name": "several things wrong at once",
        "paymentDates": ["2023-02-01"],
        "amount": 250,
        "rail": "CRYPTOCURRENCY",
        "claimant": "LARGER_BUSINESS",
        "nature": "CIVIL_DISPUTE",
        "destination": "OWN_ACCOUNT",
        "vulnerable": False,
        "sendingFirmCovered": False,
        "claimedOn": "2026-05-06",
    },
]


def check() -> int:
    if not FIXTURE.exists():
        print(f"missing {FIXTURE}; run with --write", file=sys.stderr)
        return 1
    stored = json.loads(FIXTURE.read_text())
    fresh = build()
    failures = 0

    for year, dates in fresh["bankHolidays"].items():
        if stored["bankHolidays"].get(year) != dates:
            print(f"bank holidays for {year} disagree:\n  stored {stored['bankHolidays'].get(year)}"
                  f"\n  fresh  {dates}", file=sys.stderr)
            failures += 1
        if len(dates) != 8:
            print(f"{year} derived {len(dates)} holidays, expected the regular eight", file=sys.stderr)
            failures += 1

    stored_cases = {c["name"]: c for c in stored["cases"]}
    for case in fresh["cases"]:
        was = stored_cases.get(case["name"])
        if was is None:
            print(f"case missing from the file: {case['name']}", file=sys.stderr)
            failures += 1
            continue
        if was["expected"] != case["expected"]:
            print(f"case disagrees: {case['name']}", file=sys.stderr)
            for key, value in case["expected"].items():
                if was["expected"].get(key) != value:
                    print(f"  {key}: stored {was['expected'].get(key)!r}, fresh {value!r}", file=sys.stderr)
            failures += 1

    if failures:
        print(f"{failures} disagreement(s)", file=sys.stderr)
        return 1
    print(f"{len(fresh['cases'])} cases and {len(fresh['bankHolidays'])} years of bank holidays agree")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--write", action="store_true", help="regenerate the worked examples")
    args = parser.parse_args()
    if args.write:
        FIXTURE.parent.mkdir(parents=True, exist_ok=True)
        FIXTURE.write_text(json.dumps(build(), indent=2) + "\n")
        print(f"wrote {FIXTURE}")
        return 0
    return check()


if __name__ == "__main__":
    raise SystemExit(main())
