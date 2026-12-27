# Scam claims: where the rules came from

CashMatrix answers one question about a payment the user thinks was a scam: do the UK
reimbursement rules cover it, and how long is left to claim? This note records where each
number comes from, and what the feature deliberately does not try to do.

## Sources

Both read on 27 December 2026:

- Payment Systems Regulator, *APP fraud reimbursement protections* —
  <https://www.psr.org.uk/information-for-consumers/app-fraud-reimbursement-protections/>
- Financial Ombudsman Service, *APP fraud and other scams involving authorised payments or
  withdrawals* —
  <https://www.financial-ombudsman.org.uk/businesses/complaints-deal/fraud-scams/app-fraud-scams-involving-authorised-payments>

## What the rules say

| Rule | Value | Source |
| --- | --- | --- |
| In force for payments made on or after | 7 October 2024 | PSR |
| Rails covered | UK bank transfers over Faster Payments or CHAPS | PSR |
| Rails not covered | card, cash, cheque, international, cryptocurrency | PSR, FOS |
| Who can claim | individuals, microenterprises, charities | PSR, FOS |
| Firms outside the arrangements | credit unions, municipal banks, national savings banks | PSR |
| Also outside | civil disputes, payments to an account the claimant controls | PSR, FOS |
| Maximum per scam | £85,000 | PSR, FOS |
| Optional excess | up to £100, never for a vulnerable consumer | PSR, FOS |
| Claim window | 13 months | PSR, FOS |
| Firm should reimburse within | 5 business days | PSR |
| Firm must reach an outcome within | 35 business days, even if it stops the clock | PSR |

### Two places the sources disagree

- **Who counts as a claimant.** FOS gives charities and microenterprises an annual income
  limit of under £1 million. The PSR consumer page does not mention it. The app asks only
  whether the claimant is a larger business, so it does not have to pick a side; anyone
  near the line should check the PSR policy statements.
- **When the 13 months start.** The PSR measures from "making the fraudulent payment", FOS
  from "the last scam payment". The app takes the FOS reading and runs the window from the
  last payment in a run, because that is the more generous of the two and the one a bank
  would be held to. A user with a single payment sees no difference.

## What the app will not do

- **It does not decide a payment was a scam.** A bank feed records an amount, a date and a
  label. It does not say which rail the money went over, who received it, or what they
  intended, and all three decide the answer. So the app asks.
- **The transfer list is not a list of suspects.** It picks out payments whose name or
  category reads like money sent to a person, so the user can glance at them. Most will be
  rent, friends and family.
- **It is not legal advice, and not a decision.** The bank decides a claim.

## Bank holidays

The 5 and 35 business-day deadlines need England and Wales bank holidays. These are
derived from the published rules rather than downloaded: Good Friday and Easter Monday from
the Gregorian computus, the first and last Mondays in May, the last Monday in August, and
New Year, Christmas and Boxing Day each rolled forward to the next free working day.

**This has a known gap.** Parliament sometimes grants a one-off holiday or moves an
existing one, and no rule predicts that. `BankHolidays.ONE_OFF` and `NOT_HELD` are empty,
and `BankHolidays.verifiedThrough()` returns null, because the derived dates have **not**
been checked against the official list at <https://www.gov.uk/bank-holidays>. Near such a
holiday a deadline could be a day or two out. Anyone adding the official list should copy
the dates from gov.uk, fill in those two collections, and set `VERIFIED_THROUGH`.

## How the maths is checked

`tools/app_scam_reference.py` works out every answer again from scratch, sharing no code
with the app:

- Easter from `python-dateutil`, checked against the Java for every year from 1900 to 2200.
- Working days from `numpy.busday_offset`, checked against a day-by-day loop for every
  start date and offset over 2024–2029 (13,152 pairs).
- The thirteen months from `dateutil.relativedelta`.

It writes `worked-examples.json`. The Java (`ScamClaimRulesTest`) and the front end
(`scamClaim.test.js`) both assert against that file, so the two implementations cannot
drift apart or quietly agree on the same mistake.

```
python3 tools/app_scam_reference.py          # check the committed examples
python3 tools/app_scam_reference.py --write  # regenerate them after a rule change
```

CI runs the check on every push.
