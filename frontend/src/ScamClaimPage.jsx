import { useEffect, useState } from "react";
import { accountApi, scamClaimApi } from "./api";
import { mediumDate } from "./dates";
import { formatMoney } from "./format";
import "./styles/scamClaim.css";

// The screen deliberately does not say any payment was a scam. It lists transfers the
// user might want to look at, and answers one question about whichever they pick: if it
// was a scam, do the rules cover it, and how long is left to claim?

const RAILS = [
  ["UK_BANK_TRANSFER", "A bank transfer to another UK account"],
  ["CARD", "A debit or credit card"],
  ["CASH", "Cash"],
  ["CHEQUE", "A cheque"],
  ["INTERNATIONAL_TRANSFER", "A payment abroad"],
  ["CRYPTOCURRENCY", "Cryptocurrency"],
  ["UNKNOWN", "I'm not sure"],
];

const CLAIMANTS = [
  ["INDIVIDUAL", "Me, personally"],
  ["MICROENTERPRISE", "A small business of mine"],
  ["CHARITY", "A charity"],
  ["LARGER_BUSINESS", "A larger business"],
];

const NATURES = [
  ["SCAM", "Someone tricked me into sending it"],
  ["CIVIL_DISPUTE", "A real business took it and never delivered"],
];

const DESTINATIONS = [
  ["SOMEONE_ELSE", "Someone else's account"],
  ["OWN_ACCOUNT", "An account or wallet of my own"],
];

/** How many of the soonest-to-expire transfers to show before asking. */
const NEAREST_SHOWN = 6;

const BLANK = {
  paymentDates: [""],
  amount: "",
  rail: "UK_BANK_TRANSFER",
  claimant: "INDIVIDUAL",
  nature: "SCAM",
  destination: "SOMEONE_ELSE",
  vulnerable: false,
  sendingFirmCovered: true,
};

/** "42 days left", "today is the last day", "ran out 3 days ago". */
function countdown(days) {
  if (days > 1) return `${days} days left`;
  if (days === 1) return "1 day left";
  if (days === 0) return "Today is the last day";
  if (days === -1) return "Ran out yesterday";
  return `Ran out ${Math.abs(days)} days ago`;
}

const urgency = (days) => (days < 0 ? "gone" : days <= 30 ? "soon" : "fine");

