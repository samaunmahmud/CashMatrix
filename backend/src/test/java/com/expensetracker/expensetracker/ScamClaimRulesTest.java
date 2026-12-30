package com.expensetracker.expensetracker;

import com.expensetracker.expensetracker.service.BankHolidays;
import com.expensetracker.expensetracker.service.ScamClaimRules;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The claim rules against the worked examples in docs/app-scam/worked-examples.json.
 *
 * <p>That file is produced by tools/app_scam_reference.py, which works the same answers
 * out from scratch: Easter from dateutil, working days from numpy's business-day offset
 * checked against a day-by-day loop, and the thirteen months from relativedelta. None of
 * it shares a line with the code under test, so if this agrees, two independent readings
 * of the rules agree. The front end is held to the same file.
 */
class ScamClaimRulesTest {

    private static final Path EXAMPLES = Path.of("..", "docs", "app-scam", "worked-examples.json");
    private static final ObjectMapper JSON = new ObjectMapper();

    private static JsonNode examples() throws IOException {
        assertThat(EXAMPLES)
                .as("the reference examples should be committed; run tools/app_scam_reference.py --write")
                .exists();
        return JSON.readTree(Files.readString(EXAMPLES));
    }

    static Stream<org.junit.jupiter.params.provider.Arguments> cases() throws IOException {
        return StreamSupport.stream(examples().get("cases").spliterator(), false)
                .map(node -> org.junit.jupiter.params.provider.Arguments.of(node.get("name").asText(), node));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    void matchesTheIndependentReference(String name, JsonNode node) {
        ScamClaimRules.Assessment actual = ScamClaimRules.assess(factsFrom(node));
        JsonNode expected = node.get("expected");

        assertThat(actual.covered()).as("covered").isEqualTo(expected.get("covered").asBoolean());
        assertThat(actual.blockers().stream().map(ScamClaimRules.Blocker::code).toList())
                .as("blockers")
                .containsExactlyElementsOf(stringList(expected.get("blockers")));
        assertThat(actual.lastPayment()).as("lastPayment").isEqualTo(date(expected, "lastPayment"));
        assertThat(actual.claimDeadline()).as("claimDeadline").isEqualTo(date(expected, "claimDeadline"));
        assertThat(actual.daysLeftToClaim()).as("daysLeftToClaim").isEqualTo(expected.get("daysLeftToClaim").asLong());
        assertThat(actual.inTime()).as("inTime").isEqualTo(expected.get("inTime").asBoolean());
        assertThat(actual.maximumPayout()).as("maximumPayout")
                .isEqualByComparingTo(new BigDecimal(expected.get("maximumPayout").asText()));
        assertThat(actual.amountAboveCap()).as("amountAboveCap")
                .isEqualByComparingTo(new BigDecimal(expected.get("amountAboveCap").asText()));
        assertThat(actual.excessThatMayApply()).as("excessThatMayApply")
                .isEqualByComparingTo(new BigDecimal(expected.get("excessThatMayApply").asText()));
        assertThat(actual.reimburseBy()).as("reimburseBy").isEqualTo(date(expected, "reimburseBy"));
        assertThat(actual.outcomeBy()).as("outcomeBy").isEqualTo(date(expected, "outcomeBy"));
    }

    @Test
    void bankHolidaysMatchTheIndependentReference() throws IOException {
        JsonNode years = examples().get("bankHolidays");
        assertThat(years.fieldNames()).toIterable().isNotEmpty();
        years.fieldNames().forEachRemaining(year -> {
            List<LocalDate> expected = stringList(years.get(year)).stream().map(LocalDate::parse).toList();
            assertThat(BankHolidays.forYear(Integer.parseInt(year)))
                    .as("bank holidays in %s", year)
                    .containsExactlyElementsOf(expected);
        });
    }

    @Test
    void everyDerivedHolidayFallsOnAWorkingDayExceptTheEasterOnes() {
        // A substitute day is the point of the rules: no fixed-date holiday should ever
        // be left on a Saturday or a Sunday.
        for (int year = 2024; year <= 2035; year++) {
            for (LocalDate holiday : BankHolidays.forYear(year)) {
                assertThat(holiday.getDayOfWeek())
                        .as("%s should not be at the weekend", holiday)
                        .isNotIn(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY);
            }
        }
    }

    @Test
    void aBankHolidayIsNotAWorkingDay() {
        LocalDate christmas = LocalDate.of(2026, 12, 25);
        assertThat(BankHolidays.isBankHoliday(christmas)).isTrue();
        assertThat(BankHolidays.isBusinessDay(christmas)).isFalse();
        assertThat(BankHolidays.isBusinessDay(LocalDate.of(2026, 12, 23))).isTrue();
    }

    @Test
    void workingDaysSkipTheChristmasShutdown() {
        // 25 and 28 December 2026 are holidays (Christmas Day on a Friday, Boxing Day
        // rolled to the Monday), so five working days from Wednesday the 23rd reaches
        // into January.
        assertThat(BankHolidays.plusBusinessDays(LocalDate.of(2026, 12, 23), 5))
                .isEqualTo(LocalDate.of(2027, 1, 4));
        assertThat(BankHolidays.businessDaysBetween(LocalDate.of(2026, 12, 23), LocalDate.of(2027, 1, 4)))
                .isEqualTo(5);
    }

    @Test
    void workingDaysRefuseToGoBackwards() {
        assertThatThrownBy(() -> BankHolidays.plusBusinessDays(LocalDate.of(2026, 1, 5), -1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void noWorkingDaysLaterIsTheDayItself() {
        LocalDate saturday = LocalDate.of(2026, 5, 2);
        assertThat(saturday.getDayOfWeek()).isEqualTo(DayOfWeek.SATURDAY);
        assertThat(BankHolidays.plusBusinessDays(saturday, 0)).isEqualTo(saturday);
    }

    @Test
    void aClaimNeedsAPaymentAndAnAmount() {
        assertThatThrownBy(() -> facts(List.of(), new BigDecimal("10")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("payment date");
        assertThatThrownBy(() -> facts(List.of(LocalDate.of(2026, 1, 1)), BigDecimal.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("positive amount");
    }

    @Test
    void everyBlockerSaysWhereTheRuleCameFrom() {
        ScamClaimRules.Assessment assessment = ScamClaimRules.assess(new ScamClaimRules.Facts(
                List.of(LocalDate.of(2023, 1, 1)), new BigDecimal("100"),
                ScamClaimRules.Rail.CRYPTOCURRENCY, ScamClaimRules.Claimant.LARGER_BUSINESS,
                ScamClaimRules.Nature.CIVIL_DISPUTE, ScamClaimRules.Destination.OWN_ACCOUNT,
                false, false, LocalDate.of(2026, 1, 1)));
        assertThat(assessment.blockers()).isNotEmpty().allSatisfy(blocker -> {
            assertThat(blocker.code()).isNotBlank();
            assertThat(blocker.reason()).isNotBlank();
            assertThat(blocker.source()).isNotBlank();
        });
    }

    @Test
    void anEarlierPaymentInARunDoesNotBlockTheClaimButIsFlagged() {
        // One payment before the rules began and one after: the claim still stands on the
        // later payment, and the user is told the earlier one needs a different route.
        // The later payment sets the deadline at 20 November 2025, so the claim has to be
        // made before then for this to test the note rather than the time limit.
        ScamClaimRules.Assessment assessment = ScamClaimRules.assess(new ScamClaimRules.Facts(
                List.of(LocalDate.of(2024, 10, 1), LocalDate.of(2024, 10, 20)), new BigDecimal("500"),
                ScamClaimRules.Rail.UK_BANK_TRANSFER, ScamClaimRules.Claimant.INDIVIDUAL,
                ScamClaimRules.Nature.SCAM, ScamClaimRules.Destination.SOMEONE_ELSE,
                false, true, LocalDate.of(2025, 11, 1)));
        assertThat(assessment.inTime()).isTrue();
        assertThat(assessment.covered()).isTrue();
        assertThat(assessment.notes()).anyMatch(note -> note.contains("before 7 October 2024"));
    }

    @Test
    void theExcessComesOffTheCappedFigureNotTheWholeLoss() {
        ScamClaimRules.Assessment assessment = ScamClaimRules.assess(facts(
                List.of(LocalDate.of(2026, 1, 5)), new BigDecimal("120000")));
        assertThat(assessment.maximumPayout()).isEqualByComparingTo("84900");
        assertThat(assessment.amountAboveCap()).isEqualByComparingTo("35000");
    }

    @Test
    void aVulnerableUserPaysNoExcessAndIsToldWhy() {
        ScamClaimRules.Assessment assessment = ScamClaimRules.assess(new ScamClaimRules.Facts(
                List.of(LocalDate.of(2026, 3, 10)), new BigDecimal("4200"),
                ScamClaimRules.Rail.UK_BANK_TRANSFER, ScamClaimRules.Claimant.INDIVIDUAL,
                ScamClaimRules.Nature.SCAM, ScamClaimRules.Destination.SOMEONE_ELSE,
                true, true, LocalDate.of(2026, 3, 16)));
        assertThat(assessment.excessThatMayApply()).isEqualByComparingTo("0");
        assertThat(assessment.maximumPayout()).isEqualByComparingTo("4200");
        assertThat(assessment.notes()).anyMatch(note -> note.contains("gross negligence"));
    }

    @Test
    void theDerivedHolidaysAreNotPresentedAsOfficial() {
        // Nothing has been checked against gov.uk/bank-holidays, so nothing should claim
        // to have been. If someone adds the official list, they should update this.
        assertThat(BankHolidays.verifiedThrough()).isNull();
    }

    private static ScamClaimRules.Facts factsFrom(JsonNode node) {
        return new ScamClaimRules.Facts(
                stringList(node.get("paymentDates")).stream().map(LocalDate::parse).toList(),
                new BigDecimal(node.get("amount").asText()),
                ScamClaimRules.Rail.valueOf(node.get("rail").asText()),
                ScamClaimRules.Claimant.valueOf(node.get("claimant").asText()),
                ScamClaimRules.Nature.valueOf(node.get("nature").asText()),
                ScamClaimRules.Destination.valueOf(node.get("destination").asText()),
                node.get("vulnerable").asBoolean(),
                node.get("sendingFirmCovered").asBoolean(),
                LocalDate.parse(node.get("claimedOn").asText()));
    }

    private static ScamClaimRules.Facts facts(List<LocalDate> dates, BigDecimal amount) {
        return new ScamClaimRules.Facts(dates, amount,
                ScamClaimRules.Rail.UK_BANK_TRANSFER, ScamClaimRules.Claimant.INDIVIDUAL,
                ScamClaimRules.Nature.SCAM, ScamClaimRules.Destination.SOMEONE_ELSE,
                false, true, LocalDate.of(2026, 3, 16));
    }

    private static List<String> stringList(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(node -> values.add(node.asText()));
        return values;
    }

    private static LocalDate date(JsonNode node, String field) {
        return LocalDate.parse(node.get(field).asText());
    }
}
