package com.expensetracker.expensetracker.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Recording that a subscription was cancelled.
 *
 * @param billsInAdvance true when a charge buys the period that follows it, which is what streaming
 *                       and software do; false for anything billed for the period just gone, such
 *                       as a gym or a metered utility. Required rather than optional: the same
 *                       charge on the same day is wrong in one case and owed in the other, and a
 *                       default would be a guess that accuses people half the time
 * @param finalExpected  a last charge they were told to expect, or null if they were told none
 * @param note           what they were told, in their own words; kept, never parsed
 */
public record CancellationRequest(
        Long eventId,
        @NotBlank @Size(max = 120) String merchant,
        @NotNull @DecimalMin("0.01") BigDecimal usualAmount,
        @NotNull @Min(1) @Max(400) Integer daysBetween,
        @NotNull Boolean billsInAdvance,
        @NotNull @PastOrPresent LocalDate cancelledOn,
        @DecimalMin("0.00") BigDecimal finalExpected,
        @Size(max = 1000) String note
) {
}
