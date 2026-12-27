package com.expensetracker.expensetracker.service.cards;

import com.expensetracker.expensetracker.service.cards.CardLine.Kind;
import com.expensetracker.expensetracker.service.cards.CardPayoff.Outcome;
import com.expensetracker.expensetracker.service.cards.CardPayoff.Plan;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Where a credit card's payments went over eighteen months: off the debt, or on the cost of having it.
 *
 * <p>The test is the FCA's, from CONC 6.7.27R. A card is in persistent debt when, over the last
 * eighteen months, the payments made "comprise a lower amount in principal than in interest, fees and
 * charges", unless the balance was under £200 at any point. A lender has to run it every month but
 * only has to say anything once the eighteen months are up; the same sum can be done from a bank feed.
 *
 * <p>Plain Java, no Spring and no database. Money is in whole pence.
 */
public final class CardCost {

    static final int WINDOW_MONTHS = 18;
    static final long SMALL_BALANCE = 200_00;
    /** CONC 6.7.33G(2): the time to clear a balance should usually be three to four years. This is the shorter end. */
    static final int REASONABLE_MONTHS = 36;

    private static final int RATE_CHARGES = 6;
    private static final int RATE_CHARGES_NEEDED = 3;
    private static final int USUAL_MONTHS = 6;
    /** 10% a month is over 200% a year. Beyond that the record has a hole in it, not a very dear card. */
    private static final long MAX_RATE = 100_000;

    private CardCost() {
    }

    public enum Verdict {
        /** Payments went more on cost than on the debt, whichever way unlabelled credits are counted. */
        PERSISTENT,
        NOT_PERSISTENT,
        /** The record supports either answer: an unlabelled credit, or a balance the bank did not give. */
        CANNOT_TELL,
        /** It would be, but the balance dipped under £200, and the rule leaves those out. */
        SMALL_BALANCE,
        /** Less than eighteen months of record. The rule has no answer for a shorter one. */
        TOO_SOON,
        /** No interest or fees to be seen. */
        NO_COST
    }

    /** One of the eighteen months: after {@code from}, up to and including {@code until}. */
    public record Month(LocalDate from, LocalDate until, long paid, long cost) {
    }

    /** Parts per million a month. Low and high differ because the charges on record do. */
    public record Rate(int low, int high, int charges, boolean yours) {
    }

    public enum PlanKind { MINIMUM, SAME_EVERY_MONTH, USUAL, LEAVES_PERSISTENT_DEBT, THREE_YEARS, YOURS }

    /**
     * @param payment the monthly payment; for MINIMUM only the first, because it falls from there
     * @param low     what happens at the lowest rate, {@code high} at the highest
     */
    public record PlanResult(PlanKind kind, long payment, Outcome low, Outcome high) {
    }

    /** @param ratePpm null to work it out from the interest charged; @param payment null for none */
    public record Terms(Integer ratePpm, int basisPoints, long floor, Long payment) {
    }

    /**
     * @param paid          money that was certainly a payment
     * @param credits       money back that might have been a payment or a refund
     * @param lowestBalance the lowest the balance closed at in the window, null when it cannot be worked out
     * @param rate          null when the charges do not show one
     */
    public record Report(Verdict verdict, LocalDate from, int monthsSeen, long paid, long credits,
                         long interest, long fees, Long lowestBalance, List<Month> months,
                         Rate rate, List<PlanResult> plans) {
    }

