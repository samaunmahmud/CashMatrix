import { shortDate } from "../dates";
import { fixedSentence, groupMoves, tone } from "../troughView";
import { formatMoney } from "../format";
import "../styles/trough.css";

/**
 * How likely the balance is to go under before payday.
 *
 * The stripes above draw one line through the average day's spending, which lands near the middle
 * of what might happen. Being shown a comfortable number says nothing about how often it goes
 * wrong, and "am I going to go overdrawn" is a question about how often.
 *
 * So this says it as a chance, with the middle case and a one-in-twenty case either side, and then
 * the thing worth acting on: which bill is tipping it over and what moving it would do. The harm
 * being aimed at is a timing problem that reads as a personal failure — a month that balances
 * perfectly can still go under for the few days between the last bill and the next payday, and the
 * fees land per item on the day.
 */
export default function GapBeforePayday({ forecast }) {
  if (!forecast) return null;
  const {
    chanceUnder, low, high, middleTrough, badTrough, goodTrough, lineTrough,
    firstUnderOn, until, currency, runs, certain, spendingDays, quietDays, headline, moves, notes,
  } = forecast;

  const money = (amount) => (amount == null ? "—" : formatMoney(amount, currency));
  const { suggested, fixed } = groupMoves(moves);

  return (
    <section className={`trough trough-${tone(forecast)}`} aria-labelledby="trough-heading">
      <h2 id="trough-heading">The gap before payday</h2>
      <p className="trough-headline">{headline}</p>

      {!certain && (
        <>
          <dl className="trough-figures">
            <div>
              <dt>Chance of going under</dt>
              <dd className="trough-big">{Math.round(chanceUnder)}%</dd>
              <p>
                {low.toFixed(1)}–{high.toFixed(1)}% once you allow for how much spending there is to go on
              </p>
            </div>
            <div>
              <dt>Middle case</dt>
              <dd>{money(middleTrough)}</dd>
              <p>the lowest the balance gets in half of futures</p>
            </div>
            <div>
              <dt>One in twenty</dt>
              <dd className="trough-bad">{money(badTrough)}</dd>
              <p>and this is the bad one you should be able to survive</p>
            </div>
            <div>
              <dt>Nineteen in twenty</dt>
              <dd>{money(goodTrough)}</dd>
              <p>the comfortable end</p>
            </div>
          </dl>

          <p className="trough-compare">
            The stripes above show <strong>{money(lineTrough)}</strong> — one line through your average day. It sits
            near the middle of {runs.toLocaleString()} futures drawn from your own spending, which is exactly what an
            average is. The one-in-twenty figure is the one to plan against.
          </p>
        </>
      )}

      {suggested.length > 0 && (
        <div className="trough-moves">
          <h3>Moving one bill would fix it</h3>
          <ul>
            {suggested.map((move) => (
              <li key={`${move.name}-${move.due}`}>
                <span className="trough-move-name">
                  {money(move.amount)} {move.name}
                </span>
                <span className="trough-move-dates">
                  {shortDate(move.due)} → {shortDate(move.moveTo)}
                </span>
                <span className="trough-move-effect">
                  {Math.round(chanceUnder)}% → {move.chanceThen.toFixed(1)}%
                </span>
              </li>
            ))}
          </ul>
          <p className="trough-note">
            Most providers will move a direct debit date if you ask. It keeps working every month, because the
            problem repeats every month.
          </p>
        </div>
      )}

      {fixed.length > 0 && <p className="trough-note">{fixedSentence(fixed)}</p>}

      <details className="trough-detail">
        <summary>How this was worked out</summary>
        <p>
          {certain
            ? "Only the bills and income with dates were counted. There was not enough spending to draw futures from."
            : `${runs.toLocaleString()} futures, each one taking the bills and income with known dates and drawing everyday spending from your own record: ${spendingDays - quietDays} days with something spent on them out of ${spendingDays}.`}
          {firstUnderOn && !certain && ` Futures that go under usually do so around ${shortDate(firstUnderOn)}, before ${shortDate(until)}.`}
        </p>
        <ul>
          {notes.map((note) => (
            <li key={note}>{note}</li>
          ))}
        </ul>
      </details>
    </section>
  );
}
