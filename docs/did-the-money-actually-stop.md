# Did the money actually stop?

CashMatrix finds recurring charges, says when a subscription can still be cancelled, and notices
when one has gone quiet. What it had never done is the part afterwards — which is where people
actually lose money.

Cancellation is hard by design. The FTC documented the specific tactics and wrote a rule requiring
cancellation to be as easy as sign-up; **that rule was vacated by a federal appeals court in July
2025 on procedural grounds, and the FTC restarted the rulemaking in March 2026**, so there is no
federal cancel-as-easily rule in force right now. The underlying statutes still apply, and some
states have their own requirements. This feature does not rest on any of them.

What it rests on is the bank feed. **Nobody has to be believed about what happened — the charges
either arrived or they did not.**

## The distinction the whole thing rests on

**A charge after a cancellation date is not automatically wrong.**

A tool that treats it as wrong is worse than no tool. It sends somebody into a complaint about a
charge they genuinely owe, they get dismissed, and they learn to ignore the next flag — which may
be the real one.

What decides it is which period the charge pays for. And that turns on something **no amount of
looking at the amounts will reveal**:

| | A charge after cancelling… |
| --- | --- |
| **Billed in advance** (streaming, software) | buys time nobody is going to use → **wrong** |
| **Billed in arrears** (gym, metered utility) | pays for time that was used → **owed** |

The same charge, on the same day, for the same amount, is theft in one case and a legitimate debt
in the other.

So **it is asked for, not inferred.** It is a required field on the request with no default, because
a default would be a guess that accuses people half the time. And it is printed on every card —
"billed for the month ahead" or "just gone" — because every verdict below it depends on it, and if
it is wrong the user should be able to see that at a glance rather than wonder why a charge they owe
is being called theft.

## Four groups, not two

| Verdict | What it means |
| --- | --- |
| `FOR_TIME_YOU_USED` | Pays for a period that ended before you cancelled. Owed. |
| `FINAL_AS_AGREED` | The one last charge you were told to expect. Not counted against them. |
| `WORTH_ASKING` | Landed within days of cancelling, or pays for a period straddling it. |
| `AFTER_CANCELLING` | Pays only for time after you cancelled. This is the wrong one. |

**The third group is the point.** A renewal that landed two days after a cancellation went in is not
something this decides — cancellations take a few days to work through a billing system. A period
that straddles the cancellation is part used and part not, and what is owed is a fraction that
depends on terms this has never seen. Both go in front of somebody *with the dates attached* rather
than being ruled on.

**What is plainly wrong and what is arguable are counted separately**, in the figures and on screen.
They are different conversations: one is "you took this and shouldn't have", the other is "this
landed two days after I cancelled, can you look". Merging them turns a firm claim into a vague one,
and a vague claim is the one that gets dismissed.

## Every charge shows its reasoning

Not just its verdict. Somebody about to ring a company needs to be able to *check* the reasoning
rather than take the app's word for it — and if the billing cycle has been entered wrong, the
reasoning line is where that becomes obvious:

> Pays for 2027-03-01 to 2027-03-31, and you cancelled part way through it: 14 of those 30 days were
> used. Whether the rest is refundable depends on their terms.

## A modelling error worth recording

The first version tested whether the charge *date* fell inside the period the previous charge had
paid for. That looks sensible and is wrong: **a charge after a renewal pays for the next period by
definition.** An early renewal therefore came back as "already paid for" and was waved through —
precisely the charge most worth flagging.

It only showed up by running examples and reading the output. Rewriting it around *what each charge
covers* rather than *when it landed* fixed it, and produced the advance-or-arrears question, which
turned out to be the thing actually worth knowing. The bug was the useful part.

## Two decisions about other people's data

**The note is never parsed.** What somebody was told, in their own words, is kept verbatim. It is
the thing they quote back in a complaint, and reading a meaning out of it would invent a certainty
nobody has.

**Deleting a calendar entry unlinks its cancellations rather than deleting them.** The obvious
cascade would have been wrong: a reminder is housekeeping, but a record that somebody cancelled a
subscription — on what date, and what they were told — is their *evidence*. The app should not
destroy it while being asked to tidy up a diary.

(The `ON DELETE SET NULL` clause also had to come out of the migration, because the schema check
compares it against what the entities describe and Hibernate declares no such clause. Working out
what should replace it mattered more than the constraint did.)

## The statement description

Stored exactly as the bank wrote it, not tidied up. That ugly string is what somebody has to find
on their own statement when they ring up, and a prettier version would be unfindable.

A charge is matched to a subscription by **either** amount or name, so a price rise does not make a
cancelled subscription invisible.

## Where it is

| Part | Where |
| --- | --- |
| The judgement, with no Spring or database in it | `service/cancelled/StillCharging.java` |
| Recording and checking | `service/cancelled/CancellationService.java` |
| `/api/cancellations` | `controller/CancellationController.java` |
| The browser demo's port | `demo/cancelled.js` |
| The panel | `components/StillCharging.jsx` |

## What it cannot tell you

- Whether the money was **owed** — only whether it moved. That is the whole limitation, and it is on
  every report.
- What your cancellation actually reached, and when. Only their records show that.
- Whether an arguable charge is refundable. That depends on terms this has never seen.
- Anything about a subscription paid outside your connected accounts.
- It takes the billing cycle from what you told it. Get that wrong and every verdict is wrong —
  which is why it is printed on the card.

### Sources

Secondary coverage and regulatory summaries, not primary legal texts, and used for motivation
rather than as legal advice:

- FTC material on dark patterns in subscription cancellation, and reporting on the Negative Option
  Rule / "click-to-cancel", including its being vacated in July 2025 and the rulemaking restarting
  in March 2026
- Reporting on enforcement actions over deceptive enrolment and obstructive cancellation flows
- Consumer guidance recommending that people keep written confirmation of a cancellation date

Nothing here asserts a legal right. It reports what the money did.
