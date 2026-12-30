package com.expensetracker.expensetracker.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * A payment the user might want to look at, because it reads like a transfer to a person
 * rather than a shop and the thirteen months have not run out.
 *
 * <p>This is not an accusation. Nothing here says a payment was a scam, and most of these
 * will be money sent to friends, family or a landlord. It only answers "if one of these
 * was a scam, how long have I got?".
 *
 * @param daysLeftToClaim days until the claim deadline, counted from today
 * @param reason          why it was picked out, so the user can see the app is guessing
 */
public record ScamClaimCandidate(
        Long transactionId,
        LocalDate paymentDate,
        String name,
        BigDecimal amount,
        LocalDate claimDeadline,
        long daysLeftToClaim,
        String reason
) {
}
