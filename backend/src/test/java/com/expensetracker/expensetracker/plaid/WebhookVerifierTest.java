package com.expensetracker.expensetracker.plaid;

import org.jose4j.jwk.EllipticCurveJsonWebKey;
import org.jose4j.jwk.EcJwkGenerator;
import org.jose4j.jwk.PublicJsonWebKey;
import org.jose4j.jws.AlgorithmIdentifiers;
import org.jose4j.jws.JsonWebSignature;
import org.jose4j.keys.EllipticCurves;
import org.jose4j.lang.JoseException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * Proving a webhook came from the provider.
 *
 * <p>This is the only endpoint in the app without a login in front of it, so a mistake here is
 * not a bug but a way for a stranger to mark somebody's bank broken. Each test below is one of
 * the ways that could happen.
 *
 * <p>The keys are generated in the test, so nothing real is needed and the signing side is under
 * the test's control — which is what makes it possible to forge things on purpose.
 */
class WebhookVerifierTest {

    private static final Instant NOW = Instant.parse("2026-12-24T12:00:00Z");
    private static final String KEY_ID = "6c5516e1-92dc-479e-a8ff-5a51992e0001";

    private EllipticCurveJsonWebKey key;
    private WebhookVerifier verifier;

    @BeforeEach
    void aKeyTheProviderWouldSignWith() throws JoseException {
        key = EcJwkGenerator.generateJwk(EllipticCurves.P256);
        key.setKeyId(KEY_ID);
        verifier = new WebhookVerifier(id -> KEY_ID.equals(id) ? (PublicJsonWebKey) key : null);
    }

    /** A header the provider would send for this body. */
    private String sign(byte[] body, Instant issuedAt, String keyId, String algorithm) throws JoseException {
        JsonWebSignature jws = new JsonWebSignature();
        jws.setPayload(org.jose4j.json.JsonUtil.toJson(Map.of(
                "iat", issuedAt.getEpochSecond(),
                "request_body_sha256", WebhookVerifier.sha256(body))));
        jws.setAlgorithmHeaderValue(algorithm);
        jws.setKeyIdHeaderValue(keyId);
        jws.setKey(key.getPrivateKey());
        return jws.getCompactSerialization();
    }

