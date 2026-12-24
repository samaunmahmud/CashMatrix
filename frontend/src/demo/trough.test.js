import { describe, expect, it } from "vitest";
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { assess, movable, observe, quantile, wilson } from "./trough";

/**
 * The deterministic half of the trough forecast, against the same fixture the backend reads.
 *
 * Only the deterministic half is shared, and deliberately so: Java's random generator and this
 * one are different generators, so the simulated percentages agree only to within Monte Carlo
 * error. Pinning them to each other would be pretending to an agreement that does not exist. The
 * expected values below came from numpy and statsmodels, not from either implementation.
 */
// Resolved from this file rather than the working directory, which the linter rightly will not
// let a browser bundle reach for.
const FILE = fileURLToPath(new URL("../../../backend/src/test/resources/trough-example.json", import.meta.url));
const example = JSON.parse(readFileSync(FILE, "utf8"));

describe("quantiles", () => {
  it.each(example.quantiles.cases.map((c) => [c.share, c.value]))("p%s is %s", (share, value) => {
    expect(quantile(example.quantiles.sorted, share)).toBeCloseTo(value, 12);
  });

  it("is not a number for an empty list rather than zero", () => {
    expect(quantile([], 0.5)).toBeNaN();
    expect(quantile([7], 0.95)).toBe(7);
  });
});

describe("the interval round the chance", () => {
  it.each(example.wilson.cases.map((c) => [`${c.hits}/${c.trials}`, c]))("%s", (_name, c) => {
    const [low, high] = wilson(c.hits, c.trials);
    expect(low).toBeCloseTo(c.low, 10);
    expect(high).toBeCloseTo(c.high, 10);
    // Subtracting two nearly equal numbers leaves a speck instead of nothing, and a chance shown
    // as 0.00000000000001% is no better than a wrong one.
    if (c.lowIsExactlyZero) expect(low).toBe(0);
    if (c.highIsExactlyOne) expect(high).toBe(1);
  });

  it("admits it knows nothing when there were no trials", () => {
    expect(wilson(0, 0)).toEqual([0, 1]);
  });
});

describe("totalling spending into days", () => {
  it("counts the days with nothing on them, because they are the point", () => {
    const c = example.observe;
    const result = observe(c.spends, c.from, c.to);

    expect(result.perDay).toEqual(c.perDay);
    expect(result.mean).toBeCloseTo(c.mean, 9);
    expect(result.median).toBeCloseTo(c.median, 9);
    expect(result.quiet).toBe(c.quiet);
  });

  it("adds several charges on one day together", () => {
    expect(observe([{ on: "2026-01-01", amount: 12.5 }, { on: "2026-01-01", amount: 7.5 }], "2026-01-01", "2026-01-01").perDay)
      .toEqual([20]);
  });

  it("does not let a refund count as negative spending", () => {
    // Money coming back is income as far as the balance goes, and letting it subtract here would
    // quietly cancel out a real day's spending.
    const withRefund = [{ on: "2026-01-01", amount: 30 }, { on: "2026-01-02", amount: -40 }, { on: "2026-01-03", amount: 10 }];

    expect(observe(withRefund, "2026-01-01", "2026-01-03").perDay).toEqual([30, 0, 10]);
  });

  it("says when the record is too short to draw from", () => {
    const daily = (from, days) => Array.from({ length: days }, (_, i) => ({
      on: new Date(Date.parse(`${from}T00:00:00Z`) + i * 86400000).toISOString().slice(0, 10),
      amount: 20,
    }));

    expect(observe(daily("2026-01-01", 20), "2026-01-01", "2026-01-20").enough).toBe(false);
    expect(observe(daily("2026-01-01", 28), "2026-01-01", "2026-01-28").enough).toBe(true);
  });

  it("will not draw from a long window holding almost no purchases", () => {
    // Four months with four purchases passes any test of length and carries almost no information.
    const sparse = [0, 30, 60, 90].map((offset) => ({
      on: new Date(Date.UTC(2026, 0, 1 + offset)).toISOString().slice(0, 10),
      amount: 200,
    }));

    const result = observe(sparse, "2026-01-01", "2026-04-30");

    expect(result.spendingDays).toBe(4);
    expect(result.enough).toBe(false);
  });

  it("cuts the window back to the day spending actually starts", () => {
    // Asking for 120 days of record from an account that has 30 would otherwise pad the other 90
    // with zeros, saying the person spent nothing for three months. That is worse than no record.
    const spends = Array.from({ length: 30 }, (_, i) => ({
      on: new Date(Date.UTC(2026, 3, 1 + i)).toISOString().slice(0, 10),
      amount: 20,
    }));

    const result = observe(spends, "2026-01-01", "2026-04-30");

    expect(result.days).toBe(30);
    expect(result.from).toBe("2026-04-01");
    expect(result.quiet).toBe(0);
    // Padded to 120 days the mean would have read 5, a quarter of the truth.
    expect(result.mean).toBeCloseTo(20, 9);
  });

  it("still counts a quiet day inside the record, because that one is real", () => {
    const result = observe([{ on: "2026-01-03", amount: 20 }, { on: "2026-01-09", amount: 20 }], "2026-01-01", "2026-01-10");

    expect(result.from).toBe("2026-01-03");
    expect(result.days).toBe(8);
    expect(result.quiet).toBe(6);
  });

  it("treats a record holding nothing but a refund as no record at all", () => {
    expect(observe([{ on: "2026-01-01", amount: -40 }], "2026-01-01", "2026-01-01").days).toBe(0);
  });
});

