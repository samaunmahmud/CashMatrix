package com.expensetracker.expensetracker.security;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * Refuses to start when {@code jwt.secret} could not sign a token.
 *
 * <p>Without this the app starts perfectly, serves the sign-in page, accepts a new account into the
 * database, and only then throws: HS256 needs a key of at least 256 bits, and the first thing it is
 * asked to do is mint that user a token. The person following the README sees "sign-up failed",
 * a 500 with no explanation, and a row already written to users. The placeholder shipped in
 * application-example.properties was 29 bytes, so copying the example exactly -- the one path every
 * new reader takes -- was the path that broke.
 *
 * <p>A startup failure is the right place for this. The secret cannot become valid later, and a
 * configuration mistake should stop the process rather than wait to surface as a runtime error on
 * whichever request happens to need it first.
 *
 * <p>Deliberately not generating a secret when one is missing. A generated key would change on every
 * restart, silently signing out every user, and would hide a misconfiguration in production rather
 * than report it.
 */
@Component
public class JwtSecretCheck {

    /** HS256 signs with a 256-bit key, so anything shorter is rejected by the JWT library. */
    static final int MINIMUM_BYTES = 32;

    /** The placeholder in application-example.properties. Present means nobody filled the file in. */
    static final String PLACEHOLDER = "GENERATE_A_LONG_RANDOM_SECRET";

    private final String secret;

    public JwtSecretCheck(@Value("${jwt.secret:}") String secret) {
        this.secret = secret;
    }

    @PostConstruct
    void check() {
        complain(secret);
    }

    /** Package-private so the rule can be tested without standing up the whole application. */
    static void complain(String secret) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException(problem("jwt.secret is not set."));
        }
        if (secret.equals(PLACEHOLDER)) {
            throw new IllegalStateException(problem(
                    "jwt.secret is still the placeholder from application-example.properties."));
        }
        int bytes = secret.getBytes(StandardCharsets.UTF_8).length;
        if (bytes < MINIMUM_BYTES) {
            throw new IllegalStateException(problem(
                    "jwt.secret is " + bytes + " bytes. Signing tokens needs at least " + MINIMUM_BYTES + "."));
        }
    }

    private static String problem(String what) {
        return what + " Nobody could sign in, so the application will not start."
                + "\nSet it in backend/src/main/resources/application.properties, or as the JWT_SECRET"
                + " environment variable. Generate one with:"
                + "\n\n    openssl rand -base64 48\n";
    }
}
