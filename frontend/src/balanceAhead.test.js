import { describe, expect, it } from "vitest";
import { chartPoints, daysBetween, stepPath } from "./balanceAhead";

const day = (date, balance) => ({ date, balance, change: [] });

describe("balance forecast chart", () => {
  it("counts days across a clock change", () => {
    expect(daysBetween("2026-10-24", "2026-10-26")).toBe(2);
  });

  it("puts the highest balance at the top and zero at the bottom", () => {
    const { points, zero } = chartPoints([day("2026-09-20", 100), day("2026-09-21", 50), day("2026-09-22", 200)]);
    expect(points.map((p) => [p.x, p.y])).toEqual([[0, 50], [50, 75], [100, 0]]);
    expect(zero).toBe(100);
  });

  it("keeps the zero line in view when the balance goes below it", () => {
    const { points, zero } = chartPoints([day("2026-09-20", 100), day("2026-09-21", -100)]);
    expect(zero).toBe(50);
    expect(points[1].y).toBe(100);
  });

  it("steps from day to day", () => {
    const { points } = chartPoints([day("2026-09-20", 100), day("2026-09-21", 0)]);
    expect(stepPath(points)).toBe("M0,0H100V100");
  });
});
