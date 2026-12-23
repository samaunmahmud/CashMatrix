package com.expensetracker.expensetracker.dto;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/** The purchase to expect money back for. Leave the amount empty for all of it. */
@Getter
@Setter
public class RefundRequest {

    @NotNull(message = "transactionId is required")
    private Long transactionId;

    @Positive(message = "The amount must be more than zero")
    @Digits(integer = 10, fraction = 2, message = "The amount can have at most two decimal places")
    private BigDecimal amount;
}