describe("which bills can be moved", () => {
  it.each(example.movable.fixed)("%s is reported but never suggested", (name) => {
    expect(movable(name)).toBe(false);
  });

  it.each(example.movable.movable)("%s is the sort you can ask to move", (name) => {
    expect(movable(name)).toBe(true);
  });

  it("will not offer to move a bill with no name", () => {
    expect(movable(null)).toBe(false);
    expect(movable("   ")).toBe(false);
  });
});

describe("when nothing is left to chance", () => {
  it("gives the certain answer as certain rather than dressing it up with an interval", () => {
    const c = example.certain;
    const nothing = observe([], "2026-09-01", "2026-12-23");

    const risk = assess(c.balance, c.changes, nothing, c.from, c.to, 42);

    expect(risk.certain).toBe(c.certain);
    expect(risk.chanceUnder).toBe(c.chanceUnder);
    expect(risk.middleTrough).toBeCloseTo(c.middleTrough, 9);
    expect(risk.firstUnderDay).toBe(c.firstUnderDay);
    expect(risk.runs).toBe(c.runs);
  });

  it("reports today's balance and nothing else for a window with no days in it", () => {
    const risk = assess(250, [], observe([], "2026-09-01", "2026-12-23"), "2026-12-24", "2026-12-24", 42);

    expect(risk.middleTrough).toBe(250);
    expect(risk.certain).toBe(true);
    expect(risk.firstUnderDay).toBeNull();
  });
});

describe("the simulation", () => {
  const spending = () => {
    const spends = [];
    for (let day = 0; day < 90; day++) {
      if (day % 3 !== 0) spends.push({ on: new Date(Date.UTC(2026, 8, 25 + day)).toISOString().slice(0, 10), amount: 10 + (day % 7) * 4 });
    }
    return observe(spends, "2026-09-25", "2026-12-23");
  };

  it("gives the same answer twice for the same question", () => {
    // A figure about somebody's money should not move between page loads.
    const first = assess(400, [], spending(), "2026-12-24", "2027-01-21", 99);
    const second = assess(400, [], spending(), "2026-12-24", "2027-01-21", 99);

    expect(first).toEqual(second);
  });

  it("puts the bad case below the middle and the good case above it", () => {
    // This is the whole reason it exists: a single line through the average is beaten about half
    // the time, and nobody reading it can tell how much worse it gets.
    const risk = assess(400, [], spending(), "2026-12-24", "2027-01-21", 99);

    expect(risk.badTrough).toBeLessThan(risk.middleTrough);
    expect(risk.goodTrough).toBeGreaterThan(risk.middleTrough);
    expect(risk.certain).toBe(false);
    expect(risk.runs).toBe(4000);
  });
});
