package com.expensetracker.expensetracker.service.trough;

import com.expensetracker.expensetracker.service.trough.DailySpending.Observed;
import com.expensetracker.expensetracker.service.trough.DailySpending.Spend;
import com.expensetracker.expensetracker.service.trough.TroughRisk.Change;
import com.expensetracker.expensetracker.service.trough.TroughRisk.Risk;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * The interval maths is checked against statsmodels and the quantiles against numpy, to ten decimal
 * places. The simulation itself is checked a different way, which is the only honest way to check
 * one: by giving it inputs whose answer is known without simulating, and requiring it to agree.
 */
class TroughRiskTest {

    private static final LocalDate TODAY = LocalDate.parse("2026-12-24");

    /** A record with exactly the same spend every day: nothing is left to chance. */
    private static Observed flat(double perDay, int days) {
        List<Spend> spends = new ArrayList<>();
        for (int day = 0; day < days; day++) {
            spends.add(new Spend(TODAY.minusDays(days - day), perDay));
        }
        return DailySpending.observe(spends, TODAY.minusDays(days), TODAY.minusDays(1));
    }

    private static Observed varied(long seed, int days) {
        List<Spend> spends = new ArrayList<>();
        Random random = new Random(seed);
        for (int day = 0; day < days; day++) {
            if (random.nextDouble() < 0.55) {
                spends.add(new Spend(TODAY.minusDays(days - day), 5 + random.nextInt(35)));
            }
        }
        return DailySpending.observe(spends, TODAY.minusDays(days), TODAY.minusDays(1));
    }

    @Test
    void aRecordWithNoVariationGivesExactlyTheArithmeticAnswer() {
        // £10 a day for 30 days out of £500 leaves £200, and there is no spread to report because
        // there is nothing to vary. A simulation that cannot reproduce the certain case is wrong.
        Risk risk = TroughRisk.assess(500, List.of(), flat(10, 60), TODAY, TODAY.plusDays(30), 42);

        assertThat(risk.middleTrough()).isCloseTo(200.0, within(1e-9));
        assertThat(risk.badTrough()).isCloseTo(200.0, within(1e-9));
        assertThat(risk.goodTrough()).isCloseTo(200.0, within(1e-9));
        assertThat(risk.chanceUnder()).isZero();
    }

    @Test
    void theSameQuestionGivesTheSameAnswerTwice() {
        // A figure about somebody's money should not move between page loads.
        Observed observed = varied(7, 90);

        Risk first = TroughRisk.assess(400, List.of(), observed, TODAY, TODAY.plusDays(28), 99);
        Risk second = TroughRisk.assess(400, List.of(), observed, TODAY, TODAY.plusDays(28), 99);

        assertThat(first).isEqualTo(second);
    }

    @Test
    void aKnownBillBiggerThanTheBalanceIsCertainRatherThanLikely() {
        // Nothing was drawn from a hat here: £100 less a £200 bill is £-100, every time.
        Observed nothing = DailySpending.observe(List.of(), TODAY.minusDays(60), TODAY.minusDays(1));

        Risk risk = TroughRisk.assess(100, List.of(new Change(TODAY.plusDays(5), "Rent", -200)),
                nothing, TODAY, TODAY.plusDays(30), 42);

        assertThat(risk.certain()).isTrue();
        assertThat(risk.chanceUnder()).isEqualTo(1);
        assertThat(risk.middleTrough()).isCloseTo(-100.0, within(1e-9));
        assertThat(risk.firstUnderDay()).isEqualTo(TODAY.plusDays(5));
        assertThat(risk.runs()).isZero();
    }

    @Test
    void anEmptySpendingRecordIsReportedAsCertainRatherThanDressedUpWithAnIntervalRoundIt() {
        Observed nothing = DailySpending.observe(List.of(), TODAY.minusDays(60), TODAY.minusDays(1));

        Risk risk = TroughRisk.assess(1000, List.of(new Change(TODAY.plusDays(3), "Rent", -400)),
                nothing, TODAY, TODAY.plusDays(30), 42);

        assertThat(risk.certain()).isTrue();
        assertThat(risk.chanceUnder()).isZero();
        assertThat(risk.middleTrough()).isCloseTo(600.0, within(1e-9));
    }

    @Test
    void aRecordTooShortToDrawFromFallsBackToTheCertainLineRatherThanGuessing() {
        Risk risk = TroughRisk.assess(1000, List.of(), flat(10, 20), TODAY, TODAY.plusDays(30), 42);

        assertThat(risk.certain()).isTrue();
        // The short record is not used at all, so the balance only moves on known bills.
        assertThat(risk.middleTrough()).isCloseTo(1000.0, within(1e-9));
    }

