package com.expensetracker.expensetracker.controller;

import com.expensetracker.expensetracker.model.BankConsent;
import com.expensetracker.expensetracker.model.BankConsentEvent;
import com.expensetracker.expensetracker.security.UserPrincipal;
import com.expensetracker.expensetracker.service.BankConsentService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * What the user can see and do about the permission they gave each bank.
 *
 * The FCA does not require a dashboard like this, but it does require the consent to be
 * reconfirmed and to be withdrawable, and neither is meaningful if the user cannot see what
 * they agreed to. So: which bank, which accounts, what is read, when it runs out, and two
 * buttons.
 */
@RestController
@RequestMapping("/api/bank-consents")
@RequiredArgsConstructor
public class BankConsentController {

    /** What is read under this consent. Stated plainly, because the user is agreeing to it. */
    private static final List<String> DATA_READ = List.of(
            "Account names, types and balances",
            "Transactions, including the date, amount and who was paid",
            "Direct debits and standing orders");

    public record ConsentView(Long id, String institutionName, String status, int accountCount,
                              Instant grantedAt, Instant confirmedAt, Instant expiresAt,
                              long daysLeft, boolean expiringSoon, List<String> dataRead) {}

    public record EventView(String type, Instant occurredAt, String detail) {}

    private final BankConsentService consents;

    @GetMapping
    public List<ConsentView> list(@AuthenticationPrincipal UserPrincipal principal) {
        return consents.forUser(principal.getUser()).stream().map(this::view).toList();
    }

    @GetMapping("/{id}/history")
    public List<EventView> history(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        return consents.historyOf(principal.getUser(), id).stream()
                .map(e -> new EventView(e.getType().name(), e.getOccurredAt(), e.getDetail()))
                .toList();
    }

    /** "Yes, keep reading this bank." Restarts the 90 days. */
    @PostMapping("/{id}/reconfirm")
    public ConsentView reconfirm(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        return view(consents.reconfirm(principal.getUser(), id));
    }

    /** "Stop, and delete what you have." Disconnects the bank and removes its data. */
    @DeleteMapping("/{id}")
    public ConsentView withdraw(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        return view(consents.withdraw(principal.getUser(), id));
    }

    /** Someone else's consent id must be indistinguishable from one that does not exist. */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> notFound(IllegalArgumentException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", e.getMessage()));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, String>> conflict(IllegalStateException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", e.getMessage()));
    }

    private ConsentView view(BankConsent c) {
        long daysLeft = consents.daysLeft(c);
        boolean active = c.getStatus() == BankConsent.Status.ACTIVE;
        return new ConsentView(
                c.getId(),
                c.getInstitutionName() == null ? "Your bank" : c.getInstitutionName(),
                c.getStatus().name(),
                consents.accountCount(c),
                c.getGrantedAt(),
                c.getConfirmedAt(),
                c.getExpiresAt(),
                daysLeft,
                active && daysLeft <= BankConsent.WARN_WINDOW.toDays(),
                DATA_READ);
    }
}
