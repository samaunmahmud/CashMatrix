package com.expensetracker.expensetracker.service.cancelled;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Whether the money actually stopped after a subscription was cancelled.
 *
 * <p>CashMatrix already finds recurring charges and says when a subscription can still be
 * cancelled. What it has never done is the part afterwards, which is where people lose money:
 * cancelling and being charged anyway, and having nothing to show for the conversation.
 *
 * <p>The bank feed is the one thing that settles it. Nobody has to be believed about what
 * happened — the charges either arrived or they did not.
 *
 * <p><b>The distinction the whole thing rests on.</b> A charge after a cancellation date is
 * <em>not</em> automatically wrong, and a tool that treats it as wrong is worse than no tool.
 * Sending somebody into a complaint about a charge they genuinely owe gets them dismissed, and
 * teaches them to ignore the next flag, which may be the real one.
 *
 * <p>What decides it is which period the charge pays for, and that turns on something no amount of
 * looking at the amounts will reveal: whether the subscription bills <em>in advance</em> or
 * <em>in arrears</em>. Streaming and software take the month up front, so a charge after a
 * cancellation buys time nobody is going to use. A gym, a utility or anything metered bills for the
 * month just gone, so a charge after a cancellation may be for time that was genuinely used and is
 * genuinely owed. The same charge on the same day is wrong in one case and correct in the other.
 *
 * <p>So it is asked for rather than guessed at. Guessing it would make the tool confidently wrong
 * half the time, in the direction of accusing people of things.
 *
 * <p>Charges come back in four groups: the ones that are fine, the one that was agreed, the ones
 * genuinely worth asking about, and the ones that are not fine. The third group is the point — a
 * renewal that landed the day after a cancellation went in is not something this class decides, it
 * is something it puts in front of somebody with the dates attached.
 *
 * <p>Pure: no Spring, no database, no network.
 */
public final class StillCharging {

    private StillCharging() {
    }

    /**
     * How long after a cancellation a charge is still close enough to be arguable rather than
     * plainly wrong. Cancellations take a few days to work through a billing system, and a charge
     * inside that window is a question rather than an accusation.
     */
    public static final int GREY_DAYS = 5;

    /** How far a charge may differ from the usual amount and still count as the same subscription. */
    private static final double SAME_AMOUNT = 0.02;

    public enum Verdict {
        /** Pays for time that was used before cancelling. Correct, and left alone. */
        FOR_TIME_YOU_USED,
        /** The one final charge the cancellation conversation said to expect. */
        FINAL_AS_AGREED,
        /** Close enough to the cancellation, or straddling it, to be a question rather than an accusation. */
        WORTH_ASKING,
        /** Pays only for time after the cancellation. This is the wrong one. */
        AFTER_CANCELLING
    }

    /**
     * What the subscription normally did, so a charge can be judged against it.
     *
     * @param billsInAdvance true when a charge buys the period that follows it, which is what
     *                       streaming and software do; false for anything billed for the period just
     *                       gone, such as a gym or a metered utility. It is asked for rather than
     *                       inferred: nothing in the amounts reveals it, and guessing wrong turns
     *                       correct charges into accusations
     */
    public record Subscription(String name, double usualAmount, int daysBetweenCharges, boolean billsInAdvance) {

        private int cycle() {
            return Math.max(1, daysBetweenCharges);
        }

        /** The first day a charge on this date pays for. */
        public LocalDate coversFrom(LocalDate charged) {
            return billsInAdvance ? charged : charged.minusDays(cycle());
        }

        /** The day after the last one a charge on this date pays for. */
        public LocalDate coversUntil(LocalDate charged) {
            return billsInAdvance ? charged.plusDays(cycle()) : charged;
        }
    }

    /**
     * What the user says happened.
     *
     * @param on            the day they cancelled
     * @param finalExpected a last charge they were told to expect, or null if they were told none
     * @param note          what they were told, kept for the record rather than interpreted
     */
    public record Cancellation(LocalDate on, Double finalExpected, String note) {
    }

    /** One charge off the bank feed. */
    public record Charge(LocalDate on, double amount, String description) {
    }

    /**
     * @param coversFrom  the first day the charge pays for
     * @param coversUntil the day after the last one
     * @param why         the reasoning, in plain words, so somebody can check it rather than trust it
     */
    public record Judged(Charge charge, Verdict verdict, LocalDate coversFrom, LocalDate coversUntil, String why) {

        public boolean wrong() {
            return verdict == Verdict.AFTER_CANCELLING;
        }

        public boolean arguable() {
            return verdict == Verdict.WORTH_ASKING;
        }
    }

    /**
     * @param owed     what the plainly wrong charges come to
     * @param arguable what the arguable ones come to, kept separate because it is a different ask
     */
    public record Report(List<Judged> charges, double owed, double arguable, int wrongCount, int arguableCount,
                         String summary, String limitation) {
    }

    public static final String LIMITATION =
            "This is what the bank feed shows, which settles whether the money moved and not whether it was owed. "
                    + "What a charge pays for depends on whether this subscription bills for the month ahead or the "
                    + "month just gone, and that is taken from what you told us rather than worked out. What is left "
                    + "is a question for the company with the dates attached, not a finding against them: only their "
                    + "records show what your cancellation reached and when.";

