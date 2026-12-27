# Is the card going down?

Someone who pays £75 a month to a credit card, every month, never late, can owe the same amount two
years later. Nothing in a banking app tells them. The payment shows up as a payment, the interest as
one more line, and the balance looks like it always does.

## The problem, and who has it

The Financial Conduct Authority calls it **persistent debt**: over eighteen months, more has gone on
interest, fees and charges than on the debt itself. Its rules make card companies look for it every
month and step in at 18, 27 and 36 months.

- The FCA's review of those rules, **EP26/1** (November 2026), found accounts in persistent debt fell
  from 7% in 2018 to 3% in early 2023. It also found that not everyone opens the letters, and that some
  people go on paying the minimum for a long time.
- StepChange's 2026 briefing puts it at about **2.5 million UK adults**, 57% of them paying the minimum
  or less, and argues that help at eighteen months comes late.

Everything the test needs is already in a bank feed. So the app can run it on any day, not only when a
letter is due.

## The test

From [CONC 6.7.27R](https://handbook.fca.org.uk/handbook/conc6/conc6s7), a card is in persistent debt when
over the last 18 months the payments made comprise less in principal than in interest, fees and
charges. It is left out if the balance was under £200 at any point.

Payments are taken to cover the cost first, so what came off the debt is `payments − cost`, and

```
payments − cost < cost      is the same as      payments < 2 × cost
```

The demo's card, on 27 December 2026:

| | |
| --- | --- |
| Paid | £1,350.00 |
| Interest and fees | £877.84 |
| Off the debt | £472.16 |

£472.16 is less than £877.84, so yes.

## When it won't say

| What it finds | What it does |
| --- | --- |
| Money back with no label, which could be a payment or a refund, and it changes the answer | Says it depends, and on what |
| No balance from the bank | Says it can't check the £200 rule |
| Under £200 at some point | Says the rule leaves this card out |
| Less than 18 months of record | Shows the figures so far and gives no verdict |
| A card not in pounds | Shows nothing. It is a UK rule |

The first is not a corner case. EP26/1 found card companies *themselves* had, in rare cases, applied the
definition differently where there were refunds. Picking one reading quietly would be inventing
an answer, so both are worked out and there is only a verdict when they agree. A credit matched to money
leaving another of the user's accounts is known to be a payment, so linking accounts settles most of them.

## What would clear it

A bank feed doesn't carry the card's rate. Each interest charge is divided by the balance it was charged
on, day by day, and the last six give a **lowest and highest rate**. Fewer than three usable charges and
there is no rate, and the page asks for the one on the statement instead.

Each plan is then run at both ends. The claim that the truth lies between them holds because next month's
balance, `b + interest − payment`, never falls when `b` or the rate goes up. That is true of a fixed payment
and of a minimum, so it is true for any mix of rates in between.

| Paying (demo card, at 27.9% a year) | A month | Gone in | Interest |
| --- | --- | --- | --- |
| Only ever the minimum | £71.88, then less | 13 years 4 months | £3,716 |
| Today's minimum, kept the same | £72 | 4 years 7 months | £1,589 |
| Gone within three years | £93 | 3 years | £1,001 |

The first two rows are the point. They cost the same this month. The minimum shrinks as the balance does,
and that alone is worth nearly nine years.

Three years is the shorter end of what the FCA expects of a repayment plan: "usually" three to four years
(CONC 6.7.33G(2)).

**Assumed, and said on the page:** the minimum is the interest plus 1% of the balance, or £25 if that is more.
The interest plus 1% is the least the rules allow (CONC 6.7.5R). The £25 is a common figure, not a rule.
Both can be changed. Nothing typed in is stored, so the feature adds no table and no migration.

## How it is checked

Three versions, and none marks its own work:

1. `service/cards/` in Java, which the API uses. No Spring in the sums.
2. `frontend/src/cardCost.js`, for the demo, which has no server.
3. `tools/card_cost_reference.py`, written from the definitions. It writes the expected answers in
   `docs/card-cost/`: 24 worked examples and 60 random cards.

The reference is slow and obvious on purpose. It walks the balance back a day at a time, uses exact
fractions, and finds the smallest payment by trying every pound. It also checks its payoff times against
the annuity formula, which neither of the others knows about. CI runs all three.

The two claims are attacked, not confirmed:

- **"Between X and Y."** 20,000 random cards in Java and 5,000 in JavaScript, each with a rate that moves
  every month inside the range, looking for one that finishes outside it. None does.
- **"The smallest payment that will do."** 5,000 random cards: the suggested payment is enough and a pound
  less is not.

Two bugs came out of running it. An interest-free card was told that £0 a month would get it out of
persistent debt. And once the demo had a card that charged interest, *Subscriptions found for you* offered
the interest as a subscription. It would have done that to anyone with a card like this, and no longer does.

## What it can't tell you

- **0% offers.** The rate is an average over the whole balance. When an offer ends it goes up, and the range
  here won't have seen it coming.
- **Costs the bank doesn't label.** Interest and fees are recognised by the bank's category, or by name where
  there is none. One called something else is missed, and the card looks cheaper than it is.
- **What is spent next.** Every time in the table assumes nothing new goes on the card.
- **What the card company has decided.** It uses its own statements and its own dates. This looks at the 18
  months to today, and at closing balances rebuilt from the transactions, so a missing one can hide a dip
  under £200 or invent one.

It isn't debt advice. Where the answer is yes, the page links to StepChange, National Debtline and MoneyHelper,
which are free.

## Where it is

| Part | Where |
| --- | --- |
| What each line was | `service/cards/CardLine.java` |
| The test, the rate and the plans | `service/cards/CardCost.java` |
| How long a balance takes to clear | `service/cards/CardPayoff.java` |
| `GET /api/cards/cost`, `GET /api/cards/{id}/cost` | `controller/CardCostController.java` |
| The wording | `frontend/src/cardCostView.js` |
| The panel, and the line on the home page | `components/CardCost.jsx`, `components/CardCostNotice.jsx` |

### Sources

- FCA Handbook, [CONC 6.7](https://handbook.fca.org.uk/handbook/conc6/conc6s7), and the rules as made in
  [PS18/4](https://www.fca.org.uk/publication/policy/ps18-04.pdf)
- FCA, [EP26/1: an evaluation of credit card persistent debt remedies](https://www.fca.org.uk/publication/corporate/evaluation-paper-credit-card-persistent-debt.pdf)
- StepChange, [Credit cards, financial difficulty and persistent debt](https://www.stepchange.org/Portals/0/23/Media%20and%20Policy%20Team/StepChange-briefing-Credit-cards-financial-difficulty-and-persistent-debt.pdf) (2026)
- Lloyds Bank, [Minimum payments](https://www.lloydsbank.com/credit-cards/help-and-guidance/minimum-payments.html), for a real minimum: 1% or 2.5% plus interest, or £25
