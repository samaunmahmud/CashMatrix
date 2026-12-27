import { Link } from "react-router-dom";
import { costlyCards } from "../cardCostView";
import { formatMoney } from "../format";
import "../styles/card-cost.css";

/** One line on the home page for each card whose payments mostly go on interest. The rest is on the card's page. */
export default function CardCostNotice({ cards }) {
  const costly = costlyCards(cards);
  if (costly.length === 0) return null;
  return (
    <section className="card-cost-notice" aria-label="Credit cards that cost more than they pay off">
      {costly.map((card) => (
        <p key={card.accountId}>
          <strong>{card.name}:</strong> of the {formatMoney(card.paid, card.currency)} you paid in 18 months, only{" "}
          {formatMoney(Math.max(0, card.offTheDebt), card.currency)} came off the debt.{" "}
          <Link to={`/accounts/${card.accountId}`}>See what would clear it</Link>
        </p>
      ))}
    </section>
  );
}
