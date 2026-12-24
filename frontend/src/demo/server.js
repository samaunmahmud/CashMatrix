// Answers the app's requests from the example account, in the browser. The demo opens at once and
// needs no server; the figures are worked out the way the API works them out.
import { daysBetween } from "../balanceAhead";
import { addDays, addMonths, todayISO } from "../dates";
import { formatMoney } from "../format";
import { buildAccount, CURRENT, datesOf, lastDayOf, payday } from "./data";

const PACE_MONTHS = 3;
const DAYS_AHEAD = 35;

const pence = (n) => Math.round(n * 100) / 100;
const total = (list, of = (x) => x) => pence(list.reduce((sum, x) => sum + of(x), 0));
const monthOf = (tx) => tx.transactionDate.slice(0, 7);
const isSpending = (tx) => tx.amount > 0;
const spentIn = (txs) => total(txs.filter(isSpending), (tx) => tx.amount);

let account = null;

/** Rebuilt when the date changes, so a tab left open overnight moves on. */
function current() {
  const today = todayISO();
  if (account?.today !== today) account = buildAccount(today);
  return account;
}

function byCategory(txs) {
  const totals = new Map();
  for (const tx of txs.filter(isSpending)) totals.set(tx.plaidCategory, (totals.get(tx.plaidCategory) ?? 0) + tx.amount);
  return new Map([...totals].map(([category, amount]) => [category, pence(amount)]).sort((a, b) => b[1] - a[1]));
}

const bills = (demo) => demo.events.filter((e) => e.amount != null);

/** What usually goes on everything but the bills, a day, over the last three full months. */
function everydayPerDay(demo, txs) {
  const month = demo.today.slice(0, 7);
  const from = `${addMonths(month, -PACE_MONTHS)}-01`;
  const to = lastDayOf(addMonths(month, -1));
  const words = new Set(bills(demo).flatMap((b) => b.title.toLowerCase().split(" ")));
  const everyday = txs.filter((tx) => tx.transactionDate >= from && tx.transactionDate <= to)
    .filter((tx) => !tx.merchant.toLowerCase().split(" ").some((word) => word.length > 2 && words.has(word)));
  return pence(spentIn(everyday) / (daysBetween(from, to) + 1));
}

function nextPayday(today) {
  const month = today.slice(0, 7);
  return [payday(month), payday(addMonths(month, 1))].find((date) => date > today);
}

export function balance(demo) {
  const { today } = demo;
  const end = addDays(today, DAYS_AHEAD);
  const own = demo.transactions.filter((tx) => tx.accountId === CURRENT);
  const perDay = everydayPerDay(demo, own);
  const start = demo.accounts.find((a) => a.id === CURRENT).currentBalance;
  const changes = new Map();
  const add = (date, name, amount) => changes.set(date, [...(changes.get(date) ?? []), { name, amount }]);
  for (const bill of bills(demo).filter((b) => !b.onCard)) {
    for (const date of datesOf(bill, addDays(today, 1), end)) add(date, bill.title, -bill.amount);
  }
  const pay = nextPayday(today);
  for (let day = pay; day <= end; day = nextPayday(day)) add(day, demo.income.name, demo.income.amount);

  const days = [{ date: today, balance: start, change: [] }];
  for (let i = 1; i <= DAYS_AHEAD; i++) {
    const date = addDays(today, i);
    const change = changes.get(date) ?? [];
    days.push({ date, balance: pence(days[i - 1].balance - perDay + total(change, (c) => c.amount)), change });
  }
  const before = [...changes].filter(([date]) => date < pay).flatMap(([, list]) => list).filter((c) => c.amount < 0);
  const billsBefore = -total(before, (c) => c.amount);
  const safeToSpend = pence(start - billsBefore);
  return {
    balance: start, currency: "GBP", days,
    lowest: days.reduce((low, day) => (day.balance < low.balance ? day : low)),
    payday: { name: demo.income.name, date: pay, amount: demo.income.amount },
    safeUntil: pay, billsBefore, billCount: before.length, safeToSpend,
    safePerDay: Math.floor((Math.max(0, safeToSpend) / daysBetween(today, pay)) * 100) / 100,
    everydayPerDay: perDay,
  };
}

