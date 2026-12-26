/**
 * Money moved between two of the user's own accounts.
 *
 * The API finds these for real accounts (TransferMatcher.java). This is the same
 * rules in JavaScript, for the browser demo, which has no server to ask. Both are
 * held to the worked example and the random cases in docs/transfers/, so the two
 * cannot quietly drift apart — see transfers.test.js.
 *
 * Amounts follow Plaid: money out of an account is positive, money in is negative.
 */

export const WINDOW_DAYS = 4;
const GAP_POINTS = [40, 30, 20, 10, 5];
const HINT_ONE_LEG = 30;
const HINT_BOTH_LEGS = 40;
const CARD_PAYMENT_SHAPE = 10;
const AMBIGUITY_PENALTY = 30;
const HIGH = 60;
const MEDIUM = 35;

const OUT_HINTS = ["TRANSFER_OUT", "LOAN_PAYMENTS_CREDIT_CARD_PAYMENT"];
const IN_HINTS = ["TRANSFER_IN", "LOAN_PAYMENTS_CREDIT_CARD_PAYMENT"];

/** Whole pence, so two amounts can be compared without floating point getting in the way. */
const pence = (amount) => Math.round(Number(amount) * 100);
const dayNumber = (date) => Math.round(Date.parse(`${date}T00:00:00Z`) / 86400000);
const gapOf = (out, inn) => Math.abs(dayNumber(inn.date) - dayNumber(out.date));

const hasHint = (category, hints) =>
  Boolean(category) && hints.some((hint) => String(category).trim().toUpperCase().startsWith(hint));

/** The hard rules: every one must hold before a pair exists at all. */
export function eligible(out, inn) {
  if (out.accountId === inn.accountId) return false;
  if ((out.currency ?? "GBP") !== (inn.currency ?? "GBP")) return false;
  if (pence(out.amount) !== -pence(inn.amount)) return false;
  return gapOf(out, inn) <= WINDOW_DAYS;
}

export function score(out, inn, ambiguous) {
  let points = GAP_POINTS[gapOf(out, inn)];
  const hints = (hasHint(out.category, OUT_HINTS) ? 1 : 0) + (hasHint(inn.category, IN_HINTS) ? 1 : 0);
  if (hints === 2) points += HINT_BOTH_LEGS;
  else if (hints === 1) points += HINT_ONE_LEG;
  if (out.accountType === "depository" && inn.accountType === "credit") points += CARD_PAYMENT_SHAPE;
  if (ambiguous) points -= AMBIGUITY_PENALTY;
  return points;
}

const confidenceOf = (points) => (points >= HIGH ? "HIGH" : points >= MEDIUM ? "MEDIUM" : "LOW");

/** Every pairing of eligible legs, as index pairs. A group is one exact amount, so it stays small. */
function allMatchings(outs, ins) {
  const results = [];
  const walk = (i, used, acc) => {
    if (i === outs.length) {
      results.push([...acc]);
      return;
    }
    walk(i + 1, used, acc); // leave this outgoing leg unmatched
    for (let j = 0; j < ins.length; j++) {
      if (!used.has(j) && eligible(outs[i], ins[j])) {
        acc.push([i, j]);
        used.add(j);
        walk(i + 1, used, acc);
        used.delete(j);
        acc.pop();
      }
    }
  };
  walk(0, new Set(), []);
  return results;
}

/**
 * The pieces of one group whose legs could pair with each other. Legs further apart
 * than the window share no candidate, so each piece is solved on its own: without this
 * a transfer of the same round amount every month puts years of legs in one search.
 */
function components(outs, ins) {
  const parent = [...Array(outs.length + ins.length).keys()];
  const find = (x) => {
    while (parent[x] !== x) {
      parent[x] = parent[parent[x]];
      x = parent[x];
    }
    return x;
  };
  const union = (a, b) => {
    const [ra, rb] = [find(a), find(b)];
    if (ra !== rb) parent[ra] = rb;
  };
  outs.forEach((out, i) => ins.forEach((inn, j) => {
    if (eligible(out, inn)) union(i, outs.length + j);
  }));

  const parts = new Map();
  const part = (root) => {
    if (!parts.has(root)) parts.set(root, { outs: [], ins: [] });
    return parts.get(root);
  };
  outs.forEach((_, i) => part(find(i)).outs.push(i));
  ins.forEach((_, j) => part(find(outs.length + j)).ins.push(j));
  return [...parts.values()].filter((p) => p.outs.length && p.ins.length);
}

