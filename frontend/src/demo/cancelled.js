// Whether the money actually stopped after a cancellation. A port of the backend's
// service/cancelled/StillCharging.java.
//
// The distinction the whole thing rests on: a charge after a cancellation date is not
// automatically wrong. What decides it is which period the charge pays for, and that turns on
// whether the subscription bills in advance or in arrears -- which nothing in the amounts reveals,
// so it is asked for rather than guessed.

const GREY_DAYS = 5;
const SAME_AMOUNT = 0.02;
const DAY_MS = 86400000;

const dayNumber = (iso) => Math.round(Date.parse(`${iso}T00:00:00Z`) / DAY_MS);
const addDays = (iso, days) => new Date((dayNumber(iso) + days) * DAY_MS).toISOString().slice(0, 10);
const between = (from, to) => dayNumber(to) - dayNumber(from);
const money = (amount) => amount.toFixed(2);

/** The first day a charge on this date pays for. */
export function coversFrom(subscription, charged) {
  const cycle = Math.max(1, subscription.daysBetween);
  return subscription.billsInAdvance ? charged : addDays(charged, -cycle);
}

/** The day after the last one a charge on this date pays for. */
export function coversUntil(subscription, charged) {
  const cycle = Math.max(1, subscription.daysBetween);
  return subscription.billsInAdvance ? addDays(charged, cycle) : charged;
}

/** Whether a charge is this subscription rather than something else from the same shop. */
function looksLikeIt(charge, subscription) {
  return (
    Math.abs(charge.amount - subscription.usualAmount) <= SAME_AMOUNT ||
    (charge.description && subscription.name && charge.description.toLowerCase().includes(subscription.name.toLowerCase()))
  );
}

/** Judges every charge that arrived on or after a cancellation. */
export function read(subscription, cancellation, after) {
  const judged = [];
  let finalTaken = false;

  for (const charge of after
    .filter((c) => c.on >= cancellation.on)
    .filter((c) => looksLikeIt(c, subscription))
    .sort((a, b) => a.on.localeCompare(b.on))) {
    const from = coversFrom(subscription, charge.on);
    const until = coversUntil(subscription, charge.on);
    const daysAfter = between(cancellation.on, charge.on);

    // Billed for the period just gone, all of it before the cancellation: time used, and owed.
    if (until <= cancellation.on) {
      judged.push({ charge, verdict: 'FOR_TIME_YOU_USED', coversFrom: from, coversUntil: until,
        why: `Pays for ${from} to ${until}, which you used before cancelling on ${cancellation.on}. This one is owed.` });
      continue;
    }

    if (!finalTaken && cancellation.finalExpected != null && Math.abs(charge.amount - cancellation.finalExpected) <= SAME_AMOUNT) {
      finalTaken = true;
      judged.push({ charge, verdict: 'FINAL_AS_AGREED', coversFrom: from, coversUntil: until,
        why: `The final charge of ${money(cancellation.finalExpected)} you were told to expect.` });
      continue;
    }

    // A period straddling the cancellation: part used, part not, and the split depends on terms
    // nothing here has seen.
    if (from < cancellation.on) {
      const used = between(from, cancellation.on);
      const total = Math.max(1, between(from, until));
      judged.push({ charge, verdict: 'WORTH_ASKING', coversFrom: from, coversUntil: until,
        why: `Pays for ${from} to ${until}, and you cancelled part way through it: ${used} of those ${total} days were used. Whether the rest is refundable depends on their terms.` });
      continue;
    }

    if (daysAfter <= GREY_DAYS) {
      judged.push({ charge, verdict: 'WORTH_ASKING', coversFrom: from, coversUntil: until,
        why: `Landed ${daysAfter} ${daysAfter === 1 ? 'day' : 'days'} after you cancelled. A cancellation can take a few days to work through a billing system, so this is worth asking about rather than being plainly wrong.` });
      continue;
    }

    judged.push({ charge, verdict: 'AFTER_CANCELLING', coversFrom: from, coversUntil: until,
      why: `Pays for ${from} to ${until}, which starts ${daysAfter} days after you cancelled. None of it is time you used.` });
  }

  const sum = (verdict) => judged.filter((j) => j.verdict === verdict).reduce((total, j) => total + j.charge.amount, 0);
  const owed = Math.round(sum('AFTER_CANCELLING') * 100) / 100;
  const arguable = Math.round(sum('WORTH_ASKING') * 100) / 100;
  const wrongCount = judged.filter((j) => j.verdict === 'AFTER_CANCELLING').length;
  const arguableCount = judged.filter((j) => j.verdict === 'WORTH_ASKING').length;

  let summary;
  if (judged.length === 0) {
    summary = `Nothing from ${subscription.name} has come out since you cancelled on ${cancellation.on}. That is what should happen.`;
  } else if (wrongCount === 0 && arguableCount === 0) {
    summary = 'Everything that has come out since you cancelled pays for time you used. Nothing is wrong here.';
  } else {
    const parts = [];
    if (wrongCount > 0) parts.push(`${wrongCount} ${wrongCount === 1 ? 'charge' : 'charges'} worth ${money(owed)} for time entirely after you cancelled`);
    if (arguableCount > 0) parts.push(`${arguableCount} ${arguableCount === 1 ? 'charge' : 'charges'} worth ${money(arguable)} worth asking about`);
    summary = `${subscription.name}: ${parts.join(', and ')}.`;
  }

  return { charges: judged, owed, arguable, wrongCount, arguableCount, summary,
    limitation:
      'This is what the bank feed shows, which settles whether the money moved and not whether it was owed. ' +
      'What a charge pays for depends on whether this subscription bills for the month ahead or the month just ' +
      'gone, and that is taken from what you told us rather than worked out. What is left is a question for the ' +
      'company with the dates attached, not a finding against them: only their records show what your cancellation ' +
      'reached and when.' };
}
