import { renderToStaticMarkup } from "react-dom/server";
import { MemoryRouter } from "react-router-dom";
import { describe, expect, it } from "vitest";
import { costlyCards, duration, finding, howLong, howMuch, keepingItTheSame, planRows, rateSentence } from "./cardCostView";
import { CardCostReport } from "./components/CardCost";
import CardCostNotice from "./components/CardCostNotice";
import { answer } from "./demo/server";

const demoCard = (name) => answer({ url: "/cards/cost" }).data.find((card) => card.name === name);
const plan = (low, high) => ({ low: { months: low, interest: 1 }, high: { months: high, interest: 2 } });

describe("the wording", () => {
  it("says a length of time the way a person would", () => {
    expect([1, 11, 12, 13, 25, 36].map(duration))
      .toEqual(["1 month", "11 months", "1 year", "1 year 1 month", "2 years 1 month", "3 years"]);
    expect(duration(0)).toBe("0 months");
  });

  it("gives a range as a range, and doesn't hide a plan that never ends", () => {
    expect(howLong(plan(24, 24))).toBe("2 years");
    expect(howLong(plan(24, 25))).toBe("2 years to 2 years 1 month");
    expect(howLong(plan(24, null))).toBe("At least 2 years, or never");
    expect(howLong(plan(null, null))).toBe("Never");
    const cost = (low, high) => howMuch({ low: { interest: low }, high: { interest: high } });
    expect(cost(1527.81, 1531.77)).toBe("£1,528 to £1,532");
    expect(cost(1000.1, 1000.4)).toBe("£1,000");
    expect(cost(900, null)).toBe("At least £900");
  });

  it("only names persistent debt when the answer is yes", () => {
    const card = { ...demoCard("Harbour Card"), credits: 400 };
    expect(finding(card).meaning).toContain("calls this persistent debt");
    for (const verdict of ["NOT_PERSISTENT", "SMALL_BALANCE", "CANNOT_TELL", "TOO_SOON", "NO_COST"]) {
      const said = finding({ ...card, verdict });
      expect(said.meaning).not.toContain("calls this persistent debt");
      expect(said.tone).not.toBe("costly");
    }
    expect(finding({ ...card, verdict: "CANNOT_TELL" }).meaning).toContain("£400.00");
    expect(finding({ ...card, verdict: "CANNOT_TELL", lowestBalance: null }).meaning).toContain("hasn't given a balance");
  });

  it("says none of it came off the debt when the cost was more than the payments", () => {
    expect(finding({ ...demoCard("Harbour Card"), paid: 500, offTheDebt: -380 }).split).toContain("None of it came off the debt");
  });
});

describe("the demo's old card", () => {
  const card = demoCard("Harbour Card");

  it("is one whose payments mostly go on interest, and its figures add up", () => {
    expect(card.verdict).toBe("PERSISTENT");
    expect(card.interest + card.fees + card.offTheDebt).toBeCloseTo(card.paid, 2);
    expect(card.months.reduce((sum, month) => sum + month.paid, 0)).toBeCloseTo(card.paid, 2);
    expect(costlyCards(answer({ url: "/cards/cost" }).data).map((one) => one.name)).toEqual(["Harbour Card"]);
  });

  it("is cleared years sooner by not letting the payment shrink", () => {
    expect(keepingItTheSame(card)).toMatch(/gone about \d+ years sooner/);
    expect(planRows(card)[0].name).toBe("Only ever the minimum");
  });

  it("uses what was typed in from a statement", () => {
    const { data } = answer({ url: `/cards/${card.accountId}/cost`, params: { rate: 24.9, payment: 120 } });
    expect(data.rate).toMatchObject({ low: 24.9, high: 24.9, yours: true });
    expect(data.plans.at(-1)).toMatchObject({ kind: "YOURS", payment: 120 });
    expect(rateSentence(data)).toContain("24.9% a year you typed in");
    expect(answer({ url: "/cards/1/cost" }).status).toBe(404); // a current account
  });
});

describe("the panel", () => {
  const draw = (card, props) => renderToStaticMarkup(<CardCostReport card={card} onAsk={() => {}} {...props} />);

  it("shows the finding, the plans, the advice and what it can't see", () => {
    const html = draw(demoCard("Harbour Card"));
    for (const text of ["going on interest", "If you stopped spending on it", "StepChange", "What this can&#x27;t see"]) {
      expect(html).toContain(text);
    }
  });

  it("asks for the rate instead of showing plans when it couldn't work one out", () => {
    const html = draw({ ...demoCard("Harbour Card"), rate: null, plans: [] });
    expect(html).toContain("Add the rate from your statement");
    expect(html).not.toContain("If you stopped spending on it");
  });

  it("stays short for a card that costs nothing", () => {
    const html = draw(demoCard("Rewards Credit Card"));
    expect(html).toContain("No interest or fees in the last 18 months");
    expect(html).not.toContain("StepChange");
    expect(html).not.toContain("<form");
  });

  it("puts one line on the home page, and none when no card needs it", () => {
    const notice = (cards) => renderToStaticMarkup(<MemoryRouter><CardCostNotice cards={cards} /></MemoryRouter>);
    expect(notice([demoCard("Harbour Card")])).toContain('href="/accounts/4"');
    expect(notice([demoCard("Rewards Credit Card")])).toBe("");
    expect(notice(undefined)).toBe("");
  });
});
