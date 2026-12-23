package com.expensetracker.expensetracker.service;

import com.expensetracker.expensetracker.model.Transaction;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Finds charges that look like one purchase taken twice: the same shop, amount and account, on the same day or the next.
 *
 * It can only be a guess, because two real purchases look exactly the same on a statement. Two rules keep the guesses
 * worth reading: small amounts are left out (two coffees), and so is anything the user does often (a train there and back).
 */
final class DoubleCharges {

    static final BigDecimal SMALLEST = new BigDecimal("5.00");
    static final int MAX_DAYS_APART = 1;
    /** This many pairs of the same shop and amount make it a habit, not a mistake. */
    static final int HABIT = 2;

    /** @param second the later charge, the one that may be a mistake */
    record Pair(Transaction first, Transaction second) {
    }

    private record Purchase(Long accountId, String shop, BigDecimal amount) {
    }

    private DoubleCharges() {
    }

    /** @param transactions everything to look at, including older history, which shows what is a habit */
    static List<Pair> find(Collection<Transaction> transactions) {
        Map<Purchase, List<Transaction>> alike = new HashMap<>();
        Map<Purchase, List<LocalDate>> givenBack = new HashMap<>();
        for (Transaction tx : transactions) {
            String shop = MerchantNames.key(tx.getName());
            // A pending charge is often replaced by its settled copy, which would look like a double.
            if (shop == null || Boolean.TRUE.equals(tx.getPending())) continue;
            Purchase purchase = new Purchase(tx.getBankAccount().getId(), shop, tx.getAmount().abs().stripTrailingZeros());
            if (tx.getAmount().signum() < 0) {
                givenBack.computeIfAbsent(purchase, p -> new ArrayList<>()).add(tx.getTransactionDate());
            } else if (tx.getAmount().compareTo(SMALLEST) >= 0) {
                alike.computeIfAbsent(purchase, p -> new ArrayList<>()).add(tx);
            }
        }

        List<Pair> found = new ArrayList<>();
        alike.forEach((purchase, charges) -> {
            charges.sort(Comparator.comparing(Transaction::getTransactionDate).thenComparing(Transaction::getId));
            List<Pair> pairs = new ArrayList<>();
            for (int i = 1; i < charges.size(); i++) {
                Transaction first = charges.get(i - 1);
                Transaction second = charges.get(i);
                if (!second.getTransactionDate().isAfter(first.getTransactionDate().plusDays(MAX_DAYS_APART))) {
                    pairs.add(new Pair(first, second));
                }
            }
            if (pairs.size() >= HABIT) return;
            List<LocalDate> refunds = givenBack.getOrDefault(purchase, List.of());
            pairs.stream()
                    .filter(pair -> refunds.stream().noneMatch(day -> !day.isBefore(pair.second().getTransactionDate())))
                    .forEach(found::add);
        });
        found.sort(Comparator.comparing((Pair pair) -> pair.second().getTransactionDate()).reversed()
                .thenComparing(pair -> Objects.requireNonNullElse(pair.second().getId(), 0L)));
        return found;
    }
}
