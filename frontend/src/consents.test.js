import { describe, expect, it } from "vitest";
import { confirmButtonLabel, eventWords, formatConsentDate, statusLabel, statusTone } from "./consents";

const active = (over) => ({
  status: "ACTIVE",
  daysLeft: 62,
  expiringSoon: false,
  expiresAt: "2026-12-01T09:00:00Z",
  ...over,
});

describe("what the pill says about a bank's permission", () => {
  it("shows the date it runs out while there is plenty of time", () => {
    expect(statusLabel(active())).toBe("Shared until 1 Dec 2026");
    expect(statusTone(active())).toBe("consent-pill-ok");
  });

  it("counts down once it is close", () => {
    expect(statusLabel(active({ daysLeft: 14, expiringSoon: true }))).toBe("Runs out in 14 days");
    expect(statusTone(active({ daysLeft: 14, expiringSoon: true }))).toBe("consent-pill-warn");
  });

  it("says tomorrow rather than 'in 1 days'", () => {
    expect(statusLabel(active({ daysLeft: 1, expiringSoon: true }))).toBe("Runs out tomorrow");
  });

  it("treats the last few hours as tomorrow too, never as '0 days'", () => {
    expect(statusLabel(active({ daysLeft: 0, expiringSoon: true }))).toBe("Runs out tomorrow");
  });

  it("says plainly when it has lapsed, and offers to start again", () => {
    const expired = active({ status: "EXPIRED", daysLeft: 0, expiringSoon: true });
    expect(statusLabel(expired)).toBe("Needs your permission again");
    expect(statusTone(expired)).toBe("consent-pill-stopped");
    expect(confirmButtonLabel(expired)).toBe("Start sharing again");
  });

  it("says when the user disconnected it", () => {
    const gone = active({ status: "WITHDRAWN" });
    expect(statusLabel(gone)).toBe("Disconnected");
    expect(statusTone(gone)).toBe("consent-pill-off");
  });

  it("offers to keep sharing while it is still live", () => {
    expect(confirmButtonLabel(active())).toBe("Yes, keep sharing");
  });
});

describe("the history in plain English", () => {
  it("explains each thing that happened", () => {
    expect(eventWords("GRANTED")).toContain("agreed to it being read");
    expect(eventWords("RECONFIRMED")).toContain("still wanted to share");
    expect(eventWords("EXPIRED")).toContain("stopped reading");
    expect(eventWords("WITHDRAWN")).toContain("deleted");
  });

  it("never shows a blank line for a type it does not know", () => {
    expect(eventWords("SOMETHING_NEW")).toBe("SOMETHING_NEW");
  });
});

describe("dates", () => {
  it("writes them the way a UK reader expects", () => {
    expect(formatConsentDate("2026-03-09T00:00:00Z")).toBe("9 Mar 2026");
  });

  it("shows nothing rather than 'Invalid Date' when there is no date", () => {
    expect(formatConsentDate(null)).toBe("");
    expect(formatConsentDate(undefined)).toBe("");
  });
});
