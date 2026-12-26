// The decisions the "Did the money stop?" panel makes, kept out of the component so they can be
// tested. This repo tests pure modules; the rest of the panel is presentation.

/** What each verdict is called on screen, and how loudly. */
export const VERDICT = {
  AFTER_CANCELLING: { label: "After you cancelled", tone: "wrong" },
  WORTH_ASKING: { label: "Worth asking about", tone: "asking" },
  FINAL_AS_AGREED: { label: "The final one you were told about", tone: "fine" },
  FOR_TIME_YOU_USED: { label: "For time you used", tone: "fine" },
};

/**
 * How a verdict should read, including one this build has never heard of.
 *
 * A verdict the backend adds later must not vanish from the screen or come out shouting. It shows
 * its own name quietly: a reader can see something happened and the reasoning line underneath still
 * explains it, which is better than either hiding the charge or calling it wrong.
 */
export function look(verdict) {
  return VERDICT[verdict] ?? { label: verdict, tone: "fine" };
}

/** Whether a cancellation has anything the user needs to act on. */
export function needsAttention(one) {
  return one.wrongCount > 0 || one.arguableCount > 0;
}

/**
 * How the billing cycle reads in a sentence.
 *
 * Shown on every card, because it is the thing the verdicts turn on and the thing the user told
 * us. If it is wrong, every verdict below it is wrong, and they should be able to see that at a
 * glance rather than wonder why a charge they owe is being called theft.
 */
export function billingReads(billsInAdvance) {
  return `billed for the month ${billsInAdvance ? "ahead" : "just gone"}`;
}
