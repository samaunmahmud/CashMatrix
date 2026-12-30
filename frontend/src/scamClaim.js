// Whether a payment the user thinks was a scam falls under the UK reimbursement
// requirement, and how long is left to claim it.
//
// This is the same reading of the rules as the Java in ScamClaimRules, and both are held
// to the worked examples in docs/app-scam/worked-examples.json so they cannot drift
// apart. It lives here as well as on the server because the demo account runs in the
// browser, with no server to ask.
//
// Sources, both read on 27 December 2026:
//   Payment Systems Regulator, "APP fraud reimbursement protections"
//   https://www.psr.org.uk/information-for-consumers/app-fraud-reimbursement-protections/
//   Financial Ombudsman Service, "APP fraud and other scams involving authorised payments"
//   https://www.financial-ombudsman.org.uk/businesses/complaints-deal/fraud-scams/app-fraud-scams-involving-authorised-payments

import { parseISO, toISO } from "./dates";

/** Payments made before this date are outside the requirement. */
export const RULES_START = "2024-10-07";
export const MAXIMUM_CLAIM = 85000;
export const MAXIMUM_EXCESS = 100;
export const CLAIM_WINDOW_MONTHS = 13;
export const REIMBURSE_BUSINESS_DAYS = 5;
export const OUTCOME_BUSINESS_DAYS = 35;

/** Easter Sunday by the anonymous Gregorian computus, as set out by Meeus. */
export function easterSunday(year) {
  const a = year % 19;
  const b = Math.floor(year / 100);
  const c = year % 100;
  const d = Math.floor(b / 4);
  const e = b % 4;
  const f = Math.floor((b + 8) / 25);
  const g = Math.floor((b - f + 1) / 3);
  const h = (19 * a + b - d - g + 15) % 30;
  const i = Math.floor(c / 4);
  const k = c % 4;
  const l = (32 + 2 * e + 2 * i - h - k) % 7;
  const m = Math.floor((a + 11 * h + 22 * l) / 451);
  const month = Math.floor((h + l - 7 * m + 114) / 31);
  const day = ((h + l - 7 * m + 114) % 31) + 1;
  return new Date(year, month - 1, day);
}

const shift = (date, days) => {
  const moved = new Date(date);
  moved.setDate(moved.getDate() + days);
  return moved;
};

/** The first or last Monday of a month (month is zero-based, as Date wants it). */
const mondayIn = (year, month, last) => {
  if (last) {
    const lastDay = new Date(year, month + 1, 0);
    return shift(lastDay, -((lastDay.getDay() + 6) % 7));
  }
  const first = new Date(year, month, 1);
  return shift(first, (8 - first.getDay()) % 7);
};

const holidayCache = new Map();

/**
 * Bank holidays in England and Wales, worked out from the published rules. One-off
 * holidays, and ones Parliament has moved, are not predictable and are not included:
 * a deadline near one of those could be a day or two out.
 */
export function bankHolidays(year) {
  if (holidayCache.has(year)) return holidayCache.get(year);
  const easter = easterSunday(year);
  const holidays = [
    toISO(shift(easter, -2)), // Good Friday
    toISO(shift(easter, 1)), // Easter Monday
    toISO(mondayIn(year, 4, false)),
    toISO(mondayIn(year, 4, true)),
    toISO(mondayIn(year, 7, true)),
  ];
  // New Year, Christmas and Boxing Day each move to the next free working day.
  for (const fixed of [new Date(year, 0, 1), new Date(year, 11, 25), new Date(year, 11, 26)]) {
    let moved = fixed;
    while (moved.getDay() === 0 || moved.getDay() === 6 || holidays.includes(toISO(moved))) {
      moved = shift(moved, 1);
    }
    holidays.push(toISO(moved));
  }
  const sorted = [...holidays].sort();
  holidayCache.set(year, sorted);
  return sorted;
}

export function isBusinessDay(iso) {
  const date = parseISO(iso);
  if (date.getDay() === 0 || date.getDay() === 6) return false;
  return !bankHolidays(date.getFullYear()).includes(iso);
}

/**
 * The count-th working day strictly after a date. Zero is the day itself, weekend or
 * not, because a deadline of no days is the moment it was set.
 */
export function plusBusinessDays(iso, count) {
  if (count < 0) throw new RangeError(`businessDays must not be negative: ${count}`);
  let date = parseISO(iso);
  let counted = 0;
  while (counted < count) {
    date = shift(date, 1);
    if (isBusinessDay(toISO(date))) counted += 1;
  }
  return toISO(date);
}

