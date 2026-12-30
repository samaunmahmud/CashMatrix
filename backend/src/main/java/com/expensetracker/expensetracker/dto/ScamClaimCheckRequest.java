package com.expensetracker.expensetracker.dto;

import com.expensetracker.expensetracker.service.ScamClaimRules;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * What the user tells us about a payment they think was a scam. None of this can be read
 * off the bank feed: it does not record which rail a payment went over, who was on the
 * other end, or whether they meant to deceive.
 *
 * @param paymentDates every payment to the same fraud; the deadline runs from the last
 * @param amount       the total sent, in pounds
 * @param vulnerable   the user says they were vulnerable to this scam
 * @param sendingFirmCovered the account is not at a credit union, municipal bank or
 *                     national savings bank
 */
public record ScamClaimCheckRequest(
        @NotEmpty(message = "Tell us when the money went out.")
        @Size(max = 50, message = "That is more payments than this check handles.")
        // Jackson reads "2026-03-10" into a LocalDate on its own; @DateTimeFormat is for
        // query and form parameters, and is not allowed on a type argument.
        List<@NotNull LocalDate> paymentDates,

        @NotNull(message = "Tell us how much was sent.")
        @DecimalMin(value = "0.01", message = "The amount has to be more than nothing.")
        @Digits(integer = 12, fraction = 2, message = "That is not an amount of money.")
        BigDecimal amount,

        @NotNull(message = "Tell us how you paid.")
        ScamClaimRules.Rail rail,

        @NotNull(message = "Tell us who sent the money.")
        ScamClaimRules.Claimant claimant,

        @NotNull(message = "Tell us what happened.")
        ScamClaimRules.Nature nature,

        @NotNull(message = "Tell us where the money went.")
        ScamClaimRules.Destination destination,

        boolean vulnerable,
        boolean sendingFirmCovered
) {
}
