// The example account behind "Try the demo". Everything here is made up. The dates follow today, so
// the demo always looks current, and each day's spending is drawn from the date itself, so a refresh
// shows the same account. The API has an account much like it in DemoData.java.
import { addDays, addMonths, parseISO, toISO } from "../dates";
import { daysBetween } from "../balanceAhead";

const CURRENT = 1;
const SAVINGS = 2;
const CARD = 3;
const OLD_CARD = 4;
const HISTORY_MONTHS = 24;

const pad = (n) => String(n).padStart(2, "0");

/** Numbers from 0 to 1 that depend only on the seed (mulberry32). */
function randomFrom(seed) {
  let a = seed >>> 0;
  return () => {
    a = (a + 0x6d2b79f5) | 0;
    let t = Math.imul(a ^ (a >>> 15), 1 | a);
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

/** Paid on the 28th, or the Friday before a weekend. */
export function payday(month) {
  let day = `${month}-28`;
  while ([0, 6].includes(parseISO(day).getDay())) day = addDays(day, -1);
  return day;
}

const MONTHLY = {
  1: [[CURRENT, "Hartley Lettings Rent", 950, "Rent"], [SAVINGS, "Interest", -13.42, "Interest"]],
  2: [[CURRENT, "PureGym Ltd", 24.99, "Health & fitness"]],
  3: [[CURRENT, "Camden Council Tax", 142, "Bills"]],
  5: [[CURRENT, "Octopus Energy", 82, "Bills"]],
  8: [[CARD, "NETFLIX.COM", 10.99, "Entertainment"]],
  10: [[CARD, "APPLE.COM/BILL", 2.99, "Entertainment"]],
  12: [[CURRENT, "BT Broadband", 32.99, "Bills"]],
  15: [[CARD, "Spotify AB", 12.99, "Entertainment"]],
  18: [[CURRENT, "giffgaff", 12, "Bills"]],
  20: [[CURRENT, "Thames Water", 38.5, "Bills"]],
  22: [[CARD, "Disney Plus", 4.99, "Entertainment"]],
};

// Money moved between the demo's own accounts. None of it is spending or income, and it is
// here so the demo shows what the app does about that: a card bill the card is credited for a
// day later, and a plain faster payment two days apart that no bank labelled, which the app
// offers as a suggestion instead of deciding for itself. Categories are Plaid's, from
// https://plaid.com/docs/transactions/pfc-migration/
const OWN_MONEY = {
  4: [[CURRENT, "Rewards Credit Card payment", 180, "LOAN_PAYMENTS_CREDIT_CARD_PAYMENT"]],
  5: [[CARD, "PAYMENT RECEIVED THANK YOU", -180, null]],
};

// A one-off faster payment, twice a year, that neither bank labelled. There are only a
// few so the demo shows what an unsure match looks like without burying the page in them.
const UNLABELLED_MOVE = { 10: [[CURRENT, "FPS TO EASY SAVER 7730", 100, null]], 12: [[SAVINGS, "FPS FROM CURRENT 4821", -100, null]] };
const OCCASIONAL_MONTHS = [3, 9];

/**
 * A second card that never goes down: £75 a month paid, and nearly all of it goes on interest and on
 * the £27 still being spent on it. Kept level on purpose, so the balance the demo states is the one its
 * own transactions walk back to. Interest is by the day, as a real card's is.
 */
function oldCardOn(iso) {
  const [year, month, day] = iso.split("-").map(Number);
  if (day === 6) return [[OLD_CARD, "Specsavers Contact Lenses", 27, "Health & fitness"]];
  if (day === 12) {
    const daysSinceLast = new Date(year, month - 1, 0).getDate();
    return [[OLD_CARD, "INTEREST CHARGED", Math.round(daysSinceLast * 158) / 100, "BANK_FEES_INTEREST_CHARGE"]];
  }
  if (day === 14 && month === 3) return [[OLD_CARD, "LATE PAYMENT FEE", 12, "BANK_FEES_LATE_FEES"]];
  if (day === 18) return [[CURRENT, "Harbour Card payment", 75, "LOAN_PAYMENTS_CREDIT_CARD_PAYMENT"]];
  if (day === 19) return [[OLD_CARD, "PAYMENT RECEIVED THANK YOU", -75, null]];
  return [];
}

const WEEKDAYS = [1, 2, 3, 4, 5];
const EVERY_DAY = [0, 1, 2, 3, 4, 5, 6];
// [days, chance, account, shops, least, most, category]
const EVERYDAY = [
  [WEEKDAYS, 0.72, CURRENT, ["TfL Travel Charge"], 2.8, 8.4, "Transport"],
  [WEEKDAYS, 0.34, CURRENT, ["Pret A Manger"], 3.6, 8.2, "Eating out"],
  [EVERY_DAY, 0.16, CURRENT, ["Costa Coffee"], 3.1, 5.4, "Eating out"],
  [[6], 1, CURRENT, ["Tesco Superstore", "Sainsbury's", "Aldi"], 46, 84, "Groceries"],
  [[0, ...WEEKDAYS], 0.36, CURRENT, ["Tesco Express", "Sainsbury's Local", "Co-op", "Waitrose"], 4, 18.5, "Groceries"],
  [[5, 6], 0.45, CARD, ["Dishoom", "Nando's", "Wagamama", "Franco Manca"], 14, 46, "Eating out"],
  [[5], 0.4, CURRENT, ["The Crown Tavern"], 9, 27, "Eating out"],
  [EVERY_DAY, 0.11, CARD, ["Deliveroo"], 15, 31, "Eating out"],
  [EVERY_DAY, 0.05, CARD, ["Uber"], 7, 22, "Transport"],
  [EVERY_DAY, 0.03, CARD, ["Trainline"], 18, 58, "Transport"],
  [EVERY_DAY, 0.09, CARD, ["Amazon.co.uk"], 6, 58, "Shopping"],
  [EVERY_DAY, 0.07, CARD, ["Uniqlo", "Boots", "John Lewis", "Waterstones"], 8, 64, "Shopping"],
  [EVERY_DAY, 0.04, CARD, ["Odeon Cinemas"], 9, 24, "Entertainment"],
];

function entriesOn(iso) {
  const date = parseISO(iso);
  const random = randomFrom(Number(iso.replaceAll("-", "")));
  const entries = [...(MONTHLY[date.getDate()] ?? []), ...(OWN_MONEY[date.getDate()] ?? [])];
  if (OCCASIONAL_MONTHS.includes(date.getMonth() + 1)) entries.push(...(UNLABELLED_MOVE[date.getDate()] ?? []));
  if (iso === payday(iso.slice(0, 7))) entries.push([CURRENT, "Northway Digital Ltd Salary", -2650, "Income"]);
  // The day after payday, £250 is swept into savings.
  if (iso === addDays(payday(iso.slice(0, 7)), 1)) {
    entries.push([CURRENT, "Transfer to Easy Saver", 250, "TRANSFER_OUT_SAVINGS"]);
    entries.push([SAVINGS, "Transfer from Current Account", -250, "TRANSFER_IN_SAVINGS"]);
  }
  for (const [days, chance, account, shops, least, most, category] of EVERYDAY) {
    // Always drawn, so one shop's luck doesn't change the next one's.
    const [happens, which, howMuch] = [random(), random(), random()];
    if (!days.includes(date.getDay()) || happens >= chance) continue;
    const amount = Math.round((least + howMuch * (most - least)) * 100) / 100;
    entries.push([account, shops[Math.floor(which * shops.length)], amount, category]);
  }
  entries.push(...oldCardOn(iso));
  return entries;
}

const DISPLAY = { "NETFLIX.COM": "Netflix", "APPLE.COM/BILL": "Apple", "Amazon.co.uk": "Amazon", "INTEREST CHARGED": "Interest charged", "LATE PAYMENT FEE": "Late payment fee" };
const displayName = (raw) => DISPLAY[raw] ?? raw.replace(/ Ltd\b/, "");
const retailerName = (raw) => displayName(raw).replace(/ (Superstore|Express|Local)$/, "");

function bill(id, title, amount, day, type = "PAYMENT") {
  return { id, title, amount, day, type, recurrence: "MONTHLY" };
}

/** One card payment from the last week, taken twice: the example behind "Did they charge you twice?". */
function addDoubleCharge(transactions, today) {
  const i = transactions.findLastIndex((tx) => tx.accountId === CARD && tx.amount >= 10 && tx.plaidCategory !== "Entertainment" && tx.transactionDate < today);
  transactions.splice(i + 1, 0, { ...transactions[i] });
  transactions.forEach((tx, index) => { tx.id = index + 1; });
}

/**
 * A charge the bank settled for more than it first published, and one it took back.
 *
 * Both are everyday bank behaviour and both are invisible in most apps, so the demo shows them: the
 * pub bill that went through at the price on the receipt and settled higher once the tip was added,
 * and a charge that was reversed and now sits on the statement with a line through it.
 */
function addBankChanges(transactions, today) {
  const tipped = transactions.findLast(
    (tx) => tx.accountId === CURRENT && tx.plaidCategory === "Eating out" && tx.amount >= 9
      && daysBetween(tx.transactionDate, today) > 2
  );
  if (tipped) {
    tipped.amendedFrom = tipped.amount;
    tipped.amount = Math.round(tipped.amount * 112.5) / 100;
  }
  const reversed = transactions.findLast(
    (tx) => tx.accountId === CURRENT && tx.amount >= 40 && tx.plaidCategory === "Groceries" && tx !== tipped
  );
  if (reversed) reversed.withdrawn = true;
}

/**
 * A flatshare: the big grocery runs and the water bill go three ways.
 *
 * <p>This is the case the feature exists for. Without it the demo account looks like somebody who
 * spends £150 a week on food on their own, which is both wrong and not what the screen is for.
 */
function addSharedBills(transactions, today) {
  const people = [{ id: 1, name: "Priya" }, { id: 2, name: "Sam" }];
  const shared = transactions.filter(
    (tx) => tx.accountId === CURRENT && !tx.withdrawn && tx.plaidCategory === "Groceries"
      && tx.amount >= 35 && daysBetween(tx.transactionDate, today) <= 60
  );
  let theirs = 0;
  for (const tx of shared) {
    // Three ways, rounding down, so the spare pennies stay with whoever paid.
    const each = Math.floor((tx.amount / 3) * 100) / 100;
    tx.sharedWith = people.map((person) => ({ housemateId: person.id, name: person.name, amount: each }));
    theirs += each;
  }
  const settled = Math.round(theirs * 0.6 * 100) / 100;
  return people.map((person) => ({
    housemateId: person.id, name: person.name,
    theirShareOfBills: Math.round(theirs * 100) / 100,
    settled: person.id === 1 ? settled : 0,
    owed: Math.round((theirs - (person.id === 1 ? settled : 0)) * 100) / 100,
    billsShared: shared.length,
    summary: "",
  })).map((person) => ({
    ...person,
    summary: `${person.name} owes you £${person.owed.toFixed(2)}.`,
  }));
}

/** The whole account as it stands on a day. */
export function buildAccount(today) {
  const thisMonth = today.slice(0, 7);
  const transactions = [];
  for (let day = `${addMonths(thisMonth, -HISTORY_MONTHS)}-01`; day <= today; day = addDays(day, 1)) {
    for (const [accountId, name, amount, category] of entriesOn(day)) {
      transactions.push({
        id: transactions.length + 1, accountId, name, merchant: displayName(name), retailer: retailerName(name), amount,
        plaidCategory: category, userCategory: null, transactionDate: day, pending: false, note: null,
        withdrawn: false, amendedFrom: null, sharedWith: [],
      });
    }
  }
  addDoubleCharge(transactions, today);
  addBankChanges(transactions, today);
  const balances = addSharedBills(transactions, today);
  // Last, and derived, never stored: the API reads a transaction's own share off its amount, so a
  // later change to the amount cannot leave a stale share behind. The demo works the same way.
  for (const tx of transactions) {
    const splitOff = tx.sharedWith.reduce((total, person) => total + person.amount, 0);
    tx.yourShare = Math.round((tx.amount - splitOff) * 100) / 100;
  }
  const updated = new Date(parseISO(today).getTime() + 7 * 3_600_000).toISOString();
  const account = (id, name, officialName, type, subtype, mask, currentBalance, availableBalance) => ({
    id, name, officialName, type, subtype, mask, currentBalance, availableBalance, currency: "GBP", balanceUpdatedAt: updated,
  });

  return {
    today,
    accounts: [
      account(CURRENT, "Current Account", "Classic Current Account", "depository", "checking", "4821", 684.2, 684.2),
      account(SAVINGS, "Easy Saver", "Easy Access Saver", "depository", "savings", "7730", 6250, 6250),
      account(CARD, "Rewards Credit Card", "Rewards Credit Card", "credit", "credit card", "1194", 412.86, 2587.14),
      account(OLD_CARD, "Harbour Card", "Harbour Classic Credit Card", "credit", "credit card", "6052", 2340, 660),
    ],
    transactions,
    events: [
      bill(1, "Hartley Lettings rent", 950, 1),
      bill(2, "PureGym", 24.99, 2, "SUBSCRIPTION"),
      bill(3, "Camden Council Tax", 142, 3),
      bill(4, "Octopus Energy", 82, 5),
      { ...bill(5, "Netflix", 10.99, 8, "SUBSCRIPTION"), onCard: true },
      bill(6, "BT Broadband", 32.99, 12, "SUBSCRIPTION"),
      { ...bill(7, "Spotify", 12.99, 15, "SUBSCRIPTION"), onCard: true },
      bill(8, "Submit meter reading", null, 25, "TASK"),
      { id: 12, title: "Headspace", amount: 49.99, date: addDays(today, 2), joinedOn: addDays(today, -5), type: "SUBSCRIPTION", recurrence: "YEARLY", onCard: true },
      { id: 11, title: "Train tickets", amount: 86, date: addDays(today, 3), type: "PAYMENT", recurrence: "NONE" },
      { id: 9, title: "Car insurance renewal", amount: 412, date: addDays(today, 16), type: "PAYMENT", recurrence: "NONE" },
      { id: 10, title: "Book the car's MOT", amount: null, date: addDays(today, 9), type: "TASK", recurrence: "NONE" },
    ],
    income: { name: "Northway Digital Salary", amount: 2650 },
    balances,
    budgets: [["Groceries", 380], ["Eating out", 260], ["Transport", 150], ["Shopping", 160], ["Entertainment", 45]]
      .map(([category, monthlyLimit], i) => ({ id: i + 1, category, monthlyLimit })),
    goals: [
      {
        id: 1, name: "Holiday in Lisbon", emoji: "✈️", targetAmount: 1500, targetDate: `${addMonths(thisMonth, 6)}-01`,
        saved: [270, 120, 120, 120, 120, 120], every: 120,
      },
      { id: 2, name: "Emergency fund", emoji: "🛟", targetAmount: 5000, targetDate: null, saved: [2000, 700, 500] },
      { id: 3, name: "New laptop", emoji: "💻", targetAmount: 1200, targetDate: `${addMonths(thisMonth, 8)}-01`, saved: [300] },
    ],
  };
}

/** The dates from one day to another, both included, on which an event falls. */
export function datesOf(event, from, to) {
  if (event.date) return event.date >= from && event.date <= to ? [event.date] : [];
  const dates = [];
  for (let month = from.slice(0, 7); month <= to.slice(0, 7); month = addMonths(month, 1)) {
    const date = `${month}-${pad(event.day)}`;
    if (date >= from && date <= to) dates.push(date);
  }
  return dates;
}

export const lastDayOf = (month) => {
  const [year, m] = month.split("-").map(Number);
  return toISO(new Date(year, m, 0));
};

export { CARD, CURRENT, OLD_CARD, SAVINGS };
