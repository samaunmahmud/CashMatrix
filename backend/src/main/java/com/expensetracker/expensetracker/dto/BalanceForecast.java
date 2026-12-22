package com.expensetracker.expensetracker.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * What the current accounts should hold over the coming weeks. Savings and credit cards are left out.
 *
 * @param balance        held now
 * @param days           today first; each day's balance after that day's bills, income and usual everyday spending
 * @param lowest         the day the balance is at its lowest
 * @param payday         the next regular income, or null if none could be spotted
 * @param safeUntil      the day safeToSpend has to last until: payday, or the end of the forecast
 * @param billsBefore    bills due after today and before safeUntil
 * @param safeToSpend    balance less those bills; negative when they come to more than there is
 * @param safePerDay     safeToSpend spread over the days left, never negative
 * @param everydayPerDay usual everyday spending from these accounts, or null without enough history (then it isn't counted)
 */
public record BalanceForecast(
        BigDecimal balance,
        String currency,
        List<Day> days,
        Day lowest,
        Payday payday,
        LocalDate safeUntil,
        BigDecimal billsBefore,
        int billCount,
        BigDecimal safeToSpend,
        BigDecimal safePerDay,
        BigDecimal everydayPerDay
) {
    /** @param change bills and income on this day, for the chart's labels */
    public record Day(LocalDate date, BigDecimal balance, List<Change> change) {}

    /** @param amount negative for a bill, positive for income */
    public record Change(String name, BigDecimal amount) {}

    public record Payday(String name, LocalDate date, BigDecimal amount) {}
}
