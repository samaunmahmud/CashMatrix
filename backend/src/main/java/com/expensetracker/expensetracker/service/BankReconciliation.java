package com.expensetracker.expensetracker.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * Checks that the balance the bank reports can be explained by the movement we recorded.
 *
 * <p>An app that copies a bank's data holds a second copy of the truth, and the ways that copy goes
 * quietly wrong are all the same shape: a page of a sync that failed and was never retried, a
 * transaction the bank amended after we had stored it, one it withdrew, a transfer we never saw. The
 * balance on the screen stays plausible the whole time, which is what makes it dangerous — somebody
 * decides what they can spend from a figure that is out by sixty pounds.
 *
 * <p>So after each sync we do the arithmetic a bookkeeper would:
 *
 * <pre>
 *   expected = balance the bank reported last time
 *            − money out first seen since then        (money out is positive, as Plaid reports it)
 *            − the change where a transaction we had already counted was amended
 *            + the money we had counted that the bank has since withdrawn
 * </pre>
 *
 * <p>and compare it with the balance the bank reports now. The two agreeing is not proof that
 * nothing is missing, but the two disagreeing is proof that something is.
 *
 * <p>The subtlety is <i>first seen</i>, not <i>dated</i>. A card payment made on Friday can land on
 * Tuesday; counting it by its date would put it before the last check and make a healthy account
 * look short every weekend. What matters is when the money moved in the bank's own reckoning of the
 * balance, which is when the transaction turned up.
 *
 * <p>Pure arithmetic, no database: the figures can be checked on their own.
 */
public final class BankReconciliation {

    /** Under this, it is rounding in the bank's own feed rather than money going astray. */
    public static final BigDecimal TOLERANCE = new BigDecimal("0.01");

    /** Below this an unexplained difference is noted but not put in front of the user. */
    public static final BigDecimal WORTH_SAYING = new BigDecimal("1.00");

    private BankReconciliation() {
    }

    /** What the two sides are made of. All amounts follow the app's convention: money out is positive. */
    public record Movement(BigDecimal amount, String description) {
    }

    /** Whether the figures add up, and by how much they do not. */
    public enum Verdict {
        /** There was no previous balance to compare against; this check sets the starting point. */
        FIRST_CHECK,
        /** The movement we recorded explains the balance the bank reports. */
        ACCOUNTED_FOR,
        /** It does not, by an amount small enough to leave alone. */
        SMALL_DIFFERENCE,
        /** It does not, by an amount the user should know about. */
        UNEXPLAINED
    }

    /**
     * The result of one check.
     *
     * @param verdict      whether the figures add up
     * @param reported     the balance the bank reports now
     * @param expected     the balance our own movement accounts for
     * @param difference   reported − expected: positive means more money than we can account for
     * @param counted      how many movements went into the sum
     * @param explanation  what to say about it, in plain words
     */
    public record Check(Verdict verdict, BigDecimal reported, BigDecimal expected, BigDecimal difference,
                        int counted, String explanation) {

        /** True when the user should be told. */
        public boolean worthTelling() {
            return verdict == Verdict.UNEXPLAINED;
        }
    }

    /**
     * Reconciles one account.
     *
     * @param previousBalance the balance the bank reported at the last check, or null if there wasn't one
     * @param reportedBalance the balance the bank reports now
     * @param newMoney        transactions first seen since the last check
     * @param amendments      for each transaction already counted that the bank has since amended,
     *                        the change in its amount (new − old)
     * @param withdrawn       transactions already counted that the bank has since withdrawn
     */
    public static Check check(BigDecimal previousBalance, BigDecimal reportedBalance, List<Movement> newMoney,
                              List<Movement> amendments, List<Movement> withdrawn) {
        if (reportedBalance == null) {
            throw new IllegalArgumentException("there is nothing to reconcile without a balance from the bank");
        }
        int counted = newMoney.size() + amendments.size() + withdrawn.size();
        if (previousBalance == null) {
            return new Check(Verdict.FIRST_CHECK, scale(reportedBalance), scale(reportedBalance), BigDecimal.ZERO,
                    counted, "First check on this account: from here on, every change in the balance should be"
                    + " explained by a transaction.");
        }

        BigDecimal out = sum(newMoney).add(sum(amendments)).subtract(sum(withdrawn));
        BigDecimal expected = scale(previousBalance.subtract(out));
        BigDecimal reported = scale(reportedBalance);
        BigDecimal difference = reported.subtract(expected);
        BigDecimal size = difference.abs();

        Verdict verdict;
        if (size.compareTo(TOLERANCE) <= 0) {
            verdict = Verdict.ACCOUNTED_FOR;
        } else if (size.compareTo(WORTH_SAYING) < 0) {
            verdict = Verdict.SMALL_DIFFERENCE;
        } else {
            verdict = Verdict.UNEXPLAINED;
        }
        return new Check(verdict, reported, expected, difference, counted, explain(verdict, difference, counted));
    }

    private static String explain(Verdict verdict, BigDecimal difference, int counted) {
        String movements = switch (counted) {
            case 0 -> "no movement at all";
            case 1 -> "one movement";
            default -> counted + " movements";
        };
        return switch (verdict) {
            case FIRST_CHECK -> "First check on this account.";
            case ACCOUNTED_FOR -> "The balance matches " + movements + " since the last check.";
            case SMALL_DIFFERENCE -> "Out by " + money(difference.abs()) + " against " + movements
                    + ", which is small enough to be the bank rounding or a charge still settling.";
            case UNEXPLAINED -> (difference.signum() > 0
                    ? money(difference) + " more in the account than the transactions we can see account for."
                    : money(difference.negate()) + " has left the account without a transaction we can see.")
                    + " That is usually a transfer between your own accounts, a charge the bank hasn't"
                    + " published yet, or a gap in what we were given. Nothing is lost: the next sync"
                    + " normally fills it in.";
        };
    }

    private static String money(BigDecimal amount) {
        return "£" + scale(amount).toPlainString();
    }

    private static BigDecimal sum(List<Movement> movements) {
        return movements.stream().map(Movement::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal scale(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_UP);
    }
}
