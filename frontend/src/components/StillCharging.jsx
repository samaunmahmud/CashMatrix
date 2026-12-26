import { shortDate } from "../dates";
import { formatMoney } from "../format";
import { billingReads, look, needsAttention } from "../cancelledView";
import "../styles/cancelled.css";

/**
 * One charge, with the period it pays for and the reasoning.
 *
 * The reasoning is shown rather than hidden behind the verdict, because somebody about to ring a
 * company needs to be able to check it rather than take the app's word for it — and because if the
 * app has the billing cycle wrong, the reasoning is where that becomes obvious.
 */
function Charge({ charge, currency }) {
  const shown = look(charge.verdict);
  return (
    <li className={`charge charge-${shown.tone}`}>
      <div className="charge-head">
        <span className="charge-when">{shortDate(charge.on)}</span>
        <span className="charge-amount">{formatMoney(charge.amount, currency)}</span>
        <span className="charge-verdict">{shown.label}</span>
      </div>
      <p className="charge-why">{charge.why}</p>
    </li>
  );
}

/**
 * Whether the money actually stopped after a cancellation.
 *
 * What is plainly wrong and what is worth asking about are kept apart on screen as well as in the
 * figures. They are different conversations: one is "you took this and shouldn't have", the other
 * is "this landed two days after I cancelled, can you look". Merging them would turn a firm claim
 * into a vague one, and a vague claim is the one that gets dismissed.
 */
export default function StillCharging({ cancellations, currency = "GBP" }) {
  if (!cancellations || cancellations.length === 0) return null;

  return (
    <section className="cancelled" aria-labelledby="cancelled-heading">
      <h2 id="cancelled-heading">Did the money stop?</h2>

      {cancellations.map((one) => {
        const trouble = needsAttention(one);
        return (
          <article key={one.cancellationId} className={`cancelled-one${trouble ? " cancelled-trouble" : ""}`}>
            <header>
              <h3>{one.merchant}</h3>
              <p className="cancelled-when">
                cancelled {shortDate(one.cancelledOn)} · {billingReads(one.billsInAdvance)}
              </p>
            </header>

            <p className="cancelled-summary">{one.summary}</p>

            {one.wrongCount > 0 || one.arguableCount > 0 ? (
              <dl className="cancelled-totals">
                {one.wrongCount > 0 && (
                  <div>
                    <dt>Taken after cancelling</dt>
                    <dd className="cancelled-wrong">{formatMoney(one.owed, currency)}</dd>
                  </div>
                )}
                {one.arguableCount > 0 && (
                  <div>
                    <dt>Worth asking about</dt>
                    <dd>{formatMoney(one.arguable, currency)}</dd>
                  </div>
                )}
              </dl>
            ) : null}

            {one.note ? <p className="cancelled-note">You wrote: “{one.note}”</p> : null}

            {one.charges.length > 0 && (
              <ul className="charges">
                {one.charges.map((charge) => (
                  <Charge key={`${charge.on}-${charge.amount}`} charge={charge} currency={currency} />
                ))}
              </ul>
            )}

            <p className="cancelled-limitation">{one.limitation}</p>
          </article>
        );
      })}
    </section>
  );
}
