import { useState, useCallback, useEffect } from "react";
import { usePlaidLink } from "react-plaid-link";
import { Link } from "react-router-dom";
import { accountApi, budgetApi, calendarApi, cardApi, connectionApi, goalApi, cancellationApi, insightsApi, notifyDemoBlocked, plaidApi, subscriptionApi, transactionApi } from "./api";
import { categoryOf, knownCategories } from "./categories";
import { useAuth } from "./AuthContext";
import { useNotifications } from "./NotificationsContext";
import AccountCard from "./components/AccountCard";
import StatementImport from "./components/StatementImport";
import BalanceAhead from "./components/BalanceAhead";
import GapBeforePayday from "./components/GapBeforePayday";
import StillCharging from "./components/StillCharging";
import CardCostNotice from "./components/CardCostNotice";
import BudgetsGlance from "./components/BudgetsGlance";
import CancelInTime from "./components/CancelInTime";
import EventDialog from "./components/EventDialog";
import GoalsGlance from "./components/GoalsGlance";
import MonthlyTrend from "./components/MonthlyTrend";
import ConnectionNotice from "./components/ConnectionNotice";
import QuickActions from "./components/QuickActions";
import SpendingDonut from "./components/SpendingDonut";
import SubscriptionSuggestions from "./components/SubscriptionSuggestions";
import TransactionList from "./components/TransactionList";
import { addDays, shortDate, todayISO, updatedLabel } from "./dates";
import { formatMoney } from "./format";
import { retailerGroups } from "./retailers";
import useTransactionEditing from "./hooks/useTransactionEditing";
import "./styles/dashboard.css";

const greeting = () => {
  const hour = new Date().getHours();
  return hour < 12 ? "Good morning" : hour < 18 ? "Good afternoon" : "Good evening";
};

const todayLong = () =>
  new Date().toLocaleDateString("en-GB", { weekday: "long", day: "numeric", month: "long" });

