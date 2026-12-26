import { useState } from "react";
import { sharingApi } from "../api";
import { errorMessage } from "../errors";
import { formatMoney } from "../format";

/**
 * The running total with each person you split bills with.
 *
 * <p>Nothing here chases anybody. It is the figure you want in your head when the subject comes up,
 * and a way to write down money that has actually changed hands.
 */
export default function WhoOwesWhat({ balances, currency, onSettled }) {
  const [settling, setSettling] = useState(null);
  const [amount, setAmount] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  if (!balances || balances.length === 0) return null;

  const owedToYou = balances.filter((person) => person.owed > 0);
  const youOwe = balances.filter((person) => person.owed < 0);

  const open = (person) => {
    setSettling(person.housemateId);
    setAmount(Math.abs(person.owed).toFixed(2));
    setError("");
  };

  const settle = async (person) => {
    setError("");
    setBusy(true);
    try {
      // A settlement is positive when they paid you. Clearing a debt of yours is the same
      // movement the other way, so the sign follows the balance rather than asking.
      const paid = Number(amount) * (person.owed < 0 ? -1 : 1);
      const res = await sharingApi.settle(person.housemateId, paid);
      setSettling(null);
      onSettled(res.data);
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setBusy(false);
    }
  };

  const Row = ({ person }) => (
    <li className="owes-row">
      <div className="owes-who">
        <span className="owes-name">{person.name}</span>
        <span className="owes-detail">
          {person.billsShared === 0
            ? "No shared bills yet"
            : `${person.billsShared} shared ${person.billsShared === 1 ? "bill" : "bills"}, ${formatMoney(person.theirShareOfBills, currency)}`}
          {person.settled !== 0 && <> · {formatMoney(Math.abs(person.settled), currency)} settled</>}
        </span>
      </div>
      <span className={`owes-amount${person.owed < 0 ? " owes-amount-you" : ""}`}>
        {person.owed === 0 ? "Square" : formatMoney(Math.abs(person.owed), currency)}
      </span>
      {settling === person.housemateId ? (
        <div className="owes-settle">
          <label className="field">
            <span className="sr-only">How much changed hands with {person.name}</span>
            <input
              className="input"
              type="number"
              inputMode="decimal"
              min="0.01"
              step="0.01"
              value={amount}
              onChange={(e) => setAmount(e.target.value)}
            />
          </label>
          <button type="button" className="btn btn-sm" onClick={() => settle(person)} disabled={busy || !(Number(amount) > 0)}>
            {busy ? "Saving…" : "Done"}
          </button>
          <button type="button" className="link-button" onClick={() => setSettling(null)}>Cancel</button>
        </div>
      ) : (
        person.owed !== 0 && (
          <button type="button" className="btn btn-outline btn-sm" onClick={() => open(person)}>
            Settle up
          </button>
        )
      )}
    </li>
  );

  return (
    <section className="card" aria-labelledby="owes-title">
      <div className="card-header">
        <h2 id="owes-title">Who owes what</h2>
      </div>

      {owedToYou.length > 0 && (
        <>
          <h3 className="owes-heading">Owed to you</h3>
          <ul className="owes-list">{owedToYou.map((person) => <Row key={person.housemateId} person={person} />)}</ul>
        </>
      )}
      {youOwe.length > 0 && (
        <>
          <h3 className="owes-heading">You owe</h3>
          <ul className="owes-list">{youOwe.map((person) => <Row key={person.housemateId} person={person} />)}</ul>
        </>
      )}
      {owedToYou.length === 0 && youOwe.length === 0 && (
        <p className="empty-state">Everyone is square.</p>
      )}

      {error && <p className="error-text" role="alert">{error}</p>}
    </section>
  );
}
