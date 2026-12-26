package com.expensetracker.expensetracker.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Whether the money actually stopped after a cancellation.
 *
 * @param owed     what the plainly wrong charges come to
 * @param arguable what the ones worth asking about come to, kept separate because it is a
 *                 different ask: adding them together would turn a firm claim into a vague one
 */
public record StillChargingReport(
        Long cancellationId,
        String merchant,
        LocalDate cancelledOn,
        boolean billsInAdvance,
        String note,
        List<Charge> charges,
        BigDecimal owed,
        BigDecimal arguable,
        int wrongCount,
        int arguableCount,
        String summary,
        String limitation
) {

    /**
     * @param verdict FOR_TIME_YOU_USED, FINAL_AS_AGREED, WORTH_ASKING or AFTER_CANCELLING
     * @param why     the reasoning in plain words, so it can be checked rather than trusted
     */
    public record Charge(LocalDate on, BigDecimal amount, String description, String verdict,
                         LocalDate coversFrom, LocalDate coversUntil, String why) {
    }
}
