package com.expensetracker.expensetracker.security;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtSecretCheckTest {

    @Test
    void refusesToStartWithoutASecret() {
        assertThatThrownBy(() -> JwtSecretCheck.complain(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not set")
                .hasMessageContaining("openssl rand");
    }

    @Test
    void refusesTheExamplePlaceholder() {
        assertThatThrownBy(() -> JwtSecretCheck.complain(JwtSecretCheck.PLACEHOLDER))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("placeholder");
    }

    @Test
    void refusesASecretTooShortToSignWith() {
        // 31 bytes: one short. The old placeholder was 29, which is why sign-up failed rather than
        // the application refusing to start.
        assertThatThrownBy(() -> JwtSecretCheck.complain("a".repeat(31)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("31 bytes");
    }

    @Test
    void acceptsASecretLongEnoughToSignWith() {
        assertThatCode(() -> JwtSecretCheck.complain("a".repeat(32))).doesNotThrowAnyException();
    }

    /**
     * The example file is the one path every new reader takes, so it is checked rather than trusted.
     * Its placeholder must be refused loudly at startup, not accepted and then fail on the first
     * sign-up -- and it must be refused for being a placeholder, not merely for being short, so the
     * message tells the reader what to do.
     */
    @Test
    void theShippedExampleFailsClearlyRatherThanAtSignUp() throws IOException {
        Properties example = new Properties();
        try (InputStream file = getClass().getResourceAsStream("/application-example.properties")) {
            assertThat(file).as("application-example.properties is on the classpath").isNotNull();
            example.load(file);
        }
        String secret = example.getProperty("jwt.secret");

        assertThat(secret).isEqualTo(JwtSecretCheck.PLACEHOLDER);
        assertThatThrownBy(() -> JwtSecretCheck.complain(secret))
                .hasMessageContaining("placeholder")
                .hasMessageContaining("openssl rand");
    }

    /** The real configuration the tests run under has to pass the same rule. */
    @Test
    void theTestConfigurationIsItselfValid() throws IOException {
        Properties testing = new Properties();
        try (InputStream file = getClass().getResourceAsStream("/application.properties")) {
            testing.load(file);
        }
        String secret = testing.getProperty("jwt.secret");

        assertThat(secret.getBytes(StandardCharsets.UTF_8).length)
                .isGreaterThanOrEqualTo(JwtSecretCheck.MINIMUM_BYTES);
        assertThatCode(() -> JwtSecretCheck.complain(secret)).doesNotThrowAnyException();
    }
}
