import { useState } from "react";
import { chartPoints, daysBetween, stepPath } from "../balanceAhead";
import { shortDate } from "../dates";
import { formatMoney } from "../format";
import "../styles/balance.css";

/**
 * What is safe to spend before payday, and the current account's balance day by day after that.
 * Point at or arrow through the chart for a day's figures.
 */
export default function BalanceAhead({ forecast }) {
  const { currency, days, lowest, payday, safeUntil, safeToSpend, safePerDay, billsBefore, billCount, everydayPerDay } = forecast;
  const [picked, setPicked] = useState(null);
  const { points, zero } = chartPoints(days);
  const money = (amount) => formatMoney(amount, currency);
  const left = daysBetween(days[0].date, safeUntil);
  const short = safeToSpend < 0;
  const until = payday ? `payday, ${shortDate(payday.date)}` : shortDate(safeUntil);
  const shown = points[picked ?? days.findIndex((d) => d.date === lowest.date)];

  const pickAt = (event) => {
    const box = event.currentTarget.getBoundingClientRect();
    const at = Math.round(((event.clientX - box.left) / box.width) * (days.length - 1));
    setPicked(Math.min(days.length - 1, Math.max(0, at)));
  };
  const onKeyDown = (event) => {
    const step = { ArrowLeft: -1, ArrowRight: 1 }[event.key];
    if (!step) return;
    event.preventDefault();
    setPicked((now) => Math.min(days.length - 1, Math.max(0, (now ?? 0) + step)));
  };

  return (
    <section className="card balance" aria-labelledby="balance-title">
      <div className="card-header">
        <h2 id="balance-title">{!short ? "Safe to spend" : payday ? "Short before payday" : "Short of what's due"}</h2>
        <span className="muted">Until {until}</span>
      </div>

      <p className={`balance-amount${short ? " balance-short" : ""}`}>{money(Math.abs(safeToSpend))}</p>
      <p className="muted balance-sub">
        {short
          ? `Your bills before then come to ${money(billsBefore)}, more than your current account holds.`
          : `${money(safePerDay)} a day for ${left} ${left === 1 ? "day" : "days"}, after ${
              billCount === 0 ? "no bills" : `${billCount} ${billCount === 1 ? "bill" : "bills"} of ${money(billsBefore)}`
            }.`}
      </p>

      <div className="balance-readout" aria-live="polite">
        <strong>{shortDate(shown.date)}</strong>
        <span className={shown.balance < 0 ? "balance-short" : ""}>{money(shown.balance)}</span>
        <span className="muted">
          {shown.change.length > 0
            ? shown.change.map((c) => `${c.name} ${c.amount > 0 ? "+" : "−"}${money(Math.abs(c.amount))}`).join(", ")
            : picked === null ? "lowest point" : ""}
        </span>
      </div>

      <div
        className="balance-chart"
        role="slider"
        tabIndex={0}
        aria-label="Balance by day"
        aria-valuemin={0}
        aria-valuemax={days.length - 1}
        aria-valuenow={points.indexOf(shown)}
        aria-valuetext={`${shortDate(shown.date)}: ${money(shown.balance)}`}
        onPointerMove={pickAt}
        onPointerDown={pickAt}
        onPointerLeave={() => setPicked(null)}
        onKeyDown={onKeyDown}
        onBlur={() => setPicked(null)}
      >
        <svg viewBox="0 0 100 100" preserveAspectRatio="none" aria-hidden="true">
          <path className="balance-area" d={`${stepPath(points)}V${zero}H0Z`} />
          <line className="balance-zero" x1="0" x2="100" y1={zero} y2={zero} />
          <path className="balance-line" d={stepPath(points)} />
        </svg>
        {payday && (
          <span className="balance-payday" style={{ left: `${(daysBetween(days[0].date, payday.date) / (days.length - 1)) * 100}%` }}>
            <span>Payday</span>
          </span>
        )}
        <span className={`balance-dot${shown.balance < 0 ? " balance-dot-short" : ""}`} style={{ left: `${shown.x}%`, top: `${shown.y}%` }} />
      </div>
      <div className="balance-ends muted" aria-hidden="true">
        <span>Today</span>
        <span>{shortDate(days[days.length - 1].date)}</span>
      </div>

      <p className="balance-note muted">
        {lowest.balance < 0 && !short && <strong>You could go below zero on {shortDate(lowest.date)}. </strong>}
        An estimate for your current accounts, from the bills on your calendar
        {payday ? `, wages of about ${money(payday.amount)}` : ""}
        {everydayPerDay != null ? ` and your usual ${money(everydayPerDay)} a day` : ""}. Savings and card balances aren't counted.
      </p>
    </section>
  );
}