function insights(demo, count) {
  const { today, transactions } = demo;
  const month = today.slice(0, 7);
  const last = addMonths(month, -1);
  const lastSameDay = [`${last}-${today.slice(8)}`, lastDayOf(last)].sort()[0];
  const inMonth = (m) => transactions.filter((tx) => monthOf(tx) === m);
  const soFar = inMonth(month);
  const lastSoFar = inMonth(last).filter((tx) => tx.transactionDate <= lastSameDay);
  const [now, then] = [byCategory(soFar), byCategory(lastSoFar)];

  const monthEnd = lastDayOf(month);
  const daysLeft = daysBetween(today, monthEnd);
  const perDay = everydayPerDay(demo, transactions);
  const due = bills(demo).flatMap((b) => datesOf(b, addDays(today, 1), monthEnd).map(() => b.amount));
  const [spentSoFar, billsToCome, everydayToCome] = [spentIn(soFar), total(due), pence(perDay * daysLeft)];
  return {
    months: Array.from({ length: count }, (_, i) => addMonths(month, i - count + 1)).map((m) => ({
      month: m, spent: spentIn(inMonth(m)), moneyIn: -total(inMonth(m).filter((tx) => tx.amount < 0), (tx) => tx.amount), partial: m === month,
    })),
    spentSoFar,
    spentSameTimeLastMonth: spentIn(lastSoFar),
    categories: [...new Set([...now.keys(), ...then.keys()])]
      .map((category) => ({ category, thisMonth: now.get(category) ?? 0, lastMonth: then.get(category) ?? 0 })),
    historyStart: transactions[0].transactionDate,
    forecast: {
      total: pence(spentSoFar + billsToCome + everydayToCome), spentSoFar, billsToCome, billCount: due.length,
      everydayToCome, everydayPerDay: perDay, daysLeft, monthEnd,
    },
  };
}

function budgetsIn(demo, month) {
  const spent = byCategory(demo.transactions.filter((tx) => monthOf(tx) === month));
  return demo.budgets.map((budget) => {
    const used = spent.get(budget.category) ?? 0;
    const percentUsed = Math.floor((used / budget.monthlyLimit) * 100);
    return {
      ...budget, spent: used, remaining: pence(budget.monthlyLimit - used), percentUsed,
      status: used > budget.monthlyLimit ? "OVER" : percentUsed >= 80 ? "NEAR_LIMIT" : "ON_TRACK",
    };
  });
}

function budgetOverview(demo, month = demo.today.slice(0, 7)) {
  const budgets = budgetsIn(demo, month);
  const currentMonth = month === demo.today.slice(0, 7);
  return {
    month, currentMonth, daysLeft: currentMonth ? daysBetween(demo.today, lastDayOf(month)) + 1 : 0,
    totalLimit: total(budgets, (b) => b.monthlyLimit), totalSpent: total(budgets, (b) => b.spent), budgets, suggestions: [],
  };
}

function summary(demo, month = addMonths(demo.today.slice(0, 7), -1)) {
  const txs = demo.transactions.filter((tx) => monthOf(tx) === month);
  const previous = demo.transactions.filter((tx) => monthOf(tx) === addMonths(month, -1));
  const [spent, previousSpent] = [spentIn(txs), spentIn(previous)];
  const moneyIn = -total(txs.filter((tx) => tx.amount < 0), (tx) => tx.amount);
  const complete = month < demo.today.slice(0, 7);
  const days = Number((complete ? lastDayOf(month) : demo.today).slice(8));
  return {
    month, complete, transactionCount: txs.length, spent, moneyIn, net: pence(moneyIn - spent), dailyAverage: pence(spent / days), previousSpent,
    changePercent: previousSpent ? Math.round(((spent - previousSpent) / previousSpent) * 100) : null,
    topCategories: [...byCategory(txs)].slice(0, 5).map(([category, amount]) => ({ category, amount, share: Math.round((amount / spent) * 100) })),
    biggestPurchases: txs.filter(isSpending).sort((a, b) => b.amount - a.amount).slice(0, 5)
      .map((tx) => ({ merchant: tx.merchant, category: tx.plaidCategory, amount: tx.amount, date: tx.transactionDate })),
    budgets: budgetsIn(demo, month).map(({ category, monthlyLimit, spent: used, status }) => ({ category, monthlyLimit, spent: used, status })),
    savedToGoals: 120,
  };
}

