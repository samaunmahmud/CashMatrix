package com.expensetracker.expensetracker.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Money the user may be owed.
 *
 * @param waitingFor    what all the refunds still to come add up to
 * @param refunds       refunds still to come, longest wait first, then the ones that arrived lately
 * @param doubleCharges charges that look like the same purchase taken twice
 */
public record MoneyBack(BigDecimal waitingFor, List<Item> refunds, List<DoubleCharge> doubleCharges) {

    /**
     * @param late           asked for more than {@code RefundService.LATE_DAYS} ago and still not here
     * @param receivedAmount what came back, which can be less than was asked for; null while waiting
     */
    public record Item(Long id, Long transactionId, String merchant, BigDecimal amount, String currency, LocalDate boughtOn,
                       LocalDate askedOn, long daysWaiting, boolean late, BigDecimal receivedAmount, LocalDate receivedOn) {
    }

    /** @param transactionId the later of the two charges, the one that may be a mistake */
    public record DoubleCharge(Long transactionId, String merchant, BigDecimal amount, String currency, LocalDate date,
                               LocalDate firstDate, String accountName) {
    }
}
