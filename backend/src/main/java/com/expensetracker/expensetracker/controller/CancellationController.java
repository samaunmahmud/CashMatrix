package com.expensetracker.expensetracker.controller;

import com.expensetracker.expensetracker.dto.CancellationRequest;
import com.expensetracker.expensetracker.dto.StillChargingReport;
import com.expensetracker.expensetracker.security.UserPrincipal;
import com.expensetracker.expensetracker.service.cancelled.CancellationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Cancellations, and whether the money actually stopped.
 *
 * <p>Recording one is a write because it is somebody's own account of what happened, kept in their
 * words. Checking it is a read against the bank feed, which settles whether the money moved without
 * anybody having to be believed.
 */
@RestController
@RequestMapping("/api/cancellations")
@RequiredArgsConstructor
public class CancellationController {

    private final CancellationService cancellations;

    /** Every cancellation on record, newest first, each checked against the feed. */
    @GetMapping
    public List<StillChargingReport> all(@AuthenticationPrincipal UserPrincipal principal) {
        return cancellations.all(principal.getUser());
    }

    @GetMapping("/{id}")
    public StillChargingReport one(@AuthenticationPrincipal UserPrincipal principal, @PathVariable Long id) {
        return cancellations.one(principal.getUser(), id);
    }

    /**
     * Records that a subscription was cancelled, and answers with what the feed already shows.
     *
     * <p>{@code billsInAdvance} is required rather than defaulted: the same charge on the same day
     * is wrong when a service bills for the month ahead and owed when it bills for the month just
     * gone, and a default would be a guess that accuses people half the time.
     */
    @PostMapping
    public StillChargingReport record(@AuthenticationPrincipal UserPrincipal principal,
                                      @Valid @RequestBody CancellationRequest request) {
        return cancellations.record(principal.getUser(), request);
    }

    /** Removes the record. The charges stay where they are; only this account of them goes. */
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> forget(@AuthenticationPrincipal UserPrincipal principal, @PathVariable Long id) {
        cancellations.forget(principal.getUser(), id);
        return ResponseEntity.noContent().build();
    }
}
