# Splitting a bill

A flatshare's groceries go through one person's card. Before this, the whole amount counted as
that person's spending: a budget said they spent £900 on food when £600 of it belonged to the
people they live with, and every forecast built on that figure was wrong in the same direction.

## What a share is

A transaction's **own share** is its amount less whatever has been split off it:

```
your share = amount − sum(shares on this transaction)
```

There is deliberately no row for the user's own part. Two stored numbers can drift apart; one
number cannot disagree with itself.

The share is read with the transaction, as a Hibernate `@Formula` subquery, rather than loaded
separately:

```java
@Formula("(select coalesce(sum(s.amount), 0) from transaction_shares s where s.transaction_id = id)")
private BigDecimal splitOff;
```

That costs a correlated subquery on every read. The alternative — fetching shares where they are
needed and applying them by hand — costs a code path that one day forgets to, and quietly counts a
flatmate's shopping as the user's own. A budget that is wrong and looks right is the more expensive
of the two.

Everything that totals money goes through `Spending.share(tx)`: budgets, insights, forecasts and
the monthly summary. The list endpoint carries both figures, so the screen can show what left the
account and what was actually yours.

## Rounding

An even split rounds **down**, and the remainder stays with whoever paid:

| Bill | Ways | Each | Yours |
| --- | --- | --- | --- |
| £90.00 | 3 | £30.00 | £30.00 |
| £10.00 | 3 | £3.33 | £3.34 |

Rounding the other way would quietly charge a flatmate an extra penny for the arithmetic.

## Edges

| Case | What happens |
| --- | --- |
| More than the bill split off it | Refused, 400, with both figures in the message |
| The whole bill belongs to someone else | Allowed; your share is £0. Somebody else's shopping on your card happens |
| Splitting again | Replaces the earlier split rather than adding to it |
| A charge the bank withdrew | Drops out of what anybody owes, and out of the bill count |
| Two people with the same name | One person: names are matched case-insensitively per user |
| More than 20 people on one bill | Refused. At that point it is not a bill being split |

## Settling up

A settlement is money that actually changed hands: positive when they paid you, negative when you
paid them. A person's balance is `their share of the bills − what they have settled`. Nothing is
sent to anybody; this is a record you can read out when you next talk.

## Why names and not accounts

Most people splitting the shopping are not going to sign up to somebody else's expense tracker, and
asking them to is how a feature like this goes unused. It also keeps the authorisation surface to
one user's own data: there is no second party to notify, invite, or get wrong.
