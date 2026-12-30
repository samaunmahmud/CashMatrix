// Which money is which.
//
// The home page shows a forecast of the weeks ahead beside a row of totals, and the two have to
// agree about what counts. The forecast is current accounts only: money in a savings account is
// not what pays Friday's rent, and the server's BalanceForecastService leaves it out for exactly
// that reason. The totals row used to count savings in, so a demo with £6,250 put aside read
// "All accounts, less cards £6,521" immediately above a forecast of going £1,625 overdrawn and a
// caption saying savings were not counted. Every number was right under its own definition and
// the panel as a whole was nonsense.
//
// Kept here as a pure module so the split can be tested: the dashboard itself has no test setup.
// This must stay in step with BalanceForecastService.spendable on the server.

/** Plaid's subtype for a savings account. Compared without case, as the API is inconsistent. */
const SAVINGS = "savings";

const isSavings = (account) => account.subtype?.toLowerCase() === SAVINGS;

const withBalance = (accounts, match) =>
  (accounts ?? []).filter((account) => match(account) && account.currentBalance != null);

/**
 * Splits the linked accounts into the three kinds the home page talks about.
 *
 * `total` is current accounts less what is owed on cards: the money actually available to spend.
 * It is null when the accounts are in more than one currency, because adding pounds to euros
 * would produce a number that means nothing, and null when there is nothing to add up.
 */
export function splitAccounts(accounts) {
  const spendable = withBalance(accounts, (a) => a.type === "depository" && !isSavings(a));
  const savings = withBalance(accounts, (a) => a.type === "depository" && isSavings(a));
  const cards = withBalance(accounts, (a) => a.type === "credit");

  const sum = (list) => list.reduce((running, a) => running + a.currentBalance, 0);
  const currencies = new Set([...spendable, ...savings, ...cards].map((a) => a.currency));
  const oneCurrency = currencies.size === 1;

  const cashTotal = sum(spendable);
  const savingsTotal = sum(savings);
  const owedOnCards = sum(cards);

  return {
    spendable,
    savings,
    cards,
    cashTotal,
    savingsTotal,
    owedOnCards,
    oneCurrency,
    total: spendable.length + cards.length > 0 && oneCurrency ? cashTotal - owedOnCards : null,
  };
}
