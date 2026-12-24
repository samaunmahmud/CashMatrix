package com.expensetracker.expensetracker.config;

import com.expensetracker.expensetracker.plaid.WebhookVerifier;
import org.jose4j.jwk.PublicJsonWebKey;
import org.jose4j.lang.JoseException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Wires the webhook verifier, with the provider's signing keys fetched by id and cached.
 *
 * <p>The keys are fetched rather than configured because the provider rotates them, and a
 * verifier with a key pinned in a config file starts rejecting real webhooks the day that
 * happens. They are cached because the alternative is an outbound call on every webhook, which
 * turns the endpoint into an amplifier for anyone sending rubbish at it.
 *
 * <p>A key that fails to fetch is not cached, so a blip does not become a lasting outage; an
 * unknown key id is cached as a miss for a short while, so an attacker cannot make the app call
 * the provider once per made-up key id.
 */
@Configuration
public class PlaidWebhookConfig {

    private static final Logger log = LoggerFactory.getLogger(PlaidWebhookConfig.class);

    /** How long a miss is remembered, so made-up key ids cannot be used to drive outbound calls. */
    private static final Duration REMEMBER_MISSES_FOR = Duration.ofMinutes(10);

    private record Miss(Instant at) {
    }

    @Bean
    WebhookVerifier webhookVerifier(WebClient plaidWebClient, PlaidConfig plaidConfig) {
        Map<String, PublicJsonWebKey> cache = new ConcurrentHashMap<>();
        Map<String, Miss> misses = new ConcurrentHashMap<>();
        return new WebhookVerifier(keyId -> {
            PublicJsonWebKey known = cache.get(keyId);
            if (known != null) {
                return known;
            }
            Miss miss = misses.get(keyId);
            if (miss != null && miss.at().isAfter(Instant.now().minus(REMEMBER_MISSES_FOR))) {
                return null;
            }
            PublicJsonWebKey fetched = fetch(plaidWebClient, plaidConfig, keyId);
            if (fetched == null) {
                misses.put(keyId, new Miss(Instant.now()));
                return null;
            }
            cache.put(keyId, fetched);
            return fetched;
        });
    }

    @SuppressWarnings("unchecked")
    private static PublicJsonWebKey fetch(WebClient plaid, PlaidConfig config, String keyId) {
        try {
            Map<String, Object> answer = plaid.post()
                    .uri("/webhook_verification_key/get")
                    .bodyValue(Map.of("client_id", config.getClientId(), "secret", config.getSecret(),
                            "key_id", keyId))
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
            Object key = answer == null ? null : answer.get("key");
            if (!(key instanceof Map<?, ?> jwk)) {
                return null;
            }
            return PublicJsonWebKey.Factory.newPublicJwk((Map<String, Object>) jwk);
        } catch (JoseException | RuntimeException cannotFetch) {
            log.warn("Could not fetch the webhook verification key {}: {}", keyId, cannotFetch.toString());
            return null;
        }
    }
}
