/**
 * Banks send some categories as codes rather than words: Plaid's own taxonomy uses
 * strings like TRANSFER_OUT_SAVINGS and LOAN_PAYMENTS_CREDIT_CARD_PAYMENT
 * (https://plaid.com/docs/transactions/pfc-migration/). Showing those to a person as
 * they come is no good, so a code is turned into something readable.
 */
const NAMED = {
  LOAN_PAYMENTS_CREDIT_CARD_PAYMENT: "Credit card payment",
  BANK_FEES_INTEREST_CHARGE: "Interest charged",
  BANK_FEES_LATE_FEES: "Late payment fees",
  TRANSFER_IN_SAVINGS: "Moved from savings",
  TRANSFER_OUT_SAVINGS: "Moved to savings",
};

const isCode = (name) => /^[A-Z][A-Z0-9]*(_[A-Z0-9]+)+$/.test(name);

export function readableCategory(name) {
  if (!name || !isCode(name)) return name;
  if (NAMED[name]) return NAMED[name];
  const words = name.toLowerCase().replaceAll("_", " ");
  return words.charAt(0).toUpperCase() + words.slice(1);
}

/** The category a transaction is filed under: the user's own if they chose one, otherwise the bank's. */
export const categoryOf = (tx) => readableCategory(tx.userCategory || tx.plaidCategory) || "Uncategorised";

/** Every category in use, most used first, for pickers and filters. */
export function knownCategories(transactions) {
  const counts = new Map();
  for (const tx of transactions) {
    for (const name of [tx.userCategory, tx.plaidCategory]) {
      if (name) {
        const readable = readableCategory(name);
        counts.set(readable, (counts.get(readable) ?? 0) + 1);
      }
    }
  }
  return [...counts.entries()].sort((a, b) => b[1] - a[1] || a[0].localeCompare(b[0])).map(([name]) => name);
}
