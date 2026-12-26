import { useEffect, useRef, useState } from "react";
import { moneyBackApi, transactionApi } from "../api";
import { mediumDate } from "../dates";
import { errorMessage } from "../errors";
import { formatMoney } from "../format";
import Avatar from "./Avatar";
import SplitBill from "./SplitBill";
import "../styles/money-back.css";

/**
 * One transaction up close: re-file it under another category, add a note, and optionally
 * file everything from the same retailer the same way from now on.
 */
export default function TransactionDialog({ transaction: tx, currency, categories = [], accountName, housemates = [], onClose, onSaved, onSplit, onRefund }) {
  const dialogRef = useRef(null);
  const [category, setCategory] = useState(tx.userCategory ?? "");
  const [note, setNote] = useState(tx.note ?? "");
  const [applyToRetailer, setApplyToRetailer] = useState(false);
  const [refund, setRefund] = useState(String(Math.abs(tx.amount).toFixed(2)));
  const [error, setError] = useState("");
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    const dialog = dialogRef.current;
    if (dialog && !dialog.open) dialog.showModal();
  }, []);

  const retailer = tx.retailer || tx.merchant || tx.name;
  const bankCategory = tx.plaidCategory || "Uncategorised";

  const submit = async (e) => {
    e.preventDefault();
    setError("");
    setSaving(true);
    try {
      const res = await transactionApi.update(tx.id, { category: category.trim(), note: note.trim(), applyToRetailer });
      onSaved(res.data.transaction, res.data.alsoUpdated, applyToRetailer ? retailer : null);
    } catch (err) {
      setError(errorMessage(err));
      setSaving(false);
    }
  };

  const askForRefund = async () => {
    setError("");
    setSaving(true);
    try {
      const res = await moneyBackApi.expect(tx.id, Number(refund));
      onRefund(res.data);
    } catch (err) {
      setError(errorMessage(err));
      setSaving(false);
    }
  };

  return (
    <dialog
      ref={dialogRef}
      className="dialog"
      aria-labelledby="tx-dialog-title"
      onCancel={(e) => {
        e.preventDefault();
        onClose();
      }}
      onClick={(e) => {
        if (e.target === dialogRef.current) onClose(); // click on the backdrop
      }}
    >
      <form className="dialog-body" onSubmit={submit}>
        <div className="tx-detail">
          <Avatar name={tx.merchant || tx.name} size={52} />
          <div className="tx-detail-text">
            <h2 id="tx-dialog-title">{tx.merchant || tx.name}</h2>
            <p className="muted">
              {mediumDate(tx.transactionDate)}
              {accountName && <> · {accountName}</>}
              {tx.pending && <> · Pending</>}
            </p>
          </div>
          <p className={`tx-detail-amount${tx.amount < 0 ? " tx-in" : ""}`}>
            {tx.amount < 0 ? "+" : "−"}
            {formatMoney(Math.abs(tx.amount), currency)}
          </p>
        </div>
        {tx.name !== (tx.merchant || tx.name) && (
          <p className="tx-detail-raw"><span className="muted">On your statement:</span> {tx.name}</p>
        )}

        <label className="field">
          <span>Category</span>
          <input
            className="input"
            value={category}
            onChange={(e) => setCategory(e.target.value)}
            list="tx-categories"
            maxLength={60}
            placeholder={bankCategory}
          />
          <datalist id="tx-categories">
            {categories.map((name) => (
              <option key={name} value={name} />
            ))}
          </datalist>
          <span className="field-hint">
            Your bank calls it <strong>{bankCategory}</strong>. Leave empty to use that.
          </span>
        </label>

        <label className="check-row">
          <input type="checkbox" checked={applyToRetailer} onChange={(e) => setApplyToRetailer(e.target.checked)} />
          <span>
            <strong>Always use this for {retailer}</strong>
            <span className="field-hint">Re-files your other {retailer} transactions too, and new ones as they arrive.</span>
          </span>
        </label>

        <label className="field">
          <span>Note</span>
          <textarea
            className="input"
            value={note}
            onChange={(e) => setNote(e.target.value)}
            maxLength={200}
            rows={2}
            placeholder="What was it for?"
          />
        </label>

        {/* Only money out can be split: nobody owes you a share of your own pay. */}
        {tx.amount > 0 && onSplit && (
          <SplitBill transaction={tx} currency={currency} people={housemates} onSplit={onSplit} />
        )}

        {tx.amount > 0 && onRefund && (
          <details className="refund-ask">
            <summary>Expecting a refund?</summary>
            <p className="field-hint">We'll tell you when {retailer} pays you back, or after two weeks if they haven't.</p>
            <div className="refund-ask-row">
              <label className="field">
                <span>How much should come back</span>
                <input
                  className="input"
                  type="number"
                  inputMode="decimal"
                  min="0.01"
                  max={tx.amount}
                  step="0.01"
                  value={refund}
                  onChange={(e) => setRefund(e.target.value)}
                  onKeyDown={(e) => {
                    if (e.key !== "Enter") return;
                    e.preventDefault(); // Enter here is about the refund, not the category
                    if (!saving && Number(refund) > 0) askForRefund();
                  }}
                />
              </label>
              <button type="button" className="btn" onClick={askForRefund} disabled={saving || !(Number(refund) > 0)}>Track it</button>
            </div>
          </details>
        )}

        {error && <p className="error-text" role="alert">{error}</p>}

        <div className="dialog-actions">
          <button type="button" className="btn btn-outline" onClick={onClose}>Cancel</button>
          <button type="submit" className="btn" disabled={saving}>{saving ? "Saving…" : "Save"}</button>
        </div>
      </form>
    </dialog>
  );
}
