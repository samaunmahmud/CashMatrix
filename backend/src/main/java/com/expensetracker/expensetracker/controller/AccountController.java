package com.expensetracker.expensetracker.controller;

import com.expensetracker.expensetracker.dto.AccountResponse;
import com.expensetracker.expensetracker.dto.BalanceCheckResponse;
import com.expensetracker.expensetracker.model.BalanceCheck;
import com.expensetracker.expensetracker.model.BankAccount;
import com.expensetracker.expensetracker.repository.BalanceCheckRepository;
import com.expensetracker.expensetracker.security.UserPrincipal;
import com.expensetracker.expensetracker.service.BankAccountService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/accounts")
@RequiredArgsConstructor
public class AccountController {

    private final BankAccountService bankAccountService;
    private final BalanceCheckRepository balanceCheckRepository;

    @GetMapping
    public List<AccountResponse> accounts(@AuthenticationPrincipal UserPrincipal principal) {
        return bankAccountService.getAccountsForUser(principal.getUser()).stream()
                .map(AccountResponse::from)
                .toList();
    }

    /**
     * The most recent balance check for each account: whether the balance the bank reports is
     * explained by the transactions we hold.
     */
    @GetMapping("/checks")
    public List<BalanceCheckResponse> checks(@AuthenticationPrincipal UserPrincipal principal) {
        List<BankAccount> accounts = bankAccountService.getAccountsForUser(principal.getUser());
        if (accounts.isEmpty()) {
            return List.of();
        }
        Map<Long, BalanceCheckResponse> latest = new LinkedHashMap<>();
        // Newest first, so the first one seen for an account is the one to keep.
        for (BalanceCheck check : balanceCheckRepository.findByBankAccountInOrderByCheckedAtDesc(accounts)) {
            latest.putIfAbsent(check.getBankAccount().getId(), BalanceCheckResponse.from(check));
        }
        return List.copyOf(latest.values());
    }
}
