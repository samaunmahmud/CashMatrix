package com.expensetracker.expensetracker.service;

import com.expensetracker.expensetracker.model.Transaction;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Map;
import java.util.TreeMap;

/**
 * The rules for what counts as spending, shared by budgets and insights so they
 * always agree with each other (and with the chart on the home screen).
 *
 * Public because the cancellation check in service.cancelled needs the same rule. Copying the
 * predicate into another package would be the start of two definitions of "spending" that drift
 * apart, which is the thing this class exists to prevent.
 *
 * Plaid reports money leaving an account as a positive amount and money arriving
 * as a negative one. Pending transactions count: the money is already spoken for.
 *
 * Everything here counts the user's own share, not the whole amount. A flatshare's
 * groceries go through one person's card; the part they split onto the people they
 * live with is not their spending, and a budget that says otherwise is wrong in a
 * direction that matters.
 */
public final class Spending {

    static final String UNCATEGORISED = "Uncategorised";

    private Spending() {
    }

    public static boolean isSpending(Transaction tx) {
        return tx.getAmount().signum() > 0;
    }

    /** The part of a transaction that is the user's: the amount, less anything split onto others. */
    static BigDecimal share(Transaction tx) {
        return tx.getYourShare();
    }

    /** The user's own category if they set one, otherwise the bank's. */
    static String categoryOf(Transaction tx) {
        if (tx.getUserCategory() != null && !tx.getUserCategory().isBlank()) return tx.getUserCategory().trim();
        if (tx.getPlaidCategory() != null && !tx.getPlaidCategory().isBlank()) return tx.getPlaidCategory().trim();
        return UNCATEGORISED;
    }

    static BigDecimal total(Collection<Transaction> transactions) {
        return transactions.stream()
                .filter(Spending::isSpending)
                .map(Spending::share)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    static BigDecimal moneyIn(Collection<Transaction> transactions) {
        return transactions.stream()
                .filter(tx -> tx.getAmount().signum() < 0)
                .map(tx -> share(tx).negate())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Spending per category. Keys ignore case, so "Groceries" and "groceries" are one category. */
    static Map<String, BigDecimal> byCategory(Collection<Transaction> transactions) {
        Map<String, BigDecimal> totals = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Transaction tx : transactions) {
            if (isSpending(tx)) {
                totals.merge(categoryOf(tx), share(tx), BigDecimal::add);
            }
        }
        return totals;
    }
}
