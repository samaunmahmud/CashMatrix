import { afterEach, beforeEach, describe, expect, it, onTestFinished, vi } from "vitest";
import { addDays, addMonths, parseISO, todayISO } from "../dates";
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
const round2 = (n) => Math.round(n * 100) / 100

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
    for (const url of ["/accounts", "/calendar/events", "/goals", "/notifications", "/category-rules", "/passkeys", "/settings/notifications", "/subscriptions/suggestions", "/insights/trough", "/cancellations", "/transfers"]) {
      expect(get(url)).toBeTruthy();
    }
    expect(get("/notifications").every((n) => parseISO(n.dueDate) && n.link)).toBe(true); // the page sorts and dates by it
    expect(get("/calendar/events").every((e) => e.nextDueDate >= today)).toBe(true);
    expect(get("/calendar", { from: today, to: addDays(today, 40) }).length).toBeGreaterThan(5);
  });

  it("checks each cancellation against the feed, and says which charges are owed", () => {
    const cancellations = get("/cancellations");

    expect(cancellations.length).toBeGreaterThan(0);
    for (const one of cancellations) {
      expect(one.cancelledOn <= today).toBe(true);
      expect(one.summary).toBeTruthy();
      // Every charge carries its reasoning and the period it pays for, so somebody can check it
      // rather than trust it.
      for (const charge of one.charges) {
        expect(charge.why).toBeTruthy();
        expect(charge.coversFrom < charge.coversUntil).toBe(true);
        expect(["FOR_TIME_YOU_USED", "FINAL_AS_AGREED", "WORTH_ASKING", "AFTER_CANCELLING"]).toContain(charge.verdict);
        expect(charge.on >= one.cancelledOn).toBe(true);
      }
      // What is plainly wrong and what is arguable are counted separately: adding them together
      // would turn a firm claim into a vague one.
      expect(one.owed).toBe(round2(one.charges.filter((c) => c.verdict === "AFTER_CANCELLING").reduce((sum, c) => sum + c.amount, 0)));
      expect(one.arguable).toBe(round2(one.charges.filter((c) => c.verdict === "WORTH_ASKING").reduce((sum, c) => sum + c.amount, 0)));
    }
  });
});

it("has one double charge and one refund to come, on any day of the year", () => {
  onTestFinished(() => void vi.useRealTimers());
  for (let i = 0; i < 366; i++) {
    vi.setSystemTime(new Date(Date.UTC(2026, 0, 1 + i, 12)));
    const { refunds, doubleCharges, waitingFor } = answer({ url: "/money-back" }).data;
    const transactions = answer({ url: "/transactions" }).data;
    const [double] = doubleCharges;
    const taken = transactions.filter((tx) => tx.merchant === double.merchant && tx.amount === double.amount && [double.date, double.firstDate].includes(tx.transactionDate));
    expect(taken).toHaveLength(2);
    expect(transactions.find((tx) => tx.id === double.transactionId)).toMatchObject({ merchant: double.merchant, amount: double.amount });
    expect(transactions.find((tx) => tx.id === refunds[0].transactionId).amount).toBe(waitingFor);
    expect(refunds[0].daysWaiting).toBeGreaterThan(3);
  }
});

it("has a free trial that hasn't been charged yet, and it is on the calendar", () => {
  const today = todayISO();
  const [trial, ...others] = answer({ url: "/calendar/cancel-in-time" }).data;
  expect(others).toEqual([]);
  expect(trial).toMatchObject({ kind: "TRIAL", daysLeft: 1, lastDay: addDays(today, 1), payment: addDays(today, 2) });
  const onCalendar = answer({ url: "/calendar", params: { from: today, to: addDays(today, 5) } }).data;
  expect(onCalendar.find((e) => e.eventId === trial.eventId)).toMatchObject({ date: trial.payment, amount: trial.amount });
});

it("pays wages on a weekday", () => {
  for (let i = 0; i < 36; i++) expect([0, 6]).not.toContain(parseISO(payday(addMonths("2026-01", i))).getDay());
});

