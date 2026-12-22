import { describe, expect, it } from "vitest";
import { afterBuying, daysBetween, parsePrice, stripeScale, stripeShape } from "./balanceAhead";

const day = (date, balance) => ({ date, balance, change: [] });

describe("balance forecast stripes", () => {
  it("counts days across a clock change", () => {
    expect(daysBetween("2026-10-24", "2026-10-26")).toBe(2);
  });

  it("puts zero at the bottom while the balance stays above it", () => {
    const { zero, height } = stripeScale([day("2026-09-20", 100), day("2026-09-21", 200)]);
    expect([zero, height(100), height(200)]).toEqual([0, 50, 100]);
  });

  it("makes room under the line for a balance below zero, in any of the lists", () => {
    const { zero, height } = stripeScale([day("2026-09-20", 300)], [day("2026-09-20", -100)]);
    expect([zero, height(300), height(-100)]).toEqual([25, 75, 25]);
  });

  it("never draws the same stripe twice in a row", () => {
    for (let i = 0; i < 40; i++) expect(stripeShape(i)).not.toBe(stripeShape(i + 1));
  });
});

describe("can I afford it", () => {
  // 500 now, down to 200 before payday on the 23rd, then never below 900.
  const forecast = {
    safeToSpend: 300,
    days: [day("2026-09-20", 500), day("2026-09-21", 400), day("2026-09-22", 200), day("2026-09-23", 1100), day("2026-09-24", 900)],
  };

  it("says yes today when the lowest point can take it", () => {
    const result = afterBuying(forecast, 200);
    expect(result.buyFrom).toBe("2026-09-20");
    expect(result.safeToSpend).toBe(100);
    expect(result.days.map((d) => d.balance)).toEqual([300, 200, 0, 900, 700]);
  });

  it("waits for payday when a bill would be missed, though the balance looks big enough today", () => {
    const result = afterBuying(forecast, 450);
    expect(result.buyFrom).toBe("2026-09-23");
    expect(result.days.map((d) => d.balance)).toEqual([500, 400, 200, 650, 450]);
  });

  it("says no when it never fits, and what would", () => {
    const result = afterBuying(forecast, 901);
    expect(result.buyFrom).toBeNull();
    expect(result.most).toBe(900);
    expect(result.days[2].balance).toBe(-701);
  });

  it("has nothing to offer when the forecast is below zero throughout", () => {
    expect(afterBuying({ safeToSpend: -5, days: [day("2026-09-20", -5)] }, 1)).toMatchObject({ buyFrom: null, most: 0 });
  });

  it.each([["£1,250.50", 1250.5], [" 40 ", 40], ["12.", 12], ["", null], ["0", null], ["abc", null], ["-5", null], ["1.234", null]])(
    "reads %j as %j", (text, price) => expect(parsePrice(text)).toBe(price));
});