/** Most pairs, then the smallest total date gap, then the smallest list of ids. */
function bestMatching(outs, ins) {
  let best = [];
  let bestKey = null;
  for (const candidate of allMatchings(outs, ins)) {
    const gap = candidate.reduce((sum, [i, j]) => sum + gapOf(outs[i], ins[j]), 0);
    const ids = candidate
      .map(([i, j]) => [outs[i].id, ins[j].id])
      .sort((a, b) => a[0] - b[0] || a[1] - b[1]);
    const key = [-candidate.length, gap, ...ids.flat()];
    if (bestKey === null || compare(key, bestKey) < 0) {
      best = candidate;
      bestKey = key;
    }
  }
  return best;
}

function compare(a, b) {
  for (let i = 0; i < Math.min(a.length, b.length); i++) {
    if (a[i] !== b[i]) return a[i] < b[i] ? -1 : 1;
  }
  return a.length - b.length;
}

const byDateThenId = (a, b) => (a.date < b.date ? -1 : a.date > b.date ? 1 : a.id - b.id);

/**
 * @param legs transactions as {id, accountId, accountType, currency, amount, date, category}
 * @returns the pairs found, ordered by outgoing then incoming id
 */
export function matchTransfers(legs) {
  const groups = new Map();
  for (const leg of legs) {
    if (!pence(leg.amount)) continue;
    const key = `${leg.currency ?? "GBP"} ${Math.abs(pence(leg.amount))}`;
    if (!groups.has(key)) groups.set(key, []);
    groups.get(key).push(leg);
  }

  const pairs = [];
  for (const group of groups.values()) {
    const outs = group.filter((leg) => pence(leg.amount) > 0).sort(byDateThenId);
    const ins = group.filter((leg) => pence(leg.amount) < 0).sort(byDateThenId);
    if (!outs.length || !ins.length) continue;

    const chosen = components(outs, ins).flatMap(({ outs: outPart, ins: inPart }) =>
      bestMatching(outPart.map((i) => outs[i]), inPart.map((j) => ins[j]))
        .map(([i, j]) => [outPart[i], inPart[j]]));

    for (const [i, j] of chosen) {
      const out = outs[i];
      const inn = ins[j];
      const gapDays = gapOf(out, inn);
      // Ambiguous when another leg is an equally close candidate for either side.
      const ambiguous =
        ins.some((other, k) => k !== j && eligible(out, other) && gapOf(out, other) === gapDays) ||
        outs.some((other, k) => k !== i && eligible(other, inn) && gapOf(other, inn) === gapDays);
      const points = score(out, inn, ambiguous);
      const confidence = confidenceOf(points);
      pairs.push({
        outgoingId: out.id,
        incomingId: inn.id,
        gapDays,
        points,
        confidence,
        ambiguous,
        linked: confidence !== "LOW" && !ambiguous,
      });
    }
  }
  return pairs.sort((a, b) => a.outgoingId - b.outgoingId || a.incomingId - b.incomingId);
}

/** The transaction ids to leave out of a total covering exactly these accounts.
 *  Both ends of a move must be inside it: money swept into savings really did
 *  leave the current account. */
export function excludedIds(transfers, accountIds) {
  const scope = new Set(accountIds);
  const excluded = new Set();
  for (const transfer of transfers) {
    if (transfer.status !== "LINKED") continue;
    if (scope.has(transfer.out.accountId) && scope.has(transfer.in.accountId)) {
      excluded.add(transfer.out.transactionId);
      excluded.add(transfer.in.transactionId);
    }
  }
  return excluded;
}

/** Every transaction that is one half of a transfer the app is counting as one. */
export const transferLegIds = (transfers) =>
  new Set(
    transfers
      .filter((transfer) => transfer.status === "LINKED")
      .flatMap((transfer) => [transfer.out.transactionId, transfer.in.transactionId])
  );

/** What the card at the top of the list says. */
export function summarise(transfers) {
  const linked = transfers.filter((transfer) => transfer.status === "LINKED");
  const toReview = transfers.filter((transfer) => transfer.status === "SUGGESTED");
  return {
    linkedCount: linked.length,
    reviewCount: toReview.length,
    currency: transfers[0]?.currency ?? "GBP",
    toReview,
    linked,
  };
}