    /** @param balance what is owed now, or null when the bank did not say */
    public static Report report(List<CardLine> lines, Long balance, LocalDate today, Terms terms) {
        LocalDate from = today.minusMonths(WINDOW_MONTHS);
        LocalDate earliest = lines.stream().map(CardLine::on).min(Comparator.naturalOrder()).orElse(today);

        long paid = 0;
        long credits = 0;
        long interest = 0;
        long fees = 0;
        for (CardLine line : lines) {
            if (!line.on().isAfter(from) || line.on().isAfter(today)) continue;
            switch (line.kind()) {
                case PAYMENT -> paid -= line.pence();
                case CREDIT -> credits -= line.pence();
                case INTEREST -> interest += line.pence();
                case FEE -> fees += line.pence();
                case SPENDING -> { }
            }
        }

        List<Month> months = months(lines, today);
        int monthsSeen = (int) months.stream().filter(month -> !month.from().isBefore(earliest)).count();
        Long lowest = balance == null ? null : lowestBalance(lines, balance, from, today);
        Verdict verdict = verdict(monthsSeen, paid, credits, interest + fees, lowest);
        Rate rate = terms.ratePpm() != null
                ? new Rate(terms.ratePpm(), terms.ratePpm(), 0, true)
                : balance == null ? null : rateCharged(lines, balance, today);
        List<PlanResult> plans = rate == null || balance == null || balance <= 0
                ? List.of() : plans(balance, rate, terms, usualPayment(months));
        return new Report(verdict, from, monthsSeen, paid, credits, interest, fees, lowest, months, rate, plans);
    }

    /**
     * Payments cover the cost first, so what came off the debt is payments less cost, and that is
     * less than the cost exactly when payments are less than twice it.
     *
     * <p>The FCA's own review (EP26/1, November 2026) found lenders disagreeing about how a refund
     * counts here. So it is worked out both ways, and there is only a verdict when both agree.
     */
    private static Verdict verdict(int monthsSeen, long paid, long credits, long cost, Long lowest) {
        if (cost <= 0) return Verdict.NO_COST;
        if (monthsSeen < WINDOW_MONTHS) return Verdict.TOO_SOON;
        if (paid >= 2 * cost) return Verdict.NOT_PERSISTENT;
        if (lowest != null && lowest < SMALL_BALANCE) return Verdict.SMALL_BALANCE;
        if (lowest == null || paid + credits >= 2 * cost) return Verdict.CANNOT_TELL;
        return Verdict.PERSISTENT;
    }

    private static List<Month> months(List<CardLine> lines, LocalDate today) {
        List<Month> months = new ArrayList<>();
        for (int back = WINDOW_MONTHS; back > 0; back--) {
            // Counted back from today each time. Stepping a month at a time from the 31st would
            // lose the 31st for good at the first February.
            LocalDate from = today.minusMonths(back);
            LocalDate until = today.minusMonths(back - 1L);
            long paid = 0;
            long cost = 0;
            for (CardLine line : lines) {
                if (!line.on().isAfter(from) || line.on().isAfter(until)) continue;
                if (line.isCost()) cost += line.pence();
                else if (line.kind() == Kind.PAYMENT) paid -= line.pence();
            }
            months.add(new Month(from, until, paid, cost));
        }
        return months;
    }

    /** What was owed at the end of a day: today's balance with everything since taken back off. */
    private static long closing(List<CardLine> lines, long balance, LocalDate day) {
        return balance - lines.stream().filter(line -> line.on().isAfter(day)).mapToLong(CardLine::pence).sum();
    }

    private static long lowestBalance(List<CardLine> lines, long balance, LocalDate from, LocalDate today) {
        // The balance only moves on a day with something on it, so those days and the first are enough.
        long lowest = closing(lines, balance, from);
        for (CardLine line : lines) {
            if (line.on().isAfter(from) && !line.on().isAfter(today)) {
                lowest = Math.min(lowest, closing(lines, balance, line.on()));
            }
        }
        return lowest;
    }

