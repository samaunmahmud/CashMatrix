package com.expensetracker.expensetracker.service;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.Month;
import java.time.temporal.TemporalAdjusters;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.NavigableSet;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Bank holidays in England and Wales, worked out from the rules rather than from a
 * downloaded list, so the app keeps answering correctly in future years.
 *
 * <p>The regular eight are: New Year's Day, Good Friday, Easter Monday, the early May
 * and spring holidays, the summer holiday, Christmas Day and Boxing Day. When one of
 * the fixed-date holidays falls at a weekend it moves to the next working day that is
 * not already a holiday, which is why Christmas and Boxing Day can land on a Monday and
 * a Tuesday.
 *
 * <p><strong>What this cannot know.</strong> Parliament sometimes grants a one-off
 * holiday, or moves one, and no rule predicts that. Those are listed in
 * {@link #ONE_OFF} and have to be added by hand from the official list at
 * <a href="https://www.gov.uk/bank-holidays">gov.uk/bank-holidays</a>. The list below is
 * therefore not a complete record of past holidays, and a date it misses would make a
 * deadline a day or two early. {@link #verifiedThrough()} says how far the derived set
 * has been checked against the official list.
 */
public final class BankHolidays {

    /**
     * Holidays that no rule predicts, and holidays Parliament moved, keyed by the date
     * that is actually a holiday. Empty: the dates in this project's window have not
     * been checked against the official list, so nothing is asserted here. Anything
     * added must be copied from gov.uk/bank-holidays, not guessed.
     */
    private static final Map<LocalDate, String> ONE_OFF = Collections.unmodifiableMap(new LinkedHashMap<>());

    /**
     * Dates the rules below would produce but which were not in fact holidays, because
     * Parliament moved them. Empty, for the same reason as {@link #ONE_OFF}.
     */
    private static final Set<LocalDate> NOT_HELD = Set.of();

    /** The derived set has not been checked against gov.uk for any year yet. */
    private static final Integer VERIFIED_THROUGH = null;

    private static final Map<Integer, NavigableSet<LocalDate>> CACHE = new ConcurrentHashMap<>();

    private BankHolidays() {
    }

    /**
     * The last year whose derived holidays have been checked against the official list,
     * or empty when none have. A caller that needs certainty should refuse to answer
     * beyond it rather than present a derived date as official.
     */
    public static Integer verifiedThrough() {
        return VERIFIED_THROUGH;
    }

    /** Every bank holiday in England and Wales in the given year, earliest first. */
    public static NavigableSet<LocalDate> forYear(int year) {
        return CACHE.computeIfAbsent(year, BankHolidays::derive);
    }

    public static boolean isBankHoliday(LocalDate date) {
        return forYear(date.getYear()).contains(date);
    }

    /** A Saturday, a Sunday or a bank holiday: a day the banks do not count. */
    public static boolean isBusinessDay(LocalDate date) {
        return date.getDayOfWeek() != DayOfWeek.SATURDAY
                && date.getDayOfWeek() != DayOfWeek.SUNDAY
                && !isBankHoliday(date);
    }

    /**
     * The date that is {@code businessDays} working days after {@code from}, counting the
     * day after {@code from} as the first. Day zero is {@code from} itself, even when
     * that is a weekend, because a deadline of "no days" is the moment it was set.
     *
     * @throws IllegalArgumentException if {@code businessDays} is negative
     */
    public static LocalDate plusBusinessDays(LocalDate from, int businessDays) {
        if (businessDays < 0) {
            throw new IllegalArgumentException("businessDays must not be negative: " + businessDays);
        }
        LocalDate date = from;
        int counted = 0;
        while (counted < businessDays) {
            date = date.plusDays(1);
            if (isBusinessDay(date)) {
                counted++;
            }
        }
        return date;
    }

    /** How many working days lie between the two dates, not counting {@code from}. */
    public static int businessDaysBetween(LocalDate from, LocalDate to) {
        if (to.isBefore(from)) {
            return -businessDaysBetween(to, from);
        }
        int count = 0;
        for (LocalDate date = from.plusDays(1); !date.isAfter(to); date = date.plusDays(1)) {
            if (isBusinessDay(date)) {
                count++;
            }
        }
        return count;
    }

    private static NavigableSet<LocalDate> derive(int year) {
        NavigableSet<LocalDate> holidays = new TreeSet<>();

        LocalDate easter = easterSunday(year);
        holidays.add(easter.minusDays(2));
        holidays.add(easter.plusDays(1));
        holidays.add(LocalDate.of(year, Month.MAY, 1).with(TemporalAdjusters.firstInMonth(DayOfWeek.MONDAY)));
        holidays.add(LocalDate.of(year, Month.MAY, 1).with(TemporalAdjusters.lastInMonth(DayOfWeek.MONDAY)));
        holidays.add(LocalDate.of(year, Month.AUGUST, 1).with(TemporalAdjusters.lastInMonth(DayOfWeek.MONDAY)));

        // The fixed-date three roll forward in calendar order, each to the next working
        // day that is still free, so a weekend Christmas pushes Boxing Day along too.
        for (LocalDate fixed : new LocalDate[]{
                LocalDate.of(year, Month.JANUARY, 1),
                LocalDate.of(year, Month.DECEMBER, 25),
                LocalDate.of(year, Month.DECEMBER, 26)}) {
            LocalDate date = fixed;
            while (date.getDayOfWeek() == DayOfWeek.SATURDAY
                    || date.getDayOfWeek() == DayOfWeek.SUNDAY
                    || holidays.contains(date)) {
                date = date.plusDays(1);
            }
            holidays.add(date);
        }

        holidays.removeAll(NOT_HELD);
        ONE_OFF.keySet().stream().filter(date -> date.getYear() == year).forEach(holidays::add);
        return Collections.unmodifiableNavigableSet(holidays);
    }

    /**
     * Easter Sunday by the anonymous Gregorian computus, as set out by Meeus. Valid for
     * any year in the Gregorian calendar.
     */
    static LocalDate easterSunday(int year) {
        int a = year % 19;
        int b = year / 100;
        int c = year % 100;
        int d = b / 4;
        int e = b % 4;
        int f = (b + 8) / 25;
        int g = (b - f + 1) / 3;
        int h = (19 * a + b - d - g + 15) % 30;
        int i = c / 4;
        int k = c % 4;
        int l = (32 + 2 * e + 2 * i - h - k) % 7;
        int m = (a + 11 * h + 22 * l) / 451;
        int month = (h + l - 7 * m + 114) / 31;
        int day = ((h + l - 7 * m + 114) % 31) + 1;
        return LocalDate.of(year, month, day);
    }
}