/**
 * Months later, with the day of the month clamped rather than spilling over: thirteen
 * months after 31 January is the end of February, not the start of March.
 */
export function plusMonths(iso, months) {
  const [year, month, day] = iso.split("-").map(Number);
  const target = new Date(year, month - 1 + months, 1);
  const lastDay = new Date(target.getFullYear(), target.getMonth() + 1, 0).getDate();
  return toISO(new Date(target.getFullYear(), target.getMonth(), Math.min(day, lastDay)));
}

export const claimDeadline = (lastPayment) => plusMonths(lastPayment, CLAIM_WINDOW_MONTHS);

const daysBetween = (from, to) =>
  Math.round((parseISO(to) - parseISO(from)) / 86400000);

const BLOCKERS = {
  "before-the-rules": {
    reason:
      "The requirement covers payments made on or after 7 October 2024. Transfers made before " +
      "then were covered by a voluntary code instead, and the bank may still look at a complaint.",
    source: "PSR, APP fraud reimbursement protections",
  },
  "rail-unknown": {
    reason:
      "This only applies to transfers between UK bank accounts over Faster Payments or CHAPS. " +
      "Check your statement for how the money left before going further.",
    source: "PSR, APP fraud reimbursement protections",
  },
  "rail-card": {
    reason:
      "Card payments are not covered by this requirement, but they have their own protection: " +
      "ask your bank about a chargeback, or about section 75 if it was a credit card.",
    source: "PSR, APP fraud reimbursement protections",
  },
  "rail-cash-or-cheque": {
    reason:
      "Cash and cheques are not covered by this requirement. They have separate protections, " +
      "so it is still worth telling the bank.",
    source: "PSR, APP fraud reimbursement protections",
  },
  "rail-international": {
    reason:
      "International payments are outside this requirement. The ombudsman can still look at " +
      "whether the bank should have stepped in.",
    source: "Financial Ombudsman Service, APP fraud and other scams",
  },
  "rail-crypto": {
    reason: "Payments made in cryptocurrency are outside this requirement.",
    source: "Financial Ombudsman Service, APP fraud and other scams",
  },
  "own-account": {
    reason:
      "Money moved to an account you control is not covered, even when it was stolen from there " +
      "afterwards, and that includes a crypto wallet in your name. The ombudsman can still ask " +
      "whether the bank should have warned you.",
    source: "Financial Ombudsman Service, APP fraud and other scams",
  },
  "civil-dispute": {
    reason:
      "Paying a real business for something that never arrived, or arrived faulty, is a dispute " +
      "rather than a scam, and is covered by the Consumer Rights Act instead.",
    source: "PSR, APP fraud reimbursement protections",
  },
  "larger-business": {
    reason:
      "The requirement covers individuals, microenterprises and charities. Larger businesses " +
      "fall outside it.",
    source: "PSR and FOS, APP scam reimbursement",
  },
  "firm-outside": {
    reason:
      "Credit unions, municipal banks and national savings banks are outside these arrangements.",
    source: "PSR, APP fraud reimbursement protections",
  },
};

const RAIL_BLOCKER = {
  UK_BANK_TRANSFER: null,
  UNKNOWN: "rail-unknown",
  CARD: "rail-card",
  CASH: "rail-cash-or-cheque",
  CHEQUE: "rail-cash-or-cheque",
  INTERNATIONAL_TRANSFER: "rail-international",
  CRYPTOCURRENCY: "rail-crypto",
};

