import { useState } from "react";
import { sharingApi } from "../api";
import { errorMessage } from "../errors";
import { formatMoney } from "../format";

/**
 * Splitting one bill with the people you live with.
 *
 * <p>The quick path is the common one: type a name, press Split, and the bill goes evenly between
 * you and them. Uneven splits are there for the water bill, behind a second press, because making
 * everyone do arithmetic for the weekly shop is how a feature like this goes unused.
 */
export default function SplitBill({ transaction: tx, currency, people = [], onSplit }) {
  const [names, setNames] = useState([]);
  const [typed, setTyped] = useState("");
  const [uneven, setUneven] = useState(false);
  const [amounts, setAmounts] = useState({});
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  const whole = Math.abs(tx.amount);
  const yours = tx.yourShare == null ? whole : Math.abs(tx.yourShare);
  const alreadySplit = yours !== whole;
  const evenShare = names.length ? Math.floor((whole / (names.length + 1)) * 100) / 100 : 0;
  const splitOff = uneven
    ? names.reduce((sum, name) => sum + (Number(amounts[name]) || 0), 0)
    : evenShare * names.length;
  const leftForYou = Math.round((whole - splitOff) * 100) / 100;
  const tooMuch = splitOff > whole + 0.004;

  const add = (name) => {
    const tidied = name.trim().replace(/\s+/g, " ");
    if (!tidied || names.includes(tidied)) return;
    setNames([...names, tidied]);
    setTyped("");
  };

  const run = async (call) => {
    setError("");
    setBusy(true);
    try {
      onSplit(await call());
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setBusy(false);
    }
  };

  const split = () =>
    run(async () => {
      const body = uneven
        ? { shares: Object.fromEntries(names.map((name) => [name, Number(amounts[name]) || 0])) }
        : { evenlyWith: names };
      await sharingApi.split(tx.id, body);
      return leftForYou;
    });

  const unsplit = () =>
    run(async () => {
      await sharingApi.unsplit(tx.id);
      return whole;
    });

  const suggestions = people.map((person) => person.name).filter((name) => !names.includes(name));

  return (
    <details className="split-bill" open={alreadySplit}>
      <summary>
        {alreadySplit
          ? `Shared — your share is ${formatMoney(yours, currency)}`
          : "Split this with someone"}
      </summary>

      {alreadySplit && (
        <>
          <p className="field-hint">
            {formatMoney(whole - yours, currency)} of this belongs to someone else, so your budget
            counts {formatMoney(yours, currency)}.
          </p>
          <ul className="split-already">
            {(tx.sharedWith ?? []).map((person) => (
              <li key={person.name}>
                <span>{person.name}</span>
                <span>{formatMoney(Math.abs(person.amount), currency)}</span>
              </li>
            ))}
          </ul>
        </>
      )}

      <div className="split-names">
        {names.map((name) => (
          <span key={name} className="split-chip">
            {name}
            <button
              type="button"
              aria-label={`Take ${name} off this bill`}
              onClick={() => setNames(names.filter((other) => other !== name))}
            >
              ×
            </button>
          </span>
        ))}
      </div>

      <div className="split-add">
        <label className="field">
          <span>Who are you splitting it with?</span>
          <input
            className="input"
            value={typed}
            list="split-people"
            maxLength={60}
            placeholder="A name"
            onChange={(e) => setTyped(e.target.value)}
            onKeyDown={(e) => {
              if (e.key !== "Enter") return;
              e.preventDefault(); // Enter here adds a person, it does not save the transaction
              add(typed);
            }}
          />
          <datalist id="split-people">
            {suggestions.map((name) => (
              <option key={name} value={name} />
            ))}
          </datalist>
        </label>
        <button type="button" className="btn btn-outline" onClick={() => add(typed)} disabled={!typed.trim()}>
          Add
        </button>
      </div>

      {names.length > 0 && (
        <>
          <label className="check-row">
            <input type="checkbox" checked={uneven} onChange={(e) => setUneven(e.target.checked)} />
            <span>
              <strong>Not an even split</strong>
              <span className="field-hint">Set each person's share yourself.</span>
            </span>
          </label>

          {uneven &&
            names.map((name) => (
              <label className="field split-amount" key={name}>
                <span>{name}'s share</span>
                <input
                  className="input"
                  type="number"
                  inputMode="decimal"
                  min="0.01"
                  max={whole}
                  step="0.01"
                  value={amounts[name] ?? ""}
                  onChange={(e) => setAmounts({ ...amounts, [name]: e.target.value })}
                />
              </label>
            ))}

          <p className={`split-total${tooMuch ? " split-total-over" : ""}`} role="status">
            {tooMuch
              ? `That splits ${formatMoney(splitOff, currency)} off a bill of ${formatMoney(whole, currency)}.`
              : `Your share: ${formatMoney(leftForYou, currency)}`}
          </p>
        </>
      )}

      {error && <p className="error-text" role="alert">{error}</p>}

      <div className="split-actions">
        {alreadySplit && (
          <button type="button" className="btn btn-outline" onClick={unsplit} disabled={busy}>
            It's all mine
          </button>
        )}
        <button type="button" className="btn" onClick={split} disabled={busy || !names.length || tooMuch}>
          {busy ? "Splitting…" : alreadySplit ? "Split again" : "Split"}
        </button>
      </div>
    </details>
  );
}
