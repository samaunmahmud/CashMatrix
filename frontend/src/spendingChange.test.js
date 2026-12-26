import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { describe, expect, it } from "vitest";
import { byBiggestMove, explain, split, usualSwing } from "./spendingChange";

// The same worked example the backend's SpendingChangeFixtureTest uses, and the same figures:
// `tools/spending_change_reference.py` works them out from the published formulae, so neither implementation
// is marking its own homework.
const FIXTURES = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "../../docs/spending-change");

const rows = (name) => {
  const lines = fs
    .readFileSync(path.join(FIXTURES, name), "utf8")
    .split("\n")
    .filter((line) => line.trim() && !line.startsWith("#"));
  const header = lines[0].split(",").map((h) => h.trim());
  return lines.slice(1).map((line) => Object.fromEntries(line.split(",").map((value, i) => [header[i], value.trim()])));
};

const EXPECTED = Object.fromEntries(
  fs
    .readFileSync(path.join(FIXTURES, "expected.properties"), "utf8")
    .split("\n")
    .filter((line) => line.trim() && !line.startsWith("#"))
    .map((line) => {
      const at = line.indexOf("=");
      return [line.slice(0, at).trim(), line.slice(at + 1).trim()];
    }),
);

const BEFORE = EXPECTED.before;
const AFTER = EXPECTED.after;

function breakdowns() {
  const periods = new Map(); // casefolded category -> { name, [month]: { payments, total } }
  for (const row of rows("transactions.csv")) {
    const amount = Number(row.amount);
    if (amount <= 0) continue; // money arriving is not spending
    const month = row.date.slice(0, 7);
    if (month !== BEFORE && month !== AFTER) continue;
    const key = row.category.toLowerCase();
    const entry = periods.get(key) ?? { name: row.category, [BEFORE]: { payments: 0, total: 0 }, [AFTER]: { payments: 0, total: 0 } };
    entry[month].payments += 1;
    entry[month].total = Math.round((entry[month].total + amount) * 100) / 100;
    periods.set(key, entry);
  }

  const history = new Map();
  for (const row of rows("history.csv")) {
    const key = row.category.toLowerCase();
    history.set(key, [...(history.get(key) ?? []), { month: row.month, total: Number(row.total) }]);
  }

  const splits = [];
  for (const [key, entry] of periods) {
    const earlier = (history.get(key) ?? [])
      .sort((a, b) => a.month.localeCompare(b.month))
      .map((m) => m.total);
    // The usual swing is measured over the earlier months plus the first of the two being compared.
    splits.push(split(entry.name, entry[BEFORE], entry[AFTER], usualSwing([...earlier, entry[BEFORE].total])));
  }
  return byBiggestMove(splits);
}

describe("the spending-change breakdown against an independent reference", () => {
  const splits = breakdowns();

  it("breaks every category down the way the reference does", () => {
    expect(splits).toHaveLength(Number(EXPECTED["categories.count"]));
    splits.forEach((breakdown, i) => {
      const key = `categories.${i}`;
      expect(breakdown.category, key).toBe(EXPECTED[`${key}.category`]);
      expect(String(breakdown.paymentsBefore)).toBe(EXPECTED[`${key}.paymentsBefore`]);
      expect(breakdown.totalBefore.toFixed(2)).toBe(EXPECTED[`${key}.totalBefore`]);
      expect(String(breakdown.paymentsAfter)).toBe(EXPECTED[`${key}.paymentsAfter`]);
      expect(breakdown.totalAfter.toFixed(2)).toBe(EXPECTED[`${key}.totalAfter`]);
      expect(breakdown.change.toFixed(2), `${key} change`).toBe(EXPECTED[`${key}.change`]);
      expect(breakdown.howOften.toFixed(2), `${key} howOften`).toBe(EXPECTED[`${key}.howOften`]);
      expect(breakdown.howMuch.toFixed(2), `${key} howMuch`).toBe(EXPECTED[`${key}.howMuch`]);
      expect(breakdown.cause, `${key} cause`).toBe(EXPECTED[`${key}.cause`]);
      expect(breakdown.usualSwing == null ? "none" : breakdown.usualSwing.toFixed(2)).toBe(EXPECTED[`${key}.usualSwing`]);
      expect(String(breakdown.unusual)).toBe(EXPECTED[`${key}.unusual`]);
    });
  });

  it("accounts for the whole change, category by category and overall", () => {
    for (const breakdown of splits) {
      expect(Math.round((breakdown.howOften + breakdown.howMuch) * 100) / 100, breakdown.category).toBe(breakdown.change);
    }
    const total = (of) => Math.round(splits.reduce((sum, b) => sum + of(b), 0) * 100) / 100;
    expect(total((b) => b.change).toFixed(2)).toBe(EXPECTED["totals.change"]);
    expect(total((b) => b.howOften).toFixed(2)).toBe(EXPECTED["totals.howOften"]);
    expect(total((b) => b.howMuch).toFixed(2)).toBe(EXPECTED["totals.howMuch"]);
  });
});

describe("the two effects", () => {
  it("always add up to the change, whatever the shape of the months", () => {
    // The one property the whole thing rests on.
    let seed = 20261226;
    const random = (n) => {
      seed = (seed * 1103515245 + 12345) % 2147483648;
      return seed % n;
    };
    for (let i = 0; i < 20000; i += 1) {
      const before = { payments: random(40), total: 0 };
      const after = { payments: random(40), total: 0 };
      before.total = before.payments === 0 ? 0 : random(500000) / 100;
      after.total = after.payments === 0 ? 0 : random(500000) / 100;
      const breakdown = split("Anything", before, after);
      expect(Math.round((breakdown.howOften + breakdown.howMuch) * 100) / 100).toBe(breakdown.change);
    }
  });

  it("read as a sentence about payments, not about effects", () => {
    const money = (amount) => `£${amount.toFixed(2)}`;
    const groceries = split("Groceries", { payments: 4, total: 220 }, { payments: 5, total: 309.25 });
    expect(explain(groceries, money)).toBe("Mostly how often: 1 payment more than last month.");

    const eatingOut = split("Eating out", { payments: 2, total: 75 }, { payments: 2, total: 98.75 });
    expect(explain(eatingOut, money)).toBe("Mostly how much: the same sort of number of payments, £11.88 more each.");

    const transport = split("Transport", { payments: 4, total: 72 }, { payments: 2, total: 54.4 });
    expect(explain(transport, money)).toBe("Both: 2 payments fewer, and £9.20 more each.");

    expect(explain(split("Holiday", { payments: 0, total: 0 }, { payments: 1, total: 310 }), money))
      .toBe("New this month: 1 payment, £310.00 in total.");
    expect(explain(split("Gym", { payments: 1, total: 32 }, { payments: 0, total: 0 }), money))
      .toBe("Nothing this month, after £32.00 last month.");
    expect(explain(split("Nothing", { payments: 0, total: 0 }, { payments: 0, total: 0 }), money)).toBe("No change.");
  });
});
