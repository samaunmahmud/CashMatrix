// Why a category's spending changed: how much of it was paying more often, and how much was each payment
// costing more. The same arithmetic as the backend's ChangeBreakdown.java, held to the same worked example
// (see spendingChange.test.js), so the demo and the server cannot drift apart.
//
// Spending is payments times average payment, S = n*a, so the change splits into two causes and a leftover:
//
//   dS = n1*a1 - n0*a0 = (n1-n0)*a0 + n0*(a1-a0) + (n1-n0)*(a1-a0)
//
// That leftover belongs to neither cause, and which one it lands on depends only on the order of the
// arithmetic. Splitting it down the middle -- the symmetric, or Shapley, decomposition -- gives two effects
// that add back up to the change exactly:
//
//   how often = (n1 - n0) * (a0 + a1) / 2
//   how much  = (a1 - a0) * (n0 + n1) / 2

/** A change is put down to one cause when that cause does at least this much of the work. */
const DOMINANT = 0.65;

/** How many months of history a category needs before its usual wobble can be judged. */
export const MIN_MONTHS_FOR_NORMAL = 3;

const pence = (value) => Math.round(value * 100) / 100;

/**
 * Splits one category's change.
 *
 * @param before     { payments, total } for the earlier month
 * @param after      { payments, total } for the later month
 * @param usualSwing what the category usually moves by, or null when the history is too short
 */
export function split(category, before, after, usualSwing = null) {
  const change = pence(after.total - before.total);
  let howOften;
  let howMuch;
  let cause;

  if (before.payments === 0 && after.payments === 0) {
    [howOften, howMuch, cause] = [0, 0, "UNCHANGED"];
  } else if (before.payments === 0) {
    // Nothing to average against, so the whole change is that the spending started at all.
    [howOften, howMuch, cause] = [change, 0, "STARTED"];
  } else if (after.payments === 0) {
    [howOften, howMuch, cause] = [change, 0, "STOPPED"];
  } else {
    const averageBefore = before.total / before.payments;
    const averageAfter = after.total / after.payments;
    howOften = pence((after.payments - before.payments) * ((averageBefore + averageAfter) / 2));
    // The other effect takes the remainder, so the two always add up to the change to the penny.
    howMuch = pence(change - howOften);
    cause = causeOf(howOften, howMuch);
  }

  return {
    category,
    paymentsBefore: before.payments,
    totalBefore: pence(before.total),
    paymentsAfter: after.payments,
    totalAfter: pence(after.total),
    averageBefore: before.payments === 0 ? null : pence(before.total / before.payments),
    averageAfter: after.payments === 0 ? null : pence(after.total / after.payments),
    change,
    howOften,
    howMuch,
    cause,
    usualSwing,
    unusual: usualSwing != null && Math.abs(change) > usualSwing,
  };
}

function causeOf(howOften, howMuch) {
  const weight = Math.abs(howOften) + Math.abs(howMuch);
  if (weight === 0) return "UNCHANGED";
  const oftenShare = Math.abs(howOften) / weight;
  if (oftenShare >= DOMINANT) return "HOW_OFTEN";
  if (1 - oftenShare >= DOMINANT) return "HOW_MUCH";
  return "BOTH";
}

/**
 * What a category usually moves by from one month to the next: the median of the absolute changes across the
 * months given, oldest first. The median rather than the average, so one unusual month does not raise the bar
 * it is meant to be judged against. Null with fewer than three months to go on.
 */
export function usualSwing(monthlyTotals) {
  if (!monthlyTotals || monthlyTotals.length < MIN_MONTHS_FOR_NORMAL) return null;
  const changes = monthlyTotals.slice(1).map((total, i) => Math.abs(total - monthlyTotals[i])).sort((a, b) => a - b);
  if (changes.length === 0) return null;
  const middle = Math.floor(changes.length / 2);
  const median = changes.length % 2 ? changes[middle] : (changes[middle - 1] + changes[middle]) / 2;
  return pence(median);
}

/** Biggest movement first, in either direction: the order a reader wants. */
export function byBiggestMove(splits) {
  return [...splits].sort((a, b) => Math.abs(b.change) - Math.abs(a.change) || a.category.localeCompare(b.category));
}

/**
 * The breakdown as a sentence, in the units a person thinks in: payments and pounds, not effects and residuals.
 * Takes a money formatter so it can be used with whatever currency the account is in.
 */
export function explain(breakdown, money) {
  const { paymentsBefore, paymentsAfter, averageBefore, averageAfter, cause } = breakdown;
  const times = Math.abs(paymentsAfter - paymentsBefore);
  const payments = `${times} ${times === 1 ? "payment" : "payments"}`;
  const eachBy = averageBefore == null || averageAfter == null ? 0 : averageAfter - averageBefore;
  const each = `${money(Math.abs(eachBy))} ${eachBy > 0 ? "more" : "less"} each`;

  switch (cause) {
    case "UNCHANGED":
      return "No change.";
    case "STARTED":
      return `New this month: ${payments}, ${money(breakdown.totalAfter)} in total.`;
    case "STOPPED":
      return `Nothing this month, after ${money(breakdown.totalBefore)} last month.`;
    case "HOW_OFTEN":
      return `Mostly how often: ${payments} ${paymentsAfter > paymentsBefore ? "more" : "fewer"} than last month.`;
    case "HOW_MUCH":
      return `Mostly how much: the same sort of number of payments, ${each}.`;
    default:
      return `Both: ${payments} ${paymentsAfter > paymentsBefore ? "more" : "fewer"}, and ${each}.`;
  }
}
