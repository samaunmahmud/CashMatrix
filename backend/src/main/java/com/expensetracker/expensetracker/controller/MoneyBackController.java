package com.expensetracker.expensetracker.controller;

import com.expensetracker.expensetracker.dto.MoneyBack;
import com.expensetracker.expensetracker.dto.RefundRequest;
import com.expensetracker.expensetracker.security.UserPrincipal;
import com.expensetracker.expensetracker.service.MoneyBackService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/money-back")
@RequiredArgsConstructor
public class MoneyBackController {

    private final MoneyBackService moneyBackService;

    /** Refunds the user is waiting for, and charges that look like doubles. */
    @GetMapping
    public MoneyBack overview(@AuthenticationPrincipal UserPrincipal principal) {
        return moneyBackService.overview(principal.getUser());
    }

    @PostMapping("/refunds")
    @ResponseStatus(HttpStatus.CREATED)
    public MoneyBack.Item expect(@Valid @RequestBody RefundRequest request, @AuthenticationPrincipal UserPrincipal principal) {
        return moneyBackService.expect(principal.getUser(), request.getTransactionId(), request.getAmount());
    }

    @DeleteMapping("/refunds/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void stopWaiting(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        moneyBackService.stopWaiting(principal.getUser(), id);
    }

    /** The user says both charges are right. */
    @PostMapping("/doubles/{transactionId}/clear")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clearDouble(@PathVariable Long transactionId, @AuthenticationPrincipal UserPrincipal principal) {
        moneyBackService.clearDouble(principal.getUser(), transactionId);
    }
}
