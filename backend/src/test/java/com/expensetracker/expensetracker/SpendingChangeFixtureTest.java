package com.expensetracker.expensetracker;

import com.expensetracker.expensetracker.service.ChangeBreakdown;
import com.expensetracker.expensetracker.service.ChangeBreakdown.Period;
import com.expensetracker.expensetracker.service.ChangeBreakdown.Split;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.Reader;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Holds the breakdown to the worked example in `docs/spending-change/`, whose figures come from
 * `tools/spending_change_reference.py` rather than from this code. The reference works both effects out
 * directly from the published formulae, where {@link ChangeBreakdown} takes the second as the remainder of the
 * first, so the two arrive at the same numbers by different routes. CI reruns the script on every push.
 *
 * <p>The example is a CSV of transactions rather than pre-aggregated totals, so this also pins the rules about
 * what counts: money arriving is not spending, and a category is the same category whatever its capitals.
 */
class SpendingChangeFixtureTest {

    private static final Path FOLDER = Path.of("..", "docs", "spending-change");
    private static final Properties EXPECTED = load();

    @Test
    void breaksTheWorkedExampleDownTheWayTheReferenceDoes() {
        List<Split> splits = splits();

        assertThat(splits).hasSize(Integer.parseInt(EXPECTED.getProperty("categories.count")));
        for (int i = 0; i < splits.size(); i++) {
            Split split = splits.get(i);
            String key = "categories." + i;
            assertThat(split.category()).describedAs("%s category", key).isEqualTo(EXPECTED.getProperty(key + ".category"));
            assertThat(split.before().payments()).isEqualTo(Integer.parseInt(EXPECTED.getProperty(key + ".paymentsBefore")));
            assertThat(split.before().total()).isEqualByComparingTo(EXPECTED.getProperty(key + ".totalBefore"));
            assertThat(split.after().payments()).isEqualTo(Integer.parseInt(EXPECTED.getProperty(key + ".paymentsAfter")));
            assertThat(split.after().total()).isEqualByComparingTo(EXPECTED.getProperty(key + ".totalAfter"));
            assertThat(split.change()).describedAs("%s change", key).isEqualByComparingTo(EXPECTED.getProperty(key + ".change"));
            assertThat(split.howOften()).describedAs("%s howOften", key).isEqualByComparingTo(EXPECTED.getProperty(key + ".howOften"));
            assertThat(split.howMuch()).describedAs("%s howMuch", key).isEqualByComparingTo(EXPECTED.getProperty(key + ".howMuch"));
            assertThat(split.cause().name()).describedAs("%s cause", key).isEqualTo(EXPECTED.getProperty(key + ".cause"));

            String swing = EXPECTED.getProperty(key + ".usualSwing");
            if ("none".equals(swing)) {
                assertThat(split.usualSwing()).describedAs("%s usualSwing", key).isNull();
            } else {
                assertThat(split.usualSwing()).describedAs("%s usualSwing", key).isEqualByComparingTo(swing);
            }
            assertThat(split.unusual()).describedAs("%s unusual", key)
                    .isEqualTo(Boolean.parseBoolean(EXPECTED.getProperty(key + ".unusual")));
        }
    }

    @Test
    void theEffectsAccountForTheWholeChangeAcrossEveryCategory() {
        List<Split> splits = splits();
        BigDecimal change = BigDecimal.ZERO;
        BigDecimal howOften = BigDecimal.ZERO;
        BigDecimal howMuch = BigDecimal.ZERO;
        for (Split split : splits) {
            assertThat(split.explains()).describedAs("%s reconciles", split.category()).isTrue();
            change = change.add(split.change());
            howOften = howOften.add(split.howOften());
            howMuch = howMuch.add(split.howMuch());
        }

        assertThat(change).isEqualByComparingTo(EXPECTED.getProperty("totals.change"));
        assertThat(howOften).isEqualByComparingTo(EXPECTED.getProperty("totals.howOften"));
        assertThat(howMuch).isEqualByComparingTo(EXPECTED.getProperty("totals.howMuch"));
        assertThat(howOften.add(howMuch)).isEqualByComparingTo(change);
    }

