// Where a credit card's payments went over eighteen months: off the debt, or on the cost of having it.
//
// The same sums as the API's service/cards, for the demo, which has no server to ask. Both are held to
// the answers tools/card_cost_reference.py works out in docs/card-cost, so they cannot drift apart.
// The reasons behind each rule are written up once, beside the Java. Money is in whole pence.
import { daysBetween } from "./balanceAhead";
import { addDays, parseISO, toISO } from "./dates";

const WINDOW_MONTHS = 18;
const SMALL_BALANCE = 200_00;
const REASONABLE_MONTHS = 36;
const RATE_CHARGES = 6;
const RATE_CHARGES_NEEDED = 3;
const MAX_RATE = 100_000;
const MAX_MONTHS = 1200;
const MILLION = 1_000_000;

const INTEREST_CATEGORIES = ["INTEREST", "INTEREST CHARGED", "BANK_FEES_INTEREST_CHARGE"];
const FEE_CATEGORIES = ["BANK FEES", "LATE PAYMENT", "FOREIGN TRANSACTION", "CASH ADVANCE", "OVERDRAFT"];
const PAYMENT_CATEGORIES = ["CREDIT CARD", "PAYMENT"];
const INTEREST = /\binterest\b/;
const FEE = /\b(late|annual|monthly|account|cash|cash advance|over ?limit|foreign|non-sterling|transaction|returned|balance transfer)( payment| usage| transaction)? (fee|charge)\b/;
const PAYMENT = /\bpayment\b.*\b(received|thank you)\b|\bthank you\b.*\bpayment\b|\bdirect debit\b/;
const BOUNCED = /\b(returned|reversed|unpaid)\b.*\b(payment|direct debit)\b/;

/** INTEREST, FEE, PAYMENT, SPENDING, or CREDIT for money back that may be a payment or a refund. */
export function kindOf({ pence, name, category, ownTransfer }) {
  const bank = (category ?? "").trim().toUpperCase();
  const text = (name ?? "").toLowerCase();
  if (INTEREST_CATEGORIES.includes(bank)) return "INTEREST";
  if (FEE_CATEGORIES.includes(bank) || bank.startsWith("BANK_FEES")) return "FEE";
  if (!bank && INTEREST.test(text)) return "INTEREST";
  if (!bank && FEE.test(text)) return "FEE";
  const calledPayment = PAYMENT_CATEGORIES.includes(bank) || bank.startsWith("LOAN_PAYMENTS");
  if (pence < 0) {
    return ownTransfer || calledPayment || bank.startsWith("TRANSFER_IN") || PAYMENT.test(text) ? "PAYMENT" : "CREDIT";
  }
  return calledPayment || BOUNCED.test(text) ? "PAYMENT" : "SPENDING";
}

/** The same day so many months earlier, or the last day of that month when it is shorter. */
export function monthsBefore(iso, count) {
  const day = parseISO(iso);
  const month = new Date(day.getFullYear(), day.getMonth() - count, 1);
  const last = new Date(month.getFullYear(), month.getMonth() + 1, 0).getDate();
  return toISO(new Date(month.getFullYear(), month.getMonth(), Math.min(day.getDate(), last)));
}

/** part/whole of an amount, to the nearest penny, halves up. */
const share = (amount, part, whole) => Math.floor((amount * part + whole / 2) / whole);

const fixed = (payment) => () => payment;
const minimum = ({ basisPoints, floor }) => (owed, interest) => Math.max(floor, interest + share(owed, basisPoints, 10_000));

/** How long a balance takes to clear with nothing more spent, and what that costs. Nulls when it never does. */
export function payDown(balance, ratePpm, pay) {
  let owed = balance;
  let cost = 0;
  for (let month = 1; month <= MAX_MONTHS; month++) {
    const interest = share(owed, ratePpm, MILLION);
    const next = owed + interest - Math.min(owed + interest, pay(owed, interest));
    cost += interest;
    if (next <= 0) return { months: month, interest: cost };
    if (next >= owed) break; // it has stopped falling, and on the same terms it never starts again
    owed = next;
  }
  return { months: null, interest: null };
}

function leavesPersistentDebt(balance, ratePpm, payment) {
  let owed = balance;
  let cost = 0;
  for (let month = 0; month < WINDOW_MONTHS && owed > 0; month++) {
    const interest = share(owed, ratePpm, MILLION);
    cost += interest;
    owed += interest - Math.min(owed + interest, payment);
  }
  return balance - owed >= cost;
}

function smallestPayment(balance, ratePpm, enough) {
  let low = 0;
  let high = Math.ceil((balance + share(balance, ratePpm, MILLION)) / 100);
  while (low < high) {
    const middle = Math.floor((low + high) / 2);
    if (enough(middle * 100)) high = middle;
    else low = middle + 1;
  }
  return low * 100;
}

