package com.expensetracker.expensetracker.service.trough;

import com.expensetracker.expensetracker.service.trough.BillShift.Move;
import com.expensetracker.expensetracker.service.trough.DailySpending.Observed;
import com.expensetracker.expensetracker.service.trough.DailySpending.Spend;
import com.expensetracker.expensetracker.service.trough.TroughRisk.Change;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

class BillShiftTest {

    private static final LocalDate TODAY = LocalDate.parse("2026-12-24");
    private static final LocalDate PAYDAY = LocalDate.parse("2027-01-25");

    /** Somebody paid monthly whose bills all land before payday: the month balances, the gap does not. */
    private static Observed spending() {
        List<Spend> spends = new ArrayList<>();
        Random random = new Random(11);
        for (int day = 0; day < 90; day++) {
            if (random.nextDouble() < 0.55) {
                spends.add(new Spend(TODAY.minusDays(90 - day), 5 + random.nextInt(35)));
            }
        }
        return DailySpending.observe(spends, TODAY.minusDays(90), TODAY.minusDays(1));
    }

    private static final List<Change> BILLS = List.of(
            new Change(LocalDate.parse("2027-01-02"), "Rent", -850),
            new Change(LocalDate.parse("2027-01-08"), "Car insurance", -95),
            new Change(LocalDate.parse("2027-01-12"), "Mobile", -28),
            new Change(LocalDate.parse("2027-01-15"), "Gym membership", -42),
            new Change(LocalDate.parse("2027-01-18"), "Streaming", -16),
            new Change(PAYDAY, "Salary", 2100));

    private static List<Move> options() {
        return BillShift.options(1500, BILLS, spending(), TODAY, PAYDAY.plusDays(3), PAYDAY, 2026);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Rent", "Flat rent", "Mortgage", "Car loan", "Loan repayment", "Council tax",
            "HMRC", "Credit card", "Child maintenance"})
    void theBillsNobodyWillMoveAreNamedAsFixedRatherThanQuietlyRankedLast(String name) {
        // A landlord and a lender will not move a date because it suits a cash-flow chart.
        // Suggesting it would waste an afternoon and make the rest of the advice look silly.
        assertThat(BillShift.movable(name)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Car insurance", "Mobile", "Gym membership", "Netflix", "Broadband", "Energy"})
    void theBillsSomebodyCanUsuallyJustAskToHaveMovedAreOfferedAsMovable(String name) {
        assertThat(BillShift.movable(name)).isTrue();
    }

    @Test
    void aBillWithNoNameIsNotOfferedAsSomethingToMove() {
        assertThat(BillShift.movable(null)).isFalse();
        assertThat(BillShift.movable("  ")).isFalse();
    }

    @Test
    void theMovesAreOrderedByHowMuchTheyHelp() {
        List<Move> moves = options();

        assertThat(moves).isNotEmpty();
        assertThat(moves).isSortedAccordingTo((a, b) -> Double.compare(b.helps(), a.helps()));
    }

    @Test
    void movingTheBillThatTipsItOverTakesNearlyAllOfTheRiskAway() {
        Move insurance = options().stream().filter(move -> move.name().equals("Car insurance")).findFirst().orElseThrow();

        assertThat(insurance.chanceThen()).isLessThan(insurance.chanceNow());
        assertThat(insurance.shareOfRisk()).isGreaterThan(0.9);
        assertThat(insurance.worthSuggesting()).isTrue();
        assertThat(insurance.moveTo()).isEqualTo(PAYDAY.plusDays(1));
    }

    @Test
    void theRentIsReportedButNeverSuggested() {
        Move rent = options().stream().filter(move -> move.name().equals("Rent")).findFirst().orElseThrow();

        // Moving it would help most of all, which is exactly why it has to be shown and refused
        // rather than silently dropped: the figure explains where the trouble comes from.
        assertThat(rent.helps()).isGreaterThan(0);
        assertThat(rent.movable()).isFalse();
        assertThat(rent.worthSuggesting()).isFalse();
    }

    @Test
    void aMoveThatBarelyHelpsIsNotSuggested() {
        Move streaming = options().stream().filter(move -> move.name().equals("Streaming")).findFirst().orElseThrow();

        assertThat(streaming.movable()).isTrue();
        assertThat(streaming.shareOfRisk()).isLessThan(0.5);
        assertThat(streaming.worthSuggesting()).isFalse();
    }

    @Test
    void theBarScalesWithTheRiskThatIsThereRatherThanBeingAFixedNumberOfPoints() {
        // A fixed bar of ten points cannot be cleared when the risk is eight, so a move taking it
        // from 7.9% to 0.1% would be dropped — which is the move most worth making.
        Move small = new Move("Mobile", 28, TODAY, PAYDAY, 0.079, 0.001, 50, true);

        assertThat(small.helps()).isLessThan(10);
        assertThat(small.worthSuggesting()).isTrue();
    }

    @Test
    void nothingIsSuggestedWhenThereIsNoRiskToTakeAway() {
        List<Move> moves = BillShift.options(50_000, BILLS, spending(), TODAY, PAYDAY.plusDays(3), PAYDAY, 2026);

        assertThat(moves).isEmpty();
    }

    @Test
    void nothingIsSuggestedWithoutAPaydayToMoveBillsPast() {
        List<Move> moves = BillShift.options(1500, BILLS, spending(), TODAY, PAYDAY.plusDays(3), null, 2026);

        assertThat(moves).isEmpty();
    }

    @Test
    void incomeIsNeverOfferedAsSomethingToMove() {
        assertThat(options()).noneMatch(move -> move.name().equals("Salary"));
    }

    @Test
    void theBeforeAndAfterUseTheSameSeedSoTheDifferenceIsTheMoveAndNotTheDice() {
        List<Move> first = options();
        List<Move> second = options();

        assertThat(first).isEqualTo(second);
        assertThat(first).allSatisfy(move -> assertThat(move.chanceNow()).isEqualTo(first.getFirst().chanceNow()));
    }
}
