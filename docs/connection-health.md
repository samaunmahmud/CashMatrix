# When the bank stops talking

An aggregated account is a copy of somebody else's data, and copies go stale. Credentials change,
consent expires, a bank changes its login — and the connection stops delivering while the app
carries on showing the last numbers it had as though they were today's.

That is the harm. Not the outage; the screen that still looks right.

Under open banking this is not an edge case. Consent is granted for a fixed term and then lapses by
design, so every working connection in this app is on its way to this state.

## The five states

| State | What it means | What the user is asked |
| --- | --- | --- |
| `HEALTHY` | Delivering, and recently | Nothing |
| `STALE` | No error, but nothing has arrived for 36 hours | Nothing — the figures carry a date |
| `EXPIRING` | Still working; consent lapses within 7 days | Renew, at their convenience |
| `BROKEN` | Not delivering until the user signs in again | Reconnect |
| `ENDED` | Over for good | Connect the bank afresh |

### A warning is not a failure

The provider warns seven days before consent lapses. A user asked to renew a connection that still
works is doing a small chore; a user asked to fix one that already broke is being told the app
failed them. Those seven days are the only chance to stay on the first side of that line, so
`PENDING_EXPIRATION` produces `EXPIRING` — **unless the consent date has actually passed**, in
which case the same code produces `BROKEN`. There is a test for each direction.

### Silence is its own signal

Not every failure announces itself. A connection can sit in a state nobody reported while
delivering nothing, so 36 hours without a sync is `STALE` whether or not anything said so.

## Reading the provider's codes

Before this, every failure became one `IllegalArgumentException`, so a changed password and a
dropped packet were the same event. The first needs the user; the second needs a retry and
silence.

| Kind | Examples | What happens |
| --- | --- | --- |
| `NEEDS_REAUTH` | `ITEM_LOGIN_REQUIRED`, `ITEM_LOCKED` | The user is asked to sign in again |
| `EXPIRING_SOON` | `PENDING_EXPIRATION`, `PENDING_DISCONNECT` | A gentle prompt while it still works |
| `ENDED` | `USER_PERMISSION_REVOKED`, `NO_ACCOUNTS` | The connection is closed |
| `TRANSIENT` | `INSTITUTION_DOWN`, `RATE_LIMIT` | Retried; never written down, never shown |
| `OURS` | `INVALID_ACCESS_TOKEN`, `MISSING_FIELDS` | Logged loudly; never shown to the user |
| `UNKNOWN` | anything new | Retried and recorded, **never guessed at** |

Guessing that an unknown code means "sign in again" would send people through a flow that cannot
fix whatever it was.

`NO_ACCOUNTS` is deliberately worded apart from the rest of `ENDED`: "we cannot read accounts from
this bank" and "you withdrew access" are different sentences, and telling someone the second when
the first is true is simply wrong.

## The webhook endpoint

This is the only route in the app with no login in front of it. Without a signature check the URL
is a button that marks a stranger's bank broken, or makes the app go and fetch on command.

| Check | Why |
| --- | --- |
| **ES256 pinned**, not read from the token | A verifier that trusts a token's own `alg` accepts `none` |
| **Body hash over the exact bytes received**, compared constant-time | A real header replayed over a different body would otherwise pass; an early-exit compare leaks where it stopped |
| **Five-minute window, in both directions** | One-sided lets a token dated next year replay for ever |

The body is taken as raw bytes rather than a parsed object, because the signature covers a hash of
exactly those bytes — letting the framework parse and re-serialise it changes the whitespace and
breaks every signature.

**Everything answers 200, including rejections.** The provider retries on anything else, and a
webhook this app cannot use will not become usable on the fourth attempt — while a 401 would tell
whoever is probing that they found the right URL and only missed the signature.

Keys are fetched by id and cached, because the provider rotates them and a key pinned in config
starts rejecting real webhooks the day it does. Misses are cached briefly so made-up key ids
cannot be used to drive outbound calls.

## Reconnection

Through the provider's update mode, which reuses the existing item: the account history, the
categories and the retailer rules all survive. Sending the user through the ordinary flow would
create a second item and leave them with every account twice.

**The provider sends no webhook when update mode succeeds.** An error recorded earlier would
therefore sit there for ever, telling the user to fix what they had just fixed. So the stored
error is cleared in two places: explicitly by the reconnect endpoint, and by the next successful
sync — which is where most recoveries are actually noticed.

## What it deliberately does not do

Nothing is hidden while a connection is down. Everything already imported keeps working; it is
labelled with how old it is. Hiding the figures would punish the user for the bank's behaviour,
and showing them undated is the lie this set out to fix.

The date appears **only** when the data is not current. A date on every number is noise, and noise
is how a date stops being read.
