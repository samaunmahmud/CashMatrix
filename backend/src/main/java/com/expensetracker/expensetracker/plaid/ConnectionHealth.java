package com.expensetracker.expensetracker.plaid;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Whether a bank connection is still telling the truth.
 *
 * <p>An aggregated account is a copy of someone else's data, and copies go stale. Credentials
 * change, consent expires, a bank changes its login — and the connection stops delivering while
 * the app carries on showing the last numbers it had as though they were today's. That is the
 * actual harm: not the outage, but a screen that still looks right. It is also the most common
 * reason people give up on a budgeting app: asked to reconnect, most do not, and the ones who are
 * never asked simply watch the figures quietly go wrong.
 *
 * <p>Under open banking this is not an edge case. Consent is granted for a fixed term and then
 * lapses by design, so every working connection in the app is on its way to this state.
 *
 * <p>Two things follow, and they are the whole design.
 *
 * <p><b>Ask before it breaks, not after.</b> The provider warns seven days before consent lapses.
 * A user asked to re-approve a connection that still works is doing a small chore; a user asked to
 * fix one that already broke is being told the app failed them. So a warning state exists that is
 * not an error.
 *
 * <p><b>A broken connection does not break the app.</b> Everything already imported stays, and
 * every figure drawn from it keeps working — it is simply labelled with how old it is. Hiding the
 * numbers would punish the user for the bank's behaviour; showing them undated would be the lie.
 *
 * <p>Pure: no Spring, no network, no clock of its own, so every transition can be checked.
 */
public final class ConnectionHealth {

    /** How long before consent lapses that the provider warns, and the app starts asking. */
    public static final int WARN_DAYS_BEFORE_EXPIRY = 7;

    /**
     * After this long without a successful sync, a working connection is treated as stale anyway.
     *
     * <p>Not every failure announces itself. A connection can sit in a state nobody reported while
     * delivering nothing, so silence past a few days is itself a signal — the figures are old
     * whether or not anything said so.
     */
    public static final int STALE_AFTER_HOURS = 36;

    private ConnectionHealth() {
    }

    /** What the app believes about one bank connection. */
    public enum State {
        /** Delivering, and recently. */
        HEALTHY,
        /** Still delivering, but nothing has arrived for a while. The figures may be behind. */
        STALE,
        /** Working, and about to stop: consent lapses within the warning window. */
        EXPIRING,
        /** Not delivering. The user has to sign in again before anything new arrives. */
        BROKEN,
        /** The user, or the bank, ended it. Nothing more will arrive and nothing will fix it. */
        ENDED
    }

    /** What, if anything, the user has to do. */
    public enum Action {
        NOTHING,
        /** Sign in again through the provider's update flow, which keeps the same connection. */
        RECONNECT,
        /** The connection is gone for good; a new one has to be made from scratch. */
        CONNECT_AGAIN
    }

    /**
     * Everything the app knows about one connection, as stored.
     *
     * @param errorCode        the provider's last error code, or null if there is none
     * @param consentExpiresAt when the bank's permission lapses, if the bank said
     * @param lastSyncedAt     the last time data actually arrived, or null if it never has
     * @param endedAt          when the connection was ended for good, or null
     */
    public record Connection(String errorCode, Instant consentExpiresAt, Instant lastSyncedAt, Instant endedAt) {
    }

    /**
     * What the app shows and does about it.
     *
     * @param state      where the connection stands
     * @param action     what the user has to do, if anything
     * @param staleHours how old the newest data is, or null when nothing has ever arrived
     * @param urgent     worth interrupting the user for, rather than a line on a settings page
     * @param title      a few words for a banner
     * @param detail     the same thing said properly, including what happens if they ignore it
     */
    public record Verdict(State state, Action action, Long staleHours, boolean urgent,
                          String title, String detail) {

        /** True when figures drawn from this connection need a date attached to be honest. */
        public boolean figuresAreDated() {
            return state != State.HEALTHY;
        }
    }

    /** True when the bank's permission has already run out. */
    private static boolean lapsed(Connection connection, Instant now) {
        return connection.consentExpiresAt() != null && !connection.consentExpiresAt().isAfter(now);
    }

