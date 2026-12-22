package com.expensetracker.expensetracker.security;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoginAttemptsTest {

    private Instant now = Instant.parse("2026-12-22T10:00:00Z");
    private final LoginAttempts attempts = new LoginAttempts(new Clock() {
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    });

    private void useAllTries(String email) {
        for (int i = 0; i < LoginAttempts.MAX_TRIES; i++) attempts.start(email);
    }

    @Test
    void theEleventhTryIsRefusedHoweverTheAddressIsTyped() {
        useAllTries("sam@example.com");
        assertThatThrownBy(() -> attempts.start(" Sam@Example.com"))
                .isInstanceOf(LoginAttempts.TooManyTriesException.class)
                .hasMessageContaining("15 minutes");
    }

    @Test
    void otherPeopleAreNotAffected() {
        useAllTries("sam@example.com");
        assertThatCode(() -> attempts.start("alex@example.com")).doesNotThrowAnyException();
    }

    @Test
    void waitingLetsThemTryAgainAndRefusedTriesDoNotExtendTheWait() {
        useAllTries("sam@example.com");
        now = now.plus(Duration.ofMinutes(14));
        assertThatThrownBy(() -> attempts.start("sam@example.com")).hasMessageContaining("a minute");
        now = now.plus(Duration.ofMinutes(1));
        assertThatCode(() -> useAllTries("sam@example.com")).doesNotThrowAnyException();
    }

    @Test
    void signingInClearsEarlierMistakes() {
        for (int i = 0; i < 9; i++) attempts.start("sam@example.com");
        attempts.succeeded("sam@example.com");
        assertThatCode(() -> useAllTries("sam@example.com")).doesNotThrowAnyException();
    }

    @Test
    void aFloodOfMadeUpAddressesForgetsTheOldestOnly() {
        attempts.start("first@example.com");
        for (int i = 0; i < LoginAttempts.MAX_REMEMBERED - 2; i++) attempts.start("x" + i + "@example.com");
        useAllTries("target@example.com");
        attempts.start("one-more@example.com");
        assertThatThrownBy(() -> attempts.start("target@example.com")).isInstanceOf(LoginAttempts.TooManyTriesException.class);
        assertThatCode(() -> useAllTries("first@example.com")).doesNotThrowAnyException();
    }
}
