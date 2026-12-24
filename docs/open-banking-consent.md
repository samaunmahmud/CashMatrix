# Bank consent: why connections expire after 90 days

CashMatrix reads people's bank accounts through Plaid. That makes it, in UK regulatory terms,
an **account information service** — and account information services do not get to read an
account indefinitely because the user once clicked "connect".

Before this, the app did exactly that: link a bank, and a background job synced it every four
hours, for ever, with no way to stop it short of deleting the account. This document is what
replaced it and why.

## The rule

The FCA's Policy Statement **PS21/19** (November 2021) changed how the 90-day rule works for
account information services.

Previously the customer had to re-authenticate **with their bank** every 90 days, which
broke connections constantly. PS21/19 created a new exemption, **Article 10A of the SCA-RTS**,
so that customers "don't need to reauthenticate with their ASPSP every 90 days when accessing
their account information through a TPP" (para 1.17).

That exemption came with a condition. The obligation moved from the bank to us:

> "we expect the AISP to reconfirm at least every 90 days that the customer continues to
> consent explicitly" — PS21/19, p.14

> "Where a customer fails to reconfirm consent after 90 days, TPPs must stop accessing the
> customer's account information." — PS21/19, p.14

The reconfirmation duty sits on the provider, under **Article 36(6)** of the SCA-RTS, and it is
not something the bank does for us: "TPPs will be responsible for reconfirming customer
consent" and "will not be required to communicate customer consent to ASPSPs" (p.14).

Two other points from the same page shaped the design:

- One reconfirmation may cover several accounts, "provided it is clear that consent is given
  for multiple accounts, and these are specifically identified" (p.14) — so consent is recorded
  per **bank login**, and the screen names the accounts it covers.
- Strong customer authentication is still required "when customers first decide to connect
  their account to a TPP service" (para 1.31) — which Plaid Link handles at connection time.

Source: [FCA PS21/19](https://www.fca.org.uk/publication/policy/ps21-19.pdf). CashMatrix is a
personal project and is not an authorised payment institution; this is the rule it is modelled
on, not a claim to be regulated under it.

## What was built

A `BankConsent` per bank login, with a history of everything that happened to it.

```
connect bank ──► ACTIVE (90 days) ──► reconfirm ──► ACTIVE (another 90 days)
                      │
                      ├── 90 days pass, nobody confirms ──► EXPIRED  (syncing stops)
                      └── user disconnects ──────────────► WITHDRAWN (syncing stops, data deleted)
```

**The gate.** `TransactionService.syncTransactions` asks `BankConsentService.allowedItemIds`
which logins may be read, and filters the accounts before it builds the list of Plaid tokens.
A bank without live consent is not asked about at all — not asked and then ignored. The gate is
in the service rather than in the scheduler so a sync the user triggers by hand obeys it too.

**Judged by the clock, not the column.** `allowsAccess` compares the expiry against the
current time rather than reading `status`. The nightly job that writes `EXPIRED` into the
database is for the user's benefit and the audit history; the rule takes effect the moment the
90 days are up, even if that job has not run.

**Warnings before, not silence after.** A connection that lapses quietly looks to the user
like the app breaking: balances stop moving and nothing says why. The daily job warns at 14
days, 7 days and the day before, and no more often than that — three nudges people read, rather
than a fortnight of noise they learn to ignore. Each warning carries a key built from the
consent and its current confirmation, so running the job twice in a day cannot send it twice.

**Withdrawal deletes.** Disconnecting a bank removes its accounts and their transactions. What
it keeps is the consent row and its history — the record that permission was given, and then
taken away. That is the part worth retaining once the financial data is gone, and it is why a
withdrawn consent cannot simply be reconfirmed: the data behind it no longer exists, so the
user reconnects the bank instead of quietly resuming.

**Existing connections were not cut off.** Shipping a strict gate would have stopped every
already-connected bank the moment it deployed. `ConsentBackfill` gives each one a consent on
startup, dated from when the bank was actually linked but with a fresh 90-day window, and the
history records that it was backfilled. The FCA handled the same transition the same way, giving
firms four months to reconfirm existing customers rather than cutting them off on day one
(PS21/19, p.10 and p.15 — the two pages word the start of that period differently, and the
document does not reconcile them).

## What the user sees

Settings → **Banks you're sharing**: each connection, the accounts it covers, when it was
connected, when it runs out, and exactly what is read —

- account names, types and balances;
- transactions, including the date, amount and who was paid;
- direct debits and standing orders.

(That last line is not decoration: PS21/19 p.15 says "The data which AISPs can access should
include direct debits and standing orders.")

Two buttons: keep sharing, or disconnect and delete. Plus the connection's history in plain
English, so the user can see when they agreed and when they were asked again.

The status is carried by **words**, not colour — "Runs out in 7 days", "Needs your permission
again" — so the pill still means something in greyscale or to a colour-blind reader.

## Settings

```properties
app.consent.enabled=true          # the daily warn-and-expire job
app.consent.cron=0 30 7 * * *     # 07:30, in app.reminders.zone
```

The 90 days itself is **not** configurable. It is the regulator's maximum, not a number we
chose, so it lives in the code as `BankConsent.CONSENT_WINDOW` rather than in a properties file
where it could quietly be set to 900.

## Known gaps

- **Plaid is not told.** Withdrawing consent deletes our copy and stops our syncing, but does
  not call Plaid's `/item/remove`. That should happen too, and it needs a Plaid credential this
  project does not use in tests; left out rather than written untested.
- **No email on expiry itself.** The user is warned before, and sees the state in Settings, but
  nothing is sent at the moment a consent lapses.
- **The backfill runs at startup**, so a very large table would make the application slower to
  boot. Fine at this size; it would want batching at a real one.
- **Consent covers a whole bank login**, which matches how the rules and Plaid both work, but
  means a user cannot stop sharing one account of three without disconnecting all of them.
