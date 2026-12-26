package com.expensetracker.expensetracker.controller;

import com.expensetracker.expensetracker.dto.ConnectionStatusResponse;
import com.expensetracker.expensetracker.model.BankConnection;
import com.expensetracker.expensetracker.security.UserPrincipal;
import com.expensetracker.expensetracker.service.ConnectionHealthService;
import com.expensetracker.expensetracker.service.BankAccountService;
import com.expensetracker.expensetracker.service.BankConsentService;
import com.expensetracker.expensetracker.service.PlaidService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/plaid")
@RequiredArgsConstructor
public class PlaidController {

    private final PlaidService plaidService;
    private final BankAccountService bankAccountService;
    private final ConnectionHealthService connectionHealth;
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
        connectionHealth.register(principal.getUser(), itemId, institutionOf(accountsResult));

        // Connecting the bank is the user agreeing to it being read, and it starts the 90-day
        // clock. Plaid Link knows the bank's name; it is only a label, so a missing one is fine.
        Object accounts = accountsResult.get("accounts");
        int accountCount = accounts instanceof java.util.List<?> list ? list.size() : 0;
        consentService.grant(principal.getUser(), itemId, request.get("institution_name"), accountCount);

        return Map.of("status", "connected");
    }

    /**
     * How each connected bank is doing, worst first.
     *
     * <p>Shown whether or not anything is wrong: a user who can see that their banks are up to
     * date has a reason to trust the figures, which is the other half of saying when they are not.
     */
    @GetMapping("/connections")
    public List<ConnectionStatusResponse> connections(@AuthenticationPrincipal UserPrincipal principal) {
        return connectionHealth.statuses(principal.getUser()).stream()
                .map(ConnectionStatusResponse::from)
                .toList();
    }

    /**
     * A token for signing in again to a bank that has stopped working.
     *
     * <p>This is the provider's update mode: it reuses the existing connection rather than making
     * a second one, so the account history, the categories and the rules all survive. Making a
     * new connection instead would leave the user with two of everything and no way to merge them.
     */
    @PostMapping("/connections/{id}/reconnect-token")
    public Map reconnectToken(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        BankConnection connection = connectionHealth.owned(principal.getUser(), id);
        String accessToken = bankAccountService.accessTokenFor(principal.getUser(), connection.getPlaidItemId());
        return plaidService.createUpdateLinkToken(String.valueOf(principal.getUser().getId()), accessToken);
    }

    /**
     * Called once the user has finished signing in again.
     *
     * <p>The provider sends no webhook when update mode succeeds, so without this the error
     * recorded earlier would sit there for ever, telling the user to fix what they just fixed.
     */
    @PostMapping("/connections/{id}/reconnected")
    public ConnectionStatusResponse reconnected(@PathVariable Long id,
                                                @AuthenticationPrincipal UserPrincipal principal) {
        BankConnection connection = connectionHealth.owned(principal.getUser(), id);
        String accessToken = bankAccountService.accessTokenFor(principal.getUser(), connection.getPlaidItemId());
        connectionHealth.reconnected(connection.getPlaidItemId(),
                plaidService.consentExpiry(plaidService.getItem(accessToken)));
        return ConnectionStatusResponse.from(connectionHealth.statuses(principal.getUser()).stream()
                .filter(status -> status.id().equals(id))
                .findFirst()
                .orElseThrow());
    }

    /** The bank's own name, where the accounts call gave one. */
    private static String institutionOf(Map accountsResult) {
        Object item = accountsResult == null ? null : accountsResult.get("item");
        if (item instanceof Map<?, ?> map && map.get("institution_name") instanceof String name) {
            return name;
        }
        return null;
    }
}