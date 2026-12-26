import { describe, expect, it } from "vitest";
import { fixedSentence, groupMoves, tone } from "./troughView";

const move = (overrides = {}) => ({ name: "Mobile", amount: 28, helps: 5, movable: true, suggested: true, ...overrides });

describe("how loudly to say it", () => {
  it("does not alarm somebody over a one-in-twenty chance", () => {
    expect(tone({ certain: false, chanceUnder: 0 })).toBe("fine");
    expect(tone({ certain: false, chanceUnder: 4.9 })).toBe("fine");
  });

  it("speaks up at one in twenty and warns at one in five", () => {
    expect(tone({ certain: false, chanceUnder: 5 })).toBe("watch");
    expect(tone({ certain: false, chanceUnder: 19.9 })).toBe("watch");
    expect(tone({ certain: false, chanceUnder: 20 })).toBe("bad");
  });

  it("treats the certain case as its own thing, because no chance is involved", () => {
    expect(tone({ certain: true, chanceUnder: 100 })).toBe("bad");
    expect(tone({ certain: true, chanceUnder: 0 })).toBe("fine");
  });
});

describe("splitting the moves", () => {
  it("offers only what is worth doing", () => {
    const { suggested } = groupMoves([move(), move({ name: "Streaming", suggested: false })]);

    expect(suggested.map((m) => m.name)).toEqual(["Mobile"]);
  });

  it("still shows a bill nobody will move when moving it would have helped", () => {
    // It says where the problem actually comes from, which is worth knowing even though it is
    // never offered as advice.
    const { suggested, fixed } = groupMoves([
      move({ name: "Rent", movable: false, suggested: false, helps: 9 }),
      move(),
    ]);

    expect(fixed.map((m) => m.name)).toEqual(["Rent"]);
    expect(suggested.map((m) => m.name)).toEqual(["Mobile"]);
  });

  it("leaves out a bill nobody will move that would not have helped either", () => {
    const { fixed } = groupMoves([move({ name: "Rent", movable: false, suggested: false, helps: 0 })]);

    expect(fixed).toEqual([]);
  });

  it("copes with no moves at all", () => {
    expect(groupMoves()).toEqual({ suggested: [], fixed: [] });
  });
});

describe("the sentence about bills that cannot be moved", () => {
  it("says nothing when there are none", () => {
    expect(fixedSentence([])).toBeNull();
  });

  it("reads correctly for one", () => {
    expect(fixedSentence([move({ name: "Rent" })]))
      .toBe("Rent is what the trouble is really built on, but it is not the sort of bill anybody will move for you. It is listed so you can see where it comes from.");
  });

  it("reads correctly for several", () => {
    expect(fixedSentence([move({ name: "Rent" }), move({ name: "Council tax" })]))
      .toBe("Rent, Council tax are what the trouble is really built on, but they are not the sort of bills anybody will move for you. They are listed so you can see where it comes from.");
  });
});
