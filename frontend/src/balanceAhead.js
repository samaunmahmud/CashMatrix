import { parseISO } from "./dates";

const DAY = 86_400_000;

/** Whole days from one ISO date to another. */
export const daysBetween = (from, to) => Math.round((parseISO(to) - parseISO(from)) / DAY);

/**
 * The forecast as chart coordinates: x from 0 to 100 over the days, y from 0 (top) to 100. Zero is always
 * inside the range, so a balance heading below it can be seen crossing the line.
 */
export function chartPoints(days) {
  const values = days.map((d) => d.balance);
  const max = Math.max(...values, 0);
  const min = Math.min(...values, 0);
  const span = max - min || 1;
  const y = (value) => ((max - value) / span) * 100;
  const last = Math.max(days.length - 1, 1);
  return { points: days.map((d, i) => ({ ...d, x: (i / last) * 100, y: y(d.balance) })), zero: y(0) };
}

/** A line that holds each day's balance and steps at midnight, since money moves on a day, not between days. */
export function stepPath(points) {
  return points.map((p, i) => (i === 0 ? `M${p.x},${p.y}` : `H${p.x}V${p.y}`)).join("");
}
