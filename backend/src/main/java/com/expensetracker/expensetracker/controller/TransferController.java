package com.expensetracker.expensetracker.controller;

import com.expensetracker.expensetracker.dto.TransferResponse;
import com.expensetracker.expensetracker.security.UserPrincipal;
import com.expensetracker.expensetracker.service.transfers.TransferService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Money the user moved between their own accounts: what the app found, and the two
 * answers the user can give it.
 */
@RestController
@RequestMapping("/api/transfers")
@RequiredArgsConstructor
public class TransferController {

    private final TransferService transferService;

    /**
     * Every pair found, newest first.
     *
     * <p>This looks for transfers again before answering, so a transaction the user
     * has just added or edited is taken into account. It is a cheap pass over the
     * transactions already in the database: nothing is fetched from the bank.
     */
    @GetMapping
    public List<TransferResponse> transfers(@AuthenticationPrincipal UserPrincipal principal) {
        transferService.refresh(principal.getUser());
        return transferService.links(principal.getUser()).stream().map(TransferResponse::of).toList();
    }

    /** "Yes, that is money I moved myself": stop counting both legs. */
    @PostMapping("/{id}/confirm")
    public TransferResponse confirm(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        return TransferResponse.of(transferService.confirm(principal.getUser(), id));
    }

    /** "No, those are two different things": count both legs as normal, for good. */
    @PostMapping("/{id}/reject")
    public TransferResponse reject(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        return TransferResponse.of(transferService.reject(principal.getUser(), id));
    }
}
