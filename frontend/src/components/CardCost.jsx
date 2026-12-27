import { useEffect, useState } from "react";
import { cardApi } from "../api";
import { finding, keepingItTheSame, planRows, rateSentence } from "../cardCostView";
import { mediumDate } from "../dates";
import { formatMoney } from "../format";
import "../styles/card-cost.css";

/** Each month's payment as a column: what went on interest and fees at the bottom, what came off the debt on top. */
function PaymentColumns({ months, currency }) {
  const [active, setActive] = useState(months.length - 1);
  const most = Math.max(...months.map((month) => month.paid), 1);
  const split = months.map((month) => {
    const paid = Math.max(0, month.paid);
    const onCost = Math.min(paid, Math.max(0, month.cost));
    return { ...month, paid, onCost, offDebt: paid - onCost };
  });
  const shown = split[active];
  const height = (amount) => `${(amount / most) * 100}%`;

  return (
    <figure className="card-cost-chart">
      <figcaption>
        <strong>Where each month's payment went</strong>
        <ul className="card-cost-legend">
          <li><i className="card-cost-debt" /> Off the debt</li>
          <li><i className="card-cost-interest" /> Interest and fees</li>
        </ul>
      </figcaption>
      <p className="card-cost-readout" aria-hidden="true">
        To {mediumDate(shown.until)}: {formatMoney(shown.onCost, currency)} on interest and fees,{" "}
        {formatMoney(shown.offDebt, currency)} off the debt
      </p>
      <div className="card-cost-columns" aria-hidden="true">
        {split.map((month, i) => (
          <div key={month.until} className={i === active ? "card-cost-slot card-cost-slot-active" : "card-cost-slot"}
            onMouseEnter={() => setActive(i)} onClick={() => setActive(i)}>
            {month.offDebt > 0 && <span className="card-cost-debt" style={{ height: height(month.offDebt) }} />}
            {month.onCost > 0 && <span className="card-cost-interest" style={{ height: height(month.onCost) }} />}
          </div>
        ))}
      </div>
      <div className="card-cost-ends" aria-hidden="true">
        <span>{mediumDate(split[0].until)}</span>
        <span>{mediumDate(split[split.length - 1].until)}</span>
      </div>
      <details>
        <summary>The same as a table</summary>
        <table className="card-cost-table">
          <caption className="sr-only">Where each month's payment went</caption>
          <thead>
            <tr><th scope="col">Month to</th><th scope="col">Paid</th><th scope="col">Interest and fees charged</th></tr>
          </thead>
          <tbody>
            {split.map((month) => (
              <tr key={month.until}>
                <th scope="row">{mediumDate(month.until)}</th>
                <td>{formatMoney(month.paid, currency)}</td>
                <td>{formatMoney(month.cost, currency)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </details>
    </figure>
  );
}

function Plans({ card }) {
  const rows = planRows(card);
  if (rows.length === 0) return null;
  const tip = keepingItTheSame(card);
  return (
    <div className="card-cost-plans">
      <h3>If you stopped spending on it</h3>
      {tip && <p>{tip}</p>}
      <table className="card-cost-table card-cost-stack">
        <caption className="sr-only">How long the balance takes to clear, by monthly payment</caption>
        <thead>
          <tr>
            <th scope="col">Paying</th><th scope="col">A month</th><th scope="col">Gone in</th><th scope="col">Interest still to pay</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((row) => (
            <tr key={row.kind} className={row.kind === "YOURS" ? "card-cost-yours" : undefined}>
              <th scope="row">{row.name}</th>
              <td data-label="A month">{row.payment}</td>
              <td data-label="Gone in">{row.time}</td>
              <td data-label="Interest">{row.interest}</td>
            </tr>
          ))}
        </tbody>
      </table>
      <p className="muted">
        {rateSentence(card)} The minimum is taken as the interest plus {card.terms.minimumPercent}% of the balance, or{" "}
        {formatMoney(card.terms.minimumAmount, card.currency)} if that is more.
      </p>
    </div>
  );
}

const FIELDS = [
  { name: "rate", label: "Interest rate, % a year", min: 0, max: 200 },
  { name: "percent", label: "Minimum payment, % of balance", min: 0, max: 100 },
  { name: "minimum", label: "Smallest minimum, £", min: 0, max: 1000 },
  { name: "payment", label: "Try paying, £ a month", min: 1, max: 1000000 },
];

function TermsForm({ hasRate, busy, onAsk }) {
  const submit = (event) => {
    event.preventDefault();
    const typed = [...new FormData(event.currentTarget)].filter(([, value]) => value !== "");
    onAsk(Object.fromEntries(typed.map(([name, value]) => [name, Number(value)])));
  };
  return (
    <form className="card-cost-form" onSubmit={submit}>
      <h3>{hasRate ? "Use the figures on your statement" : "Add the rate from your statement"}</h3>
      <p className="muted">
        {hasRate
          ? "Leave anything you don't know blank. None of it is saved."
          : "There aren't enough interest charges on record to work out this card's rate, so how long it takes to clear needs yours. It isn't saved."}
      </p>
      <div className="card-cost-fields">
        {FIELDS.map(({ name, label, min, max }) => (
          <label key={name} className="field">
            <span>{label}</span>
            <input className="input" type="number" inputMode="decimal" step="0.01" name={name} min={min} max={max} />
          </label>
        ))}
      </div>
      <button type="submit" className="btn btn-outline" disabled={busy}>{busy ? "Working it out…" : "Work it out"}</button>
    </form>
  );
}

/** Everything the panel says about one card, once the figures are in. */
export function CardCostReport({ card, busy = false, error = null, onAsk }) {
  const { tone, headline, split, meaning } = finding(card);
  const costs = card.verdict !== "NO_COST";
  return (
    <section id="card-cost" className={`card card-cost card-cost-${tone}`} aria-labelledby="card-cost-title">
      <h2 id="card-cost-title">{headline}</h2>
      {costs && <p className="muted">{mediumDate(card.from)} to {mediumDate(card.until)}</p>}
      {split && <p className="card-cost-split">{split}</p>}
      <p>{meaning}</p>

      {costs && card.months.some((month) => month.paid > 0) && <PaymentColumns months={card.months} currency={card.currency} />}
      <Plans card={card} />
      {costs && card.balance > 0 && <TermsForm hasRate={Boolean(card.rate)} busy={busy} onAsk={onAsk} />}
      {error && <p className="card-cost-error" role="alert">{error}</p>}

      {tone === "costly" && (
        <p className="card-cost-help">
          If paying more isn't possible, free debt advice is there for exactly this:{" "}
          <a href="https://www.stepchange.org" target="_blank" rel="noreferrer">StepChange</a>,{" "}
          <a href="https://nationaldebtline.org" target="_blank" rel="noreferrer">National Debtline</a> or{" "}
          <a href="https://www.moneyhelper.org.uk" target="_blank" rel="noreferrer">MoneyHelper</a>.
        </p>
      )}

      {costs && (
        <details className="card-cost-limits">
          <summary>What this can't see</summary>
          <ul>
            <li>Whether part of the balance is on a 0% offer. The rate here is an average over all of it, and it goes up when an offer ends.</li>
            <li>A charge your bank doesn't label as interest or a fee. Those would make the card dearer than it looks here.</li>
            <li>What you'll spend next. Anything new on the card makes every time in the table longer.</li>
            <li>What your card company has decided. They run this test on their own records, and theirs is the one that counts.</li>
          </ul>
        </details>
      )}
    </section>
  );
}

/** What a credit card costs to have, on that card's own page. */
export default function CardCost({ accountId }) {
  const [card, setCard] = useState(undefined); // undefined while loading, null when there is nothing to say
  const [known, setKnown] = useState({});
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);

  useEffect(() => {
    let active = true;
    cardApi.cost(accountId, known)
      .then((res) => {
        if (!active) return;
        setCard(res.data);
        setError(null);
      })
      .catch((failure) => {
        if (!active) return;
        // A card that isn't in pounds has no answer, which is not a fault worth reporting.
        if (failure.response?.status === 404) setCard(null);
        else setError(failure.response?.data?.error ?? "We couldn't work out what this card costs. Please try again.");
      })
      .finally(() => active && setBusy(false));
    return () => {
      active = false;
    };
  }, [accountId, known]);

  const ask = (typed) => {
    setBusy(true);
    setKnown(typed);
  };

  if (card === null) return null;
  if (card === undefined) {
    return error ? (
      <section className="card card-cost">
        <p role="alert">{error}</p>
        <button type="button" className="btn btn-outline btn-sm" onClick={() => ask({})} disabled={busy}>Try again</button>
      </section>
    ) : <div className="skeleton card-cost-loading" aria-busy="true" />;
  }
  return <CardCostReport card={card} busy={busy} error={error} onAsk={ask} />;
}
