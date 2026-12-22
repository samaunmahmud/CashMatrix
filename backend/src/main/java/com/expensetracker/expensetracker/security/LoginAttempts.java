package com.expensetracker.expensetracker.security;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Stops someone guessing a password by trying thousands: ten tries per email address in fifteen minutes.
 *
 * Counted by email and not by network address, which the hosting proxy hides and an attacker can change. The cost is that
 * a stranger can use up someone's tries, but a passkey still signs them in. Addresses without an account are counted too,
 * so the answer never reveals who has one. Kept in memory: it starts empty after a restart, and suits one server.
 */
@Component
public class LoginAttempts {

    static final int MAX_TRIES = 10;
    static final Duration WINDOW = Duration.ofMinutes(15);
    static final int MAX_REMEMBERED = 10_000;

    private record Tries(int count, Instant until) {
    }

    private final Clock clock;
    // Oldest first, so a flood of made-up addresses pushes out the oldest and can't fill the memory.
    private final Map<String, Tries> byEmail = new LinkedHashMap<>();

    public LoginAttempts(Clock clock) {
        this.clock = clock;
    }

    /** Counts a try before the password is checked, so many sent at the same moment can't slip through together. */
    public synchronized void start(String email) {
        Instant now = clock.instant();
        String key = key(email);
        Tries tries = byEmail.get(key);
        if (tries != null && !now.isBefore(tries.until())) {
            byEmail.remove(key);
            tries = null;
        }
        if (tries == null) {
            if (byEmail.size() >= MAX_REMEMBERED) byEmail.remove(byEmail.keySet().iterator().next());
            byEmail.put(key, new Tries(1, now.plus(WINDOW)));
        } else if (tries.count() >= MAX_TRIES) {
            throw new TooManyTriesException(Duration.between(now, tries.until()));
        } else {
            byEmail.put(key, new Tries(tries.count() + 1, tries.until()));
        }
    }

    /** The password was right, so the earlier mistakes no longer count. */
    public synchronized void succeeded(String email) {
        byEmail.remove(key(email));
    }

    private static String key(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    public static class TooManyTriesException extends RuntimeException {

        private final long seconds;

        TooManyTriesException(Duration wait) {
            super("Too many tries. Wait " + minutes(wait) + " and try again, or sign in with a passkey.");
            this.seconds = Math.max(1, wait.toSeconds());
        }

        public long seconds() {
            return seconds;
        }

        private static String minutes(Duration wait) {
            long minutes = Math.max(1, (wait.toSeconds() + 59) / 60);
            return minutes == 1 ? "a minute" : minutes + " minutes";
        }
    }
}