    private static byte[] body(String json) {
        return json.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void aProperlySignedWebhookIsAccepted() throws JoseException {
        byte[] payload = body("{\"webhook_type\":\"ITEM\",\"webhook_code\":\"ERROR\"}");

        assertThatCode(() -> verifier.verify(sign(payload, NOW, KEY_ID, AlgorithmIdentifiers.ECDSA_USING_P256_CURVE_AND_SHA256), payload, NOW))
                .doesNotThrowAnyException();
    }

    @Test
    void aValidSignatureOverADifferentBodyIsRefused() throws JoseException {
        // The attack this stops: capture one real webhook's header and send it with a body that
        // says a different bank has broken. The signature is genuine; the hash is not.
        byte[] real = body("{\"item_id\":\"mine\"}");
        String header = sign(real, NOW, KEY_ID, AlgorithmIdentifiers.ECDSA_USING_P256_CURVE_AND_SHA256);

        assertThatThrownBy(() -> verifier.verify(header, body("{\"item_id\":\"yours\"}"), NOW))
                .isInstanceOf(WebhookVerifier.NotVerified.class)
                .hasMessageContaining("body does not match");
    }

    @Test
    void anOldSignatureIsRefusedSoOneCapturedWebhookCannotBeReplayedForEver() throws JoseException {
        byte[] payload = body("{\"item_id\":\"mine\"}");
        Instant longAgo = NOW.minus(Duration.ofMinutes(30));

        assertThatThrownBy(() -> verifier.verify(sign(payload, longAgo, KEY_ID, AlgorithmIdentifiers.ECDSA_USING_P256_CURVE_AND_SHA256), payload, NOW))
                .isInstanceOf(WebhookVerifier.NotVerified.class)
                .hasMessageContaining("time window");
    }

    @Test
    void aSignatureFromTheFutureIsRefusedToo() throws JoseException {
        // A one-sided window lets a token dated next year be replayed indefinitely.
        byte[] payload = body("{\"item_id\":\"mine\"}");
        Instant ahead = NOW.plus(Duration.ofHours(2));

        assertThatThrownBy(() -> verifier.verify(sign(payload, ahead, KEY_ID, AlgorithmIdentifiers.ECDSA_USING_P256_CURVE_AND_SHA256), payload, NOW))
                .isInstanceOf(WebhookVerifier.NotVerified.class)
                .hasMessageContaining("time window");
    }

    @Test
    void justInsideTheWindowIsStillAccepted() throws JoseException {
        byte[] payload = body("{\"item_id\":\"mine\"}");
        Instant edge = NOW.minus(WebhookVerifier.MAX_AGE).plusSeconds(1);

        assertThatCode(() -> verifier.verify(sign(payload, edge, KEY_ID, AlgorithmIdentifiers.ECDSA_USING_P256_CURVE_AND_SHA256), payload, NOW))
                .doesNotThrowAnyException();
    }

    @Test
    void aTokenSignedWithNoAlgorithmAtAllIsRefused() {
        // The classic JWT hole: a token names its own algorithm, and a verifier that believes it
        // will happily accept "none" and verify nothing.
        byte[] payload = body("{\"item_id\":\"mine\"}");
        String unsigned = base64Url("{\"alg\":\"none\",\"kid\":\"" + KEY_ID + "\"}") + "."
                + base64Url("{\"iat\":" + NOW.getEpochSecond() + ",\"request_body_sha256\":\""
                + WebhookVerifier.sha256(payload) + "\"}") + ".";

        assertThatThrownBy(() -> verifier.verify(unsigned, payload, NOW))
                .isInstanceOf(WebhookVerifier.NotVerified.class)
                .hasMessageContaining("algorithm");
    }

    @Test
    void aTokenNamingAKeyWeDoNotKnowIsRefused() throws JoseException {
        byte[] payload = body("{\"item_id\":\"mine\"}");

        assertThatThrownBy(() -> verifier.verify(sign(payload, NOW, "someone-elses-key", AlgorithmIdentifiers.ECDSA_USING_P256_CURVE_AND_SHA256), payload, NOW))
                .isInstanceOf(WebhookVerifier.NotVerified.class)
                .hasMessageContaining("unknown key");
    }

    @Test
    void aSignatureFromTheWrongKeyIsRefused() throws JoseException {
        byte[] payload = body("{\"item_id\":\"mine\"}");
        EllipticCurveJsonWebKey theirs = EcJwkGenerator.generateJwk(EllipticCurves.P256);
        theirs.setKeyId(KEY_ID);
        JsonWebSignature forged = new JsonWebSignature();
        forged.setPayload(org.jose4j.json.JsonUtil.toJson(Map.of(
                "iat", NOW.getEpochSecond(), "request_body_sha256", WebhookVerifier.sha256(payload))));
        forged.setAlgorithmHeaderValue(AlgorithmIdentifiers.ECDSA_USING_P256_CURVE_AND_SHA256);
        forged.setKeyIdHeaderValue(KEY_ID);
        forged.setKey(theirs.getPrivateKey());

        assertThatThrownBy(() -> verifier.verify(forged.getCompactSerialization(), payload, NOW))
                .isInstanceOf(WebhookVerifier.NotVerified.class)
                .hasMessageContaining("bad signature");
    }

    @Test
    void aMissingOrNonsenseHeaderIsRefusedWithoutThrowingSomethingElse() {
        byte[] payload = body("{}");

        assertThatThrownBy(() -> verifier.verify(null, payload, NOW)).isInstanceOf(WebhookVerifier.NotVerified.class);
        assertThatThrownBy(() -> verifier.verify("", payload, NOW)).isInstanceOf(WebhookVerifier.NotVerified.class);
        assertThatThrownBy(() -> verifier.verify("not.a.token", payload, NOW)).isInstanceOf(WebhookVerifier.NotVerified.class);
    }

    @Test
    void aTokenWithNoBodyHashIsRefusedRatherThanTreatedAsMatching() throws JoseException {
        byte[] payload = body("{\"item_id\":\"mine\"}");
        JsonWebSignature jws = new JsonWebSignature();
        jws.setPayload(org.jose4j.json.JsonUtil.toJson(Map.of("iat", NOW.getEpochSecond())));
        jws.setAlgorithmHeaderValue(AlgorithmIdentifiers.ECDSA_USING_P256_CURVE_AND_SHA256);
        jws.setKeyIdHeaderValue(KEY_ID);
        jws.setKey(key.getPrivateKey());

        assertThatThrownBy(() -> verifier.verify(jws.getCompactSerialization(), payload, NOW))
                .isInstanceOf(WebhookVerifier.NotVerified.class)
                .hasMessageContaining("does not hash the body");
    }

    @Test
    void theBodyHashIsLowerCaseHexOfTheExactBytes() {
        // Known value, so a change to the hashing is caught here rather than in production.
        assertThat(WebhookVerifier.sha256("abc".getBytes(StandardCharsets.UTF_8)))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }

    private static String base64Url(String text) {
        return java.util.Base64.getUrlEncoder().withoutPadding()
                .encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }
}
