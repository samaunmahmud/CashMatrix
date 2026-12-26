import { useState } from "react";
import { transferApi } from "../api";
import { formatMoney } from "../format";
import { shortDate } from "../dates";
import { summarise } from "../transfers";
import { RepeatIcon } from "./Icons";

/** Years of history can hold a lot of these, and a wall of them helps nobody. */
const MOST_TO_SHOW = 5;

/**
 * Money the app believes the user moved between their own accounts.
 *
 * Moving £500 into savings is not £500 of spending, so both halves are left out of the
 * totals. Where the app is not sure, it says so and asks instead of deciding: those
 * are still counted until the user confirms them.
 */
export default function MoneyYouMoved({ transfers, loading, error, onRetry, onChanged }) {
  const [busyId, setBusyId] = useState(null);
  const [actionError, setActionError] = useState("");

  if (loading) {
    return (
      <section className="card moved" aria-labelledby="moved-title" aria-busy="true">
        <div className="card-header">
          <h2 id="moved-title">Money you moved</h2>
        </div>
        <p className="muted">Looking for money moved between your accounts…</p>
      </section>
    );
  }

  if (error) {
    return (
      <section className="card moved" aria-labelledby="moved-title">
        <div className="card-header">
          <h2 id="moved-title">Money you moved</h2>
        </div>
        <div className="banner banner-error" role="alert">
          <span>We couldn't check for money moved between your accounts.</span>
          {onRetry && (
            <button type="button" className="link-button" onClick={onRetry}>Try again</button>
          )}
        </div>
      </section>
    );
  }

  const { linkedCount, reviewCount, toReview } = summarise(transfers ?? []);
  if (linkedCount === 0 && reviewCount === 0) return null;

  const act = async (id, action) => {
    setBusyId(id);
    setActionError("");
    try {
      await action(id);
      await onChanged?.();
    } catch (err) {
      setActionError(err.response?.data?.error || "That didn't save. Please try again.");
    } finally {
      setBusyId(null);
    }
  };

  return (
    <section className="card moved" aria-labelledby="moved-title">
      <div className="card-header">
        <h2 id="moved-title">Money you moved</h2>
        {linkedCount > 0 && (
          <span className="badge"><RepeatIcon size={13} /> {linkedCount}</span>
        )}
      </div>

      {linkedCount > 0 && (
        <p className="muted moved-intro">
          {linkedCount === 1
            ? "One move between your own accounts isn't counted"
            : `${linkedCount} moves between your own accounts aren't counted`}{" "}
          as spending or money in.
        </p>
      )}

      {actionError && <p className="error-text" role="alert">{actionError}</p>}

      {reviewCount > 0 && (
        <>
          <h3 className="moved-review-title">
            {reviewCount === 1 ? "One to check" : `${reviewCount} to check`}
          </h3>
          <p className="muted moved-intro">
            These look like money you moved, but we aren't sure enough to decide for you. They're
            still being counted as spending until you say otherwise.
          </p>
          <ul className="moved-list">
            {toReview.slice(0, MOST_TO_SHOW).map((transfer) => (
              <li key={transfer.id} className="moved-item">
                <div className="moved-body">
                  <strong>
                    {formatMoney(transfer.amount, transfer.currency)} · {transfer.out.accountName} →{" "}
                    {transfer.in.accountName}
                  </strong>
                  <span className="muted">
                    {transfer.out.name} on {shortDate(transfer.out.date)} · {transfer.in.name} on{" "}
                    {shortDate(transfer.in.date)}
                  </span>
                  <span className="moved-reason">{transfer.reason}</span>
                </div>
                <div className="moved-actions">
                  <button
                    type="button"
                    className="btn btn-sm"
                    disabled={busyId === transfer.id}
                    onClick={() => act(transfer.id, transferApi.confirm)}
                    aria-label={`Yes, ${formatMoney(transfer.amount, transfer.currency)} from ${transfer.out.accountName} to ${transfer.in.accountName} is money I moved`}
                  >
                    I moved this
                  </button>
                  <button
                    type="button"
                    className="btn btn-outline btn-sm"
                    disabled={busyId === transfer.id}
                    onClick={() => act(transfer.id, transferApi.reject)}
                    aria-label={`No, ${formatMoney(transfer.amount, transfer.currency)} from ${transfer.out.accountName} to ${transfer.in.accountName} is not money I moved`}
                  >
                    Not a move
                  </button>
                </div>
              </li>
            ))}
          </ul>
          {reviewCount > MOST_TO_SHOW && (
            <p className="muted moved-more">
              And {reviewCount - MOST_TO_SHOW} older {reviewCount - MOST_TO_SHOW === 1 ? "one" : "ones"}, which
              will appear here as you work through these.
            </p>
          )}
        </>
      )}
    </section>
  );
}
