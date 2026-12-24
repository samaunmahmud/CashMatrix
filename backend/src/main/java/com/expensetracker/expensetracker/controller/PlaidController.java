package com.expensetracker.expensetracker.controller;

import com.expensetracker.expensetracker.security.UserPrincipal;
import com.expensetracker.expensetracker.service.BankAccountService;
import com.expensetracker.expensetracker.service.BankConsentService;
import com.expensetracker.expensetracker.service.PlaidService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/plaid")
@RequiredArgsConstructor
public class PlaidController {

    private final PlaidService plaidService;
    private final BankAccountService bankAccountService;
    private final BankConsentService consentService;

    @PostMapping("/link-token")
    public Map createLinkToken(@AuthenticationPrincipal UserPrincipal principal) {
        return plaidService.createLinkToken(String.valueOf(principal.getUser().getId()));
    }

    @PostMapping("/exchange-token")
    public Map exchangeToken(
            @RequestBody Map<String, String> request,
            @AuthenticationPrincipal UserPrincipal principal) {

        String publicToken = request.get("public_token");
        Map exchangeResult = plaidService.exchangePublicToken(publicToken);
        String accessToken = (String) exchangeResult.get("access_token");
        String itemId = (String) exchangeResult.get("item_id");

        Map accountsResult = plaidService.getAccounts(accessToken);
        bankAccountService.saveAccounts(principal.getUser(), accessToken, itemId, accountsResult);

        // Connecting the bank is the user agreeing to it being read, and it starts the 90-day
        // clock. Plaid Link knows the bank's name; it is only a label, so a missing one is fine.
        Object accounts = accountsResult.get("accounts");
        int accountCount = accounts instanceof java.util.List<?> list ? list.size() : 0;
        consentService.grant(principal.getUser(), itemId, request.get("institution_name"), accountCount);

        return Map.of("status", "connected");
    }
}