export default function ScamClaimPage() {
  const [candidates, setCandidates] = useState(null); // null while loading
  const [listError, setListError] = useState("");
  const [reloadKey, setReloadKey] = useState(0);
  const [currency, setCurrency] = useState("GBP");

  const [showAll, setShowAll] = useState(false);
  const [form, setForm] = useState(BLANK);
  const [answer, setAnswer] = useState(null);
  const [checking, setChecking] = useState(false);
  const [formError, setFormError] = useState("");

  useEffect(() => {
    let active = true;
    scamClaimApi.candidates()
      .then((res) => {
        if (!active) return;
        setCandidates(res.data);
        setListError("");
      })
      .catch(() => active && setListError("We couldn't load your recent transfers."));
    return () => {
      active = false;
    };
  }, [reloadKey]);

  useEffect(() => {
    accountApi.list()
      .then((res) => setCurrency(res.data.find((a) => a.currency)?.currency ?? "GBP"))
      .catch(() => {});
  }, []);

  const set = (changes) => setForm((previous) => ({ ...previous, ...changes }));

  const startFrom = (candidate) => {
    set({ paymentDates: [candidate.paymentDate], amount: String(candidate.amount) });
    setAnswer(null);
    setFormError("");
    document.getElementById("claim-check")?.scrollIntoView({ behavior: "smooth", block: "start" });
  };

  const setDate = (index, value) =>
    set({ paymentDates: form.paymentDates.map((date, i) => (i === index ? value : date)) });

  const addDate = () => set({ paymentDates: [...form.paymentDates, ""] });

  const removeDate = (index) =>
    set({ paymentDates: form.paymentDates.filter((_, i) => i !== index) });

  const submit = async (event) => {
    event.preventDefault();
    const dates = form.paymentDates.filter(Boolean);
    const amount = Number(form.amount);
    if (dates.length === 0) {
      setFormError("Tell us when the money went out.");
      return;
    }
    if (!(amount > 0)) {
      setFormError("Tell us how much was sent.");
      return;
    }
    setChecking(true);
    setFormError("");
    try {
      const res = await scamClaimApi.check({ ...form, paymentDates: dates, amount });
      setAnswer(res.data);
    } catch {
      setFormError("We couldn't run that check. Please try again.");
      setAnswer(null);
    } finally {
      setChecking(false);
    }
  };

  const list = candidates ?? [];
  // Someone who sends a few transfers a month builds up dozens inside thirteen months,
  // and a wall of them buries the check below. The ones running out soonest are the ones
  // worth seeing.
  const shown = showAll ? list : list.slice(0, NEAREST_SHOWN);

  return (
    <div className="scam-page">
      <div className="page-head">
        <div>
          <h1>Can you still claim it back?</h1>
          <p className="muted">
            If someone tricked you into sending money, your bank may have to refund you — but only
            for thirteen months. This works out whether the rules cover a payment, and how long
            you have left.
          </p>
        </div>
      </div>

      <section className="card scam-explainer">
        <h2>How this works</h2>
        <p>
          Since 7 October 2024 banks must refund customers tricked into transferring money to a
          fraudster, up to £85,000, usually within five working days. The rules are narrow: they
          cover UK bank transfers, not cards or cash, and a claim made more than thirteen months
          after the last payment is out of time.
        </p>
        <p className="muted">
          This is a guide, not legal advice, and not a decision — your bank decides a claim. We
          can only go on what you tell us, because your statement does not record how a payment
          was sent or who received it.
        </p>
      </section>

      <section className="card" aria-labelledby="transfers-heading">
        <h2 id="transfers-heading">Transfers worth a look</h2>
        <p className="muted">
          Money you sent that reads like a transfer to a person rather than a purchase, with the
          nearest deadline first. Most of these will be perfectly ordinary — this is a list to
          glance at, not a list of suspected scams.
        </p>

        {listError && (
          <div className="banner banner-error" role="alert">
            <span>{listError}</span>
            <button type="button" className="link-button" onClick={() => { setCandidates(null); setListError(""); setReloadKey((k) => k + 1); }}>
              Try again
            </button>
          </div>
        )}

        {candidates === null && !listError ? (
          <p className="empty-state" aria-busy="true">Looking through your transfers…</p>
        ) : !listError && list.length === 0 ? (
          <p className="empty-state">
            No transfers to a person in the last thirteen months. If you think a payment was a
            scam anyway, you can still check it below.
          </p>
        ) : (
          <ul className="scam-candidates">
            {shown.map((candidate) => (
              <li key={candidate.transactionId} className="scam-candidate">
                <div className="scam-candidate-main">
                  <span className="scam-candidate-name">{candidate.name}</span>
                  <span className="scam-candidate-meta">
                    {formatMoney(candidate.amount, currency)} · {mediumDate(candidate.paymentDate)}
                  </span>
                  <span className="scam-candidate-reason">{candidate.reason}</span>
                </div>
                <div className="scam-candidate-side">
                  <span className={`scam-countdown scam-countdown-${urgency(candidate.daysLeftToClaim)}`}>
                    {countdown(candidate.daysLeftToClaim)}
                  </span>
                  <span className="scam-candidate-meta">
                    Deadline {mediumDate(candidate.claimDeadline)}
                  </span>
                  <button type="button" className="link-button" onClick={() => startFrom(candidate)}>
                    Check this one
                  </button>
                </div>
              </li>
            ))}
          </ul>
        )}

        {list.length > NEAREST_SHOWN && (
          <button type="button" className="link-button scam-show-all" onClick={() => setShowAll((open) => !open)}>
            {showAll
              ? `Show just the ${NEAREST_SHOWN} closest to their deadline`
              : `Show all ${list.length} transfers`}
          </button>
        )}
      </section>

      <section className="card" id="claim-check" aria-labelledby="check-heading">
        <h2 id="check-heading">Check a payment</h2>
        <form className="scam-form" onSubmit={submit}>
          <fieldset>
            <legend>When did the money go out?</legend>
            <p className="muted field-hint">
              Add every payment to the same scam. The thirteen months run from the last one.
            </p>
            {form.paymentDates.map((date, index) => (
              <div className="scam-date-row" key={index}>
                <label className="sr-only" htmlFor={`payment-date-${index}`}>
                  Payment date {index + 1}
                </label>
                <input
                  id={`payment-date-${index}`}
                  className="input"
                  type="date"
                  value={date}
                  onChange={(event) => setDate(index, event.target.value)}
                />
                {form.paymentDates.length > 1 && (
                  <button type="button" className="link-button" onClick={() => removeDate(index)}>
                    Remove<span className="sr-only"> payment {index + 1}</span>
                  </button>
                )}
              </div>
            ))}
            <button type="button" className="link-button" onClick={addDate}>
              Add another payment
            </button>
          </fieldset>

          <div className="scam-field">
            <label htmlFor="amount">How much in total?</label>
            <input
              id="amount"
              className="input"
              type="number"
              inputMode="decimal"
              min="0.01"
              step="0.01"
              value={form.amount}
              onChange={(event) => set({ amount: event.target.value })}
            />
          </div>

          <div className="scam-field">
            <label htmlFor="rail">How did you pay?</label>
            <select id="rail" className="input" value={form.rail} onChange={(event) => set({ rail: event.target.value })}>
              {RAILS.map(([value, label]) => (
                <option key={value} value={value}>{label}</option>
              ))}
            </select>
          </div>

          <div className="scam-field">
            <label htmlFor="destination">Where did it go?</label>
            <select
              id="destination"
              className="input"
              value={form.destination}
              onChange={(event) => set({ destination: event.target.value })}
            >
              {DESTINATIONS.map(([value, label]) => (
                <option key={value} value={value}>{label}</option>
              ))}
            </select>
          </div>

          <div className="scam-field">
            <label htmlFor="nature">What happened?</label>
            <select id="nature" className="input" value={form.nature} onChange={(event) => set({ nature: event.target.value })}>
              {NATURES.map(([value, label]) => (
                <option key={value} value={value}>{label}</option>
              ))}
            </select>
          </div>

          <div className="scam-field">
            <label htmlFor="claimant">Who sent it?</label>
            <select
              id="claimant"
              className="input"
              value={form.claimant}
              onChange={(event) => set({ claimant: event.target.value })}
            >
              {CLAIMANTS.map(([value, label]) => (
                <option key={value} value={value}>{label}</option>
              ))}
            </select>
          </div>

          <div className="scam-check">
            <input
              id="vulnerable"
              type="checkbox"
              checked={form.vulnerable}
              onChange={(event) => set({ vulnerable: event.target.checked })}
            />
            <label htmlFor="vulnerable">
              I was vulnerable to this scam
              <span className="muted field-hint">
                Illness, a disability, bereavement or anything else that made it harder to spot.
                The bank then cannot charge an excess or blame you for carelessness.
              </span>
            </label>
          </div>

          <div className="scam-check">
            <input
              id="firm-covered"
              type="checkbox"
              checked={!form.sendingFirmCovered}
              onChange={(event) => set({ sendingFirmCovered: !event.target.checked })}
            />
            <label htmlFor="firm-covered">
              The account is with a credit union, municipal bank or national savings bank
              <span className="muted field-hint">These sit outside the rules.</span>
            </label>
          </div>

          {formError && <p className="error-text" role="alert">{formError}</p>}

          <button type="submit" className="btn" disabled={checking}>
            {checking ? "Checking…" : "Check this payment"}
          </button>
        </form>

        {answer && (
          <div className="scam-answer" role="status" aria-live="polite">
            <h3 className={answer.covered ? "scam-verdict-yes" : "scam-verdict-no"}>
              {answer.covered
                ? "Nothing here puts this outside the rules"
                : "This looks like it falls outside the rules"}
            </h3>

            <dl className="scam-facts">
              <div>
                <dt>Deadline to claim</dt>
                <dd>
                  {mediumDate(answer.claimDeadline)}{" "}
                  <span className={`scam-countdown scam-countdown-${urgency(answer.daysLeftToClaim)}`}>
                    {countdown(answer.daysLeftToClaim)}
                  </span>
                </dd>
              </div>
              <div>
                <dt>Most the rules could return</dt>
                <dd>{formatMoney(answer.maximumPayout, currency)}</dd>
              </div>
              {answer.amountAboveCap > 0 && (
                <div>
                  <dt>Above the £85,000 cap</dt>
                  <dd>{formatMoney(answer.amountAboveCap, currency)}</dd>
                </div>
              )}
              {answer.covered && (
                <>
                  <div>
                    <dt>Bank should refund by</dt>
                    <dd>{mediumDate(answer.reimburseBy)}</dd>
                  </div>
                  <div>
                    <dt>Bank must decide by</dt>
                    <dd>{mediumDate(answer.outcomeBy)}</dd>
                  </div>
                </>
              )}
            </dl>

            {answer.blockers.length > 0 && (
              <div className="scam-blockers">
                <h4>What stands in the way</h4>
                <ul>
                  {answer.blockers.map((blocker) => (
                    <li key={blocker.code}>
                      <p>{blocker.reason}</p>
                      <p className="scam-source">{blocker.source}</p>
                    </li>
                  ))}
                </ul>
              </div>
            )}

            {answer.notes.length > 0 && (
              <div className="scam-notes">
                <h4>Worth knowing</h4>
                <ul>
                  {answer.notes.map((note) => (
                    <li key={note}>{note}</li>
                  ))}
                </ul>
              </div>
            )}

            <p className="muted">
              {answer.covered
                ? "Tell your bank it was a scam and that you are claiming under the reimbursement rules. If it refuses, the Financial Ombudsman Service can look at the decision for free."
                : "It is still worth telling your bank. Other protections may apply, and the Financial Ombudsman Service can look at whether the bank should have stepped in."}
            </p>
            <p className="muted scam-source">
              Worked out on {mediumDate(answer.checkedOn)} from the Payment Systems Regulator's
              reimbursement rules and Financial Ombudsman Service guidance. Not legal advice.
            </p>
          </div>
        )}
      </section>
    </div>
  );
}
