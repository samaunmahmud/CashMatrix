// Answers the app's requests from the example account, in the browser. The demo opens at once and
// needs no server; the figures are worked out the way the API works them out.
import { daysBetween } from "../balanceAhead";
import { cardCost } from "../cardCost";
import { addDays, addMonths, todayISO } from "../dates";
import { formatMoney } from "../format";
import { excludedIds, matchTransfers } from "../transfers";
import { buildAccount, CURRENT, datesOf, lastDayOf, payday } from "./data";
import { assess, observe, options } from "./trough";
import { read as readCancellation } from "./cancelled";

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
  if (account?.today !== today) {
    account = withTransfers(buildAccount(today));
  }
  return account;
}

/** Pairing looks at the whole history, so it waits until a page asks for something that needs it. */
function withTransfers(demo) {
  let transfers = null;
  let spendable = null;
  return Object.defineProperties(demo, {
    transfers: { get: () => (transfers ??= findTransfers(demo)) },
    // Money moved between the demo's own accounts is not spending or income, so every
    // figure that covers all three accounts is worked out without it. The balance
    // forecast is not: it covers the current account only, and the money did leave it.
    spendable: {
      get: () => {
        if (!spendable) {
          const ignore = excludedIds(demo.transfers, demo.accounts.map((a) => a.id));
          spendable = demo.transactions.filter((tx) => !ignore.has(tx.id));
        }
        return spendable;
      },
    },
  });
}

