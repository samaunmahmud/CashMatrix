package com.expensetracker.expensetracker.service;

import com.expensetracker.expensetracker.model.Transaction;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Spots wages and other regular income in past transactions, and works out when they come next.
 *
 * Paydays move about: a monthly one lands on the Friday before when its date is a weekend. So a monthly income is
 * taken to be due on the latest day of the month it has arrived on, moved back off a weekend.
 */
final class RegularIncome {

    /** How far back to look: enough for three monthly paydays. */
    static final int LOOK_BACK_DAYS = 130;
    // Interest and small refunds arrive regularly too, but nobody plans around them.
    static final BigDecimal SMALLEST = new BigDecimal("50");
    // Overtime moves wages about; a wider spread than this isn't one income.
    static final BigDecimal MAX_SPREAD = new BigDecimal("2");
    // After this long an expected payment has probably stopped, not just been delayed.
    static final int LATE_DAYS = 5;

    /** @param amount the smallest of the last three payments, so a month of overtime isn't promised again */
    record Income(String name, BigDecimal amount, List<LocalDate> dates) {
    }

    private RegularIncome() {
    }

    /** Income expected after today and up to {@code to}, from the transactions of the last {@value #LOOK_BACK_DAYS} days. */
    static List<Income> expected(Collection<Transaction> transactions, LocalDate today, LocalDate to) {
        Map<String, List<Transaction>> bySource = transactions.stream()
                .filter(tx -> tx.getAmount().negate().compareTo(SMALLEST) >= 0)
                .filter(tx -> !Boolean.TRUE.equals(tx.getPending()))
                .filter(tx -> MerchantNames.key(tx.getName()) != null)
                .collect(Collectors.groupingBy(tx -> MerchantNames.key(tx.getName())));
        List<Income> found = new ArrayList<>();
        for (List<Transaction> payments : bySource.values()) {
            Income income = analyse(payments, today, to);
            if (income != null) found.add(income);
        }
        return found;
    }

    private static Income analyse(List<Transaction> payments, LocalDate today, LocalDate to) {
        List<LocalDate> paid = payments.stream().map(Transaction::getTransactionDate).distinct().sorted().toList();
        if (paid.size() < 2) return null;
        List<BigDecimal> amounts = payments.stream().map(tx -> tx.getAmount().negate()).sorted().toList();
        if (amounts.get(amounts.size() - 1).compareTo(amounts.get(0).multiply(MAX_SPREAD)) > 0) return null;

        List<Long> gaps = new ArrayList<>();
        for (int i = 1; i < paid.size(); i++) gaps.add(ChronoUnit.DAYS.between(paid.get(i - 1), paid.get(i)));

        LocalDate last = paid.get(paid.size() - 1);
        List<LocalDate> next = new ArrayList<>();
        // Everything after the last payment, including one that is a few days late.
        if (gaps.size() >= 2 && (allWithin(gaps, 7, 1) || allWithin(gaps, 14, 1) || allWithin(gaps, 28, 0))) {
            long step = gaps.stream().sorted().toList().get(gaps.size() / 2);
            for (LocalDate date = last.plusDays(step); !date.isAfter(to); date = date.plusDays(step)) next.add(date);
        } else if (allWithin(gaps, 30, 5)) {
            int day = paid.stream().mapToInt(LocalDate::getDayOfMonth).max().orElseThrow();
            for (LocalDate month = last.withDayOfMonth(1).plusMonths(1); ; month = month.plusMonths(1)) {
                LocalDate date = offWeekend(month.withDayOfMonth(Math.min(day, month.lengthOfMonth())));
                if (date.isAfter(to)) break;
                next.add(date);
            }
        } else {
            return null;
        }
        if (next.isEmpty() || next.get(0).isBefore(today.minusDays(LATE_DAYS))) return null;
        // One that should have come by now is expected tomorrow.
        LocalDate tomorrow = today.plusDays(1);
        List<LocalDate> dates = next.stream().map(d -> d.isBefore(tomorrow) ? tomorrow : d).distinct().toList();

        List<Transaction> latest = payments.stream()
                .sorted((a, b) -> b.getTransactionDate().compareTo(a.getTransactionDate())).limit(3).toList();
        BigDecimal amount = latest.stream().map(tx -> tx.getAmount().negate()).min(BigDecimal::compareTo).orElseThrow();
        return new Income(MerchantNames.display(latest.get(0).getName()), amount, dates);
    }

    private static boolean allWithin(List<Long> gaps, long target, long tolerance) {
        return gaps.stream().allMatch(gap -> Math.abs(gap - target) <= tolerance);
    }

    private static LocalDate offWeekend(LocalDate date) {
        LocalDate day = date;
        while (day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY) day = day.minusDays(1);
        return day;
    }
}
