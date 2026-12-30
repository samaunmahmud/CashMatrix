import { describe, expect, it } from "vitest";
import examples from "../../docs/app-scam/worked-examples.json";
import {
  assess,
  bankHolidays,
  candidates,
  claimDeadline,
  easterSunday,
  isBusinessDay,
  plusBusinessDays,
  plusMonths,
  reviewReason,
} from "./scamClaim";
import { toISO } from "./dates";

// docs/app-scam/worked-examples.json is produced by tools/app_scam_reference.py, which
// works the same answers out independently. The Java is held to the same file, so if both
// agree with it they agree with each other.

describe("against the independent reference", () => {
  it.each(examples.cases.map((c) => [c.name, c]))("%s", (_name, example) => {
    const answer = assess({
      paymentDates: example.paymentDates,
      amount: example.amount,
      rail: example.rail,
      claimant: example.claimant,
      nature: example.nature,
      destination: example.destination,
      vulnerable: example.vulnerable,
      sendingFirmCovered: example.sendingFirmCovered,
      claimedOn: example.claimedOn,
    });

    expect(answer.covered).toBe(example.expected.covered);
    expect(answer.blockers.map((b) => b.code)).toEqual(example.expected.blockers);
    expect(answer.lastPayment).toBe(example.expected.lastPayment);
    expect(answer.claimDeadline).toBe(example.expected.claimDeadline);
    expect(answer.daysLeftToClaim).toBe(example.expected.daysLeftToClaim);
    expect(answer.inTime).toBe(example.expected.inTime);
    expect(answer.maximumPayout).toBe(example.expected.maximumPayout);
    expect(answer.amountAboveCap).toBe(example.expected.amountAboveCap);
    expect(answer.excessThatMayApply).toBe(example.expected.excessThatMayApply);
    expect(answer.reimburseBy).toBe(example.expected.reimburseBy);
    expect(answer.outcomeBy).toBe(example.expected.outcomeBy);
  });

  it("derives the same bank holidays", () => {
    for (const [year, dates] of Object.entries(examples.bankHolidays)) {
      expect(bankHolidays(Number(year))).toEqual(dates);
    }
  });

  it("every blocker carries a reason and a source", () => {
    for (const example of examples.cases) {
      const answer = assess({ ...example, claimedOn: example.claimedOn });
      for (const blocker of answer.blockers) {
        expect(blocker.reason, blocker.code).toBeTruthy();
        expect(blocker.source, blocker.code).toBeTruthy();
      }
    }
  });
});

describe("dates", () => {
  it("finds Easter Sunday", () => {
    // Checked against python-dateutil's easter() for every year from 1900 to 2200.
    expect(toISO(easterSunday(2026))).toBe("2026-04-05");
    expect(toISO(easterSunday(2027))).toBe("2027-03-28");
  });

  it("never leaves a holiday at the weekend", () => {
    for (let year = 2024; year <= 2035; year += 1) {
      for (const iso of bankHolidays(year)) {
        const day = new Date(`${iso}T00:00:00`).getDay();
        expect([0, 6], `${iso} should not be at the weekend`).not.toContain(day);
      }
    }
  });

  it("knows a bank holiday is not a working day", () => {
    expect(isBusinessDay("2026-12-25")).toBe(false);
    expect(isBusinessDay("2026-12-23")).toBe(true);
    expect(isBusinessDay("2026-12-26")).toBe(false); // a Saturday
  });

  it("steps over the Christmas shutdown", () => {
    expect(plusBusinessDays("2026-12-23", 5)).toBe("2027-01-04");
  });

  it("treats no working days as the day itself", () => {
    expect(plusBusinessDays("2026-05-02", 0)).toBe("2026-05-02");
  });

  it("refuses to count backwards", () => {
    expect(() => plusBusinessDays("2026-05-02", -1)).toThrow(RangeError);
  });

  it("clamps the day of the month rather than spilling into the next", () => {
    expect(plusMonths("2026-01-31", 13)).toBe("2027-02-28");
    expect(plusMonths("2027-01-31", 13)).toBe("2028-02-29");
    expect(claimDeadline("2026-09-01")).toBe("2027-10-01");
  });
});

describe("what gets picked out for review", () => {
  it("spots a bank's own transfer wording", () => {
    expect(reviewReason({ name: "FASTER PAYMENT TO R OKONKWO" })).toContain("transfer");
    expect(reviewReason({ name: "Transfer to savings" })).toContain("transfer");
  });

  it("spots a name that reads like a person", () => {
    expect(reviewReason({ name: "J PATEL" })).toContain("person");
    expect(reviewReason({ name: "MR A SMITH" })).toContain("person");
  });

  it("leaves ordinary shops alone", () => {
    expect(reviewReason({ name: "Tesco Express" })).toBeNull();
    expect(reviewReason({ name: "NETFLIX.COM" })).toBeNull();
    expect(reviewReason({ name: "Octopus Energy", plaidCategory: "Bills" })).toBeNull();
  });

  it("follows the category when the bank files it as a transfer", () => {
    expect(reviewReason({ name: "Wise", plaidCategory: "Transfer" })).toContain("transfers");
  });

  it("lists only money going out, settled, and still in time, soonest deadline first", () => {
    const today = "2026-09-20";
    const list = candidates(
      [
        { id: 1, name: "J PATEL", amount: 60, transactionDate: "2026-09-01" },
        { id: 2, name: "FASTER PAYMENT TO R OKONKWO", amount: 475, transactionDate: "2025-10-01" },
        { id: 3, name: "Salary", amount: -2650, transactionDate: "2026-09-01" },
        { id: 4, name: "TRANSFER TO J DOE", amount: 20, transactionDate: "2026-09-19", pending: true },
        { id: 5, name: "TRANSFER TO J DOE", amount: 20, transactionDate: "2024-10-06" },
        { id: 6, name: "Tesco Express", amount: 14, transactionDate: "2026-09-02" },
      ],
      today,
    );

    expect(list.map((c) => c.transactionId)).toEqual([2, 1]);
    expect(list[0].claimDeadline).toBe("2026-11-01");
    expect(list[0].daysLeftToClaim).toBe(42);
    expect(list[1].daysLeftToClaim).toBeGreaterThan(list[0].daysLeftToClaim);
  });

  it("drops anything whose deadline has already gone", () => {
    expect(candidates([{ id: 1, name: "J PATEL", amount: 60, transactionDate: "2025-01-01" }], "2026-09-20"))
      .toEqual([]);
  });
});