    /**
     * Judges every charge that arrived on or after a cancellation.
     *
     * @param after charges from the bank feed; ones before the cancellation, or that do not look
     *              like this subscription, are dropped
     */
    public static Report read(Subscription subscription, Cancellation cancellation, List<Charge> after) {
        List<Judged> judged = new ArrayList<>();
        boolean finalTaken = false;

        for (Charge charge : after.stream()
                .filter(charge -> !charge.on().isBefore(cancellation.on()))
                .filter(charge -> looksLikeIt(charge, subscription))
                .sorted(Comparator.comparing(Charge::on))
                .toList()) {

            LocalDate from = subscription.coversFrom(charge.on());
            LocalDate until = subscription.coversUntil(charge.on());
            long daysAfter = ChronoUnit.DAYS.between(cancellation.on(), charge.on());

            // Billed for the month just gone, and the whole of that month was before the
            // cancellation: this is time that was used, and it is owed.
            if (!until.isAfter(cancellation.on())) {
                judged.add(new Judged(charge, Verdict.FOR_TIME_YOU_USED, from, until,
                        "Pays for " + from + " to " + until + ", which you used before cancelling on "
                                + cancellation.on() + ". This one is owed."));
                continue;
            }

            if (!finalTaken && cancellation.finalExpected() != null
                    && Math.abs(charge.amount() - cancellation.finalExpected()) <= SAME_AMOUNT) {
                finalTaken = true;
                judged.add(new Judged(charge, Verdict.FINAL_AS_AGREED, from, until,
                        "The final charge of " + money(cancellation.finalExpected()) + " you were told to expect."));
                continue;
            }

            // Billed for a period that straddles the cancellation: part of it was used and part was
            // not, so what is owed is a fraction nobody here can settle.
            if (from.isBefore(cancellation.on())) {
                long used = ChronoUnit.DAYS.between(from, cancellation.on());
                long total = Math.max(1, ChronoUnit.DAYS.between(from, until));
                judged.add(new Judged(charge, Verdict.WORTH_ASKING, from, until,
                        "Pays for " + from + " to " + until + ", and you cancelled part way through it: "
                                + used + " of those " + total + " days were used. Whether the rest is refundable "
                                + "depends on their terms."));
                continue;
            }

            if (daysAfter <= GREY_DAYS) {
                judged.add(new Judged(charge, Verdict.WORTH_ASKING, from, until,
                        "Landed " + daysAfter + (daysAfter == 1 ? " day" : " days") + " after you cancelled. "
                                + "A cancellation can take a few days to work through a billing system, so this is "
                                + "worth asking about rather than being plainly wrong."));
                continue;
            }

            judged.add(new Judged(charge, Verdict.AFTER_CANCELLING, from, until,
                    "Pays for " + from + " to " + until + ", which starts " + daysAfter
                            + " days after you cancelled. None of it is time you used."));
        }

        double owed = judged.stream().filter(Judged::wrong).mapToDouble(j -> j.charge().amount()).sum();
        double arguable = judged.stream().filter(Judged::arguable).mapToDouble(j -> j.charge().amount()).sum();
        int wrongCount = (int) judged.stream().filter(Judged::wrong).count();
        int arguableCount = (int) judged.stream().filter(Judged::arguable).count();

        return new Report(List.copyOf(judged), round(owed), round(arguable), wrongCount, arguableCount,
                summary(subscription, cancellation, judged, owed, arguable, wrongCount, arguableCount), LIMITATION);
    }

    /** Whether a charge is this subscription rather than something else from the same shop. */
    private static boolean looksLikeIt(Charge charge, Subscription subscription) {
        return Math.abs(charge.amount() - subscription.usualAmount()) <= SAME_AMOUNT
                || charge.description() != null && subscription.name() != null
                && charge.description().toLowerCase().contains(subscription.name().toLowerCase());
    }

    private static String summary(Subscription subscription, Cancellation cancellation, List<Judged> judged,
                                  double owed, double arguable, int wrongCount, int arguableCount) {
        if (judged.isEmpty()) {
            return "Nothing from " + subscription.name() + " has come out since you cancelled on "
                    + cancellation.on() + ". That is what should happen.";
        }
        if (wrongCount == 0 && arguableCount == 0) {
            return "Everything that has come out since you cancelled pays for time you used. Nothing is wrong here.";
        }
        List<String> parts = new ArrayList<>();
        if (wrongCount > 0) {
            parts.add(wrongCount + (wrongCount == 1 ? " charge" : " charges") + " worth " + money(owed)
                    + " for time entirely after you cancelled");
        }
        if (arguableCount > 0) {
            parts.add(arguableCount + (arguableCount == 1 ? " charge" : " charges") + " worth " + money(arguable)
                    + " worth asking about");
        }
        return subscription.name() + ": " + String.join(", and ", parts) + ".";
    }

    private static String money(double amount) {
        return String.format("%.2f", amount);
    }

    private static double round(double amount) {
        return Math.round(amount * 100) / 100.0;
    }
}
