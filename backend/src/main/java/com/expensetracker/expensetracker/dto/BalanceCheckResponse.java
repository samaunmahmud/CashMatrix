package com.expensetracker.expensetracker.dto;

import com.expensetracker.expensetracker.model.BalanceCheck;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Whether an account's balance is explained by the transactions we hold for it.
 *
 * @param accountId  the account checked
 * @param verdict    FIRST_CHECK, ACCOUNTED_FOR, SMALL_DIFFERENCE or UNEXPLAINED
 * @param reported   the balance the bank reported
 * @param expected   the balance our own record of the movement accounts for
 * @param difference reported − expected: positive means more money than we can account for
 * @param explanation what it means, in plain words
 */
public record BalanceCheckResponse(Long accountId, String verdict, BigDecimal reported, BigDecimal expected,
                                   BigDecimal difference, int movementsCounted, String explanation,
                                   Instant checkedAt) {

    public static BalanceCheckResponse from(BalanceCheck check) {
        return new BalanceCheckResponse(check.getBankAccount().getId(), check.getVerdict().name(),
                check.getReportedBalance(), check.getExpectedBalance(), check.getDifference(),
                check.getMovementsCounted(), check.getExplanation(), check.getCheckedAt());
    }
}
