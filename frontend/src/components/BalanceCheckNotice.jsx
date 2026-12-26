import { formatMoney } from "../format";
import { AlertIcon } from "./Icons";

/**
 * Says so when an account's balance cannot be explained by the transactions we hold for it.
 *
 * <p>An app that copies a bank's data holds a second copy of the truth, and when that copy drifts
 * the screen stays plausible the whole time — which is what makes it dangerous. Better to say the
 * figures do not add up than to show a balance nobody can stand behind.
 */
export default function BalanceCheckNotice({ check, currency }) {
  if (!check || check.verdict !== "UNEXPLAINED") return null;

  const missing = formatMoney(Math.abs(check.difference), currency);
  const wentMissing = check.difference < 0;

  return (
    <section className="balance-check" role="status">
      <span className="balance-check-icon"><AlertIcon size={18} /></span>
      <div>
        <h3>
          {wentMissing ? `${missing} left without a transaction to show for it` : `${missing} more than we can account for`}
        </h3>
        <p>{check.explanation}</p>
      </div>
    </section>
  );
}
