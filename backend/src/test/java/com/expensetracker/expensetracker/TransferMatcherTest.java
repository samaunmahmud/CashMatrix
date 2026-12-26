package com.expensetracker.expensetracker;

import com.expensetracker.expensetracker.service.transfers.TransferMatcher;
import com.expensetracker.expensetracker.service.transfers.TransferMatcher.Confidence;
import com.expensetracker.expensetracker.service.transfers.TransferMatcher.Leg;
import com.expensetracker.expensetracker.service.transfers.TransferMatcher.Pair;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The matcher on its own, against the same cases as the Python reference in
 * {@code tools/transfer_matching_reference.py}.
 *
 * <p>The fixtures live in {@code docs/transfers/} outside both the Java and the
 * Python, so neither owns a copy that could quietly drift from the other. The
 * reference solves each group with scipy's Hungarian solver and a brute-force
 * search; this class must get the same answers.
 */
class TransferMatcherTest {

    private static final Path FIXTURES = Path.of("..", "docs", "transfers");

    @Test
    void agreesWithTheReferenceOnTheWorkedExample() throws IOException {
        int pairs = checkFixture("worked-example.json");
        assertThat(pairs).as("the worked example should contain pairs to check").isGreaterThan(4);
    }

    @Test
    void agreesWithTheReferenceOnFourHundredRandomCases() throws IOException {
        int pairs = checkFixture("random-cases.json");
        assertThat(pairs).as("the random corpus should contain plenty of pairs").isGreaterThan(50);
    }

    /** @return how many pairs were checked */
    private int checkFixture(String file) throws IOException {
        JsonNode doc = new ObjectMapper().readTree(Files.readString(FIXTURES.resolve(file)));
        int checked = 0;
        for (JsonNode testCase : doc.get("cases")) {
            List<Leg> legs = new ArrayList<>();
            for (JsonNode leg : testCase.get("legs")) {
                legs.add(new Leg(
                        leg.get("id").asLong(),
                        leg.get("accountId").asLong(),
                        leg.path("accountType").asText("depository"),
                        leg.path("currency").asText("GBP"),
                        new BigDecimal(leg.get("amount").asText()),
                        LocalDate.parse(leg.get("date").asText()),
                        leg.path("category").isNull() ? null : leg.path("category").asText(null)));
            }

            List<String> expected = new ArrayList<>();
            for (JsonNode pair : testCase.get("pairs")) {
                expected.add(describe(pair.get("outgoingId").asLong(), pair.get("incomingId").asLong(),
                        pair.get("gapDays").asInt(), pair.get("points").asInt(),
                        pair.get("confidence").asText(), pair.get("ambiguous").asBoolean(),
                        pair.get("linked").asBoolean()));
                checked++;
            }

            List<String> actual = TransferMatcher.match(legs).stream().map(TransferMatcherTest::describe).toList();
            assertThat(actual).as("case %s", testCase.get("name").asText()).isEqualTo(expected);
        }
        return checked;
    }

    private static String describe(Pair pair) {
        return describe(pair.outgoingId(), pair.incomingId(), pair.gapDays(), pair.points(),
                pair.confidence().name(), pair.ambiguous(), pair.linked());
    }

    private static String describe(long out, long in, int gap, int points, String confidence,
                                   boolean ambiguous, boolean linked) {
        return "%d->%d gap=%d points=%d %s%s%s".formatted(
                out, in, gap, points, confidence, ambiguous ? " ambiguous" : "", linked ? " linked" : "");
    }

    // ---- behaviour the fixtures describe, spelled out in Java as well ----

    @Test
    void linksASweepIntoSavingsWithoutAsking() {
        List<Pair> pairs = TransferMatcher.match(List.of(
                leg(1, 1, "500.00", "2026-03-01", "TRANSFER_OUT_SAVINGS"),
                leg(2, 2, "-500.00", "2026-03-01", "TRANSFER_IN_SAVINGS")));

        assertThat(pairs).hasSize(1);
        assertThat(pairs.get(0).linked()).isTrue();
        assertThat(pairs.get(0).confidence()).isEqualTo(Confidence.HIGH);
    }

    @Test
    void onlyAsksAboutAPairItIsNotSureOf() {
        // Nothing but the amount and the date to go on: offered, not decided.
        List<Pair> pairs = TransferMatcher.match(List.of(
                leg(1, 1, "120.00", "2026-03-06", null),
                leg(2, 2, "-120.00", "2026-03-07", null)));

        assertThat(pairs).hasSize(1);
        assertThat(pairs.get(0).linked()).isFalse();
        assertThat(pairs.get(0).confidence()).isEqualTo(Confidence.LOW);
    }

    @Test
    void doesNotPairARefundWithTheSpendingItRefunds() {
        assertThat(TransferMatcher.match(List.of(
                leg(1, 1, "45.00", "2026-03-01", null),
                leg(2, 1, "-45.00", "2026-03-02", null))))
                .as("both legs are in the same account, so no money moved between accounts")
                .isEmpty();
    }

