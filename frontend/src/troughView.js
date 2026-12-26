// The decisions the gap-before-payday panel makes, kept out of the component so they can be
// tested. The rest of the panel is presentation, and this repo tests pure modules.

/**
 * How loudly to say it.
 *
 * A one-in-twenty chance is not worth alarming somebody over; a one-in-five is. The certain case
 * is its own thing: there is no chance involved, the bills simply do or do not fit.
 */
export function tone({ certain, chanceUnder }) {
  if (certain) return chanceUnder > 0 ? "bad" : "fine";
  if (chanceUnder >= 20) return "bad";
  if (chanceUnder >= 5) return "watch";
  return "fine";
}

/**
 * Splits the moves into the ones worth doing and the ones that explain the trouble.
 *
 * A bill nobody will move is still worth showing when moving it would have helped, because it says
 * where the problem actually comes from. It is never offered as advice: a landlord will not move a
 * date to suit a cash-flow chart, and suggesting it would waste an afternoon.
 */
export function groupMoves(moves = []) {
  return {
    suggested: moves.filter((move) => move.suggested),
    fixed: moves.filter((move) => !move.movable && move.helps > 0),
  };
}

/** The sentence about bills that cannot be moved, which reads differently for one and for several. */
export function fixedSentence(fixed) {
  if (fixed.length === 0) return null;
  const names = fixed.map((move) => move.name).join(", ");
  const one = fixed.length === 1;
  return `${names} ${one ? "is" : "are"} what the trouble is really built on, but ${one ? "it is not the sort of bill" : "they are not the sort of bills"} anybody will move for you. ${one ? "It is" : "They are"} listed so you can see where it comes from.`;
}