    /** The example worked through, in the order the reference puts it: biggest movement first. */
    private static List<Split> splits() {
        YearMonth before = YearMonth.parse(EXPECTED.getProperty("before"));
        YearMonth after = YearMonth.parse(EXPECTED.getProperty("after"));

        Map<String, Map<YearMonth, int[]>> counts = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        Map<String, Map<YearMonth, BigDecimal>> totals = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Map<String, String> row : rows("transactions.csv")) {
            BigDecimal amount = new BigDecimal(row.get("amount"));
            if (amount.signum() <= 0) continue; // money arriving is not spending
            YearMonth month = YearMonth.from(java.time.LocalDate.parse(row.get("date")));
            if (!month.equals(before) && !month.equals(after)) continue;
            String category = row.get("category").trim();
            counts.computeIfAbsent(category, key -> new TreeMap<>()).computeIfAbsent(month, key -> new int[1])[0]++;
            totals.computeIfAbsent(category, key -> new TreeMap<>()).merge(month, amount, BigDecimal::add);
        }

        Map<String, List<BigDecimal>> history = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        Map<String, Map<YearMonth, BigDecimal>> historyByMonth = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Map<String, String> row : rows("history.csv")) {
            historyByMonth.computeIfAbsent(row.get("category").trim(), key -> new TreeMap<>())
                    .put(YearMonth.parse(row.get("month")), new BigDecimal(row.get("total")));
        }
        historyByMonth.forEach((category, byMonth) -> history.put(category, new ArrayList<>(byMonth.values())));

        List<Split> splits = new ArrayList<>();
        for (String category : new TreeSet<>(counts.keySet())) {
            Period beforePeriod = period(counts.get(category), totals.get(category), before);
            Period afterPeriod = period(counts.get(category), totals.get(category), after);

            // The usual swing is measured over the earlier months plus the first of the two being compared.
            List<BigDecimal> months = new ArrayList<>(history.getOrDefault(category, List.of()));
            months.add(beforePeriod.total());

            splits.add(ChangeBreakdown.split(category, beforePeriod, afterPeriod,
                    ChangeBreakdown.usualSwing(months)));
        }
        splits.sort(Comparator.comparing((Split split) -> split.change().abs()).reversed()
                .thenComparing(Split::category, String.CASE_INSENSITIVE_ORDER));
        return splits;
    }

    private static Period period(Map<YearMonth, int[]> counts, Map<YearMonth, BigDecimal> totals, YearMonth month) {
        int[] payments = counts.get(month);
        return new Period(payments == null ? 0 : payments[0], totals.getOrDefault(month, BigDecimal.ZERO));
    }

    private static List<Map<String, String>> rows(String name) {
        Path file = FOLDER.resolve(name);
        List<String> lines;
        try {
            lines = Files.readAllLines(file).stream()
                    .filter(line -> !line.isBlank() && !line.startsWith("#")).toList();
        } catch (IOException e) {
            throw new IllegalStateException("missing fixture " + file.toAbsolutePath(), e);
        }
        String[] header = lines.get(0).split(",");
        List<Map<String, String>> rows = new ArrayList<>();
        for (String line : lines.subList(1, lines.size())) {
            String[] parts = line.split(",");
            Map<String, String> row = new LinkedHashMap<>();
            for (int i = 0; i < header.length; i++) row.put(header[i].trim(), parts[i].trim());
            rows.add(row);
        }
        return rows;
    }

    private static Properties load() {
        Properties properties = new Properties();
        Path file = FOLDER.resolve("expected.properties");
        try (Reader in = Files.newBufferedReader(file)) {
            properties.load(in);
        } catch (IOException e) {
            throw new IllegalStateException("missing fixture " + file.toAbsolutePath(), e);
        }
        return properties;
    }
}