    /**
     * The monthly rate the interest charges imply: each one over the balance it was charged on.
     *
     * <p>A feed never carries the card's rate. Part of a balance can be interest-free and a rate can
     * change, so the last few charges give a range, not a figure, and too few give nothing.
     */
    private static Rate rateCharged(List<CardLine> lines, long balance, LocalDate today) {
        TreeMap<LocalDate, Long> charged = new TreeMap<>();
        for (CardLine line : lines) {
            if (line.kind() == Kind.INTEREST && !line.on().isAfter(today)) {
                charged.merge(line.on(), line.pence(), Long::sum);
            }
        }
        List<Long> rates = new ArrayList<>();
        LocalDate previous = null;
        for (Map.Entry<LocalDate, Long> charge : charged.entrySet()) {
            LocalDate start = previous;
            previous = charge.getKey();
            if (start == null) continue;
            long days = ChronoUnit.DAYS.between(start, charge.getKey());
            // Anything else is a missing statement or a correction, and would give a made-up rate.
            if (days < 20 || days > 45) continue;
            long penceDays = 0;
            for (LocalDate day = start; day.isBefore(charge.getKey()); day = day.plusDays(1)) {
                penceDays += Math.max(0, closing(lines, balance, day));
            }
            if (penceDays == 0 || charge.getValue() <= 0) continue;
            // Interest per pound per day, times the 365/12 days in an average month.
            long rate = CardPayoff.share(charge.getValue(), 365_000_000L, 12 * penceDays);
            if (rate > 0 && rate <= MAX_RATE) rates.add(rate);
        }
        List<Long> recent = rates.subList(Math.max(0, rates.size() - RATE_CHARGES), rates.size());
        if (recent.size() < RATE_CHARGES_NEEDED) return null;
        return new Rate(recent.stream().min(Long::compare).orElseThrow().intValue(),
                recent.stream().max(Long::compare).orElseThrow().intValue(), recent.size(), false);
    }

    /** The middle one of the last six months' payments, so one big month does not pass for a habit. */
    private static long usualPayment(List<Month> months) {
        List<Long> paid = months.subList(months.size() - USUAL_MONTHS, months.size()).stream()
                .map(Month::paid).sorted().toList();
        return Math.max(0, Math.floorDiv(paid.get(2) + paid.get(3), 2L));
    }

    private static List<PlanResult> plans(long balance, Rate rate, Terms terms, long usual) {
        List<PlanResult> plans = new ArrayList<>();
        Plan minimum = new Plan(true, 0, terms.basisPoints(), terms.floor());
        long first = minimum.due(balance, CardPayoff.share(balance, rate.high(), 1_000_000));
        plans.add(result(PlanKind.MINIMUM, first, minimum, balance, rate));
        // Payments are worked out at the highest rate, so they are still enough at any lower one.
        long rounded = (first + 99) / 100 * 100;
        plans.add(result(PlanKind.SAME_EVERY_MONTH, rounded, Plan.fixed(rounded), balance, rate));
        if (usual > 0) plans.add(result(PlanKind.USUAL, usual, Plan.fixed(usual), balance, rate));
        long leaves = CardPayoff.smallestPayment(balance, rate.high(),
                payment -> CardPayoff.leavesPersistentDebt(balance, rate.high(), payment));
        // Nought when there is no interest: nothing to leave, so nothing to suggest.
        if (leaves > 0) plans.add(result(PlanKind.LEAVES_PERSISTENT_DEBT, leaves, Plan.fixed(leaves), balance, rate));
        long clears = CardPayoff.smallestPayment(balance, rate.high(),
                payment -> CardPayoff.clearsWithin(balance, rate.high(), payment, REASONABLE_MONTHS));
        plans.add(result(PlanKind.THREE_YEARS, clears, Plan.fixed(clears), balance, rate));
        if (terms.payment() != null) {
            plans.add(result(PlanKind.YOURS, terms.payment(), Plan.fixed(terms.payment()), balance, rate));
        }
        return plans;
    }

    private static PlanResult result(PlanKind kind, long payment, Plan plan, long balance, Rate rate) {
        return new PlanResult(kind, payment,
                CardPayoff.run(balance, rate.low(), plan), CardPayoff.run(balance, rate.high(), plan));
    }
}
