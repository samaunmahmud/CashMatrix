package com.expensetracker.expensetracker.config;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class StandbyDatabaseTest {

    @Test
    void aDatabaseThatAnswersIsUsedAsItIs() {
        assertThat(StandbyDatabase.settings(Map.of("APP_DB_FALLBACK", "memory"), env -> true)).isEmpty();
    }

    @Test
    void aMissingDatabaseIsReplacedByAnInMemoryOne() {
        Map<String, String> settings = StandbyDatabase.settings(Map.of("APP_DB_FALLBACK", "memory"), env -> false);
        assertThat(settings).containsEntry(StandbyDatabase.ACTIVE, "true");
        assertThat(settings.get("spring.datasource.url")).startsWith("jdbc:h2:mem:");
        assertThat(settings).containsEntry("spring.flyway.enabled", "false").containsEntry("spring.jpa.hibernate.ddl-auto", "create");
    }

    @Test
    void withoutTheSettingAMissingDatabaseStillStopsTheApp() {
        assertThat(StandbyDatabase.settings(Map.of(), env -> false)).isEmpty();
        assertThat(StandbyDatabase.settings(Map.of("APP_DB_FALLBACK", "off"), env -> false)).isEmpty();
    }
}
