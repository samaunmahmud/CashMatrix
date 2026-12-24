package com.expensetracker.expensetracker.dto;

import com.expensetracker.expensetracker.model.TransactionAmendment;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * One change the bank made to a transaction after it had been published.
 *
 * @param what        AMOUNT, DATE, NAME, PENDING or WITHDRAWN
 * @param was         the value we held
 * @param now         the value the bank now reports
 * @param moneyChange for a change of amount, how much the money moved: money out positive
 * @param description one line the user can read without knowing any of the above
 */
public record AmendmentResponse(String what, String was, String now, BigDecimal moneyChange,
                                String description, Instant seenAt) {

    public static AmendmentResponse from(TransactionAmendment change) {
        return new AmendmentResponse(change.getField().name(), change.getOldValue(), change.getNewValue(),
                change.getAmountChange(), describe(change), change.getSeenAt());
    }

    private static String describe(TransactionAmendment change) {
        return switch (change.getField()) {
            case AMOUNT -> "The amount changed from £" + change.getOldValue() + " to £" + change.getNewValue()
                    + (change.getAmountChange() != null && change.getAmountChange().signum() > 0
                    ? ", which is what a card hold does when it settles." : ".");
            case DATE -> "The bank moved it from " + change.getOldValue() + " to " + change.getNewValue() + ".";
            case NAME -> "The bank tidied the name up from \\"" + change.getOldValue() + "\\".";
            case PENDING -> "true".equals(change.getOldValue())
                    ? "It went through: it was pending until now." : "It went back to pending.";
            case WITHDRAWN -> "withdrawn".equals(change.getNewValue())
                    ? "The bank took this charge back, so the money is yours again."
                    : "The bank has put this charge back.";
        };
    }
}
