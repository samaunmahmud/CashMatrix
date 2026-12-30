import { describe, expect, it } from "vitest";
import { splitAccounts } from "./accounts";

const account = (over) => ({
  type: "depository",
  subtype: "checking",
  currency: "GBP",
  currentBalance: 0,
  ...over,
});

describe("splitting the linked accounts", () => {
  it("keeps savings out of the spendable total", () => {
    // The demo's own accounts. The old total was 684.20 + 6250 - 412.86 = 6521.34, printed above
    // a forecast that ignores the savings and a caption saying so.
    const split = splitAccounts([
      account({ currentBalance: 684.2 }),
      account({ subtype: "savings", currentBalance: 6250 }),
      account({ type: "credit", subtype: "credit card", currentBalance: 412.86 }),
    ]);

    expect(split.cashTotal).toBeCloseTo(684.2, 10);
    expect(split.savingsTotal).toBeCloseTo(6250, 10);
    expect(split.total).toBeCloseTo(271.34, 10);
  });

  it("still reports the savings, rather than hiding the money", () => {
    const split = splitAccounts([account({ subtype: "savings", currentBalance: 6250 })]);

    expect(split.savingsTotal).toBe(6250);
    // No current account and no card, so there is no spendable total to state.
    expect(split.total).toBeNull();
  });

  it("reads the subtype whatever case the bank sends it in", () => {
    const split = splitAccounts([
      account({ subtype: "SAVINGS", currentBalance: 100 }),
      account({ subtype: "Savings", currentBalance: 100 }),
    ]);

    expect(split.savingsTotal).toBe(200);
    expect(split.cashTotal).toBe(0);
  });

  it("treats a missing subtype as a current account", () => {
    const split = splitAccounts([account({ subtype: undefined, currentBalance: 50 })]);

    expect(split.cashTotal).toBe(50);
    expect(split.savingsTotal).toBe(0);
  });

  it("takes what is owed on cards off the spendable money", () => {
    const split = splitAccounts([
      account({ currentBalance: 1000 }),
      account({ type: "credit", currentBalance: 250 }),
    ]);

    expect(split.total).toBe(750);
  });

  it("refuses a total across currencies instead of adding pounds to euros", () => {
    const split = splitAccounts([
      account({ currentBalance: 100 }),
      account({ currency: "EUR", currentBalance: 100 }),
    ]);

    expect(split.oneCurrency).toBe(false);
    expect(split.total).toBeNull();
  });

  it("ignores an account whose balance the bank has not sent", () => {
    const split = splitAccounts([
      account({ currentBalance: null }),
      account({ currentBalance: 40 }),
    ]);

    expect(split.spendable).toHaveLength(1);
    expect(split.cashTotal).toBe(40);
  });

  it("says nothing when no accounts are linked", () => {
    expect(splitAccounts([]).total).toBeNull();
    expect(splitAccounts(undefined).total).toBeNull();
  });
});
