import { readFileSync } from "node:fs";
import { describe, expect, it } from "vitest";
import { cardCost, kindOf, monthsBefore, payDown } from "./cardCost";

const read = (name) => JSON.parse(readFileSync(new URL(`../../docs/card-cost/${name}`, import.meta.url), "utf8"));
const unpack = ([on, pence, name, category, ownTransfer]) => ({ on, pence, name, category, ownTransfer });

describe.each(["worked-example.json", "random-cases.json"])("%s", (file) => {
  // The expected answers come from tools/card_cost_reference.py, which the API is held to as well.
  it.each(read(file).map((one) => [one.name, one]))("%s", (_, one) => {
    expect(cardCost(one.lines.map(unpack), one.balance, one.today, one.terms)).toEqual(one.expected);
  });
});

it("doesn't take a shop for a cost because of its name", () => {
  const kind = (name, category = null, pence = 500) => kindOf({ name, category, pence, ownTransfer: false });
  expect(kind("TfL Travel Charge")).toBe("SPENDING");
  expect(kind("Pinterest Ads")).toBe("SPENDING");
  expect(kind("Special Interest Books", "Shopping")).toBe("SPENDING");
  expect(kind("PURCHASE INTEREST")).toBe("INTEREST");
  expect(kind("Amazon.co.uk", null, -500)).toBe("CREDIT");
});

it("counts months back from the end of a month without losing days", () => {
  expect(monthsBefore("2027-03-31", 1)).toBe("2027-02-28");
  expect(monthsBefore("2028-03-31", 1)).toBe("2028-02-29");
  expect(monthsBefore("2027-01-15", 18)).toBe("2025-07-15");
});

it("can't be pushed outside its range by a rate that moves between the two ends", () => {
  // The screen says "between X and Y". This looks for a mix of rates that would make that untrue.
  let seed = 7;
  const random = () => (seed = (seed * 48271) % 2147483647) / 2147483647;
  const between = (low, high) => low + Math.floor(random() * (high - low + 1));
  let cleared = 0;
  for (let i = 0; i < 5000; i++) {
    const balance = between(1_000, 800_000);
    const low = between(0, 40_000);
    const high = low + between(0, 15_000);
    const terms = { basisPoints: between(100, 300), floor: between(500, 2_500) };
    const payment = between(1_000, 40_000);
    const share = (amount, part, whole) => Math.floor((amount * part + whole / 2) / whole);
    const pay = i % 2 ? () => payment : (owed, interest) => Math.max(terms.floor, interest + share(owed, terms.basisPoints, 10_000));
    const [best, worst] = [payDown(balance, low, pay), payDown(balance, high, pay)];

    let [owed, cost, months] = [balance, 0, 0];
    while (owed > 0 && months < 1200) {
      const interest = share(owed, between(low, high), 1_000_000);
      owed += interest - Math.min(owed + interest, pay(owed, interest));
      cost += interest;
      months++;
    }
    if (owed === 0) {
      cleared++;
      expect(best.months).not.toBeNull();
      expect(months).toBeGreaterThanOrEqual(best.months);
      expect(cost).toBeGreaterThanOrEqual(best.interest);
    } else {
      expect(worst.months).toBeNull();
    }
    if (worst.months != null) {
      expect(months).toBeLessThanOrEqual(worst.months);
      expect(cost).toBeLessThanOrEqual(worst.interest);
    }
  }
  expect(cleared).toBeGreaterThan(2500); // or the search proved nothing
});
