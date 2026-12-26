package com.expensetracker.expensetracker.service;

import com.expensetracker.expensetracker.dto.SpendingChanges;
import com.expensetracker.expensetracker.dto.SpendingChanges.CategoryBreakdown;
import com.expensetracker.expensetracker.model.BankAccount;
import com.expensetracker.expensetracker.model.Transaction;
import com.expensetracker.expensetracker.model.User;
import com.expensetracker.expensetracker.repository.BankAccountRepository;
import com.expensetracker.expensetracker.repository.TransactionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Why spending changed, not just that it did.
 *
 * <p>The insights page already says groceries are up sixty pounds. This says whether that is four more shops or
 * four pounds more a shop, which are different problems with different answers. The arithmetic is in
 * {@link ChangeBreakdown}; this class is the part that knows about the database.
 *
 * <p>It also says whether a change is worth looking at. A category that swings by thirty pounds every month has
 * not told you anything by swinging thirty pounds again, so each change is compared with that category's own
 * usual month-to-month movement and only flagged when it is bigger.
 */
@Service
@RequiredArgsConstructor
public class SpendingChangeService {

    /** How many months of history to measure the usual swing over, beyond the two being compared. */
    static final int HISTORY_MONTHS = 6;

    /** Categories shown. Enough to be useful, few enough to read. */
    static final int MAX_CATEGORIES = 10;

    private final BankAccountRepository bankAccountRepository;
    private final TransactionRepository transactionRepository;
    private final Clock clock;

    /**
     * The breakdown between {@code after} and the month before it.
     *
     * @param after the later of the two months, or null for the one in progress
     */
    @Transactional(readOnly = true)
    public SpendingChanges changes(User user, YearMonth after) {
        YearMonth thisMonth = YearMonth.from(LocalDate.now(clock));
        YearMonth later = after != null ? after : thisMonth;
        if (later.isAfter(thisMonth)) {
            throw new IllegalArgumentException("That month has not happened yet: " + later);
        }
        YearMonth earlier = later.minusMonths(1);
        YearMonth from = earlier.minusMonths(HISTORY_MONTHS);

        List<BankAccount> accounts = bankAccountRepository.findByUser(user);
        List<Transaction> transactions = accounts.isEmpty() ? List.of()
                : transactionRepository.findByBankAccountInAndTransactionDateBetween(
                        accounts, from.atDay(1), later.atEndOfMonth());
        if (transactions.isEmpty()) {
            return new SpendingChanges(earlier.toString(), later.toString(), later.equals(thisMonth),
                    BigDecimal.ZERO.setScale(2), BigDecimal.ZERO.setScale(2), BigDecimal.ZERO.setScale(2),
                    List.of(), null);
        }

        LocalDate historyStart = transactions.stream().map(Transaction::getTransactionDate)
                .min(LocalDate::compareTo).orElseThrow();

        // Payments and totals per category per month, with spending's own rules on what counts.
        Map<String, Map<YearMonth, int[]>> counts = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        Map<String, Map<YearMonth, BigDecimal>> totals = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Transaction transaction : transactions) {
            if (!Spending.isSpending(transaction)) continue;
            String category = Spending.categoryOf(transaction);
            YearMonth month = YearMonth.from(transaction.getTransactionDate());
            counts.computeIfAbsent(category, key -> new TreeMap<>())
                    .computeIfAbsent(month, key -> new int[1])[0]++;
            totals.computeIfAbsent(category, key -> new TreeMap<>())
                    .merge(month, transaction.getAmount(), BigDecimal::add);
        }

        List<ChangeBreakdown.Split> splits = new ArrayList<>();
        for (String category : new TreeSet<>(counts.keySet())) {
            Map<YearMonth, int[]> monthCounts = counts.get(category);
            Map<YearMonth, BigDecimal> monthTotals = totals.get(category);

            ChangeBreakdown.Period before = period(monthCounts, monthTotals, earlier);
            ChangeBreakdown.Period afterPeriod = period(monthCounts, monthTotals, later);
            if (before.payments() == 0 && afterPeriod.payments() == 0) continue;

            splits.add(ChangeBreakdown.split(category, before, afterPeriod,
                    ChangeBreakdown.usualSwing(earlierMonths(monthTotals, from, earlier, historyStart))));
        }

        // Biggest movement first, in either direction: what a reader wants to see at the top.
        splits.sort(Comparator.comparing((ChangeBreakdown.Split split) -> split.change().abs()).reversed()
                .thenComparing(ChangeBreakdown.Split::category, String.CASE_INSENSITIVE_ORDER));

        BigDecimal change = BigDecimal.ZERO;
        BigDecimal howOften = BigDecimal.ZERO;
        BigDecimal howMuch = BigDecimal.ZERO;
        for (ChangeBreakdown.Split split : splits) {
            change = change.add(split.change());
            howOften = howOften.add(split.howOften());
            howMuch = howMuch.add(split.howMuch());
        }

        List<CategoryBreakdown> categories = splits.stream().limit(MAX_CATEGORIES)
                .map(SpendingChangeService::toDto).toList();

        return new SpendingChanges(earlier.toString(), later.toString(), later.equals(thisMonth),
                scaled(change), scaled(howOften), scaled(howMuch), categories,
                YearMonth.from(historyStart).toString());
    }

    private static ChangeBreakdown.Period period(Map<YearMonth, int[]> counts, Map<YearMonth, BigDecimal> totals,
                                                 YearMonth month) {
        int[] payments = counts.get(month);
        return new ChangeBreakdown.Period(payments == null ? 0 : payments[0],
                totals.getOrDefault(month, BigDecimal.ZERO));
    }

    /**
     * The category's monthly totals up to and including {@code last}, oldest first — what its usual swing is
     * measured over. A month the synced history only partly covers is left out, because a part-month total
     * would read as a fall the account never had. A month with nothing in it counts as a zero: spending nothing
     * is a real total, not a gap.
     */
    private static List<BigDecimal> earlierMonths(Map<YearMonth, BigDecimal> totals, YearMonth from, YearMonth last,
                                                  LocalDate historyStart) {
        YearMonth firstWhole = historyStart.getDayOfMonth() > 1
                ? YearMonth.from(historyStart).plusMonths(1) : YearMonth.from(historyStart);
        YearMonth start = firstWhole.isAfter(from) ? firstWhole : from;

        List<BigDecimal> months = new ArrayList<>();
        for (YearMonth month = start; !month.isAfter(last); month = month.plusMonths(1)) {
            months.add(totals.getOrDefault(month, BigDecimal.ZERO));
        }
        return months;
    }

    private static CategoryBreakdown toDto(ChangeBreakdown.Split split) {
        return new CategoryBreakdown(split.category(),
                split.before().payments(), scaled(split.before().total()),
                split.after().payments(), scaled(split.after().total()),
                split.before().average() == null ? null : scaled(split.before().average()),
                split.after().average() == null ? null : scaled(split.after().average()),
                split.change(), split.howOften(), split.howMuch(), split.cause().name(),
                split.usualSwing(), split.unusual());
    }

    private static BigDecimal scaled(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
