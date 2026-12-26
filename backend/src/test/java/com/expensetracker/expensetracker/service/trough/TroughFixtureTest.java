package com.expensetracker.expensetracker.service.trough;

import com.expensetracker.expensetracker.service.trough.DailySpending.Observed;
import com.expensetracker.expensetracker.service.trough.DailySpending.Spend;
import com.expensetracker.expensetracker.service.trough.TroughRisk.Change;
import com.expensetracker.expensetracker.service.trough.TroughRisk.Risk;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.InputStream;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * The deterministic half of the trough forecast, against the same fixture {@code trough.test.js}
 * reads, so the two ports cannot drift on the parts that must agree exactly.
 *
 * <p>Only the deterministic half is shared, and deliberately so. Java's random generator and the
 * browser's are different generators, so the simulated percentages agree only to within Monte
 * Carlo error; pinning them to each other would be claiming an agreement that does not exist. The
 * fixture's expected values came from numpy and statsmodels, not from either implementation.
 */
class TroughFixtureTest {

    private static JsonNode example() {
        try (InputStream file = TroughFixtureTest.class.getResourceAsStream("/trough-example.json")) {
            return JsonMapper.builder().build().readTree(file);
        } catch (Exception cannotRead) {
            throw new IllegalStateException("trough-example.json is missing", cannotRead);
        }
    }

    @TestFactory
    Stream<DynamicTest> theQuantilesMatchNumpy() {
        JsonNode node = example().get("quantiles");
        double[] sorted = new double[node.get("sorted").size()];
        for (int i = 0; i < sorted.length; i++) {
            sorted[i] = node.get("sorted").get(i).asDouble();
        }
        List<DynamicTest> tests = new ArrayList<>();
        for (JsonNode one : node.get("cases")) {
            double share = one.get("share").asDouble();
            tests.add(DynamicTest.dynamicTest("p" + share, () ->
                    assertThat(TroughRisk.quantile(sorted, share)).isCloseTo(one.get("value").asDouble(), within(1e-12))));
        }
        return tests.stream();
    }

    @TestFactory
    Stream<DynamicTest> theIntervalsMatchStatsmodels() {
        List<DynamicTest> tests = new ArrayList<>();
        for (JsonNode one : example().get("wilson").get("cases")) {
            int hits = one.get("hits").asInt();
            int trials = one.get("trials").asInt();
            tests.add(DynamicTest.dynamicTest(hits + "/" + trials, () -> {
                double[] interval = TroughRisk.wilson(hits, trials);
                assertThat(interval[0]).isCloseTo(one.get("low").asDouble(), within(1e-10));
                assertThat(interval[1]).isCloseTo(one.get("high").asDouble(), within(1e-10));
                if (one.has("lowIsExactlyZero")) {
                    assertThat(interval[0]).isZero();
                }
                if (one.has("highIsExactlyOne")) {
                    assertThat(interval[1]).isEqualTo(1.0);
                }
            }));
        }
        return tests.stream();
    }

    @Test
    void totallingSpendingIntoDaysMatchesTheFixture() {
        JsonNode node = example().get("observe");
        List<Spend> spends = new ArrayList<>();
        for (JsonNode spend : node.get("spends")) {
            spends.add(new Spend(LocalDate.parse(spend.get("on").asString()), spend.get("amount").asDouble()));
        }

        Observed observed = DailySpending.observe(spends,
                LocalDate.parse(node.get("from").asString()), LocalDate.parse(node.get("to").asString()));

        double[] expected = new double[node.get("perDay").size()];
        for (int i = 0; i < expected.length; i++) {
            expected[i] = node.get("perDay").get(i).asDouble();
        }
        assertThat(observed.perDay()).containsExactly(expected);
        assertThat(observed.mean()).isCloseTo(node.get("mean").asDouble(), within(1e-9));
        assertThat(observed.median()).isCloseTo(node.get("median").asDouble(), within(1e-9));
        assertThat(observed.quiet()).isEqualTo(node.get("quiet").asInt());
    }

    @TestFactory
    Stream<DynamicTest> theBillsNobodyWillMoveMatchTheFixture() {
        JsonNode node = example().get("movable");
        List<DynamicTest> tests = new ArrayList<>();
        for (JsonNode name : node.get("fixed")) {
            tests.add(DynamicTest.dynamicTest(name.asString() + " is fixed", () ->
                    assertThat(BillShift.movable(name.asString())).isFalse()));
        }
        for (JsonNode name : node.get("movable")) {
            tests.add(DynamicTest.dynamicTest(name.asString() + " can be asked to move", () ->
                    assertThat(BillShift.movable(name.asString())).isTrue()));
        }
        return tests.stream();
    }

    @Test
    void theCertainCaseMatchesTheFixture() {
        JsonNode node = example().get("certain");
        List<Change> changes = new ArrayList<>();
        for (JsonNode change : node.get("changes")) {
            changes.add(new Change(LocalDate.parse(change.get("on").asString()),
                    change.get("name").asString(), change.get("amount").asDouble()));
        }
        LocalDate from = LocalDate.parse(node.get("from").asString());
        Observed nothing = DailySpending.observe(List.of(), from.minusDays(100), from.minusDays(1));

        Risk risk = TroughRisk.assess(node.get("balance").asDouble(), changes, nothing,
                from, LocalDate.parse(node.get("to").asString()), 42);

        assertThat(risk.certain()).isEqualTo(node.get("certain").asBoolean());
        assertThat(risk.chanceUnder()).isCloseTo(node.get("chanceUnder").asDouble(), within(1e-12));
        assertThat(risk.middleTrough()).isCloseTo(node.get("middleTrough").asDouble(), within(1e-9));
        assertThat(risk.firstUnderDay()).isEqualTo(LocalDate.parse(node.get("firstUnderDay").asString()));
        assertThat(risk.runs()).isEqualTo(node.get("runs").asInt());
    }
}
