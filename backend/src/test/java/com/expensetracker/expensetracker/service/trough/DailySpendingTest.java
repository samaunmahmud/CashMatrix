package com.expensetracker.expensetracker.service.trough;

import com.expensetracker.expensetracker.service.trough.DailySpending.Observed;
import com.expensetracker.expensetracker.service.trough.DailySpending.Spend;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.random.RandomGeneratorFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class DailySpendingTest {

    private static final LocalDate START = LocalDate.parse("2026-01-01");

    @Test
    void theDaysWithNothingOnThemAreCountedBecauseTheyAreThePoint() {
        // Somebody who buys something on two days in five does not spend every day. Averaging only
        // the days they spent on would predict a trough that never arrives.
        List<Spend> spends = List.of(new Spend(START, 50), new Spend(START.plusDays(4), 50));

        Observed observed = DailySpending.observe(spends, START, START.plusDays(4));

        assertThat(observed.days()).isEqualTo(5);
        assertThat(observed.quiet()).isEqualTo(3);
        assertThat(observed.mean()).isCloseTo(20.0, within(1e-9));
        assertThat(observed.median()).isZero();
        assertThat(observed.perDay()).containsExactly(50, 0, 0, 0, 50);
    }

    @Test
    void severalChargesOnOneDayAreAddedTogether() {
        List<Spend> spends = List.of(new Spend(START, 12.50), new Spend(START, 7.25), new Spend(START, 0.25));

        assertThat(DailySpending.observe(spends, START, START).perDay()).containsExactly(20.0);
    }

    @Test
    void spendingOutsideTheWindowIsLeftOut() {
        List<Spend> spends = List.of(new Spend(START.minusDays(1), 999), new Spend(START, 10), new Spend(START.plusDays(5), 999));

        assertThat(DailySpending.observe(spends, START, START.plusDays(2)).perDay()).containsExactly(10, 0, 0);
    }

    @Test
    void aRefundDoesNotCountAsNegativeSpending() {
        // Money coming back is income as far as the balance goes, and letting it subtract here
        // would quietly cancel out a real day's spending.
        List<Spend> withRefund = List.of(new Spend(START, 30), new Spend(START.plusDays(1), -40),
                new Spend(START.plusDays(2), 10));

        assertThat(DailySpending.observe(withRefund, START, START.plusDays(2)).perDay())
                .containsExactly(30, 0, 10);
    }

    @Test
    void aRecordHoldingNothingButARefundIsNoRecordAtAll() {
        assertThat(DailySpending.observe(List.of(new Spend(START, -40)), START, START).days()).isZero();
    }

    @Test
    void theWindowIsCutBackToTheDaySpendingActuallyStarts() {
        // Asking for 120 days of record from an account that has 30 would otherwise pad the other
        // 90 with zeros, saying the person spent nothing for three months. That is worse than no
        // record: it drags the average down, and it lets a handful of real days be drawn over and
        // over as though they were the whole pattern.
        List<Spend> spends = new ArrayList<>();
        for (int day = 0; day < 30; day++) {
            spends.add(new Spend(START.plusDays(90 + day), 20));
        }

        Observed observed = DailySpending.observe(spends, START, START.plusDays(119));

        assertThat(observed.days()).isEqualTo(30);
        assertThat(observed.from()).isEqualTo(START.plusDays(90));
        assertThat(observed.quiet()).isZero();
        assertThat(observed.mean()).isCloseTo(20.0, within(1e-9));
        // Padded to 120 days the mean would have read 5, a quarter of the truth.
        assertThat(observed.enough()).isTrue();
    }

    @Test
    void aQuietDayInsideTheRecordIsStillRealAndStillCounted() {
        // Only the stretch before anything was spent is dropped. A day in the middle with nothing
        // on it is a day the person did not spend, which is exactly what the forecast needs.
        List<Spend> spends = List.of(new Spend(START.plusDays(2), 20), new Spend(START.plusDays(8), 20));

        Observed observed = DailySpending.observe(spends, START, START.plusDays(9));

        assertThat(observed.from()).isEqualTo(START.plusDays(2));
        assertThat(observed.days()).isEqualTo(8);
        assertThat(observed.quiet()).isEqualTo(6);
    }

    @Test
    void aLongWindowHoldingAlmostNoPurchasesIsNotEnoughEither() {
        // Four months with four purchases in it passes any test of length and carries almost no
        // information. Resampling weeks out of it draws the same handful of days over and over, and
        // the one-in-twenty case comes out of one large purchase appearing several times in a run.
        List<Spend> sparse = List.of(new Spend(START, 200), new Spend(START.plusDays(30), 200),
                new Spend(START.plusDays(60), 200), new Spend(START.plusDays(90), 200));

        Observed observed = DailySpending.observe(sparse, START, START.plusDays(119));

        assertThat(observed.days()).isEqualTo(120);
        assertThat(observed.spendingDays()).isEqualTo(4);
        assertThat(observed.enough()).isFalse();
    }

    @Test
    void aShortRecordSaysSoRatherThanBeingUsedAnyway() {
        List<Spend> spends = new ArrayList<>();
        for (int day = 0; day < 20; day++) {
            spends.add(new Spend(START.plusDays(day), 10));
        }

        assertThat(DailySpending.observe(spends, START, START.plusDays(19)).enough()).isFalse();
        assertThat(DailySpending.observe(spends, START, START.plusDays(27)).enough()).isTrue();
    }

    @Test
    void resamplingKeepsTheWeeklyShapeByTakingWholeWeeks() {
        // A record where every Monday is 70 and every other day is 0. Drawing one day at a time
        // would give runs with no Monday in them at all; drawing weeks cannot.
        double[] perDay = new double[28];
        for (int day = 0; day < 28; day += 7) {
            perDay[day] = 70;
        }

        double[] path = DailySpending.resample(perDay, 28, RandomGeneratorFactory.of("L64X128MixRandom").create(1));

        assertThat(Arrays.stream(path).sum()).isEqualTo(4 * 70.0);
        assertThat(Arrays.stream(path).filter(amount -> amount > 0).count()).isEqualTo(4);
    }

    @Test
    void resamplingWrapsRoundSoTheNewestDaysAreDrawnAsOftenAsTheRest() {
        // Without wrapping, a block starting near the end of the record would run out, and the last
        // few days would appear in fewer runs than the first few.
        double[] perDay = new double[30];
        perDay[29] = 100;

        int appearances = 0;
        for (int seed = 0; seed < 200; seed++) {
            double[] path = DailySpending.resample(perDay, 7, RandomGeneratorFactory.of("L64X128MixRandom").create(seed));
            if (Arrays.stream(path).anyMatch(amount -> amount == 100)) {
                appearances++;
            }
        }

        assertThat(appearances).isGreaterThan(20);
    }

    @Test
    void anEmptyRecordResamplesToNothingRatherThanFailing() {
        assertThat(DailySpending.resample(new double[0], 10, RandomGeneratorFactory.of("L64X128MixRandom").create(1)))
                .containsOnly(0.0);
    }

    @Test
    void aWindowThatRunsBackwardsIsEmptyRatherThanAnError() {
        assertThat(DailySpending.observe(List.of(), START.plusDays(5), START).days()).isZero();
    }
}