function verdictOf(monthsSeen, paid, credits, cost, lowest) {
  if (cost <= 0) return "NO_COST";
  if (monthsSeen < WINDOW_MONTHS) return "TOO_SOON";
  if (paid >= 2 * cost) return "NOT_PERSISTENT";
  if (lowest != null && lowest < SMALL_BALANCE) return "SMALL_BALANCE";
  if (lowest == null || paid + credits >= 2 * cost) return "CANNOT_TELL";
  return "PERSISTENT";
}

function rateCharged(lines, closing, today) {
  const charged = new Map();
  for (const line of lines) {
    if (line.kind === "INTEREST" && line.on <= today) charged.set(line.on, (charged.get(line.on) ?? 0) + line.pence);
  }
  const days = [...charged.keys()].sort();
  const rates = [];
  for (let i = 1; i < days.length; i++) {
    const length = daysBetween(days[i - 1], days[i]);
    if (length < 20 || length > 45) continue;
    let penceDays = 0;
    for (let day = days[i - 1]; day < days[i]; day = addDays(day, 1)) penceDays += Math.max(0, closing(day));
    const interest = charged.get(days[i]);
    if (penceDays === 0 || interest <= 0) continue;
    const rate = share(interest, 365 * MILLION, 12 * penceDays);
    if (rate > 0 && rate <= MAX_RATE) rates.push(rate);
  }
  const recent = rates.slice(-RATE_CHARGES);
  if (recent.length < RATE_CHARGES_NEEDED) return null;
  return { low: Math.min(...recent), high: Math.max(...recent), charges: recent.length, yours: false };
}

function plansFor(balance, rate, terms, usual) {
  const plan = (kind, payment, pay = fixed(payment)) =>
    ({ kind, payment, low: payDown(balance, rate.low, pay), high: payDown(balance, rate.high, pay) });
  const interest = share(balance, rate.high, MILLION);
  const first = Math.min(balance + interest, minimum(terms)(balance, interest));
  const leaves = smallestPayment(balance, rate.high, (p) => leavesPersistentDebt(balance, rate.high, p));
  const clears = smallestPayment(balance, rate.high, (p) => {
    const { months } = payDown(balance, rate.high, fixed(p));
    return months != null && months <= REASONABLE_MONTHS;
  });
  return [
    plan("MINIMUM", first, minimum(terms)),
    plan("SAME_EVERY_MONTH", Math.ceil(first / 100) * 100),
    ...(usual > 0 ? [plan("USUAL", usual)] : []),
    ...(leaves > 0 ? [plan("LEAVES_PERSISTENT_DEBT", leaves)] : []),
    plan("THREE_YEARS", clears),
    ...(terms.payment != null ? [plan("YOURS", terms.payment)] : []),
  ];
}

/**
 * @param lines   [{ on, pence, name, category, ownTransfer }], money onto the debt positive
 * @param balance what is owed now, in pence, or null when the bank did not say
 * @param terms   { ratePpm, basisPoints, floor, payment }; ratePpm null to work it out from the interest
 */
export function cardCost(lines, balance, today, terms) {
  const from = monthsBefore(today, WINDOW_MONTHS);
  const read = lines.map((line) => ({ ...line, kind: kindOf(line) }));
  const inside = read.filter((line) => line.on > from && line.on <= today);
  // "+ 0" because negating an empty sum gives JavaScript's -0, which prints as "-£0.00".
  const sum = (list, ...kinds) => list.filter((l) => kinds.includes(l.kind)).reduce((total, l) => total + l.pence, 0);
  const back = (list, kind) => -sum(list, kind) + 0;
  const [paid, credits] = [back(inside, "PAYMENT"), back(inside, "CREDIT")];
  const [interest, fees] = [sum(inside, "INTEREST"), sum(inside, "FEE")];

  const months = Array.from({ length: WINDOW_MONTHS }, (_, i) => {
    const [start, until] = [monthsBefore(today, WINDOW_MONTHS - i), monthsBefore(today, WINDOW_MONTHS - 1 - i)];
    const during = inside.filter((line) => line.on > start && line.on <= until);
    return { from: start, until, paid: back(during, "PAYMENT"), cost: sum(during, "INTEREST", "FEE") };
  });
  const earliest = read.reduce((first, line) => (line.on < first ? line.on : first), today);
  const monthsSeen = months.filter((month) => month.from >= earliest).length;

  const closing = (day) => read.reduce((owed, line) => (line.on > day ? owed - line.pence : owed), balance);
  const lowestBalance = balance == null ? null : Math.min(...[from, ...inside.map((line) => line.on)].map(closing));

  const typed = terms.ratePpm != null;
  const rate = typed ? { low: terms.ratePpm, high: terms.ratePpm, charges: 0, yours: true }
    : balance == null ? null : rateCharged(read, closing, today);
  const usual = months.slice(-6).map((month) => month.paid).sort((a, b) => a - b);
  return {
    verdict: verdictOf(monthsSeen, paid, credits, interest + fees, lowestBalance),
    from, monthsSeen, paid, credits, interest, fees, lowestBalance, months, rate,
    plans: rate && balance > 0 ? plansFor(balance, rate, terms, Math.max(0, Math.floor((usual[2] + usual[3]) / 2))) : [],
  };
}
