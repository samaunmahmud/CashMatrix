package com.expensetracker.expensetracker.service;

import com.expensetracker.expensetracker.model.CalendarEvent;
import com.expensetracker.expensetracker.model.EventType;
import com.expensetracker.expensetracker.model.Recurrence;

import java.time.LocalDate;
import java.util.Optional;

/**
 * Until when a subscription can still be cancelled without paying, or for a refund.
 *
 * UK rules for contracts made on or after 1 January 2027 (Digital Markets, Competition and Consumers Act 2024, part 4,
 * chapter 2) give 14 days to cancel after signing up, and again after a free trial turns into a paid plan and after a
 * renewal for a year. Day 1 is the day after: signed up on 1 January, the last day is 15 January.
 * https://www.gov.uk/government/publications/subscription-contracts (final guidance, 10 December 2026)
 *
 * Some kinds of contract are left out by the law (insurance, broadband, energy...), and goods are counted from their
 * delivery, so what is shown to the user says "usually".
 */
public final class CancelWindows {

    public static final LocalDate RULES_START = LocalDate.of(2027, 1, 1);
    static final int DAYS = 14;

    public enum Kind {
        /** Nothing has been paid yet. */
        TRIAL,
        /** A payment has been taken and can still be undone. */
        COOLING_OFF
    }

    /** `payment` is the first payment to come for a trial, or the one already taken. */
    public record Window(Kind kind, LocalDate payment, LocalDate lastDay) {
    }

    private CancelWindows() {
    }

    static boolean newRulesApply(CalendarEvent event) {
        return event.getJoinedOn() != null && !event.getJoinedOn().isBefore(RULES_START);
    }

    public static Optional<Window> open(CalendarEvent event, LocalDate today) {
        LocalDate joined = event.getJoinedOn();
        LocalDate firstPayment = event.getStartDate();
        if (event.getType() != EventType.SUBSCRIPTION || !event.getRecurrence().isRecurring()
                || joined == null || today.isBefore(joined)) {
            return Optional.empty();
        }
        if (today.isBefore(firstPayment)) {
            return Optional.of(new Window(Kind.TRIAL, firstPayment, firstPayment.minusDays(1)));
        }
        if (!newRulesApply(event)) {
            return Optional.empty();
        }
        // The first payment follows signing up or a trial. After that, only a renewal for a year opens a new window.
        LocalDate payment = event.getRecurrence() == Recurrence.YEARLY
                ? lastYearlyPayment(firstPayment, today) : firstPayment;
        LocalDate lastDay = payment.plusDays(DAYS);
        return today.isAfter(lastDay) ? Optional.empty() : Optional.of(new Window(Kind.COOLING_OFF, payment, lastDay));
    }

    private static LocalDate lastYearlyPayment(LocalDate first, LocalDate today) {
        long years = today.getYear() - first.getYear();
        LocalDate thisYear = Recurrence.YEARLY.occurrence(first, years);
        return thisYear.isAfter(today) ? Recurrence.YEARLY.occurrence(first, years - 1) : thisYear;
    }
}
