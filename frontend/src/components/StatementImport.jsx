import { useRef, useState } from "react";
import { statementApi } from "../api";
import { formatMoney } from "../format";

/**
 * Bringing in a statement from a bank that isn't connected. Plaid covers most UK banks, but not all
 * of them, and not everyone wants to connect their bank at all; every bank can export a camt.053
 * file, which is the same data in the format the banks themselves use.
 */
export default function StatementImport({ onImported }) {
  const input = useRef(null);
  const [busy, setBusy] = useState(false);
  const [results, setResults] = useState(null);
  const [error, setError] = useState(null);

  async function upload(file) {
    if (!file) return;
    setBusy(true);
    setError(null);
    setResults(null);
    try {
      const response = await statementApi.importCamt053(file);
      setResults(response.data);
      onImported?.(response.data);
    } catch (problem) {
      // The demo account is read-only, and the app explains that itself.
      if (!problem.response?.data?.demo) {
        setError(
          problem.response?.data?.message ??
            problem.response?.data?.error ??
            "That file could not be imported. It should be a camt.053 statement from your bank."
        );
      }
    } finally {
      setBusy(false);
      if (input.current) input.current.value = "";
    }
  }

  return (
    <div className="card statement-import">
      <h3>Bring in a statement</h3>
      <p className="muted">
        For a bank you haven&rsquo;t connected. Download a statement as camt.053 (your bank may call it ISO 20022 or
        XML) and drop it in. Nothing is sent anywhere else, and importing the same file twice is safe.
      </p>
      <input
        ref={input}
        type="file"
        accept=".xml,application/xml,text/xml"
        aria-label="camt.053 statement file"
        disabled={busy}
        onChange={(event) => upload(event.target.files?.[0])}
      />
      {busy && <p className="status" role="status">Reading your statement…</p>}
      {error && <p className="status error" role="alert">{error}</p>}
      {results?.map((result) => (
        <div key={`${result.accountId}-${result.from}`} className="statement-result" role="status">
          <strong>{result.accountName}</strong>{" "}
          <span className="muted">
            {result.from} to {result.to}
          </span>
          <ul>
            <li>
              {result.imported} {result.imported === 1 ? "transaction" : "transactions"} added
              {result.alreadyHad > 0 && `, ${result.alreadyHad} already here`}
            </li>
            {result.pending > 0 && (
              <li>{result.pending} not yet booked by the bank, so left out until the next statement</li>
            )}
            {result.closingBalance != null && (
              <li>
                Closing balance {formatMoney(result.closingBalance)}
                {result.balanced ? ", which the entries add up to" : ""}
              </li>
            )}
          </ul>
          {result.note && (
            <p className={result.balanced ? "muted" : "status error"} role={result.balanced ? undefined : "alert"}>
              {result.note}
            </p>
          )}
        </div>
      ))}
    </div>
  );
}
