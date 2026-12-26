package com.expensetracker.expensetracker.dto;

import com.expensetracker.expensetracker.model.Recurrence;
import com.expensetracker.expensetracker.service.CancelWindows;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * A subscription that can still be cancelled in time. For a TRIAL `payment` is the first payment to come and `lastDay` the
 * day before it; for COOLING_OFF it is the payment already taken. `secondChance`: 14 more days follow a trial's first payment.
 */
public record CancelWindow(Long eventId, String title, BigDecimal amount, Recurrence recurrence, CancelWindows.Kind kind,
                           LocalDate payment, LocalDate lastDay, long daysLeft, boolean secondChance) {
}
