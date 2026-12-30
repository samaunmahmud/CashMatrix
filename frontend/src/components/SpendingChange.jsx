import { formatMoney } from "../format";
import { monthLabel } from "../dates";
import { explain } from "../spendingChange";

/** Only categories that actually moved are worth a reader's time. */
const MOVED = 1;

function Bar({ breakdown, widest }) {
  // Two bars from a shared centre: how often on one side, how much on the other, each as wide as its share
  // of the biggest movement on screen. A change can have the two pulling opposite ways, and that shows here.
  const width = (amount) => `${Math.min(100, (Math.abs(amount) / widest) * 100)}%`;
  return (
    <div className="change-bars" aria-hidden="true">
      <span className={`change-bar how-often ${breakdown.howOften < 0 ? "down" : "up"}`} style={{ width: width(breakdown.howOften) }} />
      <span className={`change-bar how-much ${breakdown.howMuch < 0 ? "down" : "up"}`} style={{ width: width(breakdown.howMuch) }} />
    </div>
  );
}

/**
 * Why spending changed, not just that it did. The insights chart already says groceries are up sixty pounds;
 * this says whether that is more shops or dearer shops, which are different problems.
 */
export default function SpendingChange({ changes, currency }) {
  const money = (amount) => formatMoney(amount, currency);
  const categories = (changes?.categories ?? []).filter((c) => Math.abs(c.change) >= MOVED);

  if (categories.length === 0) {
    const between = changes?.before && changes?.after
      ? ` between ${monthLabel(changes.before)} and ${monthLabel(changes.after)}`
      : "";
    return (
      <p className="empty-state">
        Nothing moved much{between}. Once a category changes, this will say whether you paid more often or more
        each time.
      </p>
    );
  }

  const widest = Math.max(...categories.map((c) => Math.max(Math.abs(c.howOften), Math.abs(c.howMuch))));

  return (
    <>
      <p className="change-summary">
        {changes.change >= 0 ? "Up " : "Down "}
        <strong>{money(Math.abs(changes.change))}</strong> on {monthLabel(changes.before)}
        {changes.afterPartial && " so far"}: {money(Math.abs(changes.howOften))} of it how often you paid,{" "}
        {money(Math.abs(changes.howMuch))} how much each payment was.
      </p>
      <ul className="change-list">
        {categories.map((breakdown) => (
          <li key={breakdown.category}>
            <div className="change-head">
              <span className="change-category">
                {breakdown.category}
                {breakdown.unusual && (
                  <span className="change-flag" title={`Usually moves by about ${money(breakdown.usualSwing)}`}>
                    bigger than usual
                  </span>
                )}
              </span>
              <span className={`change-amount ${breakdown.change < 0 ? "down" : "up"}`}>
                {breakdown.change < 0 ? "−" : "+"}
                {money(Math.abs(breakdown.change))}
              </span>
            </div>
            <Bar breakdown={breakdown} widest={widest} />
            <p className="change-why">{explain(breakdown, money)}</p>
          </li>
        ))}
      </ul>
      <p className="change-key">
        <span className="change-key-item"><span className="change-swatch how-often" aria-hidden="true" /> how often you paid</span>
        <span className="change-key-item"><span className="change-swatch how-much" aria-hidden="true" /> how much each time</span>
      </p>
    </>
  );
}
