import { describe, expect, it } from "vitest";
import { categoryOf, knownCategories, readableCategory } from "./categories";

describe("the category shown for a transaction", () => {
  it("prefers what the user filed it under", () => {
    expect(categoryOf({ userCategory: "Treats", plaidCategory: "FOOD_AND_DRINK_FAST_FOOD" })).toBe("Treats");
  });

  it("says so when there is nothing to go on", () => {
    expect(categoryOf({})).toBe("Uncategorised");
    expect(categoryOf({ plaidCategory: "" })).toBe("Uncategorised");
  });

  it("leaves a category that is already words alone", () => {
    expect(readableCategory("Eating out")).toBe("Eating out");
    expect(readableCategory("Bills")).toBe("Bills");
  });

  it("turns a bank's code into something readable", () => {
    expect(readableCategory("LOAN_PAYMENTS_CREDIT_CARD_PAYMENT")).toBe("Credit card payment");
    expect(readableCategory("TRANSFER_OUT_SAVINGS")).toBe("Moved to savings");
    expect(readableCategory("FOOD_AND_DRINK_GROCERIES")).toBe("Food and drink groceries");
  });

  it("counts a code and its readable form as one category", () => {
    expect(knownCategories([
      { plaidCategory: "TRANSFER_OUT_SAVINGS" },
      { plaidCategory: "TRANSFER_OUT_SAVINGS" },
      { plaidCategory: "Bills" },
    ])).toEqual(["Moved to savings", "Bills"]);
  });
});