    /** Reads a connection as it stands at {@code now}. */
    public static Verdict read(Connection connection, String bankName, Instant now) {
        String bank = bankName == null || bankName.isBlank() ? "Your bank" : bankName;
        Long staleHours = connection.lastSyncedAt() == null ? null
                : Math.max(0, ChronoUnit.HOURS.between(connection.lastSyncedAt(), now));

        if (connection.endedAt() != null) {
            return new Verdict(State.ENDED, Action.CONNECT_AGAIN, staleHours, false,
                    bank + " is disconnected",
                    "This connection has ended, so nothing new will arrive from " + bank + ". What was already"
                            + " imported stays. To start it again you will need to connect the bank afresh.");
        }

        PlaidError.Kind kind = PlaidError.classify(connection.errorCode());
        if (kind == PlaidError.Kind.NEEDS_REAUTH) {
            return new Verdict(State.BROKEN, Action.RECONNECT, staleHours, true,
                    bank + " needs you to sign in again",
                    "Your bank has stopped letting us refresh this account" + because(connection.errorCode())
                            + ". Nothing has been lost, and everything already here still works — but"
                            + lastSeen(staleHours) + " and no new transactions will arrive until you sign in"
                            + " again. It takes about a minute.");
        }
        if (kind == PlaidError.Kind.ENDED) {
            // "We cannot use this bank" and "you took access away" are different sentences, and
            // telling someone their access was withdrawn when it never worked is just wrong.
            String why = PlaidError.unsupported(connection.errorCode())
                    ? "We cannot read accounts from " + bank + " — it either has no account of a kind this"
                    + " supports, or it does not offer the access this needs. Nothing you did caused it."
                    : "Access to " + bank + " has been withdrawn, so nothing new will arrive. What was"
                    + " already imported stays.";
            return new Verdict(State.ENDED, Action.CONNECT_AGAIN, staleHours, true,
                    PlaidError.unsupported(connection.errorCode())
                            ? bank + " cannot be connected" : bank + " is disconnected",
                    why + " To try again you will need to connect the bank afresh.");
        }

        // A warning is not a failure. The connection still works, and asking now is the one chance
        // to renew it without a gap — so this is checked before anything that reads as broken.
        if (kind == PlaidError.Kind.EXPIRING_SOON && !lapsed(connection, now)) {
            long daysLeft = connection.consentExpiresAt() == null ? WARN_DAYS_BEFORE_EXPIRY
                    : Math.max(0, ChronoUnit.DAYS.between(now, connection.consentExpiresAt()));
            return new Verdict(State.EXPIRING, Action.RECONNECT, staleHours, false,
                    bank + " needs renewing " + when(daysLeft),
                    bank + " has warned that the permission you gave it is about to run out"
                            + (connection.consentExpiresAt() == null ? "" : ", " + when(daysLeft))
                            + ". It is still working now, and renewing it takes about a minute. Doing it"
                            + " before it lapses saves the gap in your transactions that otherwise follows.");
        }

        if (connection.consentExpiresAt() != null) {
            long daysLeft = ChronoUnit.DAYS.between(now, connection.consentExpiresAt());
            if (daysLeft < 0) {
                return new Verdict(State.BROKEN, Action.RECONNECT, staleHours, true,
                        bank + " needs you to sign in again",
                        "The permission you gave " + bank + " has run out, which open banking makes happen on"
                                + " a timer rather than because anything went wrong. Signing in again renews"
                                + " it and nothing is lost.");
            }
            if (daysLeft <= WARN_DAYS_BEFORE_EXPIRY) {
                return new Verdict(State.EXPIRING, Action.RECONNECT, staleHours, false,
                        bank + " needs renewing " + when(daysLeft),
                        "Open banking permission runs out after a set time, and yours for " + bank + " ends "
                                + when(daysLeft) + ". It is still working now. Renewing it takes about a"
                                + " minute, and doing it before it lapses saves the gap in your transactions"
                                + " that otherwise follows.");
            }
        }

        if (staleHours == null) {
            return new Verdict(State.STALE, Action.NOTHING, null, false,
                    "Waiting for " + bank,
                    "This connection is set up but nothing has arrived from " + bank + " yet. First imports"
                            + " can take a few minutes.");
        }
        if (staleHours >= STALE_AFTER_HOURS) {
            return new Verdict(State.STALE, Action.NOTHING, staleHours, false,
                    "Nothing new from " + bank + " " + forHowLong(staleHours),
                    "The connection has not reported a problem, but nothing has arrived from " + bank
                            + " " + forHowLong(staleHours) + ". Banks go quiet for a day or two more often than"
                            + " anyone admits. The figures here are right as of " + agoWords(staleHours)
                            + "; if it stays quiet, signing in again usually wakes it up.");
        }
        return new Verdict(State.HEALTHY, Action.NOTHING, staleHours, false,
                bank + " is up to date", "Last checked " + agoWords(staleHours) + ".");
    }

    private static String because(String errorCode) {
        if (errorCode == null) {
            return "";
        }
        return switch (errorCode) {
            case "ITEM_LOGIN_REQUIRED" -> " — usually a changed password, a new security check, or consent"
                    + " that has run out";
            case "PENDING_EXPIRATION", "PENDING_DISCONNECT" -> " — the permission you gave it has run out";
            case "ITEM_LOCKED" -> " — the bank has locked the account after too many sign-in attempts";
            default -> "";
        };
    }

    private static String lastSeen(Long staleHours) {
        return staleHours == null ? " nothing has arrived yet" : " the newest transaction here is from "
                + agoWords(staleHours);
    }

    private static String when(long days) {
        if (days <= 0) {
            return "today";
        }
        return days == 1 ? "tomorrow" : "in " + days + " days";
    }

    private static String forHowLong(long hours) {
        return hours < 48 ? "for " + hours + " hours" : "for " + hours / 24 + " days";
    }

    private static String agoWords(long hours) {
        if (hours < 1) {
            return "just now";
        }
        if (hours < 48) {
            return hours + (hours == 1 ? " hour ago" : " hours ago");
        }
        long days = hours / 24;
        return days + " days ago";
    }

    /** How a figure drawn from this connection should be labelled, or null when it needs no label. */
    public static String dateStamp(Verdict verdict) {
        if (!verdict.figuresAreDated() || verdict.staleHours() == null) {
            return null;
        }
        return "as of " + agoWords(verdict.staleHours());
    }

    /** A rough guide to how long a reconnection takes, for the prompt. */
    public static Duration typicalReconnect() {
        return Duration.ofMinutes(1);
    }
}
