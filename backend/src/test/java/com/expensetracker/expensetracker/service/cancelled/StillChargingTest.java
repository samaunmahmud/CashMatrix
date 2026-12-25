package com.expensetracker.expensetracker.service.cancelled;

import com.expensetracker.expensetracker.service.cancelled.StillCharging.Cancellation;
import com.expensetracker.expensetracker.service.cancelled.StillCharging.Charge;
import com.expensetracker.expensetracker.service.cancelled.StillCharging.Judged;
import com.expensetracker.expensetracker.service.cancelled.StillCharging.Report;
import com.expensetracker.expensetracker.service.cancelled.StillCharging.Subscription;
import com.expensetracker.expensetracker.service.cancelled.StillCharging.Verdict;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class StillChargingTest {

    /** Streaming and software take the month up front. */
    private static final Subscription STREAMING = new Subscription("Streamflix", 12.99, 30, true);

    /** A gym bills for the month just gone. */
    private static final Subscription GYM = new Subscription("Gym", 39.00, 30, false);

    private static Charge charge(String on, double amount) {
        return new Charge(LocalDate.parse(on), amount, "STREAMFLIX LTD");
    }

    private static Cancellation cancelled(String on) {
        return new Cancellation(LocalDate.parse(on), null, "cancelled online");
    }

    @Test
    void aChargeForTimeEntirelyAfterCancellingIsTheWrongOne() {
        Report report = StillCharging.read(STREAMING, cancelled("2027-03-20"),
                List.of(charge("2027-04-13", 12.99), charge("2027-05-13", 12.99)));

        assertThat(report.wrongCount()).isEqualTo(2);
        assertThat(report.owed()).isCloseTo(25.98, within(1e-9));
        assertThat(report.charges()).allMatch(Judged::wrong);
        assertThat(report.summary()).contains("for time entirely after you cancelled");
    }

    @Test
    void theSameChargeIsOwedOrNotDependingOnWhichEndOfThePeriodItPaysFor() {
        // This is the distinction the whole class rests on, and nothing in the amounts reveals it.
        // Billed for the month just gone, a charge on the day you cancel pays for a month you used.
        Report arrears = StillCharging.read(GYM, cancelled("2027-03-31"), List.of(new Charge(LocalDate.parse("2027-03-31"), 39.00, "GYM")));

        assertThat(arrears.charges()).singleElement()
                .extracting(Judged::verdict).isEqualTo(Verdict.FOR_TIME_YOU_USED);
        assertThat(arrears.owed()).isZero();
        assertThat(arrears.summary()).contains("pays for time you used");

        // Billed up front, the same charge on the same day buys a month nobody will use.
        Subscription inAdvance = new Subscription("Gym", 39.00, 30, true);
        Report advance = StillCharging.read(inAdvance, cancelled("2027-03-25"), List.of(new Charge(LocalDate.parse("2027-03-31"), 39.00, "GYM")));

        assertThat(advance.charges()).singleElement()
                .extracting(Judged::verdict).isEqualTo(Verdict.AFTER_CANCELLING);
    }

    @Test
    void aPeriodStraddlingTheCancellationIsWorthAskingRatherThanDecided() {
        // Part of it was used and part was not, and what is owed is a fraction nobody here can
        // settle: it depends on terms this has never seen.
        Report report = StillCharging.read(GYM, cancelled("2027-03-15"),
                List.of(new Charge(LocalDate.parse("2027-03-31"), 39.00, "GYM")));

        Judged only = report.charges().get(0);
        assertThat(only.verdict()).isEqualTo(Verdict.WORTH_ASKING);
        assertThat(only.why()).contains("14 of those 30 days were used");
        assertThat(only.why()).contains("depends on their terms");
        assertThat(report.owed()).isZero();
        assertThat(report.arguable()).isCloseTo(39.00, within(1e-9));
    }

    @Test
    void aRenewalWithinDaysOfCancellingIsAQuestionRatherThanAnAccusation() {
        // Cancellations take a few days to work through a billing system. Calling this theft would
        // get somebody dismissed and teach them to ignore the next flag.
        Report report = StillCharging.read(STREAMING, cancelled("2027-03-12"), List.of(charge("2027-03-14", 12.99)));

        assertThat(report.charges().get(0).verdict()).isEqualTo(Verdict.WORTH_ASKING);
        assertThat(report.charges().get(0).why()).contains("Landed 2 days after you cancelled");
        assertThat(report.wrongCount()).isZero();
    }

    @Test
    void theGreyWindowHasAnEdgeAndChargesPastItAreNotArguable() {
        Report inside = StillCharging.read(STREAMING, cancelled("2027-03-01"), List.of(charge("2027-03-06", 12.99)));
        Report outside = StillCharging.read(STREAMING, cancelled("2027-03-01"), List.of(charge("2027-03-07", 12.99)));

        assertThat(inside.charges().get(0).verdict()).isEqualTo(Verdict.WORTH_ASKING);
        assertThat(outside.charges().get(0).verdict()).isEqualTo(Verdict.AFTER_CANCELLING);
    }

    @Test
    void theFinalChargeSomebodyWasToldToExpectIsNotCountedAgainstThem() {
        Report report = StillCharging.read(STREAMING,
                new Cancellation(LocalDate.parse("2027-03-20"), 12.99, "they said one more would go out"),
                List.of(charge("2027-03-28", 12.99), charge("2027-04-28", 12.99)));

        assertThat(report.charges().get(0).verdict()).isEqualTo(Verdict.FINAL_AS_AGREED);
        // Only the first one: being told to expect a final charge is not a standing permission.
        assertThat(report.charges().get(1).verdict()).isEqualTo(Verdict.AFTER_CANCELLING);
        assertThat(report.owed()).isCloseTo(12.99, within(1e-9));
    }

    @Test
    void aFinalChargeOfADifferentAmountIsNotTheOneThatWasAgreed() {
        Report report = StillCharging.read(STREAMING,
                new Cancellation(LocalDate.parse("2027-03-20"), 5.00, "they said a fiver"),
                List.of(charge("2027-04-28", 12.99)));

        assertThat(report.charges().get(0).verdict()).isEqualTo(Verdict.AFTER_CANCELLING);
    }

    @Test
    void nothingComingOutIsReportedAsTheRightOutcomeRatherThanAsSilence() {
        Report report = StillCharging.read(STREAMING, cancelled("2027-03-20"), List.of());

        assertThat(report.charges()).isEmpty();
        assertThat(report.summary()).contains("That is what should happen");
    }

    @Test
    void chargesFromBeforeTheCancellationAreNotItsBusiness() {
        Report report = StillCharging.read(STREAMING, cancelled("2027-03-20"),
                List.of(charge("2027-02-14", 12.99), charge("2027-03-14", 12.99)));

        assertThat(report.charges()).isEmpty();
    }

    @Test
    void somethingElseFromTheSameShopIsNotThisSubscription() {
        Report report = StillCharging.read(STREAMING, cancelled("2027-03-20"),
                List.of(new Charge(LocalDate.parse("2027-04-13"), 4.50, "SOME OTHER SHOP")));

        assertThat(report.charges()).isEmpty();
    }

    @Test
    void aChargeIsMatchedByItsNameEvenWhenThePriceHasChanged() {
        // A price rise is not a reason to stop watching a subscription somebody has cancelled.
        Report report = StillCharging.read(STREAMING, cancelled("2027-03-20"),
                List.of(new Charge(LocalDate.parse("2027-04-13"), 15.99, "STREAMFLIX LTD")));

        assertThat(report.charges()).hasSize(1);
        assertThat(report.owed()).isCloseTo(15.99, within(1e-9));
    }

    @Test
    void aFewPenceEitherWayIsStillTheSameSubscription() {
        Report report = StillCharging.read(STREAMING, cancelled("2027-03-20"),
                List.of(new Charge(LocalDate.parse("2027-04-13"), 13.00, "DIFFERENT NAME")));

        assertThat(report.charges()).hasSize(1);
    }

    @Test
    void chargesComeBackOldestFirstWhateverOrderTheyArrivedIn() {
        Report report = StillCharging.read(STREAMING, cancelled("2027-03-20"),
                List.of(charge("2027-05-13", 12.99), charge("2027-04-13", 12.99)));

        assertThat(report.charges()).extracting(judged -> judged.charge().on())
                .containsExactly(LocalDate.parse("2027-04-13"), LocalDate.parse("2027-05-13"));
    }

    @Test
    void whatIsPlainlyWrongAndWhatIsArguableAreCountedSeparately() {
        // They are different asks. Adding them together would turn a firm claim into a vague one.
        Report report = StillCharging.read(STREAMING, cancelled("2027-03-12"),
                List.of(charge("2027-03-14", 12.99), charge("2027-04-14", 12.99)));

        assertThat(report.arguable()).isCloseTo(12.99, within(1e-9));
        assertThat(report.owed()).isCloseTo(12.99, within(1e-9));
        assertThat(report.summary()).contains("worth asking about");
        assertThat(report.summary()).contains("for time entirely after you cancelled");
    }

    @Test
    void everyReportSaysWhatItCannotTellYou() {
        Report report = StillCharging.read(STREAMING, cancelled("2027-03-20"), List.of(charge("2027-04-13", 12.99)));

        assertThat(report.limitation()).contains("whether the money moved and not whether it was owed");
        assertThat(report.limitation()).contains("taken from what you told us rather than worked out");
        assertThat(report.limitation()).contains("not a finding against them");
    }

    @Test
    void everyChargeCarriesItsReasoningSoItCanBeCheckedRatherThanTrusted() {
        Report report = StillCharging.read(STREAMING, cancelled("2027-03-20"), List.of(charge("2027-04-13", 12.99)));

        assertThat(report.charges().get(0).why()).contains("2027-04-13 to 2027-05-13");
        assertThat(report.charges().get(0).coversFrom()).isEqualTo(LocalDate.parse("2027-04-13"));
        assertThat(report.charges().get(0).coversUntil()).isEqualTo(LocalDate.parse("2027-05-13"));
    }
}
