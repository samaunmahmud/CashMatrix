package com.expensetracker.expensetracker.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Why a category's spending changed, rather than just that it did.
 *
 * <p>"Groceries are up £60" is a fact a bank statement already tells you. The useful question is whether you
 * shopped more often or each shop cost more, because those have different answers: one is a habit, the other is
 * mostly not your doing. Spending in a category is the number of times you paid multiplied by what you paid on
 * average, so the change between two months splits cleanly into those two causes.
 *
 * <p>Writing it the obvious way leaves a third term nobody can explain:
 *
 * <pre>
 *   ΔS = n₁a₁ − n₀a₀ = (n₁−n₀)·a₀  +  n₀·(a₁−a₀)  +  (n₁−n₀)(a₁−a₀)
 *                      ‾‾‾‾‾‾‾‾‾‾     ‾‾‾‾‾‾‾‾‾‾‾     ‾‾‾‾‾‾‾‾‾‾‾‾‾‾‾
 *                      how often      how much        the leftover
 * </pre>
 *
 * <p>That leftover is real but meaningless to a reader, and which of the two causes it gets attributed to
 * depends only on the order you do the arithmetic in. So this splits it down the middle, which is the symmetric
 * (Shapley) decomposition and is what makes the two effects add up exactly:
 *
 * <pre>
 *   how often = (n₁ − n₀) · (a₀ + a₁)/2
 *   how much  = (a₁ − a₀) · (n₀ + n₁)/2
 *   how often + how much = n₁a₁ − n₀a₀ = ΔS, exactly
 * </pre>
 *
 * <p>Both effects are measured at the average of the two periods, so neither month is treated as the "real" one.
 * {@link Split#explains()} re-checks the identity on every result, because a decomposition that does not add
 * back up to the change it is explaining is worse than no decomposition at all.
 */
public final class ChangeBreakdown {

    /** Money is held to the penny; the averages behind it are kept wider so the split stays exact. */
    private static final int MONEY_SCALE = 2;
    private static final int WORKING_SCALE = 10;
    private static final BigDecimal TWO = new BigDecimal("2");

    /** How many months of history a category needs before its usual wobble can be judged. */
    public static final int MIN_MONTHS_FOR_NORMAL = 3;

    private ChangeBreakdown() {
    }

    /** What a category came to in one month: how many payments, and how much in total. */
    public record Period(int payments, BigDecimal total) {

        public Period {
            if (payments < 0) throw new IllegalArgumentException("payments must not be negative: " + payments);
            if (total == null) throw new IllegalArgumentException("total must not be null");
        }

        /** The average payment, or null when there were none to average. */
        public BigDecimal average() {
            if (payments == 0) return null;
            return total.divide(BigDecimal.valueOf(payments), WORKING_SCALE, RoundingMode.HALF_UP);
        }
    }

    /** Which way a category moved, and why. */
    public enum Cause {
        /** Nothing was spent here in either month. */
        UNCHANGED,
        /** The category is new: there was nothing to compare an average against. */
        STARTED,
        /** Nothing was spent here this month. */
        STOPPED,
        /** Mostly because the payments were more or less frequent. */
        HOW_OFTEN,
        /** Mostly because each payment was bigger or smaller. */
        HOW_MUCH,
        /** Both, in similar measure. */
        BOTH
    }

    /**
     * One category's change, split.
     *
     * @param change    this month's total minus last month's
     * @param howOften  the part of the change explained by paying more or fewer times
     * @param howMuch   the part explained by each payment costing more or less
     * @param cause     which of the two did most of the work
     * @param usualSwing the category's typical month-to-month movement, or null without enough history
     * @param unusual   true when the change is bigger than that usual swing, so it is worth a reader's attention
     */
    public record Split(String category, Period before, Period after, BigDecimal change, BigDecimal howOften,
                        BigDecimal howMuch, Cause cause, BigDecimal usualSwing, boolean unusual) {

        /** Whether the two effects still add up to the change. Always true unless the arithmetic is wrong. */
        public boolean explains() {
            return howOften.add(howMuch).compareTo(change) == 0;
        }

        /** The share of the change the more important effect accounts for, 0 to 1, or null when nothing changed. */
        public BigDecimal dominantShare() {
            BigDecimal weight = howOften.abs().add(howMuch.abs());
            if (weight.signum() == 0) return null;
            return howOften.abs().max(howMuch.abs()).divide(weight, 4, RoundingMode.HALF_UP);
        }
    }

    /** A change is put down to one cause when that cause does at least this much of the work. */
    private static final BigDecimal DOMINANT = new BigDecimal("0.65");

    /**
     * Splits one category's change into how often and how much.
     *
     * @param usualSwing the category's typical month-to-month movement, or null when the history is too short
     */
    public static Split split(String category, Period before, Period after, BigDecimal usualSwing) {
        BigDecimal change = money(after.total().subtract(before.total()));

        BigDecimal howOften;
        BigDecimal howMuch;
        Cause cause;

        if (before.payments() == 0 && after.payments() == 0) {
            howOften = BigDecimal.ZERO.setScale(MONEY_SCALE);
            howMuch = BigDecimal.ZERO.setScale(MONEY_SCALE);
            cause = Cause.UNCHANGED;
        } else if (before.payments() == 0) {
            // Nothing to average against, so the whole change is that the spending started at all.
            howOften = change;
            howMuch = BigDecimal.ZERO.setScale(MONEY_SCALE);
            cause = Cause.STARTED;
        } else if (after.payments() == 0) {
            howOften = change;
            howMuch = BigDecimal.ZERO.setScale(MONEY_SCALE);
            cause = Cause.STOPPED;
        } else {
            BigDecimal averageBefore = before.average();
            BigDecimal averageAfter = after.average();
            BigDecimal meanAverage = averageBefore.add(averageAfter).divide(TWO, WORKING_SCALE, RoundingMode.HALF_UP);
            BigDecimal meanPayments = BigDecimal.valueOf(before.payments() + after.payments())
                    .divide(TWO, WORKING_SCALE, RoundingMode.HALF_UP);

            howOften = money(BigDecimal.valueOf(after.payments() - before.payments()).multiply(meanAverage));
            // The other effect takes the remainder, so the two always add up to the change to the penny even
            // after rounding. Worked out on its own it can be a penny out; it is never materially different.
            howMuch = change.subtract(howOften);
            BigDecimal unrounded = averageAfter.subtract(averageBefore).multiply(meanPayments);
            if (money(unrounded).subtract(howMuch).abs().compareTo(new BigDecimal("0.05")) > 0) {
                throw new IllegalStateException("the split does not reconcile for " + category
                        + ": how much came to " + howMuch + " by remainder but " + money(unrounded) + " directly");
            }
            cause = causeOf(howOften, howMuch);
        }

        boolean unusual = usualSwing != null && change.abs().compareTo(usualSwing) > 0;
        return new Split(category, before, after, change, howOften, howMuch, cause, usualSwing, unusual);
    }

    private static Cause causeOf(BigDecimal howOften, BigDecimal howMuch) {
        BigDecimal weight = howOften.abs().add(howMuch.abs());
        if (weight.signum() == 0) return Cause.UNCHANGED;
        BigDecimal oftenShare = howOften.abs().divide(weight, WORKING_SCALE, RoundingMode.HALF_UP);
        if (oftenShare.compareTo(DOMINANT) >= 0) return Cause.HOW_OFTEN;
        if (BigDecimal.ONE.subtract(oftenShare).compareTo(DOMINANT) >= 0) return Cause.HOW_MUCH;
        return Cause.BOTH;
    }

    /**
     * What this category usually moves by from one month to the next: the median of the absolute changes across
     * the months given, oldest first. The median rather than the average, so one unusual month does not raise
     * the bar it is supposed to be judged against. Null when there are fewer than
     * {@link #MIN_MONTHS_FOR_NORMAL} months to go on.
     */
    public static BigDecimal usualSwing(List<BigDecimal> monthlyTotals) {
        if (monthlyTotals == null || monthlyTotals.size() < MIN_MONTHS_FOR_NORMAL) return null;
        List<BigDecimal> changes = new ArrayList<>();
        for (int i = 1; i < monthlyTotals.size(); i++) {
            changes.add(monthlyTotals.get(i).subtract(monthlyTotals.get(i - 1)).abs());
        }
        if (changes.isEmpty()) return null;
        changes.sort(Comparator.naturalOrder());
        int middle = changes.size() / 2;
        BigDecimal median = changes.size() % 2 == 1
                ? changes.get(middle)
                : changes.get(middle - 1).add(changes.get(middle)).divide(TWO, WORKING_SCALE, RoundingMode.HALF_UP);
        return money(median);
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(MONEY_SCALE, RoundingMode.HALF_UP);
    }
}
