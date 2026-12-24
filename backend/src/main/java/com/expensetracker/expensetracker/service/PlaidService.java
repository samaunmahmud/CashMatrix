package com.expensetracker.expensetracker.service;

import com.expensetracker.expensetracker.config.PlaidConfig;
import com.expensetracker.expensetracker.plaid.PlaidError;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class PlaidService {

    private static final Logger log = LoggerFactory.getLogger(PlaidService.class);

    public static final int PAGE_SIZE = 500;

    private final WebClient plaidWebClient;
    private final PlaidConfig plaidConfig;

    public Map createLinkToken(String userId) {
        Map<String, Object> body = Map.of(
                "client_id", plaidConfig.getClientId(),
                "secret", plaidConfig.getSecret(),
                "client_name", "CashMatrix",
                "user", Map.of("client_user_id", userId),
                "products", List.of("transactions"),
                // Two years rather than Plaid's default 90 days, so yearly subscriptions show up.
                "transactions", Map.of("days_requested", TransactionService.FULL_HISTORY_DAYS),
                "country_codes", plaidConfig.getCountryCodes(),
                "language", "en"
        );
        return callPlaid("/link/token/create", body);
    }

    /**
     * A link token for signing in again to a connection that has stopped working.
     *
     * <p>The access token is what makes this update mode rather than a new connection: the
     * provider reuses the existing item, so the history, the categories and the rules survive.
     * Sending the user through the ordinary flow instead would make a second item, and the user
     * would end up with every account twice.
     *
     * <p>No products are named. Update mode inherits them from the item, and naming them again is
     * how a repair quietly turns into a second subscription.
     */
    public Map createUpdateLinkToken(String userId, String accessToken) {
        Map<String, Object> body = Map.of(
                "client_id", plaidConfig.getClientId(),
                "secret", plaidConfig.getSecret(),
                "client_name", "CashMatrix",
                "user", Map.of("client_user_id", userId),
                "access_token", accessToken,
                "country_codes", plaidConfig.getCountryCodes(),
                "language", "en"
        );
        return callPlaid("/link/token/create", body);
    }

    /** The item itself: its error, if any, and when the bank's permission runs out. */
    public Map getItem(String accessToken) {
        Map<String, Object> body = Map.of(
                "client_id", plaidConfig.getClientId(),
                "secret", plaidConfig.getSecret(),
                "access_token", accessToken
        );
        return callPlaid("/item/get", body);
    }

    /**
     * When the bank's permission lapses, from an {@code /item/get} response, or null.
     *
     * <p>Defensive throughout: a missing or oddly-shaped field here must not become a second,
     * more confusing failure on top of whatever is already wrong with the connection.
     */
    public static Instant consentExpiry(Map item) {
        Object inner = item == null ? null : item.get("item");
        if (!(inner instanceof Map<?, ?> map)) {
            return null;
        }
        Object expiry = map.get("consent_expiration_time");
        if (!(expiry instanceof String text) || text.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(text).toInstant();
        } catch (DateTimeParseException unreadable) {
            return null;
        }
    }

    public Map exchangePublicToken(String publicToken) {
        Map<String, Object> body = Map.of(
                "client_id", plaidConfig.getClientId(),
                "secret", plaidConfig.getSecret(),
                "public_token", publicToken
        );
        return callPlaid("/item/public_token/exchange", body);
    }

    public Map getAccounts(String accessToken) {
        Map<String, Object> body = Map.of(
                "client_id", plaidConfig.getClientId(),
                "secret", plaidConfig.getSecret(),
                "access_token", accessToken
        );
        return callPlaid("/accounts/get", body);
    }

    /** One page of transactions (Plaid returns at most 500 per call); pass the running offset for the next page. */
    public Map getTransactions(String accessToken, String startDate, String endDate, int offset) {
        Map<String, Object> body = Map.of(
                "client_id", plaidConfig.getClientId(),
                "secret", plaidConfig.getSecret(),
                "access_token", accessToken,
                "start_date", startDate,
                "end_date", endDate,
                "options", Map.of("count", PAGE_SIZE, "offset", offset)
        );
        return callPlaid("/transactions/get", body);
    }

    private Map callPlaid(String path, Map<String, Object> body) {
        try {
            return plaidWebClient.post()
                    .uri(path)
                    .bodyValue(body)
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
        } catch (WebClientResponseException ex) {
            // The error code is the whole point: a changed password and a dropped packet arrive
            // here identically, and only the code tells them apart. Throwing it away — which this
            // did, along with printing the provider's response to stderr — left the caller unable
            // to tell "ask the user to sign in again" from "try again in a minute".
            String code = errorCode(ex.getResponseBodyAsString());
            log.warn("Plaid refused {}: status={} code={}", path, ex.getStatusCode().value(), code);
            throw new PlaidCallFailed(code, "The bank service refused the request", ex);
        } catch (PlaidCallFailed alreadyClassified) {
            throw alreadyClassified;
        } catch (Exception ex) {
            log.warn("Could not reach Plaid at {}: {}", path, ex.toString());
            throw new PlaidCallFailed(null, "The bank service could not be reached", ex);
        }
    }

    /** A Plaid call that failed, carrying the provider's own error code where there was one. */
    public static class PlaidCallFailed extends RuntimeException {

        private final String errorCode;

        public PlaidCallFailed(String errorCode, String message, Throwable cause) {
            super(message, cause);
            this.errorCode = errorCode;
        }

        /** The provider's code, or null when the call never got far enough to produce one. */
        public String errorCode() {
            return errorCode;
        }

        /** True when the right answer is to wait and try again rather than to tell the user. */
        public boolean worthRetrying() {
            return errorCode == null || PlaidError.worthRetrying(errorCode);
        }
    }

    /** Reads {@code error_code} out of an error body without letting a bad body throw. */
    private static String errorCode(String responseBody) {
        if (responseBody == null || responseBody.isBlank()) {
            return null;
        }
        try {
            return PlaidError.codeOf(new ObjectMapper().readValue(responseBody, Map.class));
        } catch (Exception unreadable) {
            return null;
        }
    }
}