package com.expensetracker.expensetracker.dto;

import com.expensetracker.expensetracker.service.cards.CardCost;
import com.expensetracker.expensetracker.service.cards.CardPayoff;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;

/**
 * Where one credit card's payments went over the last eighteen months, and what would clear it.
 *
 * @param verdict       see {@link CardCost.Verdict}
 * @param monthsSeen    how many of the eighteen months the record covers
 * @param paid          payments that are certainly payments
 * @param credits       money back that the feed doesn't label, so it may be a payment or a refund
 * @param offTheDebt    what was left of {@code paid} after the interest and fees; below zero when they were more
 * @param lowestBalance the lowest closing balance in the window; null when the bank gave no balance
 * @param rate          null when the interest on record doesn't show one, and then {@code plans} is empty
 */
public record CardCostReport(
        Long accountId,
        String name,
        String currency,
        BigDecimal balance,
        CardCost.Verdict verdict,
        LocalDate from,
        LocalDate until,
        int monthsSeen,
        BigDecimal paid,
        BigDecimal credits,
        BigDecimal interest,
        BigDecimal fees,
        BigDecimal offTheDebt,
        BigDecimal lowestBalance,
        List<Month> months,
        Rate rate,
        Terms terms,
        List<Plan> plans) {

    public record Month(LocalDate from, LocalDate until, BigDecimal paid, BigDecimal cost) {
    }

    /**
     * Yearly percentages, the way a statement quotes them.
     *
     * @param charges how many interest charges it was worked out from; 0 when the user typed it in
     */
    public record Rate(BigDecimal low, BigDecimal high, int charges, boolean yours) {
    }

    /** The card's minimum payment: the interest plus this share of the balance, or this amount if that is more. */
    public record Terms(BigDecimal minimumPercent, BigDecimal minimumAmount) {
    }

    /** @param payment what is paid a month; for MINIMUM only the first, because it shrinks from there */
    public record Plan(CardCost.PlanKind kind, BigDecimal payment, Outcome low, Outcome high) {
    }

    /** Nulls when it never clears. */
    public record Outcome(Integer months, BigDecimal interest) {
    }

    public static CardCostReport of(Long accountId, String name, Long balance, LocalDate today,
                                    CardCost.Report report, Terms terms) {
        CardCost.Rate rate = report.rate();
        return new CardCostReport(accountId, name, "GBP", pounds(balance), report.verdict(), report.from(), today,
                report.monthsSeen(), pounds(report.paid()), pounds(report.credits()),
                pounds(report.interest()), pounds(report.fees()),
                pounds(report.paid() - report.interest() - report.fees()), pounds(report.lowestBalance()),
                report.months().stream()
                        .map(m -> new Month(m.from(), m.until(), pounds(m.paid()), pounds(m.cost()))).toList(),
                rate == null ? null : new Rate(yearly(rate.low()), yearly(rate.high()), rate.charges(), rate.yours()),
                terms,
                report.plans().stream()
                        .map(p -> new Plan(p.kind(), pounds(p.payment()), outcome(p.low()), outcome(p.high()))).toList());
    }

    private static Outcome outcome(CardPayoff.Outcome outcome) {
        return new Outcome(outcome.months(), pounds(outcome.interest()));
    }

    private static BigDecimal pounds(Long pence) {
        return pence == null ? null : BigDecimal.valueOf(pence, 2);
    }

    /** A monthly rate compounded over the year, which is how cards in the UK have to quote it. */
    private static BigDecimal yearly(int ratePpm) {
        return BigDecimal.valueOf((Math.pow(1 + ratePpm / 1_000_000.0, 12) - 1) * 100).setScale(1, RoundingMode.HALF_UP);
    }
}