export default function DashboardPage() {
  const [linkToken, setLinkToken] = useState(null);
  const [accounts, setAccounts] = useState(null); // null while loading
  const [transactions, setTransactions] = useState([]);
  const [loadingTransactions, setLoadingTransactions] = useState(true);
  const [upcoming, setUpcoming] = useState([]);
  const [cancelInTime, setCancelInTime] = useState([]);
  const [suggestions, setSuggestions] = useState([]);
  const [insights, setInsights] = useState(null);
  const [balanceAhead, setBalanceAhead] = useState(undefined); // undefined while loading, null when there is none
  const [trough, setTrough] = useState(null);
  const [cancellations, setCancellations] = useState([]);
  const [cardCosts, setCardCosts] = useState([]);
  const [budgets, setBudgets] = useState(null);
  const [goals, setGoals] = useState(null);
  const [statusMessage, setStatusMessage] = useState("");
  const [syncing, setSyncing] = useState(false);
  const [addOpen, setAddOpen] = useState(false);
  const [reloadKey, setReloadKey] = useState(0);
  const [connections, setConnections] = useState([]);
  const [spendingBy, setSpendingBy] = useState("category");

  const { user } = useAuth();
  const isDemo = Boolean(user?.demo);
  const { refreshUnread } = useNotifications();
  const reload = useCallback(() => setReloadKey((key) => key + 1), []);

  // One place that loads everything the page shows. Each piece fails on its own, so a
  // problem with (say) suggestions never blanks the balances.
  useEffect(() => {
    let active = true;
    const today = todayISO();

    accountApi.list()
      .then((res) => active && setAccounts(res.data))
      .catch(() => active && setAccounts([]));
    transactionApi.list()
      .then((res) => active && setTransactions(res.data))
      .catch(console.error)
      .finally(() => active && setLoadingTransactions(false));
    calendarApi.entries(today, addDays(today, 31))
      .then((res) => active && setUpcoming(res.data.filter((entry) => !entry.completed && entry.type !== "SAVING")))
      .catch(() => {});
    calendarApi.cancelInTime()
      .then((res) => active && setCancelInTime(res.data))
      .catch(() => {});
    subscriptionApi.suggestions()
      .then((res) => active && setSuggestions(res.data))
      .catch(() => {});
    insightsApi.get(6)
      .then((res) => active && setInsights(res.data))
      .catch(() => {});
    insightsApi.balance()
      .then((res) => active && setBalanceAhead(res.data || null)) // empty when there is no balance to start from
      .catch(() => active && setBalanceAhead(null));
    insightsApi.trough()
      .then((res) => active && setTrough(res.data || null))
      .catch(() => active && setTrough(null));
    cancellationApi.list()
      .then((res) => active && setCancellations(res.data || []))
      .catch(() => active && setCancellations([]));
    cardApi.costs()
      .then((res) => active && setCardCosts(res.data || []))
      .catch(() => active && setCardCosts([]));
    budgetApi.overview()
      .then((res) => active && setBudgets(res.data))
      .catch(() => {});
    goalApi.list()
      .then((res) => active && setGoals(res.data))
      .catch(() => {});
    // Whether the banks are still talking to us. An extra: the page works without it, and a
    // failure here must not be the thing that takes the page down.
    connectionApi.list()
      .then((res) => active && setConnections(res.data))
      .catch(() => {});

    return () => {
      active = false;
    };
  }, [reloadKey]);

  useEffect(() => {
    if (isDemo) return undefined; // the demo account can't connect a bank
    let active = true;
    plaidApi.createLinkToken()
      .then((res) => active && setLinkToken(res.data.link_token))
      .catch(() => active && setStatusMessage("Couldn't start bank connection. Try refreshing."));
    return () => {
      active = false;
    };
  }, [isDemo]);

  const syncNow = async () => {
    setSyncing(true);
    setStatusMessage("");
    try {
      await transactionApi.sync();
      reload();
      refreshUnread();
    } catch {
      setStatusMessage("Couldn't sync just now. Please try again.");
    } finally {
      setSyncing(false);
    }
  };

  const onPlaidSuccess = useCallback(
    (publicToken, metadata) => {
      setStatusMessage("Connecting your account…");
      // Plaid Link knows which bank this is; it becomes the label on the consent in Settings.
      plaidApi.exchangeToken(publicToken, metadata?.institution?.name)
        .then(() => {
          setStatusMessage("Syncing transactions…");
          return transactionApi.sync();
        })
        .then(() => {
          setStatusMessage("");
          reload();
        })
        .catch(() => setStatusMessage("Something went wrong connecting your bank."));
    },
    [reload]
  );

  const { open, ready } = usePlaidLink({ token: linkToken, onSuccess: onPlaidSuccess });

  const connected = (accounts?.length ?? 0) > 0 || transactions.length > 0;
  const currency = accounts?.find((a) => a.currency)?.currency;

  // Plaid reports money leaving the account as a positive amount and money arriving as negative.
  // History can reach back two years (for yearly subscriptions); the summaries cover the last 90 days.
  const since = addDays(todayISO(), -90);
  const recent = transactions.filter((tx) => tx.transactionDate >= since);
  const retailerOf = (tx) => tx.retailer || tx.merchant || tx.name;
  const retailers = retailerGroups(recent.filter((tx) => tx.amount > 0).map(retailerOf));
  const groupOf = (tx) =>
    spendingBy === "retailer"
      ? retailers.get(retailerOf(tx)) ?? retailerOf(tx)
      : categoryOf(tx);
  const categoryTotals = recent.reduce((acc, tx) => {
    if (tx.amount <= 0) return acc;
    const group = groupOf(tx);
    acc[group] = (acc[group] || 0) + tx.amount;
    return acc;
  }, {});
  const categories = Object.entries(categoryTotals).sort((a, b) => b[1] - a[1]);
  const totalSpent = categories.reduce((sum, [, amount]) => sum + amount, 0);
  const moneyIn = recent.reduce((sum, tx) => (tx.amount < 0 ? sum - tx.amount : sum), 0);

  // What you have after paying off your cards. A total across accounts only makes sense
  // when they are all in one currency.
  const withBalance = (type) => (accounts ?? []).filter((a) => a.type === type && a.currentBalance != null);
  const cash = withBalance("depository");
  const cards = withBalance("credit");
  const sum = (list) => list.reduce((total, a) => total + a.currentBalance, 0);
  const oneCurrency = new Set([...cash, ...cards].map((a) => a.currency)).size === 1;
  const cashTotal = sum(cash);
  const owedOnCards = sum(cards);
  const totalBalance = cash.length + cards.length > 0 && oneCurrency ? cashTotal - owedOnCards : null;
  const lastUpdated = (accounts ?? [])
    .map((a) => a.balanceUpdatedAt)
    .filter(Boolean)
    .sort()
    .pop();

  const firstName = user?.fullName?.split(" ")[0];
  const accountNames = new Map((accounts ?? []).map((a) => [a.id, a.name]));

  const editor = useTransactionEditing({
    setTransactions,
    reload,
    currency,
    categories: knownCategories(transactions),
    accountNameOf: (tx) => accountNames.get(tx.accountId),
  });

  return (
    <div className="home">
      <header className="page-head home-head">
        <div>
          <h1>{greeting()}{firstName ? `, ${firstName}` : ""}</h1>
          <p className="muted">
            {todayLong()}
            {lastUpdated && <> · Balances updated {updatedLabel(lastUpdated)}</>}
          </p>
        </div>
        <QuickActions
          onAdd={() => setAddOpen(true)}
          onLinkBank={() => (isDemo ? notifyDemoBlocked() : open())}
          linkDisabled={!isDemo && !ready}
        />
      </header>

      {/* Before anything else on the page: every figure below comes from these connections, and
          a broken one makes all of them older than they look. */}
      <ConnectionNotice connections={connections} onFixed={reload} />

      {balanceAhead ? (
        <BalanceAhead forecast={balanceAhead}>
          <dl className="ahead-totals">
            {totalBalance != null && (
              <div>
                <dt>{cards.length > 0 ? "All accounts, less cards" : "All accounts"}</dt>
                <dd>{formatMoney(totalBalance, currency)}</dd>
              </div>
            )}
            <div>
              <dt>Spent in 90 days</dt>
              <dd>{formatMoney(totalSpent, currency)}</dd>
            </div>
            <div>
              <dt>Money in, 90 days</dt>
              <dd>{formatMoney(moneyIn, currency)}</dd>
            </div>
          </dl>
        </BalanceAhead>
      ) : balanceAhead === undefined ? (
        <div className="skeleton ahead-loading" aria-busy="true" />
      ) : (
        <section className="hero" aria-label="Summary">
          <div className="hero-main">
            {totalBalance != null ? (
              <>
                <p className="hero-label">{cards.length > 0 ? "Your money after card balances" : "Total in your accounts"}</p>
                <p className="hero-amount">{formatMoney(totalBalance, currency)}</p>
                {cards.length > 0 && (
                  <p className="hero-breakdown">
                    {formatMoney(cashTotal, currency)} in accounts, less {formatMoney(owedOnCards, currency)} owed on{" "}
                    {cards.length === 1 ? "your card" : "your cards"}
                  </p>
                )}
              </>
            ) : connected ? (
              <p className="hero-label">Here's where your money went.</p>
            ) : (
              <p className="hero-label">Link a bank to see your balances and spending.</p>
            )}
          </div>
          {transactions.length > 0 && (
            <dl className="hero-stats">
              <div>
                <dt>Spent · 90 days</dt>
                <dd>{formatMoney(totalSpent, currency)}</dd>
              </div>
              <div>
                <dt>Money in · 90 days</dt>
                <dd className="hero-in">{formatMoney(moneyIn, currency)}</dd>
              </div>
            </dl>
          )}
        </section>
      )}

      {/* The stripes above draw one line through the average day. This says how often that line is beaten. */}
      <GapBeforePayday forecast={trough} />

      {/* Cancelling is the easy half. This is whether it worked. */}
      <StillCharging cancellations={cancellations} currency={currency} />

      <CardCostNotice cards={cardCosts} />

      <section className="accounts" aria-labelledby="accounts-title">
        <div className="section-head">
          <h2 id="accounts-title">Accounts</h2>
          {accounts?.length > 0 && <span className="muted">{accounts.length} linked</span>}
        </div>
        {accounts === null ? (
          <div className="accounts-row" aria-busy="true">
            <div className="account-card skeleton" />
            <div className="account-card skeleton" />
          </div>
        ) : accounts.length > 0 ? (
          <div className="accounts-row">
            {[...accounts]
              .sort((a, b) => (a.type === "credit") - (b.type === "credit"))
              .map((account) => (
                <AccountCard key={account.id} account={account} />
              ))}
          </div>
        ) : (
          <>
            <div className="card connect-card">
              <h3>Connect your bank account</h3>
              <p className="muted">
                Securely link a bank account to see your balances and track your spending automatically.
              </p>
              <button type="button" className="btn" onClick={() => open()} disabled={!ready}>
                {linkToken ? "Connect a bank account" : "Loading…"}
              </button>
            </div>
            <StatementImport onImported={() => reload()} />
          </>
        )}
        {statusMessage && <p className="status" role="status">{statusMessage}</p>}
      </section>

      <div className="home-grid">
        <div className="home-main">
          {connected && insights?.months.length > 0 && (
            <section className="card" aria-labelledby="trend-title">
              <div className="card-header">
                <h2 id="trend-title">Monthly spending</h2>
                <Link to="/summary" className="see-all">Last month in detail</Link>
              </div>
              <MonthlyTrend insights={insights} currency={currency} />
            </section>
          )}

          {connected && (
            <section className="card" aria-labelledby="categories-title">
              <div className="card-header">
                <h2 id="categories-title">Where your money went</h2>
                <span className="muted">Last 90 days</span>
              </div>
              <fieldset className="segmented spending-by">
                <legend className="sr-only">Group spending by</legend>
                <div className="segmented-options">
                  {[["category", "Category"], ["retailer", "Retailer"]].map(([value, label]) => (
                    <label key={value}>
                      <input type="radio" name="spending-by" value={value} checked={spendingBy === value} onChange={() => setSpendingBy(value)} />
                      <span>{label}</span>
                    </label>
                  ))}
                </div>
              </fieldset>
              {categories.length === 0 ? (
                <p className="empty-state">No spending data yet.</p>
              ) : (
                <SpendingDonut categories={categories} total={totalSpent} currency={currency} groupedBy={spendingBy} />
              )}
            </section>
          )}

          {connected && (
            <TransactionList
              transactions={transactions}
              loading={loadingTransactions}
              currency={currency}
              onRefresh={syncNow}
              refreshing={syncing}
              onSelect={editor.open}
            />
          )}
        </div>

        <aside className="home-side">
          <CancelInTime windows={cancelInTime} currency={currency} />

          <section className="card" aria-labelledby="coming-up-title">
            <div className="card-header">
              <h2 id="coming-up-title">Upcoming payments</h2>
              <Link to="/calendar" className="see-all">Calendar</Link>
            </div>
            {upcoming.length === 0 ? (
              <p className="empty-state">
                Nothing due in the next 31 days.{" "}
                <button type="button" className="link-button" onClick={() => setAddOpen(true)}>Add a payment</button>
              </p>
            ) : (
              <ul className="coming-list">
                {upcoming.slice(0, 5).map((entry) => (
                  <li key={`${entry.eventId}-${entry.date}`}>
                    <Link to={`/calendar?date=${entry.date}`} className="coming-item">
                      <span className="coming-date">{shortDate(entry.date)}</span>
                      <span className="coming-title">{entry.title}</span>
                      {entry.amount != null && <span className="coming-amount">{formatMoney(entry.amount, currency)}</span>}
                    </Link>
                  </li>
                ))}
              </ul>
            )}
          </section>

          {connected && budgets && <BudgetsGlance overview={budgets} currency={currency} />}

          {goals && <GoalsGlance goals={goals} currency={currency} />}

          <SubscriptionSuggestions
            suggestions={suggestions}
            currency={currency}
            onChanged={async () => {
              reload();
              refreshUnread();
            }}
          />
        </aside>
      </div>

      {editor.ui}

      {addOpen && (
        <EventDialog
          defaultDate={todayISO()}
          onClose={() => setAddOpen(false)}
          onSaved={() => {
            setAddOpen(false);
            reload();
            refreshUnread();
          }}
        />
      )}
    </div>
  );
}