    @Test
    void theBadCaseIsMeaningfullyWorseThanTheMiddleWhenSpendingVaries() {
        // This is the whole reason the feature exists. A single line drawn through the average is
        // beaten about half the time, and somebody reading it cannot tell how much worse it gets.
        Observed observed = varied(7, 90);

        Risk risk = TroughRisk.assess(400, List.of(), observed, TODAY, TODAY.plusDays(28), 99);

        assertThat(risk.badTrough()).isLessThan(risk.middleTrough());
        assertThat(risk.goodTrough()).isGreaterThan(risk.middleTrough());
        // The mean-line forecast lands near the middle run, which is the point: it is the middle,
        // not the worst, and it is reported as though it were the answer.
        assertThat(400 - observed.mean() * 28).isCloseTo(risk.middleTrough(), within(40.0));
    }

    @Test
    void theIntervalRoundTheChanceNarrowsAsMoreRunsAgree() {
        // Checked against statsmodels' Wilson interval to ten decimal places.
        assertThat(TroughRisk.wilson(3322, 4000)[0]).isCloseTo(0.8185570216, within(1e-10));
        assertThat(TroughRisk.wilson(3322, 4000)[1]).isCloseTo(0.8418087864, within(1e-10));
        assertThat(TroughRisk.wilson(0, 4000)[1]).isCloseTo(0.0009594433, within(1e-10));
        assertThat(TroughRisk.wilson(4000, 4000)[0]).isCloseTo(0.9990405567, within(1e-10));
    }

    @Test
    void theEndsOfTheIntervalAreExactRatherThanASpeckAwayFromIt() {
        // Subtracting two nearly equal numbers leaves a speck instead of nothing, and a chance shown
        // as 0.00000000000001% is no better than a wrong one.
        assertThat(TroughRisk.wilson(0, 4000)[0]).isZero();
        assertThat(TroughRisk.wilson(4000, 4000)[1]).isEqualTo(1.0);
    }

    @Test
    void anIntervalOnNoTrialsAtAllAdmitsItKnowsNothing() {
        assertThat(TroughRisk.wilson(0, 0)).containsExactly(0.0, 1.0);
    }

    @Test
    void quantilesInterpolateBetweenTheTwoEitherSide() {
        // numpy.percentile's default method, checked against it: p95 of 1..5 is 4.8, not 5.
        double[] sorted = {1, 2, 3, 4, 5};

        assertThat(TroughRisk.quantile(sorted, 0)).isEqualTo(1);
        assertThat(TroughRisk.quantile(sorted, 0.25)).isEqualTo(2);
        assertThat(TroughRisk.quantile(sorted, 0.50)).isEqualTo(3);
        assertThat(TroughRisk.quantile(sorted, 0.95)).isCloseTo(4.8, within(1e-12));
        assertThat(TroughRisk.quantile(sorted, 1)).isEqualTo(5);
    }

    @Test
    void aQuantileOfNothingIsNotANumberRatherThanZero() {
        assertThat(TroughRisk.quantile(new double[0], 0.5)).isNaN();
        assertThat(TroughRisk.quantile(new double[]{7}, 0.95)).isEqualTo(7);
    }

    @Test
    void incomeArrivingLiftsTheBalanceOnItsOwnDayAndNotBefore() {
        Risk withoutPay = TroughRisk.assess(100, List.of(new Change(TODAY.plusDays(10), "Rent", -300)),
                flat(0, 60), TODAY, TODAY.plusDays(20), 1);
        Risk withPay = TroughRisk.assess(100, List.of(new Change(TODAY.plusDays(10), "Rent", -300),
                new Change(TODAY.plusDays(5), "Salary", 1000)), flat(0, 60), TODAY, TODAY.plusDays(20), 1);

        assertThat(withoutPay.chanceUnder()).isEqualTo(1);
        assertThat(withPay.chanceUnder()).isZero();
    }

    @Test
    void aWindowWithNoDaysInItReportsTodaysBalanceAndNothingElse() {
        Risk risk = TroughRisk.assess(250, List.of(), flat(10, 60), TODAY, TODAY, 42);

        assertThat(risk.middleTrough()).isEqualTo(250);
        assertThat(risk.certain()).isTrue();
        assertThat(risk.firstUnderDay()).isNull();
    }

    @Test
    void aSmallChanceIsNotWorthFrighteningSomebodyWith() {
        Risk tiny = new Risk(0.02, 0.01, 0.04, 100, -5, 200, TODAY, TODAY, 4000, false);
        Risk real = new Risk(0.22, 0.20, 0.24, 40, -180, 150, TODAY, TODAY, 4000, false);

        assertThat(tiny.worthSaying()).isFalse();
        assertThat(real.worthSaying()).isTrue();
    }
}
