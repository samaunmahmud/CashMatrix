import { useDeferredValue, useId, useState } from "react";
import { afterBuying, daysBetween, parsePrice, stripeScale, stripeShape } from "../balanceAhead";
import { shortDate } from "../dates";
import { formatMoney } from "../format";
import "../styles/balance.css";

function verdict({ buyFrom, most, safeToSpend }, { today, payday, money }) {
  if (buyFrom === today) {
    return { tone: "yes", title: "Yes, you can buy it today", text: safeToSpend >= 0 && payday ? `${money(safeToSpend)} left to spend before payday.` : "Your balance stays above zero." };
  }
  if (buyFrom) return { tone: "wait", title: `Wait until ${shortDate(buyFrom)}`, text: "Buy it sooner and you'd run short for a bill or your usual spending." };
  return {
    tone: "no", title: "Not in the next five weeks",
    text: most > 0 ? `The most that fits is ${money(Math.floor(most))}.` : "You're already heading below zero.",
  };
}

/** One day's balance, standing on the zero line or hanging below it. */
function Stripe({ value, scale, shape, className }) {
  return (
    <svg className={`stripe ${className}${value < 0 ? " stripe-below" : ""}`} viewBox="0 0 100 100" preserveAspectRatio="none"
      style={{ height: `${scale.height(value)}%`, ...(value < 0 ? { top: `${100 - scale.zero}%` } : { bottom: `${scale.zero}%` }) }}>
      <path d={shape} />
    </svg>
  );
}

/**
 * The next five weeks as tiger stripes: one a day, as tall as the balance. Type a price to see what it does
 * to every day after. Point at the stripes or use the arrow keys to read a day.
 */
