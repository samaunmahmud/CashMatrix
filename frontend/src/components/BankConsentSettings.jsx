import { useCallback, useEffect, useState } from "react";
import { consentApi } from "../api";
import { confirmButtonLabel, eventWords, formatConsentDate, statusLabel, statusTone } from "../consents";
import { TrashIcon } from "./Icons";

/**
 * What each bank is allowed to share, until when, and how to stop it.
 *
 * CashMatrix reads accounts through Plaid, which makes it an account information service. The
 * rules let it keep reading without sending you back to your bank every 90 days, but only if
 * it asks you directly at least that often — and stops if you say no. This panel is where that
 * asking and stopping happens.
 */

export default function BankConsentSettings() {
  const [consents, setConsents] = useState(null);
  const [error, setError] = useState(null);
  const [busy, setBusy] = useState(null);
  const [openHistory, setOpenHistory] = useState(null);
  const [history, setHistory] = useState({});
  const [confirming, setConfirming] = useState(null);

  const load = useCallback(() => {
    consentApi
      .list()
      .then(setConsents)
      .catch(() => {
        setConsents([]);
        setError("Couldn't load your bank permissions.");
      });
  }, []);

  useEffect(load, [load]);

  const reconfirm = (consent) => {
    setBusy(consent.id);
    setError(null);
    consentApi
      .reconfirm(consent.id)
      .then(load)
      .catch(() => setError("Couldn't confirm that just now. Please try again."))
      .finally(() => setBusy(null));
  };

  const withdraw = (consent) => {
    setBusy(consent.id);
    setError(null);
    consentApi
      .withdraw(consent.id)
      .then(() => {
        setConfirming(null);
        load();
      })
      .catch(() => setError("Couldn't disconnect that bank just now. Please try again."))
      .finally(() => setBusy(null));
  };

  const showHistory = (consent) => {
    if (openHistory === consent.id) {
      setOpenHistory(null);
      return;
    }
    setOpenHistory(consent.id);
    if (history[consent.id]) return;
    consentApi
      .history(consent.id)
      .then((events) => setHistory((h) => ({ ...h, [consent.id]: events })))
      .catch(() => setHistory((h) => ({ ...h, [consent.id]: [] })));
  };

  return (
    <section className="card settings-card" aria-labelledby="consents-title">
      <h2 id="consents-title">Banks you're sharing</h2>
      <p className="muted settings-intro">
        CashMatrix reads these accounts to keep your balances, spending and bills up to date. The rules say we
        must check with you at least every 90 days, so each connection runs out unless you confirm it. You can
        disconnect a bank at any time, and we'll delete what we've read from it.
      </p>

      {consents === null && <p className="muted">Loading…</p>}

      {consents?.length === 0 && (
        <p className="muted">
          No banks connected yet. Connect one from the dashboard and it will appear here.
        </p>
      )}

      {consents?.length > 0 && (
        <ul className="consent-list">
          {consents.map((consent) => (
            <li key={consent.id} className="consent-item">
              <div className="consent-head">
                <span className="consent-text">
                  <strong>{consent.institutionName}</strong>
                  <span className="muted">
                    {consent.accountCount} account{consent.accountCount === 1 ? "" : "s"} · connected{" "}
                    {formatConsentDate(consent.grantedAt)}
                  </span>
                </span>
                <span className={`consent-pill ${statusTone(consent)}`}>{statusLabel(consent)}</span>
              </div>

              <details className="consent-what">
                <summary>What we read</summary>
                <ul>
                  {consent.dataRead.map((item) => (
                    <li key={item}>{item}</li>
                  ))}
                </ul>
              </details>

              {consent.status !== "WITHDRAWN" && (
                <div className="consent-actions">
                  <button
                    type="button"
                    className="btn btn-outline"
                    onClick={() => reconfirm(consent)}
                    disabled={busy === consent.id}
                  >
                    {confirmButtonLabel(consent)}
                  </button>
                  <button
                    type="button"
                    className="icon-btn icon-btn-danger"
                    onClick={() => setConfirming(consent.id)}
                    disabled={busy === consent.id}
                    aria-label={`Disconnect ${consent.institutionName} and delete its data`}
                  >
                    <TrashIcon size={18} />
                  </button>
                </div>
              )}

              {confirming === consent.id && (
                <div className="consent-confirm" role="alertdialog" aria-label="Confirm disconnect">
                  <p>
                    Disconnect <strong>{consent.institutionName}</strong>? We'll stop reading it and delete the
                    accounts and transactions we've already read. This can't be undone — you'd have to connect
                    the bank again.
                  </p>
                  <div className="consent-actions">
                    <button
                      type="button"
                      className="btn btn-danger"
                      onClick={() => withdraw(consent)}
                      disabled={busy === consent.id}
                    >
                      {busy === consent.id ? "Disconnecting…" : "Disconnect and delete"}
                    </button>
                    <button type="button" className="btn btn-outline" onClick={() => setConfirming(null)}>
                      Keep it
                    </button>
                  </div>
                </div>
              )}

              <button type="button" className="link-btn" onClick={() => showHistory(consent)}>
                {openHistory === consent.id ? "Hide history" : "Show history"}
              </button>

              {openHistory === consent.id && (
                <ol className="consent-history">
                  {(history[consent.id] ?? []).map((event, i) => (
                    <li key={`${event.type}-${event.occurredAt}-${i}`}>
                      <span>{eventWords(event.type)}</span>
                      <span className="muted">{formatConsentDate(event.occurredAt)}</span>
                    </li>
                  ))}
                  {history[consent.id]?.length === 0 && <li className="muted">Nothing recorded yet.</li>}
                </ol>
              )}
            </li>
          ))}
        </ul>
      )}

      {error && (
        <p className="error-text" role="status">
          {error}
        </p>
      )}
    </section>
  );
}
