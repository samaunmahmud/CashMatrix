/**
 * How a bank consent is described on screen.
 *
 * Kept apart from the component so the wording and the thresholds can be tested directly:
 * getting "runs out tomorrow" wrong is the difference between a user keeping their bank
 * connected and silently losing it.
 */

export const EVENT_WORDS = {
  GRANTED: "You connected this bank and agreed to it being read",
  RECONFIRMED: "You confirmed you still wanted to share it",
  EXPIRED: "Permission ran out, so CashMatrix stopped reading it",
  WITHDRAWN: "You disconnected it, and its data was deleted",
};

export function formatConsentDate(iso) {
  return iso ? new Date(iso).toLocaleDateString("en-GB", { day: "numeric", month: "short", year: "numeric" }) : "";
}

/** The words on the pill. They carry the meaning, so colour never has to. */
export function statusLabel(consent) {
  if (consent.status === "WITHDRAWN") return "Disconnected";
  if (consent.status === "EXPIRED") return "Needs your permission again";
  if (consent.expiringSoon) {
    return consent.daysLeft <= 1 ? "Runs out tomorrow" : `Runs out in ${consent.daysLeft} days`;
  }
  return `Shared until ${formatConsentDate(consent.expiresAt)}`;
}

export function statusTone(consent) {
  if (consent.status === "WITHDRAWN") return "consent-pill-off";
  if (consent.status === "EXPIRED") return "consent-pill-stopped";
  return consent.expiringSoon ? "consent-pill-warn" : "consent-pill-ok";
}

/** The label on the reconfirm button: a lapsed connection is restarted, not continued. */
export function confirmButtonLabel(consent) {
  return consent.status === "EXPIRED" ? "Start sharing again" : "Yes, keep sharing";
}

/** Plain English for the history line. Unknown types fall back to the raw name, never blank. */
export function eventWords(type) {
  return EVENT_WORDS[type] ?? type;
}