    @Test
    void doesNotPairAcrossCurrencies() {
        assertThat(TransferMatcher.match(List.of(
                new Leg(1, 1, "depository", "GBP", new BigDecimal("200.00"),
                        LocalDate.parse("2026-03-01"), "TRANSFER_OUT_SAVINGS"),
                new Leg(2, 2, "depository", "EUR", new BigDecimal("-200.00"),
                        LocalDate.parse("2026-03-01"), "TRANSFER_IN_SAVINGS"))))
                .isEmpty();
    }

    @Test
    void doesNotPairAmountsThatAreNotExactlyEqual() {
        assertThat(TransferMatcher.match(List.of(
                leg(1, 1, "100.00", "2026-03-01", "TRANSFER_OUT_WIRE"),
                leg(2, 2, "-99.50", "2026-03-01", "TRANSFER_IN_WIRE"))))
                .as("a fee taken on the way leaves two different amounts, which this does not try to guess at")
                .isEmpty();
    }

    @Test
    void treatsTheSameMoneyWrittenWithDifferentTrailingZerosAsEqual() {
        assertThat(TransferMatcher.match(List.of(
                leg(1, 1, "500.0", "2026-03-01", "TRANSFER_OUT_SAVINGS"),
                leg(2, 2, "-500.000", "2026-03-01", "TRANSFER_IN_SAVINGS"))))
                .hasSize(1);
    }

    @Test
    void refusesToGuessBetweenTwoEquallyGoodCandidates() {
        List<Pair> pairs = TransferMatcher.match(List.of(
                leg(1, 1, "100.00", "2026-03-04", null),
                leg(2, 1, "100.00", "2026-03-04", null),
                leg(3, 2, "-100.00", "2026-03-04", null)));

        assertThat(pairs).hasSize(1);
        assertThat(pairs.get(0).ambiguous()).isTrue();
        assertThat(pairs.get(0).linked()).as("an arbitrary choice is never made silently").isFalse();
    }

    @Test
    void prefersTheNearerDateWhenTwoLegsCouldMatch() {
        List<Pair> pairs = TransferMatcher.match(List.of(
                leg(1, 1, "100.00", "2026-03-03", null),
                leg(2, 1, "100.00", "2026-03-04", null),
                leg(3, 2, "-100.00", "2026-03-04", null)));

        assertThat(pairs).hasSize(1);
        assertThat(pairs.get(0).outgoingId()).isEqualTo(2);
        assertThat(pairs.get(0).ambiguous()).isFalse();
    }

    @Test
    void stopsAtTheEdgeOfTheWindow() {
        assertThat(TransferMatcher.match(List.of(
                leg(1, 1, "80.00", "2026-03-01", "TRANSFER_OUT_SAVINGS"),
                leg(2, 2, "-80.00", "2026-03-05", "TRANSFER_IN_SAVINGS"))))
                .as("four days apart is inside the window")
                .hasSize(1);

        assertThat(TransferMatcher.match(List.of(
                leg(1, 1, "80.00", "2026-03-01", "TRANSFER_OUT_SAVINGS"),
                leg(2, 2, "-80.00", "2026-03-06", "TRANSFER_IN_SAVINGS"))))
                .as("five is not")
                .isEmpty();
    }

    @Test
    void givesTheSameAnswerWhateverOrderTheLegsArriveIn() {
        List<Leg> legs = new ArrayList<>(List.of(
                leg(1, 1, "100.00", "2026-03-01", null),
                leg(2, 2, "-100.00", "2026-03-02", null),
                leg(3, 1, "100.00", "2026-03-02", null),
                leg(4, 3, "-100.00", "2026-03-03", null),
                leg(5, 2, "100.00", "2026-03-04", null),
                leg(6, 3, "-100.00", "2026-03-04", null)));
        List<String> first = TransferMatcher.match(legs).stream().map(TransferMatcherTest::describe).toList();

        for (int i = 0; i < 20; i++) {
            Collections.shuffle(legs, new java.util.Random(i));
            assertThat(TransferMatcher.match(legs).stream().map(TransferMatcherTest::describe).toList())
                    .as("shuffle %d", i)
                    .isEqualTo(first);
        }
    }

    @Test
    void neverUsesOneTransactionInTwoPairs() {
        List<Pair> pairs = TransferMatcher.match(List.of(
                leg(1, 1, "75.00", "2026-03-01", null),
                leg(2, 2, "-75.00", "2026-03-01", null),
                leg(3, 3, "-75.00", "2026-03-01", null)));

        assertThat(pairs).hasSize(1);
        List<Long> used = new ArrayList<>();
        pairs.forEach(p -> {
            used.add(p.outgoingId());
            used.add(p.incomingId());
        });
        assertThat(used).doesNotHaveDuplicates();
    }

    private static Leg leg(long id, long account, String amount, String date, String category) {
        return new Leg(id, account, "depository", "GBP", new BigDecimal(amount), LocalDate.parse(date), category);
    }
}
