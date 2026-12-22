package com.expensetracker.expensetracker.config;

import java.sql.Connection;
import java.sql.Driver;
import java.util.Map;
import java.util.Properties;
import java.util.function.Predicate;

/**
 * Keeps the public demo open when PostgreSQL can't be reached (Render's free database is deleted after 30 days).
 *
 * With APP_DB_FALLBACK=memory the app checks the database before it starts and, if there is no answer, runs on an empty
 * in-memory one. Nothing written there would survive a restart, so {@link AccountsGate} turns away sign-ups and logins
 * and only the read-only demo account works. The database is tried again on every start.
 */
public final class StandbyDatabase {

    public static final String ACTIVE = "app.standby";

    private StandbyDatabase() {
    }

    public static void applyFrom(Map<String, String> env) {
        settings(env, StandbyDatabase::answers).forEach(System::setProperty);
    }

    /** The settings to start with: none when the real database should be used. */
    static Map<String, String> settings(Map<String, String> env, Predicate<Map<String, String>> answers) {
        boolean wanted = "memory".equalsIgnoreCase(env.getOrDefault("APP_DB_FALLBACK", "").trim());
        if (!wanted || answers.test(env)) return Map.of();
        // Logging isn't set up this early.
        System.err.println("WARN CashMatrix: the database doesn't answer. Starting on an in-memory one: demo only, no sign-ups or logins.");
        return Map.of(
                ACTIVE, "true",
                "spring.datasource.url", "jdbc:h2:mem:standby;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
                "spring.datasource.username", "sa",
                "spring.datasource.password", "",
                // The migrations are written for PostgreSQL; here Hibernate builds the tables.
                "spring.flyway.enabled", "false",
                "spring.jpa.hibernate.ddl-auto", "create");
    }

    // Two tries: a sleeping free server is slow to make its first connection.
    private static boolean answers(Map<String, String> env) {
        return connects(env) || connects(env);
    }

    private static boolean connects(Map<String, String> env) {
        String url = "jdbc:postgresql://" + env.get("DB_HOST") + ":" + env.getOrDefault("DB_PORT", "5432") + "/" + env.get("DB_NAME");
        Properties login = new Properties();
        login.setProperty("user", env.getOrDefault("DB_USERNAME", ""));
        login.setProperty("password", env.getOrDefault("DB_PASSWORD", ""));
        login.setProperty("connectTimeout", "20");
        login.setProperty("loginTimeout", "25");
        login.setProperty("socketTimeout", "20");
        try {
            // The driver itself, not DriverManager, which may not see drivers inside the packaged jar this early.
            Driver driver = (Driver) Class.forName("org.postgresql.Driver", true, Thread.currentThread().getContextClassLoader())
                    .getDeclaredConstructor().newInstance();
            try (Connection connection = driver.connect(url, login)) {
                return connection != null && connection.isValid(5);
            }
        } catch (Exception e) {
            System.err.println("WARN CashMatrix: database check failed: " + e.getMessage());
            return false;
        }
    }
}
