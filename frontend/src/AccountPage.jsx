import { useEffect, useMemo, useState } from "react";
import { Link, useParams } from "react-router-dom";
import { accountApi, transactionApi } from "./api";
import { AccountSummary } from "./components/AccountCard";
import CardCost from "./components/CardCost";
import BalanceCheckNotice from "./components/BalanceCheckNotice";
import { ChevronLeftIcon, SearchIcon } from "./components/Icons";
import { TransactionRows } from "./components/TransactionList";
import { categoryOf, knownCategories } from "./categories";
import useTransactionEditing from "./hooks/useTransactionEditing";
import { mediumDate } from "./dates";
import { formatMoney } from "./format";
import "./styles/account.css";

const PAGE = 30;

const FILTERS = [
  ["all", "All"],
  ["out", "Money out"],
  ["in", "Money in"],
];

/** Matches the merchant, the raw bank description, the category or the amount ("12.50"). */
function matches(tx, query) {
  if (!query) return true;
  const q = query.toLowerCase();
  return [tx.merchant, tx.name, categoryOf(tx), tx.note, Math.abs(tx.amount).toFixed(2)]
    .some((field) => field?.toLowerCase().includes(q));
}

export default function AccountPage() {
  const { id } = useParams();
  const [account, setAccount] = useState(undefined); // undefined while loading, null if not found
  const [transactions, setTransactions] = useState(null);
  const [error, setError] = useState(false);
  const [query, setQuery] = useState("");
  const [filter, setFilter] = useState("all");
  const [limit, setLimit] = useState(PAGE);
  const [reloadKey, setReloadKey] = useState(0);
  const [balanceCheck, setBalanceCheck] = useState(null);

  useEffect(() => {
    let active = true;
    Promise.all([accountApi.list(), transactionApi.list()])
      .then(([accounts, txs]) => {
        if (!active) return;
        setAccount(accounts.data.find((a) => String(a.id) === id) ?? null);
        setTransactions(txs.data.filter((tx) => String(tx.accountId) === id));
        setError(false);
      })
      .catch(() => active && setError(true));
    // Whether the figures add up is worth knowing but not worth failing the page over.
    accountApi
      .checks()
      .then((checks) => active && setBalanceCheck(checks.data.find((c) => String(c.accountId) === id) ?? null))
      .catch(() => {});
    return () => {
      active = false;
    };
  }, [id, reloadKey]);

  const shown = useMemo(
    () =>
      (transactions ?? [])
        .filter((tx) => filter === "all" || (filter === "out" ? tx.amount > 0 : tx.amount < 0))
        .filter((tx) => matches(tx, query.trim())),
    [transactions, filter, query]
  );
  // A charge the bank took back stays on the statement, struck through, but it is no longer money
  // spent, so it does not belong in the totals under it.
  const counted = shown.filter((tx) => !tx.withdrawn);
  const totalOut = counted.reduce((sum, tx) => (tx.amount > 0 ? sum + tx.amount : sum), 0);
  const totalIn = counted.reduce((sum, tx) => (tx.amount < 0 ? sum - tx.amount : sum), 0);
  const currency = account?.currency;
  const earliest = transactions?.length ? transactions[transactions.length - 1].transactionDate : null;
  const categories = useMemo(() => knownCategories(transactions ?? []), [transactions]);
  const editor = useTransactionEditing({
    setTransactions,
    reload: () => setReloadKey((key) => key + 1),
    currency,
    categories,
    accountNameOf: () => account?.name,
  });

  return (
    <div className="account-page">
      <Link to="/dashboard" className="back-link"><ChevronLeftIcon size={18} /> Home</Link>

      {error && (
        <div className="banner banner-error" role="alert">
          <span>We couldn't load this account.</span>
        </div>
      )}

      {account === null ? (
        <section className="card"><p className="empty-state">We couldn't find that account.</p></section>
      ) : account === undefined ? (
        !error && <div className="account-card skeleton account-hero" aria-busy="true" />
      ) : (
        <>
          <h1 className="sr-only">{account.name}</h1>
          <div className="account-hero"><AccountSummary account={account} /></div>
          <BalanceCheckNotice check={balanceCheck} currency={account.currency} />
          {account.type === "credit" && <CardCost key={account.id} accountId={account.id} />}

          <section className="card" aria-labelledby="statement-title">
            <div className="card-header">
              <h2 id="statement-title">Transactions</h2>
              {earliest && <span className="muted">Since {mediumDate(earliest)}</span>}
            </div>

            <div className="statement-tools">
              <label className="search-field">
                <SearchIcon size={18} />
                <span className="sr-only">Search transactions</span>
                <input
                  className="input"
                  type="search"
                  value={query}
                  onChange={(e) => {
                    setQuery(e.target.value);
                    setLimit(PAGE);
                  }}
                  placeholder="Search by name, category, note or amount"
                />
              </label>
              <fieldset className="segmented statement-filter">
                <legend className="sr-only">Show</legend>
                <div className="segmented-options">
                  {FILTERS.map(([value, label]) => (
                    <label key={value}>
                      <input type="radio" name="tx-filter" value={value} checked={filter === value} onChange={() => {
                        setFilter(value);
                        setLimit(PAGE);
                      }} />
                      <span>{label}</span>
                    </label>
                  ))}
                </div>
              </fieldset>
            </div>

            {transactions && shown.length > 0 && (
              <p className="statement-totals" role="status">
                {counted.length} transaction{counted.length === 1 ? "" : "s"}
                {totalOut > 0 && <> · <strong>{formatMoney(totalOut, currency)}</strong> out</>}
                {totalIn > 0 && <> · <strong className="tx-in">{formatMoney(totalIn, currency)}</strong> in</>}
              </p>
            )}

            {transactions === null ? (
              <p className="empty-state">Loading…</p>
            ) : shown.length === 0 ? (
              <p className="empty-state">
                {transactions.length === 0 ? "No transactions on this account yet." : "Nothing matches your search."}
              </p>
            ) : (
              <>
                <TransactionRows transactions={shown.slice(0, limit)} currency={currency} onSelect={editor.open} />
                {shown.length > limit && (
                  <button type="button" className="btn btn-outline btn-sm show-more" onClick={() => setLimit((l) => l + PAGE)}>
                    Show more ({shown.length - limit} left)
                  </button>
                )}
              </>
            )}
          </section>
        </>
      )}

      {editor.ui}
    </div>
  );
}
