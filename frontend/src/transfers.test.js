import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { describe, expect, it } from "vitest";
import { excludedIds, matchTransfers, summarise, transferLegIds } from "./transfers";

const fixture = (name) =>
  JSON.parse(readFileSync(fileURLToPath(new URL(`../../docs/transfers/${name}`, import.meta.url)), "utf8"));

const leg = (id, accountId, amount, date, category = null, accountType = "depository", currency = "GBP") => ({
  id, accountId, accountType, currency, amount, date, category,
});

// The fixtures are the same files the Java test and the Python reference read, so all
// three implementations are held to one set of answers.
describe.each(["worked-example.json", "random-cases.json"])("against %s", (name) => {
  const { cases } = fixture(name);

  it("agrees with the reference on every case", () => {
    expect(cases.length).toBeGreaterThan(10);
    let pairsChecked = 0;
    for (const testCase of cases) {
      expect(matchTransfers(testCase.legs), testCase.name).toEqual(testCase.pairs);
      pairsChecked += testCase.pairs.length;
    }
    expect(pairsChecked).toBeGreaterThan(4);
  });
});

describe("matching money moved between your own accounts", () => {
  it("links a labelled sweep into savings", () => {
    const pairs = matchTransfers([
      leg(1, 1, 500, "2026-03-01", "TRANSFER_OUT_SAVINGS"),
      leg(2, 2, -500, "2026-03-01", "TRANSFER_IN_SAVINGS"),
    ]);
    expect(pairs).toHaveLength(1);
    expect(pairs[0]).toMatchObject({ confidence: "HIGH", linked: true });
  });

  it("only suggests a move the bank did not label", () => {
    const pairs = matchTransfers([leg(1, 1, 120, "2026-03-06"), leg(2, 2, -120, "2026-03-07")]);
    expect(pairs[0]).toMatchObject({ confidence: "LOW", linked: false });
  });

  it("ignores a refund arriving back in the account it was spent from", () => {
    expect(matchTransfers([leg(1, 1, 45, "2026-03-01"), leg(2, 1, -45, "2026-03-02")])).toEqual([]);
  });

  it("will not guess between two equally good candidates", () => {
    const pairs = matchTransfers([
      leg(1, 1, 100, "2026-03-04"),
      leg(2, 1, 100, "2026-03-04"),
      leg(3, 2, -100, "2026-03-04"),
    ]);
    expect(pairs).toHaveLength(1);
    expect(pairs[0]).toMatchObject({ ambiguous: true, linked: false });
  });

  it("handles amounts floating point would get wrong", () => {
    // 0.1 + 0.2 is 0.30000000000000004, so comparing pounds as written would miss this pair.
    const pairs = matchTransfers([
      leg(1, 1, 0.1 + 0.2, "2026-03-01", "TRANSFER_OUT_SAVINGS"),
      leg(2, 2, -0.3, "2026-03-01", "TRANSFER_IN_SAVINGS"),
    ]);
    expect(pairs).toHaveLength(1);
  });

  it("gives the same answer whatever order the legs arrive in", () => {
    const legs = [
      leg(1, 1, 100, "2026-03-01"),
      leg(2, 2, -100, "2026-03-02"),
      leg(3, 1, 100, "2026-03-02"),
      leg(4, 3, -100, "2026-03-03"),
    ];
    const first = matchTransfers(legs);
    for (let i = 0; i < 10; i++) {
      const shuffled = [...legs].sort(() => (Math.sin(i * 99) > 0 ? 1 : -1));
      expect(matchTransfers(shuffled)).toEqual(first);
    }
  });
});

describe("what the screen shows", () => {
  const transfers = [
    {
      id: 1, status: "LINKED", amount: 500, currency: "GBP",
      out: { transactionId: 10, accountId: 1 }, in: { transactionId: 11, accountId: 2 },
    },
    {
      id: 2, status: "SUGGESTED", amount: 100, currency: "GBP",
      out: { transactionId: 20, accountId: 1 }, in: { transactionId: 21, accountId: 2 },
    },
    {
      id: 3, status: "REJECTED", amount: 60, currency: "GBP",
      out: { transactionId: 30, accountId: 1 }, in: { transactionId: 31, accountId: 2 },
    },
  ];

  it("counts only what it is actually leaving out", () => {
    expect(summarise(transfers)).toMatchObject({ linkedCount: 1, reviewCount: 1 });
  });

  it("marks both legs of a linked transfer", () => {
    expect([...transferLegIds(transfers)].sort()).toEqual([10, 11]);
  });

  it("only ignores a move when both of its accounts are in the total", () => {
    expect(excludedIds(transfers, [1, 2]).size).toBe(2);
    expect(excludedIds(transfers, [1]).size).toBe(0);
  });

  it("copes with no transfers at all", () => {
    expect(summarise([])).toMatchObject({ linkedCount: 0, reviewCount: 0, currency: "GBP" });
    expect(transferLegIds([]).size).toBe(0);
  });
});