it("refuses changes, as the API's demo does", () => {
  expect(answer({ method: "post", url: "/goals" })).toMatchObject({ status: 403, data: { demo: true } });
  expect(answer({ method: "delete", url: "/budgets/1" }).status).toBe(403);
});

it("shows what a bank changed its mind about: a bill that settled higher, and a charge taken back", () => {
  const transactions = answer({ url: "/transactions" }).data;

  const settled = transactions.find((tx) => tx.amendedFrom != null);
  expect(settled.withdrawn).toBe(false);
  expect(settled.amount).toBeGreaterThan(settled.amendedFrom);

  const takenBack = transactions.filter((tx) => tx.withdrawn);
  expect(takenBack).toHaveLength(1);
  expect(takenBack[0].amount).toBeGreaterThan(0);
  expect(takenBack[0].id).not.toBe(settled.id);
});

it("has an account whose balance the transactions cannot quite explain", () => {
  const [check, ...others] = answer({ url: "/accounts/checks" }).data;
  const accounts = answer({ url: "/accounts" }).data;

  expect(others).toEqual([]);
  expect(check.accountId).toBe(accounts[0].id);
  expect(check.verdict).toBe("UNEXPLAINED");
  expect(check.reported - check.expected).toBeCloseTo(check.difference, 2);
  expect(check.explanation).toContain("without a transaction we can see");
});

it("splits the big grocery runs three ways, and the balance matches what was split", () => {
  vi.useFakeTimers({ now: new Date("2026-12-22T10:00:00") });
  onTestFinished(() => vi.useRealTimers());

  const shared = get("/transactions").filter((tx) => tx.yourShare != null && tx.yourShare !== tx.amount);
  expect(shared.length).toBeGreaterThan(0);

  for (const tx of shared) {
    const theirs = sum(tx.sharedWith, (person) => person.amount);
    expect(tx.sharedWith.every((person) => person.housemateId && person.name)).toBe(true);
    expect(tx.yourShare).toBeCloseTo(tx.amount - theirs, 2);
    // Rounding down leaves a penny or two over, and they stay with whoever paid.
    expect(tx.yourShare).toBeGreaterThanOrEqual(tx.amount / 3);
    expect(tx.yourShare - tx.amount / 3).toBeLessThan(0.02);
  }

  const balances = get("/sharing/balances");
  expect(balances.map((person) => person.name)).toEqual(["Priya", "Sam"]);
  for (const person of balances) {
    expect(person.theirShareOfBills).toBeCloseTo(
      sum(shared, (tx) => tx.sharedWith.find((who) => who.name === person.name).amount), 2);
    expect(person.owed).toBeCloseTo(person.theirShareOfBills - person.settled, 2);
    expect(person.billsShared).toBe(shared.length);
  }
  expect(balances.some((person) => person.settled > 0)).toBe(true);
  expect(get("/sharing/people").map((person) => person.name)).toEqual(["Priya", "Sam"]);
});

/**
 * The quiet failure: a bank stops talking, nothing new arrives, and every screen carries on
 * showing the last figures it had as though they were today's.
 */
it("has one bank up to date and one that stopped talking, with a date on the stale one", () => {
  vi.useFakeTimers({ now: new Date("2026-12-22T10:00:00") });
  onTestFinished(() => vi.useRealTimers());

  const connections = get("/plaid/connections");
  expect(connections).toHaveLength(2);

  const broken = connections.find((c) => c.state === "BROKEN");
  expect(broken.action).toBe("RECONNECT");
  expect(broken.urgent).toBe(true);
  // The two things a broken connection has to say: nothing is lost, and how old the figures are.
  expect(broken.detail).toMatch(/Nothing has been lost/);
  expect(broken.dateStamp).toBe("as of 2 days ago");

  const healthy = connections.find((c) => c.state === "HEALTHY");
  expect(healthy.action).toBe("NOTHING");
  // A date on a current figure would be noise, and noise is how a date stops being read.
  expect(healthy.dateStamp).toBeNull();
});
