package com.expensetracker.expensetracker.service.cards;

/**
 * How long a card balance takes to clear, and what it costs, if nothing more is spent on it.
 *
 * <p>Whole pence throughout, and the monthly rate in parts per million, so the browser's copy and the
 * reference in {@code tools/card_cost_reference.py} can be held to exactly the same answers.
 *
 * <p>Everything here rests on one property. Next month's balance never falls when this month's balance
 * or rate goes up. That is what makes the answers at the lowest and highest rate a true range for any
 * mix of rates in between, and what lets {@link #smallestPayment} search by halving.
 */
public final class CardPayoff {

    /** A century. A plan still going then is reported as never clearing. */
    static final int MAX_MONTHS = 1200;
    private static final long MILLION = 1_000_000;

    private CardPayoff() {
    }

    /**
     * @param minimum     true to pay only the card's minimum each month, which shrinks as the balance does
     * @param payment     what is paid each month when it is not the minimum
     * @param basisPoints the share of the balance in the minimum, on top of the interest: 100 is 1%
     * @param floor       the least the minimum can be, until the balance itself is smaller
     */
    record Plan(boolean minimum, long payment, int basisPoints, long floor) {

        static Plan fixed(long payment) {
            return new Plan(false, payment, 0, 0);
        }

        long due(long balance, long interest) {
            long asked = minimum ? Math.max(floor, interest + share(balance, basisPoints, 10_000)) : payment;
            return Math.min(balance + interest, asked);
        }
    }

    /**
     * @param months   how many payments it takes, or null if it never clears
     * @param interest what that costs, or null if it never clears
     */
    public record Outcome(Integer months, Long interest) {
        static final Outcome NEVER = new Outcome(null, null);
    }

    static Outcome run(long balance, int ratePpm, Plan plan) {
        long owed = balance;
        long cost = 0;
        for (int month = 1; month <= MAX_MONTHS; month++) {
            long interest = share(owed, ratePpm, MILLION);
            long next = owed + interest - plan.due(owed, interest);
            cost += interest;
            if (next <= 0) return new Outcome(month, cost);
            // A balance that has stopped falling can never start again on the same terms, so this is
            // the answer rather than a loop to wait out.
            if (next >= owed) return Outcome.NEVER;
            owed = next;
        }
        return Outcome.NEVER;
    }

    /** Whether paying this much clears the balance within so many months. */
    static boolean clearsWithin(long balance, int ratePpm, long payment, int months) {
        Outcome outcome = run(balance, ratePpm, Plan.fixed(payment));
        return outcome.months() != null && outcome.months() <= months;
    }

    /**
     * Whether, over the next eighteen months, this payment takes at least as much off the debt as
     * it spends on interest: the opposite of the regulator's definition of persistent debt.
     */
    static boolean leavesPersistentDebt(long balance, int ratePpm, long payment) {
        long owed = balance;
        long cost = 0;
        for (int month = 0; month < CardCost.WINDOW_MONTHS && owed > 0; month++) {
            long interest = share(owed, ratePpm, MILLION);
            cost += interest;
            owed = owed + interest - Math.min(owed + interest, payment);
        }
        return balance - owed >= cost;
    }

    interface Enough {
        boolean test(long payment);
    }

    /** The smallest whole-pound payment that is enough, given that paying more is never worse. */
    static long smallestPayment(long balance, int ratePpm, Enough enough) {
        long low = 0;
        long high = (balance + share(balance, ratePpm, MILLION) + 99) / 100; // clears it in one go
        while (low < high) {
            long middle = (low + high) / 2;
            if (enough.test(middle * 100)) high = middle;
            else low = middle + 1;
        }
        return low * 100;
    }

    /** part/whole of an amount, to the nearest penny, halves up. */
    static long share(long amount, long part, long whole) {
        return (amount * part + whole / 2) / whole;
    }
}
