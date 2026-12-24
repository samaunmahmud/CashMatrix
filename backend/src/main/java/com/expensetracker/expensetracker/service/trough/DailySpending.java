package com.expensetracker.expensetracker.service.trough;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Everyday spending as one figure per calendar day, which is the shape a forecast needs.
 *
 * <p>The days with nothing on them are the point. Averaging only the days somebody spent on
 * overstates the pace badly — a person who buys something on two days in five and nothing on the
 * other three does not spend every day, and a forecast built from the spending days alone will
 * predict a trough that never arrives. So every day in the window is here, zeros included.
 *
 * <p>Pure: no Spring, no database.
 */
public final class DailySpending {

    private DailySpending() {
    }

    /** Below this there is not enough of a record to resample from honestly. */
    public static final int MIN_DAYS = 28;

    /**
     * @param perDay  one figure per calendar day in the window, oldest first, zeros included
     * @param from    the first day counted
     * @param to      the last day counted
     * @param median  the middle day's spend
     * @param mean    the average day's spend — the figure a single-line forecast uses, and the
     *                reason such a forecast is wrong about half the time
     * @param quiet   how many days had nothing at all
     */
    public record Observed(double[] perDay, LocalDate from, LocalDate to, double median, double mean, int quiet) {

        public boolean enough() {
            return perDay.length >= MIN_DAYS;
        }

        public int days() {
            return perDay.length;
        }
    }

    /** One day's everyday spending, as a positive number. */
    public record Spend(LocalDate on, double amount) {
    }

    /**
     * Totals the spending into days and fills in the days with none.
     *
     * @param spends everyday spending only: bills and income must already be out, because they are
     *               forecast from the calendar and counting them twice would double the trough
     */
    public static Observed observe(List<Spend> spends, LocalDate from, LocalDate to) {
        if (from.isAfter(to)) {
            return new Observed(new double[0], from, to, 0, 0, 0);
        }
        Map<LocalDate, Double> byDay = new HashMap<>();
        for (Spend spend : spends) {
            if (spend.on().isBefore(from) || spend.on().isAfter(to)) {
                continue;
            }
            byDay.merge(spend.on(), Math.max(0, spend.amount()), Double::sum);
        }
        int length = (int) ChronoUnit.DAYS.between(from, to) + 1;
        double[] perDay = new double[length];
        int quiet = 0;
        for (int i = 0; i < length; i++) {
            perDay[i] = byDay.getOrDefault(from.plusDays(i), 0.0);
            if (perDay[i] == 0) {
                quiet++;
            }
        }
        double[] sorted = perDay.clone();
        Arrays.sort(sorted);
        double median = length == 0 ? 0
                : length % 2 == 1 ? sorted[length / 2] : (sorted[length / 2 - 1] + sorted[length / 2]) / 2;
        double mean = Arrays.stream(perDay).sum() / Math.max(1, length);
        return new Observed(perDay, from, to, median, mean, quiet);
    }

    /**
     * Draws a run of days that keeps the weekly rhythm, by taking whole weeks out of the record.
     *
     * <p>Resampling one day at a time would throw away the fact that spending clusters — a quiet
     * Tuesday is followed by a quiet Wednesday more often than chance would have it, and payday
     * weekends are not like the week before one. Taking seven-day blocks keeps that shape. It is
     * still an assumption that the coming weeks look like the recent ones, and nothing here can
     * know about a holiday or a birthday.
     *
     * @param length how many days to produce
     */
    public static double[] resample(double[] perDay, int length, java.util.random.RandomGenerator random) {
        double[] path = new double[length];
        if (perDay.length == 0) {
            return path;
        }
        int block = Math.min(7, perDay.length);
        int filled = 0;
        while (filled < length) {
            int start = random.nextInt(perDay.length);
            for (int i = 0; i < block && filled < length; i++) {
                // Wrap round the record rather than stopping short at its end, so the last few days
                // of history are drawn as often as the rest.
                path[filled++] = perDay[(start + i) % perDay.length];
            }
        }
        return path;
    }
}
