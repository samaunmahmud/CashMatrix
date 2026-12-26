package com.expensetracker.expensetracker.service.trough;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * What moving one bill would do to the risk of going under.
 *
 * <p>This is the half that is worth anything. Being told the balance bottoms out below zero on the
 * 22nd is a diagnosis; nobody can act on it. Being told that the £95 insurance due on the 22nd is
 * what tips it over, and that asking for it on the 26th clears it, is a thing somebody can do in
 * one phone call — and it keeps working every month, because the problem repeats every month.
 *
 * <p>The harm being aimed at is a calendar problem that reads as a personal failure. A household
 * whose month balances perfectly still goes under for the few days between the last bill and the
 * next payday, and the fees land per item on the day. Moving a date fixes it without anybody
 * spending a penny less.
 *
 * <p>Pure: no Spring, no database.
 */
public final class BillShift {

    private BillShift() {
    }

    /**
     * Worth suggesting only if it takes most of the risk away.
     *
     * <p>Deliberately a share of the risk that is there rather than a fixed number of points. A
     * fixed bar of ten points cannot be cleared at all when the risk is eight, so a move that took
     * it from 7.9% to 0.1% would be silently dropped — which is exactly the move worth making.
     */
    static final double WORTH_SUGGESTING = 0.5;

    /**
     * Words in a bill's name that mean moving it is not a phone call.
     *
     * <p>A landlord, a lender and the council will not move a date because it suits a cash-flow
     * chart. Suggesting it anyway would waste somebody's afternoon and make the rest of the advice
     * look silly, so these are named as fixed rather than quietly ranked last.
     */
    private static final List<String> USUALLY_FIXED = List.of(
            "rent", "mortgage", "loan", "repayment", "finance", "hp ", "hire purchase",
            "council tax", "tax", "hmrc", "child support", "maintenance", "court",
            "credit card", "card payment", "overdraft", "arrears");

    /** Whether a bill is the sort somebody can usually just ask to have moved. */
    public static boolean movable(String name) {
        if (name == null || name.isBlank()) {
            return false;
        }
        String text = " " + name.toLowerCase(Locale.ROOT) + " ";
        return USUALLY_FIXED.stream().noneMatch(text::contains);
    }

    /**
     * @param name       the bill
     * @param amount     what it takes out, as a positive number
     * @param due        when it goes out now
     * @param moveTo     where it would go instead
     * @param chanceNow  the chance of going under as things stand
     * @param chanceThen the chance of going under with it moved
     * @param troughThen the middle case's lowest balance with it moved
     * @param movable    false for the bills a landlord or a lender will not move
     */
    public record Move(String name, double amount, LocalDate due, LocalDate moveTo,
                       double chanceNow, double chanceThen, double troughThen, boolean movable) {

        /** How much of the risk this takes away, in percentage points. */
        public double helps() {
            return (chanceNow - chanceThen) * 100;
        }

        /** The share of the risk it takes away, from 0 to 1. */
        public double shareOfRisk() {
            return chanceNow <= 0 ? 0 : (chanceNow - chanceThen) / chanceNow;
        }

        public boolean worthSuggesting() {
            return movable && shareOfRisk() >= WORTH_SUGGESTING;
        }
    }

    /**
     * Tries moving each bill that falls before payday to the day after it, and reports what that
     * would do. Ordered by how much it helps, most first.
     *
     * <p>Every candidate is re-run through the same simulation on the same seed, so the before and
     * after are comparable: a difference between them is the move, not the dice.
     *
     * @param payday the income the household plans around; bills are moved to the day after it
     */
    public static List<Move> options(double balance, List<TroughRisk.Change> changes, DailySpending.Observed observed,
                                     LocalDate from, LocalDate to, LocalDate payday, long seed) {
        TroughRisk.Risk now = TroughRisk.assess(balance, changes, observed, from, to, seed);
        List<Move> moves = new ArrayList<>();
        if (payday == null || now.chanceUnder() <= 0) {
            return List.of();
        }
        LocalDate after = payday.plusDays(1);

        for (TroughRisk.Change change : changes) {
            if (change.amount() >= 0 || !change.on().isBefore(after) || change.on().isAfter(to)) {
                continue;
            }
            List<TroughRisk.Change> moved = new ArrayList<>(changes.size());
            for (TroughRisk.Change other : changes) {
                moved.add(other == change ? new TroughRisk.Change(after, change.name(), change.amount()) : other);
            }
            TroughRisk.Risk then = TroughRisk.assess(balance, moved, observed, from, to, seed);
            moves.add(new Move(change.name(), -change.amount(), change.on(), after,
                    now.chanceUnder(), then.chanceUnder(), then.middleTrough(), movable(change.name())));
        }

        moves.sort(Comparator.comparingDouble(Move::helps).reversed()
                .thenComparing(Comparator.comparingDouble(Move::amount).reversed()));
        return List.copyOf(moves);
    }
}
