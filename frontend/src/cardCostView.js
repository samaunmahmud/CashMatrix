// What the credit card panel says, kept out of the component so the wording can be tested.
import { formatMoney } from "./format";

const RULE_MONTHS = 18;

/** "2 years 1 month", or null for a balance that never clears. */
export function duration(months) {
  if (months == null) return null;
  const [years, rest] = [Math.floor(months / 12), months % 12];
  const say = (n, unit) => `${n} ${unit}${n === 1 ? "" : "s"}`;
  return [years && say(years, "year"), (rest || !years) && say(rest, "month")].filter(Boolean).join(" ");
}

/** How long a plan takes, at the lowest and the highest rate. "At least" when only the highest never ends. */
export function howLong({ low, high }) {
  if (low.months == null) return "Never";
  if (high.months == null) return `At least ${duration(low.months)}, or never`;
  if (low.months === high.months) return duration(low.months);
  return `${duration(low.months)} to ${duration(high.months)}`;
}

/** To the pound. Pence on something years away would claim more than anybody can know. */
export function howMuch({ low, high }, currency) {
  const pounds = (amount) => formatMoney(Math.round(amount), currency).replace(/\.00$/, "");
  if (low.interest == null) return "No end to it";
  if (high.interest == null) return `At least ${pounds(low.interest)}`;
  const [from, to] = [pounds(low.interest), pounds(high.interest)];
  return from === to ? from : `${from} to ${to}`;
}

/** The finding, and what it does or doesn't mean. */
export function finding(card) {
  const money = (amount) => formatMoney(amount, card.currency);
  const cost = card.interest + card.fees;
  const split = card.offTheDebt >= 0
    ? `You paid ${money(card.paid)}. ${money(cost)} of it went on interest and fees, and ${money(card.offTheDebt)} came off the debt.`
    : `You paid ${money(card.paid)}, and interest and fees came to ${money(cost)}. None of it came off the debt.`;

  switch (card.verdict) {
    case "PERSISTENT":
      return {
        tone: "costly", headline: "Most of what you pay is going on interest", split,
        meaning: "The Financial Conduct Authority calls this persistent debt: over 18 months, more has gone on the cost of"
          + " the card than on paying it off. Card companies have to contact you about it and suggest ways to pay it"
          + " down faster.",
      };
    case "NOT_PERSISTENT":
      return {
        tone: "fine", headline: "More is coming off the debt than going on interest", split,
        meaning: "So this isn't what the Financial Conduct Authority calls persistent debt.",
      };
    case "SMALL_BALANCE":
      return {
        tone: "fine", headline: "More went on interest than on the debt, on a small balance", split,
        meaning: "The Financial Conduct Authority's rule on persistent debt leaves out a card that was under £200 at any"
          + ` point. This one got down to ${money(card.lowestBalance)}.`,
      };
    case "CANNOT_TELL":
      return card.lowestBalance == null
        ? {
          tone: "unsure", headline: "There's no yes or no here", split,
          meaning: "More went on interest than on the debt. But the bank hasn't given a balance, and the rule on persistent"
            + " debt leaves out a card that was under £200 at any point.",
        }
        : {
          tone: "unsure", headline: "It depends on what one thing was", split,
          meaning: `Another ${money(card.credits)} came back to this card without a label. If it was a payment, more has`
            + " come off the debt than gone on interest. If it was a refund, the opposite is true. Card companies have"
            + " disagreed about this too, so there's no yes or no here.",
        };
    case "TOO_SOON":
      return {
        tone: "unsure", headline: "What this card has cost so far", split,
        meaning: `The test for persistent debt looks at ${RULE_MONTHS} months, and there ${card.monthsSeen === 1 ? "is" : "are"}`
          + ` ${duration(card.monthsSeen)} of record here. It would be a guess to say sooner.`,
      };
    default:
      return {
        tone: "fine", split: null,
        headline: card.monthsSeen >= RULE_MONTHS ? "No interest or fees in the last 18 months" : "No interest or fees on record",
        meaning: card.monthsSeen >= RULE_MONTHS
          ? "As far as the bank's record shows, this card has cost nothing to have."
          : `That covers ${duration(card.monthsSeen)} of full record, so it isn't the whole story yet.`,
      };
  }
}

const PLAN_NAMES = {
  MINIMUM: "Only ever the minimum",
  SAME_EVERY_MONTH: "Today's minimum, kept the same",
  USUAL: "What you usually pay",
  LEAVES_PERSISTENT_DEBT: "Enough that more comes off than goes on interest",
  THREE_YEARS: "Gone within three years",
  YOURS: "The payment you typed in",
};

/** The plans as rows, smallest payment first, with the shrinking minimum always at the top. */
export function planRows(card) {
  return card.plans
    .map((plan) => ({
      kind: plan.kind,
      name: PLAN_NAMES[plan.kind] ?? plan.kind,
      payment: `${formatMoney(plan.payment, card.currency)}${plan.kind === "MINIMUM" ? ", then less each month" : ""}`,
      time: howLong(plan),
      interest: howMuch(plan, card.currency),
      order: plan.kind === "MINIMUM" ? -1 : plan.payment,
    }))
    .sort((a, b) => a.order - b.order);
}

/** What not letting the payment shrink is worth, when it is worth saying. */
export function keepingItTheSame(card) {
  const [least, same] = ["MINIMUM", "SAME_EVERY_MONTH"].map((kind) => card.plans.find((plan) => plan.kind === kind));
  if (!least || !same || least.high.months == null || same.high.months == null) return null;
  const years = Math.round((least.high.months - same.high.months) / 12);
  if (years < 1) return null;
  return `The minimum shrinks as the balance does, which is what makes it so slow. Keep paying ${formatMoney(same.payment, card.currency)}`
    + ` every month instead and it's gone about ${duration(years * 12)} sooner.`;
}

export function rateSentence({ rate }) {
  if (!rate) return null;
  if (rate.yours) return `Worked out at the ${rate.low}% a year you typed in.`;
  const range = rate.low === rate.high ? `${rate.low}%` : `${rate.low}% to ${rate.high}%`;
  return `The last ${rate.charges} interest charges come to ${range} a year, so that is what these use. The rate on your statement is better if you have it.`;
}

/** The cards worth a line on the home page: only a clear answer, never a maybe. */
export const costlyCards = (cards) => (cards ?? []).filter((card) => card.verdict === "PERSISTENT");
