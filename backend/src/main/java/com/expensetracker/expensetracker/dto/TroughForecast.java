package com.expensetracker.expensetracker.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * How likely the balance is to go under before payday, and what moving one bill would do about it.
 *
 * <p>The other forecast draws one line through the average day's spending. This one runs the same
 * arithmetic several thousand times, drawing spending out of the person's own record, so it can
 * say how often the balance went under rather than only where a single line happened to land.
 *
 * @param chanceUnder   the share of futures that went below zero, 0 to 100
 * @param low           the lower end of the interval round that share
 * @param high          the upper end; a wide gap means a short spending record, not a wild month
 * @param middleTrough  the middle future's lowest balance
 * @param badTrough     the lowest balance in a one-in-twenty future
 * @param goodTrough    the lowest balance in a nineteen-in-twenty future
 * @param lineTrough    where the single-line forecast lands, for comparison
 * @param lowestOn      the day the balance is at its lowest most often
 * @param firstUnderOn  the day futures that went under first did so, at the middle, or null
 * @param until         the day the forecast runs to, normally payday
 * @param payday        the income being planned around, or null if none was spotted
 * @param runs          how many futures were tried; 0 when nothing was left to chance
 * @param certain       true when there was nothing to vary, so the figures are exact rather than likely
 * @param spendingDays  how many days of spending the record was drawn from
 * @param quietDays     how many of those had nothing spent at all
 * @param moves         what moving each bill before payday would do, most helpful first
 * @param notes         what these figures cannot tell you, in plain words
 */
public record TroughForecast(
        BigDecimal chanceUnder,
        BigDecimal low,
        BigDecimal high,
        BigDecimal middleTrough,
        BigDecimal badTrough,
        BigDecimal goodTrough,
        BigDecimal lineTrough,
        LocalDate lowestOn,
        LocalDate firstUnderOn,
        LocalDate until,
        LocalDate payday,
        String currency,
        int runs,
        boolean certain,
        int spendingDays,
        int quietDays,
        String headline,
        List<Move> moves,
        List<String> notes
) {

    /**
     * @param helps    percentage points of risk it takes away
     * @param share    the share of the risk it takes away, 0 to 100
     * @param movable  false for the bills a landlord or a lender will not move
     * @param suggested whether it is worth actually doing
     */
    public record Move(
            String name,
            BigDecimal amount,
            LocalDate due,
            LocalDate moveTo,
            BigDecimal chanceThen,
            BigDecimal troughThen,
            BigDecimal helps,
            BigDecimal share,
            boolean movable,
            boolean suggested
    ) {
    }
}
