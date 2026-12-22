import { parseISO } from "./dates";

const DAY = 86_400_000;

/** Whole days from one ISO date to another. */
export const daysBetween = (from, to) => Math.round((parseISO(to) - parseISO(from)) / DAY);

/**
 * Heights as a percentage of the chart, on one scale for every list given, so a balance can be compared
 * with what it was. Zero is always inside the range: a balance below it hangs under the line.
 */
export function stripeScale(...lists) {
  const values = lists.flat().map((d) => d.balance);
  const max = Math.max(...values, 0);
  const min = Math.min(...values, 0);
  const span = max - min || 1;
  return { zero: (Math.abs(min) / span) * 100, height: (value) => (Math.abs(value) / span) * 100 };
}

// Four hand-drawn stripes in a 100 x 100 box: wide at the root, bowed, tapering to a point.
const STRIPES = [
  "M8 100C16 70 14 34 46 0C70 30 96 66 90 100Z",
  "M12 100C2 72 28 36 62 0C66 32 88 64 92 100Z",
  "M6 100C22 74 30 30 40 0C78 34 84 72 94 100Z",
  "M10 100C10 66 40 40 56 0C60 36 98 70 88 100Z",
];

/** No two neighbours the same, and always the same stripe for the same place. */
export const stripeShape = (index) => STRIPES[(index + Math.floor(index / 3) * 2) % STRIPES.length];

/**
 * What buying something does to the forecast. It is affordable from the first day after which the
 * balance never drops below the price: bills, wages and everyday spending are already in it.
 * @returns {{days: object[], safeToSpend: number, buyFrom: string|null, most: number}}
 *   buyFrom is today when it can be bought now, a later date when it has to wait, or null when it
 *   doesn't fit in the forecast at all; most is the largest price that does.
 */
export function afterBuying(forecast, price) {
  let lowestLater = Infinity;
  let buyFrom = null;
  let most = 0;
  for (const day of [...forecast.days].reverse()) {
    lowestLater = Math.min(lowestLater, day.balance);
    most = Math.max(most, lowestLater);
    if (lowestLater >= price) buyFrom = day.date;
  }
  const paidOn = buyFrom ?? forecast.days[0].date;
  return {
    days: forecast.days.map((day) => (day.date < paidOn ? day : { ...day, balance: Math.round((day.balance - price) * 100) / 100 })),
    safeToSpend: Math.round((forecast.safeToSpend - price) * 100) / 100,
    buyFrom,
    most,
  };
}

/** A price as typed: "£1,250.50" is 1250.5; nothing usable is null. */
export function parsePrice(text) {
  const cleaned = text.replace(/[£$€,\s]/g, "");
  if (!/^\d+(\.\d{0,2})?$/.test(cleaned)) return null;
  return Number(cleaned) || null;
}
