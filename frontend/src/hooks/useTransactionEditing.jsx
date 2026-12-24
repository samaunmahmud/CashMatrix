import { useCallback, useState } from "react";
import TransactionDialog from "../components/TransactionDialog";
import Toast from "../components/Toast";

/**
 * Opening a transaction to re-file it, for any page that lists transactions. After a save the
 * one transaction is swapped in place; when a retailer rule changed others too, the page reloads.
 *
 * @returns `open(tx)` for the rows' onSelect, and `say(text)` for a short confirmation, and `ui` to render
 */
export default function useTransactionEditing({ setTransactions, reload, currency, categories, accountNameOf, housemates = [] }) {
  const [editing, setEditing] = useState(null);
  const [message, setMessage] = useState("");
  const clearMessage = useCallback(() => setMessage(""), []);

  const onSaved = (updated, alsoUpdated, retailer) => {
    setEditing(null);
    setTransactions((list) => list?.map((tx) => (tx.id === updated.id ? { ...tx, ...updated } : tx)));
    if (alsoUpdated > 0) reload();
    const category = updated.userCategory || updated.plaidCategory || "Uncategorised";
    setMessage(
      retailer
        ? `${retailer} will always be filed under ${category}` +
            (alsoUpdated > 0 ? ` (${alsoUpdated} other transaction${alsoUpdated === 1 ? "" : "s"} updated)` : "")
        : "Transaction updated"
    );
  };

  const ui = (
    <>
      {editing && (
        <TransactionDialog
          transaction={editing}
          currency={currency}
          categories={categories}
          accountName={accountNameOf?.(editing)}
          housemates={housemates}
          onClose={() => setEditing(null)}
          onSaved={onSaved}
          onSplit={() => {
            setEditing(null);
            reload(); // the split changes every total on the page, not only this row
            setMessage("Bill split");
          }}
          onRefund={(refund) => {
            setEditing(null);
            reload();
            setMessage(refund.receivedOn ? `${refund.merchant} already paid you back` : `We'll tell you when ${refund.merchant} pays you back`);
          }}
        />
      )}
      <Toast message={message} onDone={clearMessage} />
    </>
  );

  return { open: setEditing, say: setMessage, ui };
}