function goals(demo) {
  const month = demo.today.slice(0, 7);
  return demo.goals.map(({ saved, every, ...goal }) => {
    const savedAmount = total(saved);
    const remaining = pence(goal.targetAmount - savedAmount);
    const monthsLeft = goal.targetDate ? Math.max(1, Math.round(daysBetween(demo.today, goal.targetDate) / 30.4)) : null;
    const nextDate = `${month}-28` >= demo.today ? `${month}-28` : `${addMonths(month, 1)}-28`;
    return {
      ...goal, savedAmount, remaining, percentSaved: Math.floor((savedAmount / goal.targetAmount) * 100),
      monthlyNeeded: monthsLeft ? pence(Math.ceil((remaining / monthsLeft) * 100) / 100) : null, status: "IN_PROGRESS",
      recent: saved.map((amount, i) => ({ id: i + 1, amount, madeOn: `${addMonths(month, i - saved.length)}-28` })).reverse(),
      plan: every ? {
        amount: every, frequency: "MONTHLY", startDate: `${addMonths(month, -7)}-28`, nextDate, autoRecord: true,
        finishDate: `${addMonths(nextDate.slice(0, 7), Math.ceil(remaining / every) - 1)}-28`,
      } : null,
    };
  });
}

function calendar(demo, from, to) {
  return demo.events
    .flatMap((event) => datesOf(event, from, to).map((date) => ({
      eventId: event.id, title: event.title, description: null, type: event.type, amount: event.amount, date,
      recurrence: event.recurrence, completed: date < demo.today, goalId: null,
    })))
    .sort((a, b) => a.date.localeCompare(b.date) || a.title.localeCompare(b.title));
}

/** The free trial in the example account. The API's rules are in CancelWindows.java. */
function cancelInTime({ today, events }) {
  return events.filter((e) => e.joinedOn && e.date > today).map((e) => {
    const lastDay = addDays(e.date, -1);
    return {
      eventId: e.id, title: e.title, amount: e.amount, recurrence: e.recurrence, kind: "TRIAL", payment: e.date, lastDay,
      daysLeft: daysBetween(today, lastDay), secondChance: e.joinedOn >= "2027-01-01",
    };
  });
}

/** The double charge in the example account, and a refund that is still to come. */
function moneyBack({ today, accounts, transactions }) {
  const same = (a, b) => a.accountId === b.accountId && a.name === b.name && a.amount === b.amount && daysBetween(b.transactionDate, a.transactionDate) <= 1;
  const second = transactions.findLast((tx, i) => tx.amount >= 5 && i > 0 && same(tx, transactions[i - 1]));
  const bought = transactions.findLast((tx) => tx.plaidCategory === "Shopping" && tx.name !== second.name && daysBetween(tx.transactionDate, today) > 5);
  const askedOn = addDays(bought.transactionDate, 2);
  const daysWaiting = daysBetween(askedOn, today);
  return {
    waitingFor: bought.amount,
    refunds: [{
      id: 1, transactionId: bought.id, merchant: bought.merchant, amount: bought.amount, currency: "GBP", boughtOn: bought.transactionDate,
      askedOn, daysWaiting, late: daysWaiting > 14, receivedAmount: null, receivedOn: null,
    }],
    doubleCharges: [{
      transactionId: second.id, merchant: second.merchant, amount: second.amount, currency: "GBP", date: second.transactionDate,
      firstDate: transactions[second.id - 2].transactionDate, accountName: accounts.find((a) => a.id === second.accountId).name,
    }],
  };
}

function notifications(demo) {
  const at = (day, hour) => new Date(`${day}T${String(hour).padStart(2, "0")}:00:00`).toISOString();
  const next = calendar(demo, demo.today, addDays(demo.today, 31)).find((e) => e.amount != null);
  const tightest = budgetsIn(demo, demo.today.slice(0, 7)).sort((a, b) => b.percentUsed - a.percentUsed)[0];
  const month = addMonths(demo.today.slice(0, 7), -1);
  return [
    { id: 1, title: `${next.title} is due soon`, message: `${formatMoney(next.amount)} is due on ${next.date.slice(8)}/${next.date.slice(5, 7)}.`, dueDate: next.date, link: `/calendar?date=${next.date}`, createdAt: at(demo.today, 7) },
    { id: 2, title: `${tightest.category}: ${tightest.percentUsed}% of this month's budget used`, message: `${formatMoney(tightest.spent)} of ${formatMoney(tightest.monthlyLimit)}.`, dueDate: demo.today, link: "/budgets", createdAt: at(addDays(demo.today, -1), 18) },
    { id: 3, title: "Your monthly summary is ready", message: "See where last month's money went.", dueDate: `${demo.today.slice(0, 7)}-01`, link: `/summary?month=${month}`, createdAt: at(`${demo.today.slice(0, 7)}-01`, 8) },
  ].map((n) => ({ eventId: null, read: false, ...n }));
}