/** The same matching the API does, in the same shape its /transfers answers come in. */
function findTransfers(demo) {
  const typeOf = new Map(demo.accounts.map((a) => [a.id, a.type]));
  const nameOf = new Map(demo.accounts.map((a) => [a.id, a.name]));
  const byId = new Map(demo.transactions.map((tx) => [tx.id, tx]));
  // The bank took these back, so no money moved.
  const legs = demo.transactions.filter((tx) => !tx.withdrawn).map((tx) => ({
    id: tx.id, accountId: tx.accountId, accountType: typeOf.get(tx.accountId),
    currency: "GBP", amount: tx.amount, date: tx.transactionDate, category: tx.plaidCategory,
  }));

  const newestFirst = (a, b) => (a.out.date < b.out.date ? 1 : a.out.date > b.out.date ? -1 : b.id - a.id);
  const when = (gapDays) => (gapDays === 0 ? "on the same day" : gapDays === 1 ? "a day apart" : `${gapDays} days apart`);
  const found = matchTransfers(legs).map((pair, index) => {
    const out = byId.get(pair.outgoingId);
    const arrived = byId.get(pair.incomingId);
    const base = `The same amount left ${nameOf.get(out.accountId)} and arrived in ${nameOf.get(arrived.accountId)}, ${when(pair.gapDays)}.`;
    return {
      id: index + 1,
      status: pair.linked ? "LINKED" : "SUGGESTED",
      confidence: pair.confidence,
      ambiguous: pair.ambiguous,
      decidedByUser: false,
      gapDays: pair.gapDays,
      amount: Math.abs(out.amount),
      currency: "GBP",
      out: { transactionId: out.id, accountId: out.accountId, accountName: nameOf.get(out.accountId), name: out.name, date: out.transactionDate },
      in: { transactionId: arrived.id, accountId: arrived.accountId, accountName: nameOf.get(arrived.accountId), name: arrived.name, date: arrived.transactionDate },
      reason: pair.ambiguous
        ? `${base} Another transaction was just as close a match, so this one is a guess.`
        : base,
    };
  });
  return found.sort(newestFirst);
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

/**
 * How likely the balance is to go under before payday, and what moving one bill would do.
 *
 * The balance forecast above draws one line through the average day's spending. This runs it
 * several thousand times on spending drawn from the account's own record, so it can say how often
 * that line is beaten rather than only where it lands.
 */
function trough(demo) {
  const line = balance(demo);
  const { today } = demo;
  const until = line.safeUntil;
  const changes = line.days.flatMap((day) => day.change.map((c) => ({ on: day.date, name: c.name, amount: c.amount })));

  // The same classification everydayPerDay uses, so the two forecasts of one balance cannot
  // disagree about which charges are bills.
  const words = new Set(bills(demo).flatMap((b) => b.title.toLowerCase().split(" ")));
  const from = addDays(today, -120);
  const spends = demo.transactions
    .filter((tx) => tx.accountId === CURRENT && isSpending(tx))
    .filter((tx) => tx.transactionDate >= from && tx.transactionDate < today)
    .filter((tx) => !tx.merchant.toLowerCase().split(" ").some((word) => word.length > 2 && words.has(word)))
    .map((tx) => ({ on: tx.transactionDate, amount: Math.abs(tx.amount) }));
  const observed = observe(spends, from, addDays(today, -1));

  // Seeded by the day, so the answer is the same all day and moves on when the facts do.
  const seed = Math.abs(Math.round(Date.parse(`${today}T00:00:00Z`) / 86400000)) % 2147483647;
  const risk = assess(line.balance, changes, observed, today, until, seed);
  const moves = options(line.balance, changes, observed, today, until, line.payday?.date ?? null, seed);

  const round1 = (x) => Math.round(x * 10) / 10;
  const round2 = (x) => Math.round(x * 100) / 100;
  const best = moves.find((m) => m.suggested);

  let headline;
  if (risk.certain) {
    headline = risk.chanceUnder > 0
      ? `On the bills alone, the balance goes under on ${risk.firstUnderDay}.`
      : "On the bills alone the balance stays positive. There is not enough of a spending record to say how likely that is once everyday spending is counted.";
  } else if (risk.chanceUnder < 0.05) {
    headline = `The balance holds up. In ${Math.round(risk.chanceUnder * 100)} futures in a hundred it still goes under, which is about as safe as this gets.`;
  } else {
    headline = `In about ${Math.round(risk.chanceUnder * 100)} futures in a hundred the balance goes under before ${until}, usually around ${risk.firstUnderDay}.`;
    if (best) headline += ` Moving the ${line.currency}${Math.round(best.amount)} ${best.name} from ${best.due} to ${best.moveTo} would take most of that away.`;
  }

  const notes = [];
  if (!risk.certain) {
    notes.push(`The everyday spending in these futures is drawn from your own last ${observed.days} days, in whole weeks so the weekly rhythm survives. It assumes the coming weeks look like the recent ones, which a holiday or a birthday breaks.`);
  }
  if (!observed.enough) {
    notes.push("There is not enough of a spending record to draw from yet, so only the bills and income with known dates are counted. The real low point will be lower than this.");
  }
  if (moves.some((m) => !m.movable)) {
    notes.push("Rent, loans and council tax are shown but never suggested: a landlord or a lender will not move a date to suit a cash-flow chart. They are listed because they explain where the trouble comes from.");
  }
  notes.push("Only money going through your current accounts counts. A bill charged to a credit card does not touch the balance on the day.");

  return {
    chanceUnder: round1(risk.chanceUnder * 100),
    low: round1(risk.low * 100),
    high: round1(risk.high * 100),
    middleTrough: round2(risk.middleTrough),
    badTrough: round2(risk.badTrough),
    goodTrough: round2(risk.goodTrough),
    lineTrough: line.lowest.balance,
    lowestOn: risk.likeliestDay,
    firstUnderOn: risk.firstUnderDay,
    until,
    payday: line.payday?.date ?? null,
    currency: line.currency,
    runs: risk.runs,
    certain: risk.certain,
    spendingDays: observed.days,
    quietDays: observed.quiet,
    headline,
    moves: moves.map((m) => ({
      name: m.name, amount: round2(m.amount), due: m.due, moveTo: m.moveTo,
      chanceThen: round1(m.chanceThen * 100), troughThen: round2(m.troughThen),
      helps: round1(m.helps), share: round1(m.share * 100), movable: m.movable, suggested: m.suggested,
    })),
    notes,
  };
}

/**
 * Cancellations on record, each checked against the feed.
 *
 * The demo cancels one subscription a while back and leaves the company still charging, because a
 * demo that shows only the happy case does not show what the screen is for. The other is cancelled
 * cleanly, so both outcomes are visible.
 */
function cancellations(demo) {
  const { today } = demo;
  const subs = bills(demo).filter((b) => b.type === "SUBSCRIPTION" && b.amount > 0);
  if (subs.length === 0) return [];

  const own = demo.transactions.filter((tx) => tx.accountId === CURRENT && isSpending(tx));
  const chargesFor = (name, from) =>
    own
      .filter((tx) => tx.transactionDate >= from && tx.merchant.toLowerCase().includes(name.toLowerCase().split(" ")[0]))
      .map((tx) => ({ on: tx.transactionDate, amount: Math.abs(tx.amount), description: tx.merchant }));

  return subs.slice(0, 2).map((bill, i) => {
    const cancelledOn = addDays(today, i === 0 ? -75 : -10);
    const subscription = { name: bill.title, usualAmount: bill.amount, daysBetween: 30, billsInAdvance: true };
    const cancellation = { on: cancelledOn, finalExpected: null, note: i === 0 ? "cancelled on their website, got a confirmation email" : "cancelled by phone" };
    const report = readCancellation(subscription, cancellation, chargesFor(bill.title, cancelledOn));
    return {
      cancellationId: i + 1,
      merchant: bill.title,
      cancelledOn,
      billsInAdvance: true,
      note: cancellation.note,
      charges: report.charges.map((j) => ({
        on: j.charge.on, amount: pence(j.charge.amount), description: j.charge.description,
        verdict: j.verdict, coversFrom: j.coversFrom, coversUntil: j.coversUntil, why: j.why,
      })),
      owed: report.owed,
      arguable: report.arguable,
      wrongCount: report.wrongCount,
      arguableCount: report.arguableCount,
      summary: report.summary,
      limitation: report.limitation,
    };
  });
}

/** What each card costs to have, in the shape of the API's /cards answers. The sums are in cardCost.js. */
function cardCosts(demo, { rate, percent = 1, minimum = 25, payment } = {}) {
  const inPence = (pounds) => (pounds == null ? null : Math.round(pounds * 100));
  const inPounds = (amount) => (amount == null ? null : amount / 100);
  const yearly = (ppm) => Math.round(((1 + ppm / 1_000_000) ** 12 - 1) * 1000) / 10;
  const outcome = ({ months, interest }) => ({ months, interest: inPounds(interest) });
  const terms = {
    ratePpm: rate == null ? null : Math.round(((1 + rate / 100) ** (1 / 12) - 1) * 1_000_000),
    basisPoints: inPence(percent), floor: inPence(minimum), payment: inPence(payment),
  };
  const ownMoney = excludedIds(demo.transfers, demo.accounts.map((a) => a.id));
  return demo.accounts.filter((a) => a.type === "credit").map((card) => {
    const lines = demo.transactions.filter((tx) => tx.accountId === card.id && !tx.withdrawn && !tx.pending).map((tx) => ({
      on: tx.transactionDate, pence: inPence(tx.amount), name: tx.name, category: tx.plaidCategory, ownTransfer: ownMoney.has(tx.id),
    }));
    const { plans, months, rate: charged, ...sums } = cardCost(lines, inPence(card.currentBalance), demo.today, terms);
    return {
      accountId: card.id, name: card.name, currency: "GBP", balance: card.currentBalance, until: demo.today,
      verdict: sums.verdict, from: sums.from, monthsSeen: sums.monthsSeen,
      paid: inPounds(sums.paid), credits: inPounds(sums.credits), interest: inPounds(sums.interest), fees: inPounds(sums.fees),
      offTheDebt: inPounds(sums.paid - sums.interest - sums.fees), lowestBalance: inPounds(sums.lowestBalance),
      months: months.map((m) => ({ ...m, paid: inPounds(m.paid), cost: inPounds(m.cost) })),
      rate: charged && { ...charged, low: yearly(charged.low), high: yearly(charged.high) },
      terms: { minimumPercent: percent, minimumAmount: minimum },
      plans: plans.map((p) => ({ kind: p.kind, payment: inPounds(p.payment), low: outcome(p.low), high: outcome(p.high) })),
    };
  });
}

function insights(demo, count) {
  const { today, spendable: transactions } = demo;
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
  const spent = byCategory(demo.spendable.filter((tx) => monthOf(tx) === month));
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
  const txs = demo.spendable.filter((tx) => monthOf(tx) === month);
  const previous = demo.spendable.filter((tx) => monthOf(tx) === addMonths(month, -1));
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
  "/plaid/connections": () => [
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
  "/insights/trough": (demo) => trough(demo),
  "/cancellations": (demo) => cancellations(demo),
  "/cards/cost": (demo) => cardCosts(demo),
  "/insights/summary": (demo, { month }) => summary(demo, month),
  "/budgets": (demo, { month }) => budgetOverview(demo, month),
  "/sharing/balances": (demo) => demo.balances,
  "/sharing/people": (demo) => demo.balances.map(({ housemateId, name }) => ({ id: housemateId, name })),
  "/goals": (demo) => goals(demo),
  "/notifications": (demo) => notifications(demo),
  "/notifications/unread-count": () => ({ count: 3 }),
  "/transfers": (demo) => demo.transfers,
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
  const card = method === "get" && url.match(/^\/cards\/(\d+)\/cost$/);
  if (card) {
    const report = cardCosts(current(), params).find((one) => one.accountId === Number(card[1]));
    return report ? { status: 200, data: report } : { status: 404, data: { error: "No such credit card" } };
  }
  if (method === "post" && url === "/transactions/sync") return { status: 200, data: null };
  return { status: 403, data: { demo: true, error: "The demo account can't be changed" } };
}
