import { describe, expect, it } from "vitest";
import { billingReads, look, needsAttention } from "./cancelledView";

describe("how a verdict reads", () => {
  it.each([
    ["AFTER_CANCELLING", "After you cancelled", "wrong"],
    ["WORTH_ASKING", "Worth asking about", "asking"],
    ["FINAL_AS_AGREED", "The final one you were told about", "fine"],
    ["FOR_TIME_YOU_USED", "For time you used", "fine"],
  ])("%s", (verdict, label, tone) => {
    expect(look(verdict)).toEqual({ label, tone });
  });

  it("shows a verdict this build has never heard of rather than hiding or shouting", () => {
    // A verdict the backend adds later must not vanish from the screen or come out looking like an
    // accusation. The reasoning line underneath still explains it.
    expect(look("SOMETHING_NEW")).toEqual({ label: "SOMETHING_NEW", tone: "fine" });
  });
});

describe("whether a cancellation needs attention", () => {
  it("does when anything is wrong or worth asking about", () => {
    expect(needsAttention({ wrongCount: 1, arguableCount: 0 })).toBe(true);
    expect(needsAttention({ wrongCount: 0, arguableCount: 1 })).toBe(true);
  });

  it("does not when every charge is owed", () => {
    expect(needsAttention({ wrongCount: 0, arguableCount: 0 })).toBe(false);
  });
});

describe("how the billing cycle reads", () => {
  it("says which end of the period a charge pays for", () => {
    // It is on every card because it is what every verdict below it turns on, and because if it is
    // wrong the user should see that at a glance rather than wonder why a charge they owe is being
    // called theft.
    expect(billingReads(true)).toBe("billed for the month ahead");
    expect(billingReads(false)).toBe("billed for the month just gone");
  });
});