export default function BalanceAhead({ forecast, children }) {
  const { currency, days, payday, safeUntil, safeToSpend, safePerDay, billsBefore, billCount, everydayPerDay } = forecast;
  const [picked, setPicked] = useState(null);
  const [text, setText] = useState("");
  const price = parsePrice(useDeferredValue(text));
  const inputId = useId();
  const money = (amount) => formatMoney(amount, currency);

  const today = days[0].date;
  const bought = price ? afterBuying(forecast, price) : null;
  const answer = bought && verdict(bought, { today, payday, money });
  const shownDays = bought ? bought.days : days;
  const scale = stripeScale(days, shownDays);
  const paydayAt = payday ? daysBetween(today, payday.date) : -1;
  const lowestAt = shownDays.reduce((low, d, i) => (d.balance < shownDays[low].balance ? i : low), 0);
  const at = picked ?? lowestAt;
  const day = shownDays[at];
  // The two biggest bills are named on the stripes; the rest are a point or an arrow key away.
  const named = new Set(days.map((d, i) => [i, Math.min(0, ...d.change.map((c) => c.amount))]).filter(([, amount]) => amount <= -100)
    .sort((a, b) => a[1] - b[1]).slice(0, 2).map(([i]) => i));
  const daysLeft = daysBetween(today, safeUntil);
  const short = safeToSpend < 0;

  const pick = (index) => setPicked(Math.min(days.length - 1, Math.max(0, index)));
  const pickAt = (event) => {
    const box = event.currentTarget.getBoundingClientRect();
    pick(Math.floor(((event.clientX - box.left) / box.width) * days.length));
  };
  const onKeyDown = (event) => {
    const to = { ArrowLeft: at - 1, ArrowRight: at + 1, Home: 0, End: days.length - 1 }[event.key];
    if (to === undefined) return;
    event.preventDefault();
    pick(to);
  };

  return (
    <section className="ahead" aria-labelledby="ahead-title">
      <div className="ahead-top">
        <div>
          <h2 id="ahead-title">
            {short ? "Short" : "Safe to spend"} {payday ? `before payday on ${shortDate(payday.date)}` : `until ${shortDate(safeUntil)}`}
          </h2>
          <p className={`ahead-amount${short ? " ahead-short" : ""}`}>{money(Math.abs(safeToSpend))}</p>
          <p className="ahead-sub">
            {short
              ? `Bills before then come to ${money(billsBefore)}, more than your current account holds.`
              : `${money(safePerDay)} a day for ${daysLeft} ${daysLeft === 1 ? "day" : "days"}. ${
                  billCount === 0 ? "No bills are due before then." : `${billCount} ${billCount === 1 ? "bill" : "bills"} of ${money(billsBefore)} already set aside.`}`}
          </p>
        </div>

        <div className={`afford${answer ? ` afford-${answer.tone}` : ""}`}>
          <label htmlFor={inputId}>Can I afford it?</label>
          <input id={inputId} inputMode="decimal" autoComplete="off" placeholder={`${money(0).charAt(0)}120`} value={text}
            onChange={(e) => setText(e.target.value)} aria-describedby={`${inputId}-answer`} />
          <p id={`${inputId}-answer`} role="status">
            {answer ? <><strong>{answer.title}</strong> {answer.text}</> : "Type a price and watch the stripes."}
          </p>
        </div>
      </div>

      <div className="ahead-readout" aria-hidden="true">
        <strong>{shortDate(day.date)}</strong>
        <span className={day.balance < 0 ? "ahead-short" : ""}>{money(day.balance)}</span>
        <span>
          {day.change.length > 0
            ? day.change.map((c) => `${c.name} ${c.amount > 0 ? "+" : "−"}${money(Math.abs(c.amount))}`).join(", ")
            : at === lowestAt ? "Lowest point" : ""}
        </span>
      </div>

      <div
        className="stripes" role="slider" tabIndex={0} aria-label="Balance by day" aria-valuemin={0} aria-valuemax={days.length - 1} aria-valuenow={at}
        aria-valuetext={`${shortDate(day.date)}: ${money(day.balance)}${day.change.map((c) => `, ${c.name} ${money(c.amount)}`).join("")}`}
        onPointerMove={pickAt} onPointerDown={pickAt} onPointerLeave={() => setPicked(null)} onKeyDown={onKeyDown} onBlur={() => setPicked(null)}
      >
        {shownDays.map((d, i) => {
          // What stood here before the day's bill, or before the purchase being tried.
          const was = bought ? days[i].balance : d.change.some((c) => c.amount < 0) ? days[i - 1].balance : null;
          return (
            <span key={d.date} className={`stripe-day${i === picked ? " stripe-picked" : ""}${i === paydayAt ? " stripe-payday" : ""}`}>
              {was > d.balance && was > 0 && <Stripe value={was} scale={scale} shape={stripeShape(i)} className="stripe-was" />}
              <Stripe value={d.balance} scale={scale} shape={stripeShape(i)} className="stripe-now" />
              {named.has(i) && !bought && (
                <span className={`stripe-name${i > days.length * 0.7 ? " stripe-name-left" : ""}`} style={{ bottom: `${scale.zero + scale.height(Math.max(days[i - 1].balance, 0))}%` }}>
                  {d.change.reduce((big, c) => (c.amount < big.amount ? c : big)).name}
                </span>
              )}
            </span>
          );
        })}
        <span className="stripes-zero" style={{ bottom: `${scale.zero}%` }} />
      </div>
      <div className="stripes-dates" aria-hidden="true">
        <span>Today</span>
        {payday && <span className="stripes-payday" style={{ left: `${((paydayAt + 0.5) / days.length) * 100}%` }}>Payday</span>}
        <span>{shortDate(days[days.length - 1].date)}</span>
      </div>

      {children}

      <p className="ahead-note">
        An estimate for your current accounts, from the bills on your calendar
        {payday ? `, wages of about ${money(payday.amount)}` : ""}
        {everydayPerDay != null ? ` and your usual ${money(everydayPerDay)} a day` : ""}. Savings and card balances aren't counted.
      </p>
    </section>
  );
}
