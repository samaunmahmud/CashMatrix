package com.expensetracker.expensetracker.controller;

import com.expensetracker.expensetracker.dto.ScamClaimAssessment;
import com.expensetracker.expensetracker.dto.ScamClaimCandidate;
import com.expensetracker.expensetracker.dto.ScamClaimCheckRequest;
import com.expensetracker.expensetracker.security.UserPrincipal;
import com.expensetracker.expensetracker.service.ScamClaimService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Whether a payment the user thinks was a scam can still be claimed back. */
@RestController
@RequestMapping("/api/scam-claim")
@RequiredArgsConstructor
public class ScamClaimController {

    private final ScamClaimService scamClaims;

    /** Transfers still inside the thirteen-month window, soonest deadline first. */
    @GetMapping("/candidates")
    public List<ScamClaimCandidate> candidates(@AuthenticationPrincipal UserPrincipal principal) {
        return scamClaims.candidates(principal.getUser());
    }

    /**
     * Works out where a payment stands. Reads nothing and writes nothing, so the demo
     * account may use it too.
     */
    @PostMapping("/check")
    public ScamClaimAssessment check(@Valid @RequestBody ScamClaimCheckRequest request) {
        return scamClaims.check(request);
    }
}
