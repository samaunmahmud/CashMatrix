// How likely the balance is to go under before payday. A port of the backend's
// service/trough/ package.
//
// One honest caveat about this port: the deterministic parts — totalling spending into days,
// the quantiles, the Wilson interval, which bills count as movable, and the certain-case path —
// are the same arithmetic and are checked against the same fixture as the backend. The simulated
// percentages are NOT identical, because Java's generator and this one are different generators.
// They agree to within Monte Carlo error, which is a couple of points at this many runs. The demo
// is here to show the shape of the answer, not to be the authority on it.

const MIN_DAYS = 28;
// And below this many days with something actually spent on them, the span does not matter. A
// four-month window holding four purchases passes any test of length and carries almost no
// information: resampling weeks out of it draws the same handful of days over and over, and the
// one-in-twenty case comes out of a single large purchase appearing several times in one run.
const MIN_SPENDING_DAYS = 14;
const RUNS = 4000;
const WORTH_SUGGESTING = 0.5;
const Z = 1.959963984540054;

const USUALLY_FIXED = [
  "rent", "mortgage", "loan", "repayment", "finance", "hp ", "hire purchase",
  "council tax", "tax", "hmrc", "child support", "maintenance", "court",
  "credit card", "card payment", "overdraft", "arrears",
];

/** Whether a bill is the sort somebody can usually just ask to have moved. */
export function movable(name) {
  if (!name || !name.trim()) return false;
  const text = ` ${name.toLowerCase()} `;
  return !USUALLY_FIXED.some((word) => text.includes(word));
}

