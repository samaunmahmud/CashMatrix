import { Link } from "react-router-dom";
import { formatMoney } from "../format";
import { BankIcon } from "./Icons";

const LABELS = {
  checking: "Current account",
  savings: "Savings",
  "credit card": "Credit card",
  cd: "Deposit",
  "money market": "Money market",
};

// What to lead with depends on the kind of account: spendable money for a current account,
// what is owed for a card.
function describe(account) {
  const isCredit = account.type === "credit";
  const headline = isCredit ? account.currentBalance : account.availableBalance ?? account.currentBalance;
  const label = LABELS[account.subtype] || (isCredit ? "Credit card" : "Account");
  return {
    label,
    headline,
    headlineCaption: isCredit ? "Balance owed" : "Available",
    secondary: isCredit
      ? account.availableBalance != null && { caption: "Available credit", value: account.availableBalance }
      : account.availableBalance != null &&
        account.currentBalance != null &&
        account.currentBalance !== account.availableBalance && { caption: "Balance", value: account.currentBalance },
  };
}

/** A tappable account card that opens the account's own page, as in a banking app. */
export default function AccountCard({ account }) {
  return (
    // No aria-label: it would replace the card's visible text with a shorter name that
    // leaves out the balance, so what you see would not be what a screen reader or a
    // speech-input user gets (WCAG 2.5.3).
    <Link to={`/accounts/${account.id}`} className="account-link">
      <AccountSummary account={account} />
      <span className="sr-only">View transactions</span>
    </Link>
  );
}

export function AccountSummary({ account }) {
  const { label, headline, headlineCaption, secondary } = describe(account);

  return (
    <article className="account-card">
      <div className="account-card-top">
        <span className="account-icon"><BankIcon size={18} /></span>
        <div className="account-names">
          <h3>{account.name}</h3>
          <p className="muted">
            {label}
            {account.mask ? ` · •• ${account.mask}` : ""}
          </p>
        </div>
      </div>

      <div className="account-balance">
        <span className="account-balance-caption">{headlineCaption}</span>
        <span className="account-balance-amount">
          {headline != null ? formatMoney(headline, account.currency) : "Not available"}
        </span>
      </div>

      {secondary && (
        <p className="account-secondary">
          {secondary.caption} <strong>{formatMoney(secondary.value, account.currency)}</strong>
        </p>
      )}
    </article>
  );
}
