package com.expensetracker.expensetracker.plaid;

import org.jose4j.jwk.PublicJsonWebKey;
import org.jose4j.jws.JsonWebSignature;
import org.jose4j.lang.JoseException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.function.Function;

/**
 * Proves a webhook really came from the provider before anything acts on it.
 *
 * <p>Without this the endpoint is a button on the open internet that marks somebody's bank broken,
 * or worse, makes the app go and fetch. The provider signs each webhook with an ES256 token in the
 * {@code Plaid-Verification} header; the token carries a SHA-256 of the body, and its key is
 * fetched by id and cached.
 *
 * <p>Three checks, and all three matter.
 *
 * <p><b>The signature.</b> Against the provider's public key for the key id in the token's header.
 * The algorithm is pinned to ES256: a token is allowed to name its own algorithm, and a verifier
 * that believes it will accept {@code none}.
 *
 * <p><b>The body.</b> The token says what the body's hash should be. Checking the signature alone
 * would let a valid token be replayed over a different body. The comparison is constant-time,
 * because a hash compared byte by byte with an early exit leaks where it stopped.
 *
 * <p><b>The clock.</b> A token older than five minutes is refused, so a signed webhook captured
 * once cannot be replayed for ever.
 *
 * <p>Pure apart from the key lookup, which is handed in, so the whole thing can be tested against
 * keys generated in the test.
 */
public class WebhookVerifier {

    /** How old a signature may be. The provider's own guidance is five minutes. */
    public static final Duration MAX_AGE = Duration.ofMinutes(5);

    private static final String ES256 = "ES256";

    private final Function<String, PublicJsonWebKey> keys;

    /** @param keys looks up the provider's verification key by its id, or returns null */
    public WebhookVerifier(Function<String, PublicJsonWebKey> keys) {
        this.keys = keys;
    }

    /** Why a webhook was refused. Never shown to a caller: an attacker should learn nothing. */
    public static class NotVerified extends RuntimeException {
        public NotVerified(String why) {
            super(why);
        }
    }

    /**
     * Checks one webhook.
     *
     * @param header the {@code Plaid-Verification} header
     * @param body   the raw request body, exactly as received — re-serialising it changes the hash
     * @throws NotVerified if anything does not line up
     */
    public void verify(String header, byte[] body, Instant now) {
        if (header == null || header.isBlank()) {
            throw new NotVerified("no verification header");
        }
        JsonWebSignature signature = new JsonWebSignature();
        try {
            signature.setCompactSerialization(header);
        } catch (JoseException malformed) {
            throw new NotVerified("the verification header is not a token");
        }
        // Pinned, and set before the key: a token that names its own algorithm can name "none".
        if (!ES256.equals(signature.getAlgorithmHeaderValue())) {
            throw new NotVerified("unexpected signing algorithm");
        }
        signature.setAlgorithmConstraints(new org.jose4j.jwa.AlgorithmConstraints(
                org.jose4j.jwa.AlgorithmConstraints.ConstraintType.PERMIT, ES256));

        String keyId = signature.getKeyIdHeaderValue();
        if (keyId == null || keyId.isBlank()) {
            throw new NotVerified("the token names no key");
        }
        PublicJsonWebKey key = keys.apply(keyId);
        if (key == null) {
            throw new NotVerified("unknown key");
        }
        signature.setKey(key.getPublicKey());

        boolean valid;
        try {
            valid = signature.verifySignature();
        } catch (JoseException cannotVerify) {
            throw new NotVerified("the signature could not be checked");
        }
        if (!valid) {
            throw new NotVerified("bad signature");
        }

        Map<String, Object> claims = claims(signature);
        Object issued = claims.get("iat");
        if (!(issued instanceof Number seconds)) {
            throw new NotVerified("the token is not dated");
        }
        Instant issuedAt = Instant.ofEpochSecond(seconds.longValue());
        // Both directions: a token from the future is as wrong as one from last week.
        if (issuedAt.isBefore(now.minus(MAX_AGE)) || issuedAt.isAfter(now.plus(MAX_AGE))) {
            throw new NotVerified("the token is outside the time window");
        }

        Object claimed = claims.get("request_body_sha256");
        if (!(claimed instanceof String expected) || expected.isBlank()) {
            throw new NotVerified("the token does not hash the body");
        }
        if (!MessageDigest.isEqual(sha256(body).getBytes(StandardCharsets.US_ASCII),
                expected.toLowerCase(java.util.Locale.ROOT).getBytes(StandardCharsets.US_ASCII))) {
            throw new NotVerified("the body does not match the signature");
        }
    }

    private static Map<String, Object> claims(JsonWebSignature signature) {
        try {
            return org.jose4j.json.JsonUtil.parseJson(signature.getPayload());
        } catch (JoseException unreadable) {
            throw new NotVerified("the token's claims could not be read");
        }
    }

    /** Lower-case hex SHA-256, which is the form the token carries. */
    public static String sha256(byte[] body) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required of every JVM", impossible);
        }
    }
}
