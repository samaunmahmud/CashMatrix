# The gap before payday

CashMatrix already draws the balance day by day for five weeks and marks its lowest point. That
chart answers "how much have I got". It does not answer **"am I going to go overdrawn"**, and those
are different questions.

## Why one line is not enough

The day-by-day forecast subtracts an average day's spending. An average is the middle, so a line
built from one is beaten roughly half the time. For a rough sense of the month that is fine. For a
question about going under it is close to useless: being shown a low point of £40 is no comfort if
half the plausible futures end below zero, and nobody reading a single line can tell which they
have.

So this runs the same arithmetic **4,000 times**, drawing everyday spending out of the person's own
record, and reports the spread.

The demo account shows exactly what that buys you:

| | |
| --- | --- |
| The old single-line low point | **£536.07** |
| Middle of 4,000 futures | £543.96 |
| One in twenty | £481.94 |
| Nineteen in twenty | £581.77 |

The single line sits inside the band, near the middle — which is precisely where theory says a mean
path belongs, and precisely why it cannot answer the question on its own.

## What this is aimed at

A timing problem, not a spending one.

Overdraft fees cluster around predictable patterns: recurring bill windows and payroll timing gaps.
A household whose month balances perfectly can still go under for the few days between the last
bill and the next payday — and the fees are charged **per item**, on the day, not netted off at the
end of the month. The gap is often only a few days, it repeats every month, and it reads as a
personal failure when it is a calendar problem.

That framing decides the whole design: the answer is a date and a bill, not a lecture about
spending less.

## How a future is drawn

Known bills and income are **not** randomised. Those are dates, not guesses. Only everyday spending
is drawn, and it is drawn out of the person's own history.

**Whole weeks, not single days.** A quiet Tuesday is followed by a quiet Wednesday more often than
chance would have it, and a payday weekend is not like the week before one. Resampling one day at a
time throws that shape away. Seven-day blocks keep it. The blocks wrap round the end of the record
so the newest days are drawn as often as the oldest.

**The quiet days count.** Somebody who buys something on two days in five does not spend every day.
Averaging only the days they spent on predicts a trough that never arrives.

## Two faults that only showed up by running it

Both were in the engine, and both were found by rendering the demo and reading the numbers rather
than by reading the code.

**The window was padded with zeros.** Asking for 120 days of record from an account holding 30 said
the person spent nothing for three months. That is worse than having no record at all: it drags the
average down, and it lets a handful of real days be drawn over and over as though they were the
whole pattern. The window is now cut back to the day spending actually starts. A quiet day *inside*
the record is still real and still counted; only the stretch before anything was spent is dropped.

**Whether the record was good enough was judged on the calendar, not the evidence.** A four-month
window holding four purchases passed a test of length. The first run of the demo duly reported a
one-in-twenty case of **minus £2,051** — built entirely out of one large purchase being drawn
several times in a single run. A frightening number invented out of nothing. The guard is now on
the evidence: at least 14 days with something actually spent on them, or the simulation is not run
and the panel says so.

## Which bill to move

This is the half that is worth anything. "Your balance goes under on the 22nd" is a diagnosis nobody
can act on. "The £95 car insurance due on the 22nd is what tips it over, and asking for the 26th
clears it" is a phone call that keeps working every month.

Each candidate bill is moved to the day after payday and the whole simulation is re-run **on the
same seed**, so the difference between before and after is the move and not the dice.

**Rent, mortgages, loans, council tax and card payments are reported and refused.** A landlord or a
lender will not move a date to suit a cash-flow chart, and suggesting it would waste an afternoon
and make the rest of the advice look silly. The figure is still shown, because it explains where the
trouble comes from.

**The bar scales with the risk that is there**, not a fixed number of points. A fixed bar of ten
points cannot be cleared when the risk is eight — so a move taking it from 7.9% to 0.1% would have
been silently dropped, which is the single most useful move on the list. A move is suggested when it
removes at least half the risk present.

## Reproducibility

The run is seeded by the account and the day. The same question gives the same answer all day, and
moves on when the facts do. A figure about somebody's money should not jitter between page loads.

## Checking the maths

The deterministic parts were checked against independent implementations, never against themselves:

| Thing | Checked against | Agreement |
| --- | --- | --- |
| Wilson score interval | `statsmodels proportion_confint(method='wilson')` | 10 d.p. |
| Quantile interpolation | `numpy.percentile`, default linear method | exact |
| Totalling spending into days, which bills are movable, the certain case | the shared fixture | exact |

The simulation itself is checked the only honest way a simulation can be: by giving it inputs whose
answer is known *without* simulating, and requiring it to agree. A record of exactly £10 a day for
30 days out of £500 must come back as exactly £200, with no spread at all — and it does.

**One honest limit on the shared fixture.** `trough-example.json` is read by both the backend tests
and the browser's, but only for the deterministic parts. Java's random generator and the browser's
are different generators, so the simulated percentages agree only to within Monte Carlo error — a
couple of points at this many runs. Pinning them to each other would be claiming an agreement that
does not exist.

## Where it is

| Part | Where |
| --- | --- |
| Spending as one figure per day | `service/trough/DailySpending.java` |
| The simulation | `service/trough/TroughRisk.java` |
| What moving a bill would do | `service/trough/BillShift.java` |
| Gathering the accounts, bills and income | `service/trough/TroughService.java` |
| `GET /api/insights/trough` | `controller/InsightsController.java` |
| The browser demo's port | `demo/trough.js` |
| The panel | `components/GapBeforePayday.jsx` |

## What it cannot tell you

- It assumes the coming weeks look like the recent ones. A holiday, a birthday or a new baby breaks
  that, and nothing here knows about any of them.
- Only money going through the current accounts counts. A bill charged to a credit card does not
  touch the balance on the day.
- It does not know your bank's own rules: buffers, the order items post in, or whether a fee is
  charged per item or per day. It says when the balance goes below zero, which is the thing you can
  act on; what that costs is between you and your bank.
- It cannot see a bill that has never been charged before.

### Sources

Secondary write-ups rather than the primary studies, which were not consulted:

- CFPB research on overdraft fees as reported in secondary coverage: that a small share of accounts
  pays most of the fees, and that incidents cluster around bill windows and payroll timing
- Personal-finance write-ups of the bill-calendar approach to the same problem
