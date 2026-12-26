import { Link } from "react-router-dom";
import { shortDate } from "../dates";
import { formatMoney } from "../format";
import "../styles/cancel-in-time.css";

const EVERY = { WEEKLY: "a week", MONTHLY: "a month", YEARLY: "a year" };
const left = (days) => (days === 0 ? "Last day" : days === 1 ? "1 day left" : `${days} days left`);

/**
 * Free trials that haven't been charged yet, and payments the UK's 14 days to cancel still cover.
 * Nothing is shown when there are none.
 */
export default function CancelInTime({ windows, currency }) {
  if (windows.length === 0) return null;
  const undoable = windows.some((w) => w.kind === "COOLING_OFF" || w.secondChance);

  return (
    <section className="card cancel-in-time" aria-labelledby="cancel-title">
      <div className="card-header">
        <h2 id="cancel-title">Still time to cancel</h2>
      </div>
      <ul className="cancel-list">
        {windows.map((w) => {
          const price = w.amount != null ? formatMoney(w.amount, currency) : null;
          return (
            <li key={w.eventId}>
              <Link to={`/calendar?date=${w.payment}`} className="cancel-item">
                <span className="cancel-top">
                  <strong>{w.title}</strong>
                  <span className={`cancel-left${w.daysLeft <= 2 ? " is-close" : ""}`}>{left(w.daysLeft)}</span>
                </span>
                <span className="muted">
                  {w.kind === "TRIAL"
                    ? `Free until ${shortDate(w.lastDay)}, then ${price ? `${price} ${EVERY[w.recurrence]}` : "you start paying"}`
                    : `${price ? `${price} taken` : "Paid"} on ${shortDate(w.payment)}. Cancel by ${shortDate(w.lastDay)} for a refund`}
                </span>
              </Link>
            </li>
          );
        })}
      </ul>
      <p className="cancel-note muted">
        Cancel with the company itself. Some want a day's notice.
        {undoable && (
          <>
            {" "}You usually have 14 days after paying too, less what you've used. That doesn't cover everything: insurance, broadband and energy are left out.{" "}
            <a href="https://www.gov.uk/government/publications/subscription-contracts" target="_blank" rel="noreferrer">The rules on GOV.UK</a>
          </>
        )}
      </p>
    </section>
  );
}