const GET = {
  "/accounts": (demo) => demo.accounts,
  // One account whose balance the transactions cannot quite explain, which is what a real
  // aggregation feed looks like more often than anyone admits.
  // One bank up to date and one that stopped talking two days ago, because a demo where
  // everything always works teaches nothing about the day it does not.
  "/plaid/connections": (demo) => [
    {
      id: 1, institutionName: "Barclays", state: "BROKEN", action: "RECONNECT", staleHours: 50,
      urgent: true, title: "Barclays needs you to sign in again",
      detail: "Your bank has stopped letting us refresh this account \u2014 usually a changed password, a"
        + " new security check, or consent that has run out. Nothing has been lost, and everything already"
        + " here still works \u2014 but the newest transaction here is from 2 days ago and no new"
        + " transactions will arrive until you sign in again. It takes about a minute.",
      dateStamp: "as of 2 days ago",
    },
    {
      id: 2, institutionName: "Monzo", state: "HEALTHY", action: "NOTHING", staleHours: 1,
      urgent: false, title: "Monzo is up to date", detail: "Last checked 1 hour ago.", dateStamp: null,
    },
  ],
  "/accounts/checks": (demo) => [{
    accountId: demo.accounts[0].id, verdict: "UNEXPLAINED",
    reported: demo.accounts[0].currentBalance, expected: demo.accounts[0].currentBalance + 42.5,
    difference: -42.5, movementsCounted: 9,
    explanation: "£42.50 has left the account without a transaction we can see. That is usually a"
      + " transfer between your own accounts, a charge the bank hasn't published yet, or a gap in"
      + " what we were given. Nothing is lost: the next sync normally fills it in.",
    checkedAt: demo.accounts[0].balanceUpdatedAt,
  }],
  "/transactions": (demo) => [...demo.transactions].reverse(),
  "/calendar": (demo, { from, to }) => calendar(demo, from, to),
  "/calendar/events": (demo) => demo.events.map(({ id, title, type, amount, date, day, joinedOn = null, recurrence, ...rest }) => {
    const nextDueDate = date ?? datesOf({ day, recurrence, ...rest }, demo.today, addDays(demo.today, 31))[0];
    return { id, title, description: null, type, amount, startDate: nextDueDate, nextDueDate, joinedOn, recurrence, remindDaysBefore: 2, completed: false };
  }),
  "/calendar/cancel-in-time": cancelInTime,
  "/insights": (demo, { months = 6 }) => insights(demo, months),
  "/insights/balance": (demo) => balance(demo),
  "/insights/summary": (demo, { month }) => summary(demo, month),
  "/budgets": (demo, { month }) => budgetOverview(demo, month),
  "/sharing/balances": (demo) => demo.balances,
  "/sharing/people": (demo) => demo.balances.map(({ housemateId, name }) => ({ id: housemateId, name })),
  "/goals": (demo) => goals(demo),
  "/notifications": (demo) => notifications(demo),
  "/notifications/unread-count": () => ({ count: 3 }),
  "/subscriptions/suggestions": () => [],
  "/category-rules": () => [],
  "/money-back": moneyBack,
  "/passkeys": () => [],
  "/settings/notifications": () => ({
    emailEnabled: false, emailAvailable: false, pushAvailable: false, pushPublicKey: null, pushDevices: 0,
    transactionAlertsEnabled: false, transactionAlertMinimum: 0, monthlySummaryEnabled: true,
  }),
};

/** @returns {{status: number, data: unknown}} what the API would answer */
export function answer({ method = "get", url, params = {} }) {
  if (method === "get" && GET[url]) return { status: 200, data: GET[url](current(), params) };
  if (method === "post" && url === "/transactions/sync") return { status: 200, data: null };
  return { status: 403, data: { demo: true, error: "The demo account can't be changed" } };
}
