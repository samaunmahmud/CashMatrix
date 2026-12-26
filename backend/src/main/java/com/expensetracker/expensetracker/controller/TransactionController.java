package com.expensetracker.expensetracker.controller;

import com.expensetracker.expensetracker.dto.AmendmentResponse;
import com.expensetracker.expensetracker.dto.TransactionResponse;
import com.expensetracker.expensetracker.dto.TransactionUpdateRequest;
import com.expensetracker.expensetracker.dto.TransactionUpdateResponse;
import com.expensetracker.expensetracker.security.UserPrincipal;
import com.expensetracker.expensetracker.model.Transaction;
import com.expensetracker.expensetracker.model.TransactionAmendment;
import com.expensetracker.expensetracker.service.BankChangeService;
import com.expensetracker.expensetracker.service.BudgetAlertService;
import com.expensetracker.expensetracker.service.CategoryRuleService;
import com.expensetracker.expensetracker.service.SharingService;
import com.expensetracker.expensetracker.service.TransactionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/transactions")
@RequiredArgsConstructor
public class TransactionController {

    private final TransactionService transactionService;
    private final BudgetAlertService budgetAlertService;
    private final CategoryRuleService categoryRuleService;
    private final BankChangeService bankChangeService;
    private final SharingService sharing;

    @PostMapping("/sync")
    public Map sync(@AuthenticationPrincipal UserPrincipal principal) {
        int count = transactionService.syncTransactions(principal.getUser());
        // New spending may have tipped a budget over.
        checkBudgets(principal);
        return Map.of("synced", count);
    }

    /** Re-files a transaction under another category, adds a note, and optionally makes a rule for its retailer. */
    @PutMapping("/{id}")
    public TransactionUpdateResponse update(
            @PathVariable Long id,
            @Valid @RequestBody TransactionUpdateRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        TransactionUpdateResponse response = categoryRuleService.update(principal.getUser(), id, request);
        // Moving spending into a budgeted category may have tipped it over.
        checkBudgets(principal);
        return response;
    }

    @GetMapping
    public List<TransactionResponse> getTransactions(@AuthenticationPrincipal UserPrincipal principal) {
        List<Transaction> transactions = transactionService.getTransactionsForUser(principal.getUser());
        // What the bank first said, for the few transactions it has since changed its mind about.
        Map<Long, BigDecimal> firstAmounts = new HashMap<>();
        for (TransactionAmendment change : bankChangeService.historyOf(transactions)) {
            if (change.getField() == TransactionAmendment.Field.AMOUNT && change.getOldValue() != null) {
                // Newest first, so the last one written wins and the amount it started at survives.
                firstAmounts.put(change.getTransaction().getId(), new BigDecimal(change.getOldValue()));
            }
        }
        // Who each split bill is shared with, in one query rather than one per row.
        Map<Long, List<SharingService.Share>> shares = sharing.sharesOn(transactions);
        return transactions.stream()
                .map(tx -> TransactionResponse.from(tx, firstAmounts.get(tx.getId()),
                        shares.getOrDefault(tx.getId(), List.of())))
                .toList();
    }

    /** Everything the bank has changed about one transaction, oldest first. */
    @GetMapping("/{id}/history")
    public List<AmendmentResponse> history(@AuthenticationPrincipal UserPrincipal principal,
                                           @PathVariable Long id) {
        return bankChangeService.historyOf(transactionService.ownedBy(principal.getUser(), id)).stream()
                .map(AmendmentResponse::from)
                .toList();
    }

    // Best-effort: whatever called this has already succeeded.
    private void checkBudgets(UserPrincipal principal) {
        try {
            budgetAlertService.check(principal.getUser());
        } catch (RuntimeException ex) {
            log.warn("Could not check budgets for user {}", principal.getUser().getId(), ex);
        }
    }
}
