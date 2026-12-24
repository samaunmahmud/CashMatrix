package com.expensetracker.expensetracker.controller;

import com.expensetracker.expensetracker.plaid.WebhookVerifier;
import com.expensetracker.expensetracker.service.ConnectionHealthService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Map;

/**
 * Where the provider tells us a connection has broken.
 *
 * <p>This is the only unauthenticated endpoint in the app, which is why the verification above it
 * is not optional: without it, anyone who finds the URL can mark a stranger's bank as broken, or
 * make the app go and fetch on command.
 *
 * <p>The body is taken as raw bytes rather than a parsed object, because the signature covers a
 * hash of exactly those bytes. Letting the framework parse and re-serialise it would change the
 * whitespace and break every signature.
 *
 * <p>Everything answers 200, including rejections. The provider retries on anything else, and a
 * webhook this app cannot use will not become usable on the fourth attempt — while a 401 would
 * tell whoever is probing that they found the right URL and only missed the signature.
 */
@RestController
@RequestMapping("/api/plaid")
@RequiredArgsConstructor
public class PlaidWebhookController {

    private static final Logger log = LoggerFactory.getLogger(PlaidWebhookController.class);

    private final WebhookVerifier verifier;
    private final ConnectionHealthService health;
    private final ObjectMapper json;
    private final Clock clock;

    @PostMapping("/webhook")
    public ResponseEntity<Map<String, String>> receive(
            @RequestHeader(value = "Plaid-Verification", required = false) String verification,
            @RequestBody byte[] body) {

        try {
            verifier.verify(verification, body, clock.instant());
        } catch (WebhookVerifier.NotVerified rejected) {
            // Logged at info with the reason, and answered with nothing: the sender learns only
            // that the request was received.
            log.info("Rejected a webhook: {}", rejected.getMessage());
            return ResponseEntity.status(HttpStatus.OK).body(Map.of("status", "ignored"));
        }

        Map<String, Object> payload;
        try {
            payload = json.readValue(new String(body, StandardCharsets.UTF_8), Map.class);
        } catch (Exception unreadable) {
            log.warn("A verified webhook had a body that could not be read");
            return ResponseEntity.ok(Map.of("status", "ignored"));
        }

        String itemId = string(payload.get("item_id"));
        String type = string(payload.get("webhook_type"));
        String code = string(payload.get("webhook_code"));
        if (itemId == null || type == null) {
            return ResponseEntity.ok(Map.of("status", "ignored"));
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> error = payload.get("error") instanceof Map<?, ?> map
                ? (Map<String, Object>) map : null;
        health.onWebhook(itemId, type, code, error);
        return ResponseEntity.ok(Map.of("status", "ok"));
    }

    private static String string(Object value) {
        return value instanceof String text && !text.isBlank() ? text : null;
    }
}
