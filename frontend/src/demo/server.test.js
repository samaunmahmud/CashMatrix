import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { addDays, addMonths, parseISO } from "../dates";
import { transferLegIds } from "../transfers";
import { payday } from "./data";
import { answer } from "./server";

const get = (url, params) => {
  const { status, data } = answer({ url, params });
  expect(status).toBe(200);
  return data;
};
const sum = (list, of) => Math.round(list.reduce((t, x) => t + of(x), 0) * 100) / 100;

// Ordinary days, and the awkward ones: leap day, month ends, New Year, payday itself.
describe.each(["2026-12-22", "2027-01-01", "2028-02-29", "2027-03-31", "2027-05-28"])("the demo on %s", (today) => {
  beforeEach(() => vi.useFakeTimers({ now: new Date(`${today}T10:00:00`) }));
  afterEach(() => vi.useRealTimers());

  it("shows the same account every time, with nothing from the future", () => {
    const first = get("/transactions");
    expect(get("/transactions")).toEqual(first);
    expect(first[0].transactionDate <= today).toBe(true);
    expect(new Set(first.map((tx) => tx.id)).size).toBe(first.length);
  });

  it("has a forecast whose days add up, from today to five weeks ahead", () => {
    const f = get("/insights/balance");
    expect([f.days.length, f.days[0].date, f.days[35].date]).toEqual([36, today, addDays(today, 35)]);
    f.days.slice(1).forEach((day, i) =>
      expect(day.balance).toBeCloseTo(f.days[i].balance - f.everydayPerDay + sum(day.change, (c) => c.amount), 2));
    expect(f.payday.date > today).toBe(true);
    expect(f.safeToSpend).toBeCloseTo(f.balance - f.billsBefore, 2);
    expect(f.lowest.balance).toBe(Math.min(...f.days.map((d) => d.balance)));
  });

  it("agrees with its own transactions in every report", () => {
    const month = today.slice(0, 7);
    // Money moved between the demo's own accounts is left out of every report, so the
    // sum to compare against leaves it out too.
    const moved = transferLegIds(get("/transfers"));
    const spent = (m) => sum(
      get("/transactions").filter((tx) => tx.amount > 0 && tx.transactionDate.startsWith(m) && !moved.has(tx.id)),
      (tx) => tx.amount);
    expect(get("/insights", { months: 6 }).months.map((m) => m.spent)).toEqual([5, 4, 3, 2, 1, 0].map((back) => spent(addMonths(month, -back))));
    expect(get("/insights/summary", {}).spent).toBe(spent(addMonths(month, -1)));
    for (const b of get("/budgets").budgets) expect(b.spent + b.remaining).toBeCloseTo(b.monthlyLimit, 2);
  });

  it("shows the money moved between its own accounts, and keeps it out of spending", () => {
    const transfers = get("/transfers");
    // The sweep the day after payday, the card bill, and the unlabelled faster payment.
    expect(transfers.length).toBeGreaterThan(3);
    expect(transfers.some((t) => t.status === "LINKED")).toBe(true);
    expect(transfers.some((t) => t.status === "SUGGESTED")).toBe(true);
    for (const transfer of transfers) {
      expect(transfer.out.accountId).not.toBe(transfer.in.accountId);
      expect(transfer.amount).toBeGreaterThan(0);
      expect(transfer.reason).toMatch(/^The same amount left /);
    }

    const byId = new Map(get("/transactions").map((tx) => [tx.id, tx]));
    const spentWithTransfers = sum(
      [...byId.values()].filter((tx) => tx.amount > 0 && tx.transactionDate.startsWith(today.slice(0, 7))),
      (tx) => tx.amount);
    const reported = get("/insights", { months: 1 }).months[0].spent;
    expect(reported).toBeLessThanOrEqual(spentWithTransfers);
  });

  it("answers everything else the pages ask for", () => {
    for (const url of ["/accounts", "/calendar/events", "/goals", "/notifications", "/category-rules", "/passkeys", "/settings/notifications", "/subscriptions/suggestions", "/transfers"]) {
      expect(get(url)).toBeTruthy();
    }
    expect(get("/notifications").every((n) => parseISO(n.dueDate) && n.link)).toBe(true); // the page sorts and dates by it
    expect(get("/calendar/events").every((e) => e.nextDueDate >= today)).toBe(true);
    expect(get("/calendar", { from: today, to: addDays(today, 40) }).length).toBeGreaterThan(5);
  });
});

it("pays wages on a weekday", () => {
  for (let i = 0; i < 36; i++) expect([0, 6]).not.toContain(parseISO(payday(addMonths("2026-01", i))).getDay());
});

it("refuses changes, as the API's demo does", () => {
  expect(answer({ method: "post", url: "/goals" })).toMatchObject({ status: 403, data: { demo: true } });
  expect(answer({ method: "delete", url: "/budgets/1" }).status).toBe(403);
});