/** A small seeded generator, so the same question gives the same answer twice. */
function generator(seed) {
  let state = seed >>> 0;
  return () => {
    state = (state + 0x6d2b79f5) >>> 0;
    let t = state;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

const DAY_MS = 86400000;
const dayNumber = (iso) => Math.round(Date.parse(`${iso}T00:00:00Z`) / DAY_MS);
const addDays = (iso, days) => new Date((dayNumber(iso) + days) * DAY_MS).toISOString().slice(0, 10);

/**
 * Everyday spending as one figure per calendar day, zeros included.
 *
 * The quiet days are the point: somebody who buys something on two days in five does not spend
 * every day, and averaging only the days they spent on predicts a trough that never arrives.
 */
export function observe(spends, from, to) {
  if (from > to) return { perDay: [], from, to, median: 0, mean: 0, quiet: 0, days: 0, enough: false };
  // The window is cut back to the day spending actually starts. Asking for 120 days of record from
  // an account that has 30 would otherwise pad the other 90 with zeros, which says the person spent
  // nothing for three months — worse than having no record at all, because it drags the average
  // down and lets a handful of real days be drawn over and over as though they were the pattern.
  const real = spends.filter((s) => s.amount > 0 && s.on <= to).map((s) => s.on).sort();
  if (real.length === 0) return { perDay: [], from, to, median: 0, mean: 0, quiet: 0, days: 0, enough: false };
  if (real[0] > from) from = real[0];
  const byDay = new Map();
  for (const spend of spends) {
    if (spend.on < from || spend.on > to) continue;
    byDay.set(spend.on, (byDay.get(spend.on) ?? 0) + Math.max(0, spend.amount));
  }
  const length = dayNumber(to) - dayNumber(from) + 1;
  const perDay = [];
  let quiet = 0;
  for (let i = 0; i < length; i++) {
    const amount = byDay.get(addDays(from, i)) ?? 0;
    perDay.push(amount);
    if (amount === 0) quiet++;
  }
  const sorted = [...perDay].sort((a, b) => a - b);
  const median = length === 0 ? 0
    : length % 2 === 1 ? sorted[(length - 1) / 2] : (sorted[length / 2 - 1] + sorted[length / 2]) / 2;
  const mean = perDay.reduce((sum, x) => sum + x, 0) / Math.max(1, length);
  return { perDay, from, to, median, mean, quiet, days: length,
    spendingDays: length - quiet, enough: length >= MIN_DAYS && length - quiet >= MIN_SPENDING_DAYS };
}

/** Draws a run of days in whole weeks, so the weekly rhythm survives. */
function resample(perDay, length, random) {
  const path = new Array(length).fill(0);
  if (perDay.length === 0) return path;
  const block = Math.min(7, perDay.length);
  let filled = 0;
  while (filled < length) {
    const start = Math.floor(random() * perDay.length);
    for (let i = 0; i < block && filled < length; i++) {
      // Wrap round rather than stopping short, so the newest days are drawn as often as the rest.
      path[filled++] = perDay[(start + i) % perDay.length];
    }
  }
  return path;
}

/** The value a given share of the way through a sorted list, interpolating between neighbours. */
export function quantile(sorted, share) {
  if (sorted.length === 0) return NaN;
  if (sorted.length === 1) return sorted[0];
  const position = share * (sorted.length - 1);
  const below = Math.floor(position);
  const above = Math.min(below + 1, sorted.length - 1);
  return sorted[below] + (position - below) * (sorted[above] - sorted[below]);
}

/** A Wilson score interval, with its ends pinned exactly rather than a speck away from them. */
export function wilson(hits, trials) {
  if (trials === 0) return [0, 1];
  const proportion = hits / trials;
  const denominator = 1 + (Z * Z) / trials;
  const centre = (proportion + (Z * Z) / (2 * trials)) / denominator;
  const spread = (Z * Math.sqrt((proportion * (1 - proportion)) / trials + (Z * Z) / (4 * trials * trials))) / denominator;
  return [
    hits === 0 ? 0 : Math.max(0, centre - spread),
    hits === trials ? 1 : Math.min(1, centre + spread),
  ];
}

/** Runs the balance forward many times. `changes` are `{ on, name, amount }`, bills negative. */
export function assess(balance, changes, observed, from, to, seed) {
  const length = dayNumber(to) - dayNumber(from);
  if (length <= 0) {
    return { chanceUnder: 0, low: 0, high: 0, middleTrough: balance, badTrough: balance, goodTrough: balance,
      likeliestDay: from, firstUnderDay: null, runs: 0, certain: true };
  }
  const known = new Array(length + 1).fill(0);
  for (const change of changes) {
    const day = dayNumber(change.on) - dayNumber(from);
    if (day >= 1 && day <= length) known[day] += change.amount;
  }

  // Nothing to draw from: the one line of known bills and income is the whole answer, and calling
  // it uncertain would be a lie.
  if (!observed.enough || observed.perDay.every((amount) => amount === 0)) {
    let running = balance;
    let lowest = balance;
    let lowestOn = from;
    let under = null;
    for (let day = 1; day <= length; day++) {
      running += known[day];
      if (running < lowest) { lowest = running; lowestOn = addDays(from, day); }
      if (under === null && running < 0) under = addDays(from, day);
    }
    const certainChance = under === null ? 0 : 1;
    return { chanceUnder: certainChance, low: certainChance, high: certainChance,
      middleTrough: lowest, badTrough: lowest, goodTrough: lowest,
      likeliestDay: lowestOn, firstUnderDay: under, runs: 0, certain: true };
  }

  const random = generator(seed);
  const troughs = [];
  const lowestOnDay = new Map();
  const firstUnder = [];
  let wentUnder = 0;

  for (let run = 0; run < RUNS; run++) {
    const spending = resample(observed.perDay, length, random);
    let running = balance;
    let lowest = balance;
    let lowestDay = 0;
    let under = -1;
    for (let day = 1; day <= length; day++) {
      running += known[day] - spending[day - 1];
      if (running < lowest) { lowest = running; lowestDay = day; }
      if (under < 0 && running < 0) under = day;
    }
    troughs.push(lowest);
    const on = addDays(from, lowestDay);
    lowestOnDay.set(on, (lowestOnDay.get(on) ?? 0) + 1);
    if (under >= 0) { wentUnder++; firstUnder.push(under); }
  }

  troughs.sort((a, b) => a - b);
  const [low, high] = wilson(wentUnder, RUNS);
  const likeliest = [...lowestOnDay.entries()].sort((a, b) => b[1] - a[1])[0]?.[0] ?? null;
  const sortedUnder = [...firstUnder].sort((a, b) => a - b);
  return {
    chanceUnder: wentUnder / RUNS, low, high,
    middleTrough: quantile(troughs, 0.5), badTrough: quantile(troughs, 0.05), goodTrough: quantile(troughs, 0.95),
    likeliestDay: likeliest,
    firstUnderDay: sortedUnder.length === 0 ? null : addDays(from, sortedUnder[Math.floor(sortedUnder.length / 2)]),
    runs: RUNS, certain: false,
  };
}

/**
 * What moving each bill before payday would do. The before and after run on the same seed, so the
 * difference between them is the move and not the dice.
 */
export function options(balance, changes, observed, from, to, payday, seed) {
  const now = assess(balance, changes, observed, from, to, seed);
  if (!payday || now.chanceUnder <= 0) return [];
  const after = addDays(payday, 1);
  const moves = [];

  for (const change of changes) {
    if (change.amount >= 0 || change.on >= after || change.on > to) continue;
    const moved = changes.map((other) => (other === change ? { ...change, on: after } : other));
    const then = assess(balance, moved, observed, from, to, seed);
    const share = now.chanceUnder <= 0 ? 0 : (now.chanceUnder - then.chanceUnder) / now.chanceUnder;
    moves.push({
      name: change.name,
      amount: -change.amount,
      due: change.on,
      moveTo: after,
      chanceNow: now.chanceUnder,
      chanceThen: then.chanceUnder,
      troughThen: then.middleTrough,
      helps: (now.chanceUnder - then.chanceUnder) * 100,
      share,
      movable: movable(change.name),
      suggested: movable(change.name) && share >= WORTH_SUGGESTING,
    });
  }

  moves.sort((a, b) => b.helps - a.helps || b.amount - a.amount);
  return moves;
}
