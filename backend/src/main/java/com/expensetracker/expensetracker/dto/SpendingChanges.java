package com.expensetracker.expensetracker.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * Why spending changed between two months, category by category.
 *
 * @param before        the earlier month, yyyy-MM
 * @param after         the later month, yyyy-MM
 * @param afterPartial  true when the later month is the one in progress, so its totals are not final
 * @param change        the whole change across every category
 * @param howOften      the part of that explained by paying more or fewer times
 * @param howMuch       the part explained by each payment costing more or less
 * @param categories    biggest movement first
 * @param historyStart  the first month the synced history covers, or null when there is nothing synced
 */
public record SpendingChanges(String before, String after, boolean afterPartial, BigDecimal change,
                              BigDecimal howOften, BigDecimal howMuch, List<CategoryBreakdown> categories,
                              String historyStart) {

    /**
     * @param cause       UNCHANGED, STARTED, STOPPED, HOW_OFTEN, HOW_MUCH or BOTH
     * @param usualSwing  what this category usually moves by from month to month, or null without enough history
     * @param unusual     true when the change is bigger than that usual swing
     */
    public record CategoryBreakdown(String category, int paymentsBefore, BigDecimal totalBefore,
                                    int paymentsAfter, BigDecimal totalAfter, BigDecimal averageBefore,
                                    BigDecimal averageAfter, BigDecimal change, BigDecimal howOften,
                                    BigDecimal howMuch, String cause, BigDecimal usualSwing, boolean unusual) {}
}
