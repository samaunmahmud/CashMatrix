# Why your spending changed

"Groceries are up £60" is something a bank statement already tells you. The useful question is the next one:
did you shop more often, or did each shop cost more? Those have different answers. Shopping more often is a
habit you can change this week. Each shop costing more is mostly not your doing, and the thing to do about it
is different.

This page explains the breakdown on the home screen under **Why it changed**. The code is
[`ChangeBreakdown.java`](../backend/src/main/java/com/expensetracker/expensetracker/service/ChangeBreakdown.java),
with the same arithmetic in [`spendingChange.js`](../frontend/src/spendingChange.js) for the browser demo.

## The split

Spending in a category is the number of times you paid multiplied by what you paid on average, `S = n × a`. So
the change between two months comes apart like this:

```
ΔS = n₁a₁ − n₀a₀ = (n₁−n₀)·a₀  +  n₀·(a₁−a₀)  +  (n₁−n₀)(a₁−a₀)
                   how often       how much        the leftover
```

That third term is real, but it belongs to neither cause, and which of the two it gets attributed to depends
only on the order you do the arithmetic in. Do it the other way round and you get different numbers from the
same months, which is not a good property for a figure shown to a person.

So the leftover is split down the middle. That is the symmetric — or Shapley — decomposition, and it is the
only attribution that treats the two causes the same way and leaves nothing over:

```
how often = (n₁ − n₀) × (a₀ + a₁)/2
how much  = (a₁ − a₀) × (n₀ + n₁)/2

how often + how much = n₁a₁ − n₀a₀ = ΔS, exactly
```

Both effects are measured at the average of the two months, so neither month is treated as the real one. This
is the two-factor case of the Shapley value (L. S. Shapley, "A value for n-person games", *Contributions to the
Theory of Games II*, Princeton University Press, 1953).

A worked example, from the fixture: transport went from four journeys at £18 to two at £27.20.

| | |
| --- | --- |
| Change | −£17.60 |
| How often | (2 − 4) × (18.00 + 27.20)/2 = **−£45.20** |
| How much | (27.20 − 18.00) × (4 + 2)/2 = **+£27.60** |

Spending fell, so a category list would show transport as good news. The split says the opposite: every journey
got half as much again dearer, and the only reason the bill went down is that there were half as many of them.

## Which cause gets the credit

When one effect does at least 65% of the work the change is put down to it — *mostly how often*, *mostly how
much* — and otherwise to both. A category that was not there last month has no average to compare against, so
it is reported as *started* rather than split; likewise *stopped*.

## Whether a change is worth reading

A category that swings thirty pounds every month has not told you anything by swinging thirty pounds again. So
each change is compared with that category's own usual month-to-month movement — the median of its absolute
monthly changes, the median rather than the average so one unusual month does not raise the bar it is supposed
to be judged against — and only flagged when it is bigger. A category with fewer than three months of history
has no usual swing and is never flagged, rather than being judged against a number made up from two points.

Months the synced history only partly covers are left out of that measurement: a part-month total would read as
a fall the account never had. A month with nothing in it does count as a zero, because spending nothing is a
real total rather than a gap.

## What it is not

It is not inflation. "Each payment cost more" is not the same as "prices went up": a bigger shop and a dearer
shop look identical in a bank feed, because a transaction records what you paid and not what you got for it.
Splitting price from quantity properly needs item-level data that open banking does not carry, and an official
price index to compare against. This breakdown is honest about stopping at the payment.

## Checking the arithmetic

The figures are not checked against CashMatrix's own code. `docs/spending-change/` holds a worked example — a
month of fictional transactions covering each case the breakdown has to handle — and
[`tools/spending_change_reference.py`](../tools/spending_change_reference.py) works out what it comes to a
second time, from the formulae above. It does it differently on purpose: the Java works out *how often* and
takes *how much* as the remainder, so its two effects add up to the change by construction, while the reference
works out both directly. If the Java's rounding ever pushed that remainder away from the real value, the two
would stop agreeing.

Three implementations are held to those numbers: the backend, the browser demo, and the reference script
itself, which CI reruns on every push.

```
python3 tools/spending_change_reference.py --check    # what CI runs
python3 tools/spending_change_reference.py --write    # after a deliberate change
```

Do not edit `docs/spending-change/expected.properties` by hand.
