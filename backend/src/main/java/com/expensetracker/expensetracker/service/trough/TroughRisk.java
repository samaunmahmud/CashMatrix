package com.expensetracker.expensetracker.service.trough;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.random.RandomGenerator;

/**
 * Whether the balance goes under before payday, and how likely that is.
 *
 * <p>A forecast drawn as one line uses the average day's spending, and a line built from averages
 * is beaten about half the time. For "how much have I got" that is fine. For "am I going to go
 * overdrawn" it is close to useless: being told the balance bottoms out at £40 is no comfort if
 * half the plausible futures end below zero, and nobody reading one line can tell which they have.
 *
 * <p>So this runs the same arithmetic many times over, drawing everyday spending out of the
 * person's own record, and reports the spread: how often the balance went under, how bad the
 * middle case is, and how bad a one-in-twenty case is. The known bills and income are not
 * randomised — those are dates, not guesses.
 *
 * <p>The documented harm this is aimed at is a timing problem rather than a spending one. People
 * whose month balances perfectly still go under for the few days between the last bill and the
 * next payday, and the fees land per item on the day it happens, not at the end of the month.
 *
 * <p>Pure: no Spring, no database. Seeded, so the same inputs give the same answer twice — a
 * figure about somebody's money should not jitter between page loads.
 */
public final class TroughRisk {

    private TroughRisk() {
    }

    /** Enough runs that the reported chance is steady to about a percentage point. */
    public static final int RUNS = 4_000;

    /** A dated amount that is known rather than guessed: a bill (negative) or income (positive). */
    public record Change(LocalDate on, String name, double amount) {
    }

    /**
     * @param chanceUnder   the share of runs that went below zero at some point
     * @param low           the lower end of the interval around that share
     * @param high          the upper end; a wide gap means a short spending record
     * @param middleTrough  the middle run's lowest balance
     * @param badTrough     the lowest balance in a one-in-twenty case
     * @param goodTrough    the lowest balance in a nineteen-in-twenty case
     * @param likeliestDay  the day the balance was at its lowest most often, or null
     * @param firstUnderDay the day runs that went under first did so, at the middle
     * @param runs          how many futures were tried
     * @param certain       true when nothing was left to chance, because the record held no
     *                      everyday spending at all — then the single line is the whole answer
     */
    public record Risk(
            double chanceUnder, double low, double high,
            double middleTrough, double badTrough, double goodTrough,
            LocalDate likeliestDay, LocalDate firstUnderDay,
            int runs, boolean certain
    ) {
        /** Whether this is worth putting in front of somebody as a warning. */
        public boolean worthSaying() {
            return chanceUnder >= 0.05;
        }
    }

    /**
     * Runs the balance forward many times.
     *
     * @param balance  what is in the current accounts now
     * @param changes  bills and income with known dates, which are not randomised
     * @param observed the person's own everyday spending, one figure per day
     * @param from     today
     * @param to       the last day to forecast, normally the next payday
     * @param seed     fixed by the caller so the same question gives the same answer
     */
    public static Risk assess(double balance, List<Change> changes, DailySpending.Observed observed,
                              LocalDate from, LocalDate to, long seed) {
        int length = (int) ChronoUnit.DAYS.between(from, to);
        if (length <= 0) {
            return new Risk(0, 0, 0, balance, balance, balance, from, null, 0, true);
        }
        double[] known = new double[length + 1];
        for (Change change : changes) {
            int day = (int) ChronoUnit.DAYS.between(from, change.on());
            if (day >= 1 && day <= length) {
                known[day] += change.amount();
            }
        }

        // No everyday spending in the record at all: there is nothing to draw from, so the one line
        // of known bills and income is the whole answer and saying it is uncertain would be a lie.
        if (!observed.enough() || Arrays.stream(observed.perDay()).allMatch(amount -> amount == 0)) {
            double running = balance;
            double lowest = balance;
            LocalDate lowestOn = from;
            LocalDate under = null;
            for (int day = 1; day <= length; day++) {
                running += known[day];
                if (running < lowest) {
                    lowest = running;
                    lowestOn = from.plusDays(day);
                }
                if (under == null && running < 0) {
                    under = from.plusDays(day);
                }
            }
            return new Risk(under == null ? 0 : 1, under == null ? 0 : 1, under == null ? 0 : 1,
                    lowest, lowest, lowest, lowestOn, under, 0, true);
        }

        RandomGenerator random = java.util.random.RandomGeneratorFactory.of("L64X128MixRandom").create(seed);
        double[] troughs = new double[RUNS];
        Map<LocalDate, Integer> lowestOnDay = new HashMap<>();
        List<Integer> firstUnder = new ArrayList<>();
        int wentUnder = 0;

        for (int run = 0; run < RUNS; run++) {
            double[] spending = DailySpending.resample(observed.perDay(), length, random);
            double running = balance;
            double lowest = balance;
            int lowestDay = 0;
            int under = -1;
            for (int day = 1; day <= length; day++) {
                running += known[day] - spending[day - 1];
                if (running < lowest) {
                    lowest = running;
                    lowestDay = day;
                }
                if (under < 0 && running < 0) {
                    under = day;
                }
            }
            troughs[run] = lowest;
            lowestOnDay.merge(from.plusDays(lowestDay), 1, Integer::sum);
            if (under >= 0) {
                wentUnder++;
                firstUnder.add(under);
            }
        }

        Arrays.sort(troughs);
        double[] interval = wilson(wentUnder, RUNS);
        LocalDate likeliest = lowestOnDay.entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey)
                .orElse(null);
        Integer middleUnder = firstUnder.isEmpty() ? null : firstUnder.stream().sorted().toList().get(firstUnder.size() / 2);

        return new Risk((double) wentUnder / RUNS, interval[0], interval[1],
                quantile(troughs, 0.50), quantile(troughs, 0.05), quantile(troughs, 0.95),
                likeliest, middleUnder == null ? null : from.plusDays(middleUnder),
                RUNS, false);
    }

    /**
     * The value at a given share of the way through a sorted list, interpolating between the two
     * either side of it rather than rounding to one of them.
     */
    static double quantile(double[] sorted, double share) {
        if (sorted.length == 0) {
            return Double.NaN;
        }
        if (sorted.length == 1) {
            return sorted[0];
        }
        double position = share * (sorted.length - 1);
        int below = (int) Math.floor(position);
        int above = Math.min(below + 1, sorted.length - 1);
        return sorted[below] + (position - below) * (sorted[above] - sorted[below]);
    }

    /**
     * A Wilson score interval around a proportion. Used here to say how firmly the chance itself is
     * known: with a short spending record to draw from, it is not known firmly at all.
     */
    static double[] wilson(int hits, int trials) {
        if (trials == 0) {
            return new double[]{0, 1};
        }
        double z = 1.959963984540054;
        double proportion = (double) hits / trials;
        double denominator = 1 + z * z / trials;
        double centre = (proportion + z * z / (2 * trials)) / denominator;
        double spread = z * Math.sqrt(proportion * (1 - proportion) / trials + z * z / (4.0 * trials * trials)) / denominator;
        // With no hits the lower bound is exactly zero and with nothing but hits the upper bound is
        // exactly one. Subtracting two nearly equal numbers leaves a speck instead, and a chance
        // shown as 0.00000000000001% is no better than a wrong one.
        return new double[]{
                hits == 0 ? 0 : Math.max(0, centre - spread),
                hits == trials ? 1 : Math.min(1, centre + spread)};
    }
}