/** What the rules say about a payment, given what the user has told us. */
export function assess(facts) {
  const {
    paymentDates,
    amount,
    rail,
    claimant,
    nature,
    destination,
    vulnerable = false,
    sendingFirmCovered = true,
    claimedOn,
  } = facts;

  if (!paymentDates?.length) throw new RangeError("a claim needs at least one payment date");
  if (!(amount > 0)) throw new RangeError("a claim needs a positive amount");

  const dates = [...paymentDates].sort();
  const lastPayment = dates[dates.length - 1];
  const firstPayment = dates[0];
  const deadline = claimDeadline(lastPayment);
  const daysLeftToClaim = daysBetween(claimedOn, deadline);
  const inTime = daysLeftToClaim >= 0;

  const codes = [];
  const notes = [];

  if (firstPayment < RULES_START) {
    if (lastPayment < RULES_START) codes.push("before-the-rules");
    else
      notes.push(
        "Some of these payments were made before 7 October 2024. The requirement only reaches " +
          "the ones made on or after that date; ask the bank to look at the earlier ones under " +
          "the voluntary code.",
      );
  }

  // A rail we know of may legitimately have no blocker, so "no entry" and "entry is
  // null" have to be told apart: ?? would turn the covered case into an unknown one.
  const railBlocker = Object.hasOwn(RAIL_BLOCKER, rail) ? RAIL_BLOCKER[rail] : "rail-unknown";
  if (railBlocker) codes.push(railBlocker);
  if (destination === "OWN_ACCOUNT") codes.push("own-account");
  if (nature === "CIVIL_DISPUTE") codes.push("civil-dispute");
  if (claimant === "LARGER_BUSINESS") codes.push("larger-business");
  if (!sendingFirmCovered) codes.push("firm-outside");

  const blockers = codes.map((code) => ({ code, ...BLOCKERS[code] }));
  if (!inTime) {
    blockers.push({
      code: "out-of-time",
      reason:
        `A claim has to be made within thirteen months of the last payment, and that ran out on ` +
        `${deadline}. It is still worth asking: the bank can look at it anyway, and the ombudsman ` +
        `has its own time limits.`,
      source: "PSR and FOS, APP scam reimbursement",
    });
  }

  const excessThatMayApply = vulnerable ? 0 : MAXIMUM_EXCESS;
  const withinCap = Math.min(amount, MAXIMUM_CLAIM);
  const amountAboveCap = Math.max(amount - withinCap, 0);
  const maximumPayout = Math.max(withinCap - excessThatMayApply, 0);

  if (amountAboveCap > 0) {
    notes.push(
      "The requirement stops at £85,000 per scam. The Financial Ombudsman Service can look at " +
        "more than that, so take the rest to them if the bank refuses.",
    );
  }
  notes.push(
    vulnerable
      ? "Because you were vulnerable to this scam, the bank cannot deduct an excess, and cannot " +
        "refuse you on the grounds of gross negligence."
      : "The bank may deduct an excess of up to £100. Some banks charge less, or nothing at all.",
  );
  if (dates.length > 1) {
    notes.push(
      `The thirteen months run from the last payment, ${lastPayment}, so the earlier ones are ` +
        "still in time.",
    );
  }

  return {
    covered: blockers.length === 0,
    blockers,
    lastPayment,
    claimDeadline: deadline,
    daysLeftToClaim,
    inTime,
    maximumPayout,
    amountAboveCap,
    excessThatMayApply,
    reimburseBy: plusBusinessDays(claimedOn, REIMBURSE_BUSINESS_DAYS),
    outcomeBy: plusBusinessDays(claimedOn, OUTCOME_BUSINESS_DAYS),
    notes,
    checkedOn: claimedOn,
  };
}

const LOOKS_LIKE_A_TRANSFER =
  /\b(faster payment|fp to|bank transfer|transfer to|payment to|sent to|bank giro|standing order|mobile payment|pay person|to a person)\b/i;
const LOOKS_LIKE_A_PERSON = /^(MR|MRS|MS|MISS|DR)?\s*[A-Z](\s|\.)?[A-Z]?\s+[A-Z][A-Z'-]{1,19}$/;

/** Why a payment was picked out for review, or null if it was not. */
export function reviewReason(tx) {
  const name = (tx.name ?? "").trim();
  const category = (tx.userCategory || tx.plaidCategory || "").toLowerCase();
  if (LOOKS_LIKE_A_TRANSFER.test(name))
    return "Your bank labelled this as a transfer rather than a purchase.";
  if (category.includes("transfer")) return "It is filed under transfers.";
  if (LOOKS_LIKE_A_PERSON.test(name)) return "The name reads like a person rather than a shop.";
  return null;
}

/**
 * Transfers still inside the thirteen-month window, soonest deadline first. Not an
 * accusation: most of these are money sent to friends, family or a landlord.
 */
export function candidates(transactions, today) {
  return transactions
    .filter((tx) => tx.amount > 0 && !tx.pending && tx.transactionDate >= RULES_START)
    .map((tx) => ({ tx, reason: reviewReason(tx) }))
    .filter(({ reason }) => reason !== null)
    .map(({ tx, reason }) => {
      const deadline = claimDeadline(tx.transactionDate);
      return {
        transactionId: tx.id,
        paymentDate: tx.transactionDate,
        name: tx.name,
        amount: tx.amount,
        claimDeadline: deadline,
        daysLeftToClaim: daysBetween(today, deadline),
        reason,
      };
    })
    .filter((candidate) => candidate.daysLeftToClaim >= 0)
    .sort((a, b) => a.daysLeftToClaim - b.daysLeftToClaim);
}
