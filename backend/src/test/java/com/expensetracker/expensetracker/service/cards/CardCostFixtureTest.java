package com.expensetracker.expensetracker.service.cards;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The card sums against answers worked out by {@code tools/card_cost_reference.py}, which was written
 * from the definitions. {@code frontend/src/cardCost.test.js} reads the same files.
 */
class CardCostFixtureTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @TestFactory
    Stream<DynamicTest> agreesWithTheReference() {
        return Stream.of("worked-example.json", "random-cases.json").flatMap(file -> {
            JsonNode cases = JSON.readTree(Path.of("..", "docs", "card-cost", file).toFile());
            assertThat(cases.size()).isGreaterThan(20);
            List<DynamicTest> tests = new ArrayList<>();
            for (JsonNode one : cases) {
                tests.add(DynamicTest.dynamicTest(one.get("name").asString(), () -> {
                    JsonNode actual = JSON.valueToTree(report(one));
                    assertThat(actual).isEqualTo(JSON.readTree(JSON.writeValueAsString(one.get("expected"))));
                }));
            }
            return tests.stream();
        });
    }

    private static JsonNode report(JsonNode one) {
        List<CardLine> lines = new ArrayList<>();
        for (JsonNode line : one.get("lines")) {
            lines.add(new CardLine(LocalDate.parse(line.get(0).asString()), line.get(1).asLong(), line.get(2).asString(),
                    line.get(3).isNull() ? null : line.get(3).asString(), line.get(4).asBoolean()));
        }
        JsonNode terms = one.get("terms");
        CardCost.Report report = CardCost.report(lines, number(one.get("balance")), LocalDate.parse(one.get("today").asString()),
                new CardCost.Terms(terms.get("ratePpm").isNull() ? null : terms.get("ratePpm").asInt(),
                        terms.get("basisPoints").asInt(), terms.get("floor").asLong(), number(terms.get("payment"))));
        // Through text and back, so a long and an int holding the same number compare as equal.
        return JSON.readTree(JSON.writeValueAsString(report));
    }

    private static Long number(JsonNode node) {
        return node.isNull() ? null : node.asLong();
    }
}
