package com.expensetracker.expensetracker;

import com.expensetracker.expensetracker.service.ChangeBreakdown;
import com.expensetracker.expensetracker.service.ChangeBreakdown.Cause;
import com.expensetracker.expensetracker.service.ChangeBreakdown.Period;
import com.expensetracker.expensetracker.service.ChangeBreakdown.Split;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The arithmetic behind "why your spending changed", on its own. */
class ChangeBreakdownTest {

    private static Period period(int payments, String total) {
        return new Period(payments, new BigDecimal(total));
    }

    private static Split split(Period before, Period after) {
        return ChangeBreakdown.split("Groceries", before, after, null);
    }

    @Test
    void splitsAChangeIntoPayingMoreOftenAndPayingMoreEachTime() {
        // Four shops at £55 became five at £61.85: one more shop, and £6.85 more a shop.
        Split split = split(period(4, "220.00"), period(5, "309.25"));

        assertThat(split.change()).isEqualByComparingTo("89.25");
        // (5 − 4) × (55.00 + 61.85)/2 = 58.425
        assertThat(split.howOften()).isEqualByComparingTo("58.43");
        assertThat(split.howMuch()).isEqualByComparingTo("30.82");
        assertThat(split.explains()).isTrue();
        assertThat(split.cause()).isEqualTo(Cause.HOW_OFTEN);
    }

    @Test
    void handlesTheTwoCausesPullingAgainstEachOther() {
        // Half as many journeys, but each half as much again: spending falls, and saying only "transport is
        // down £17.60" hides that every journey got 50% dearer.
        Split split = split(period(4, "72.00"), period(2, "54.40"));

        assertThat(split.change()).isEqualByComparingTo("-17.60");
        assertThat(split.howOften()).isEqualByComparingTo("-45.20"); // (2−4) × (18.00+27.20)/2
        assertThat(split.howMuch()).isEqualByComparingTo("27.60");   // (27.20−18.00) × (4+2)/2
        assertThat(split.explains()).isTrue();
        assertThat(split.cause()).isEqualTo(Cause.BOTH);
    }

    @Test
    void callsItHowMuchWhenTheNumberOfPaymentsDidNotMove() {
        Split split = split(period(2, "75.00"), period(2, "98.75"));

        assertThat(split.howOften()).isEqualByComparingTo("0.00");
        assertThat(split.howMuch()).isEqualByComparingTo("23.75");
        assertThat(split.cause()).isEqualTo(Cause.HOW_MUCH);
        assertThat(split.dominantShare()).isEqualByComparingTo("1.0000");
    }

    @Test
    void treatsACategoryWithNothingToCompareAgainstAsStartedOrStopped() {
        Split started = split(period(0, "0.00"), period(1, "310.00"));
        assertThat(started.cause()).isEqualTo(Cause.STARTED);
        assertThat(started.howOften()).isEqualByComparingTo("310.00");
        assertThat(started.howMuch()).isEqualByComparingTo("0.00");
        assertThat(started.explains()).isTrue();

        Split stopped = split(period(1, "32.00"), period(0, "0.00"));
        assertThat(stopped.cause()).isEqualTo(Cause.STOPPED);
        assertThat(stopped.howOften()).isEqualByComparingTo("-32.00");
        assertThat(stopped.explains()).isTrue();

        Split neither = split(period(0, "0.00"), period(0, "0.00"));
        assertThat(neither.cause()).isEqualTo(Cause.UNCHANGED);
        assertThat(neither.dominantShare()).isNull();
    }

    @Test
    void theTwoEffectsAlwaysAddUpToTheChange() {
        // The one property the whole thing rests on: a split that does not account for the change it is
        // explaining is worse than no split. Checked across the awkward shapes as well as the ordinary ones.
        Random random = new Random(20261226L);
        for (int i = 0; i < 20_000; i++) {
            int paymentsBefore = random.nextInt(40);
            int paymentsAfter = random.nextInt(40);
            Period before = period(paymentsBefore,
                    paymentsBefore == 0 ? "0.00" : new BigDecimal(random.nextInt(500_000)).movePointLeft(2).toPlainString());
            Period after = period(paymentsAfter,
                    paymentsAfter == 0 ? "0.00" : new BigDecimal(random.nextInt(500_000)).movePointLeft(2).toPlainString());

            Split split = ChangeBreakdown.split("Anything", before, after, null);
            assertThat(split.explains())
                    .describedAs("%d payments of %s became %d of %s", paymentsBefore, before.total(),
                            paymentsAfter, after.total())
                    .isTrue();
            assertThat(split.change()).isEqualByComparingTo(after.total().subtract(before.total()));
        }
    }

    @Test
    void measuresTheUsualSwingAsTheMedianMonthToMonthMove() {
        // Changes of 10, 20 and 30: the median is 20, and one wild month does not drag it.
        List<BigDecimal> totals = amounts("100", "110", "130", "160");
        assertThat(ChangeBreakdown.usualSwing(totals)).isEqualByComparingTo("20.00");

        List<BigDecimal> withAnOutlier = amounts("100", "110", "130", "160", "900");
        assertThat(ChangeBreakdown.usualSwing(withAnOutlier)).isEqualByComparingTo("25.00");
    }

    @Test
    void hasNoUsualSwingUntilThereIsEnoughHistory() {
        assertThat(ChangeBreakdown.usualSwing(amounts("100", "110"))).isNull();
        assertThat(ChangeBreakdown.usualSwing(null)).isNull();
        assertThat(ChangeBreakdown.usualSwing(amounts("100", "110", "130"))).isNotNull();
    }

    @Test
    void flagsAChangeOnlyWhenItIsBiggerThanTheCategorysOwnWobble() {
        Period before = period(4, "200.00");
        Period after = period(4, "230.00");

        assertThat(ChangeBreakdown.split("Groceries", before, after, new BigDecimal("15.00")).unusual()).isTrue();
        assertThat(ChangeBreakdown.split("Groceries", before, after, new BigDecimal("40.00")).unusual()).isFalse();
        // Exactly the usual swing is not unusual: it is, by definition, usual.
        assertThat(ChangeBreakdown.split("Groceries", before, after, new BigDecimal("30.00")).unusual()).isFalse();
        assertThat(ChangeBreakdown.split("Groceries", before, after, null).unusual()).isFalse();
    }

    @Test
    void refusesNonsenseRatherThanReportingIt() {
        assertThatThrownBy(() -> new Period(-1, BigDecimal.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("negative");
        assertThatThrownBy(() -> new Period(1, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static List<BigDecimal> amounts(String... values) {
        List<BigDecimal> amounts = new ArrayList<>();
        for (String value : values) amounts.add(new BigDecimal(value));
        return amounts;
    }
}
