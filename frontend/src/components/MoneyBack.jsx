import { useState } from "react";
import { moneyBackApi } from "../api";
import { shortDate } from "../dates";
import { errorMessage } from "../errors";
import { formatMoney } from "../format";
import Avatar from "./Avatar";
import "../styles/money-back.css";

const waited = (days) => (days === 0 ? "Asked for today" : `${days} day${days === 1 ? "" : "s"} so far`);

/**
 * Money the user may be owed: refunds still to come, and charges that look like the same purchase taken twice.
 * Nothing is shown when there is neither.
 */
export default function MoneyBack({ data, currency, onChanged }) {
  const [busy, setBusy] = useState(null);
  const [error, setError] = useState("");
  if (!data || (data.refunds.length === 0 && data.doubleCharges.length === 0)) return null;

  const act = async (key, action, message) => {
    setBusy(key);
    setError("");
    try {
      await action();
      await onChanged(message);
    } catch (err) {
      if (!err.response?.data?.demo) setError(errorMessage(err)); // the demo explains itself
    } finally {
      setBusy(null);
    }
  };

  return (
    <section className="card money-back" aria-labelledby="money-back-title">
      <div className="card-header">
        <h2 id="money-back-title">Money you're owed</h2>
        {data.waitingFor > 0 && <strong className="money-back-total">{formatMoney(data.waitingFor, currency)}</strong>}
      </div>
      {error && <p className="error-text" role="alert">{error}</p>}

      <ul className="money-back-list">
        {data.doubleCharges.map((d) => (
          <li key={`d${d.transactionId}`} className="money-back-row is-question">
            <Avatar name={d.merchant} />
            <div className="money-back-text">
              <strong>Did {d.merchant} charge you twice?</strong>
              <span className="muted">
                {formatMoney(d.amount, d.currency ?? currency)} {d.date === d.firstDate
                  ? `twice on ${shortDate(d.date)}`
                  : `on ${shortDate(d.firstDate)} and again on ${shortDate(d.date)}`}
                {d.accountName && <>, from {d.accountName}</>}
              </span>
            </div>
            <div className="money-back-actions">
              <button type="button" className="btn btn-sm" disabled={busy !== null}
                onClick={() => act(d.transactionId, () => moneyBackApi.expect(d.transactionId), `We'll tell you when ${d.merchant} pays you back`)}>
                Track a refund
              </button>
              <button type="button" className="btn btn-outline btn-sm" disabled={busy !== null}
                aria-label={`Both ${d.merchant} charges are right`}
                onClick={() => act(d.transactionId, () => moneyBackApi.clearDouble(d.transactionId), "Thanks. We won't ask about that one again")}>
                Both are right
              </button>
            </div>
          </li>
        ))}

        {data.refunds.map((r) => {
          const arrived = r.receivedOn !== null;
          const short = arrived && r.receivedAmount < r.amount;
          return (
            <li key={r.id} className={`money-back-row${arrived ? " is-in" : r.late ? " is-late" : ""}`}>
              <Avatar name={r.merchant} />
              <div className="money-back-text">
                <strong>{r.merchant}</strong>
                <span className="muted">
                  {arrived
                    ? `Came back on ${shortDate(r.receivedOn)}${short ? `, ${formatMoney(r.amount - r.receivedAmount, r.currency ?? currency)} less than you expected` : ""}`
                    : `Bought ${shortDate(r.boughtOn)}. ${waited(r.daysWaiting)}`}
                </span>
                {r.late && <span className="money-back-late">Over two weeks. It may be time to chase it</span>}
              </div>
              <div className="money-back-end">
                <span className={`money-back-amount${arrived ? " tx-in" : ""}`}>
                  {arrived ? "+" : ""}{formatMoney(arrived ? r.receivedAmount : r.amount, r.currency ?? currency)}
                </span>
                <button type="button" className="link-button" disabled={busy !== null}
                  aria-label={arrived ? `Hide the ${r.merchant} refund` : `Stop waiting for ${r.merchant}`}
                  onClick={() => act(r.id, () => moneyBackApi.stop(r.id), arrived ? "Refund hidden" : `No longer waiting for ${r.merchant}`)}>
                  {arrived ? "Hide" : "Stop waiting"}
                </button>
              </div>
            </li>
          );
        })}
      </ul>
    </section>
  );
}
