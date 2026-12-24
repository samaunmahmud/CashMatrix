package com.expensetracker.expensetracker;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Starts the app with its production settings on a real PostgreSQL. Each test has a schema of its own, which it empties
 * first. Runs in CI; locally, set CASHMATRIX_TEST_POSTGRES to a throwaway database (jdbc:postgresql://.../cashmatrix_test)
 * with SPRING_DATASOURCE_USERNAME and SPRING_DATASOURCE_PASSWORD.
 */
@EnabledIfEnvironmentVariable(named = "CASHMATRIX_TEST_POSTGRES", matches = "jdbc:postgresql:.*_test")
class MigrationTest {

    private static final String USER = System.getenv().getOrDefault("SPRING_DATASOURCE_USERNAME", "postgres");
    private static final String PASSWORD = System.getenv().getOrDefault("SPRING_DATASOURCE_PASSWORD", "");

    private static String url(String schema) {
        return System.getenv("CASHMATRIX_TEST_POSTGRES") + "?currentSchema=" + schema;
    }

    private static JdbcTemplate emptySchema(String schema) {
        JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(url(schema), USER, PASSWORD));
        jdbc.execute("drop schema if exists " + schema + " cascade");
        jdbc.execute("create schema " + schema);
        return jdbc;
    }

    /** Starts the whole app and stops it again. With "validate" it refuses to start if the tables don't fit the code. */
    private static void start(String schema, String... more) {
        List<String> args = new ArrayList<>(List.of(
                "--spring.profiles.active=prod",
                "--spring.datasource.url=" + url(schema),
                "--spring.datasource.username=" + USER,
                "--spring.datasource.password=" + PASSWORD,
                "--spring.datasource.driver-class-name=org.postgresql.Driver",
                "--jwt.secret=test-only-secret-test-only-secret-test-only-secret-1234",
                "--plaid.client-id=test", "--plaid.secret=test",
                "--server.port=0"));
        args.addAll(List.of(more));
        // The other tests' settings come in as environment variables, which would hide the production ones.
        if (more.length == 0) args.addAll(List.of("--spring.jpa.hibernate.ddl-auto=validate", "--spring.flyway.enabled=true"));
        try (ConfigurableApplicationContext app = SpringApplication.run(ExpenseTrackerApplication.class, args.toArray(String[]::new))) {
            assertThat(app.isRunning()).isTrue();
        }
    }

    @Test
    void theMigrationsBuildTheSameTablesAsTheEntitiesDescribe() {
        JdbcTemplate byHibernate = emptySchema("by_hibernate");
        start("by_hibernate", "--spring.flyway.enabled=false", "--spring.jpa.hibernate.ddl-auto=create");
        JdbcTemplate byMigrations = emptySchema("by_migrations");
        start("by_migrations");

        assertThat(describe(byMigrations)).isEqualTo(describe(byHibernate));
    }

    @Test
    void aDatabaseMadeByAnEarlyVersionIsBroughtUpToDateAndKeepsItsData() {
        JdbcTemplate fresh = emptySchema("fresh");
        start("fresh");
        JdbcTemplate early = emptySchema("early");
        new ResourceDatabasePopulator(new ClassPathResource("database-made-by-an-early-version.sql")).execute(early.getDataSource());

        start("early");

        assertThat(describe(early)).isEqualTo(describe(fresh));
        assertThat(early.queryForObject("select count(*) from users where email = 'early@example.com'", Integer.class)).isEqualTo(1);
        assertThat(early.queryForObject("select amount from transactions", String.class)).isEqualTo("12.34");
        assertThat(early.queryForObject("select email_sent from notifications", Boolean.class)).isFalse();
        assertThat(early.queryForObject("select plaid_access_token from bank_accounts", String.class)).startsWith("enc:v1:");

        start("early"); // starting again changes nothing
        assertThat(early.queryForObject("select count(*) from flyway_schema_history where success", Integer.class)).isEqualTo(6); // the baseline, V1, V2, V3, V4 and V5
    }

    /** Every column, key and check in the schema, without the names PostgreSQL or Hibernate made up for them. */
    private static Set<String> describe(JdbcTemplate jdbc) {
        Set<String> facts = new TreeSet<>(jdbc.queryForList("""
                select t.relname || '.' || a.attname || ' ' || format_type(a.atttypid, a.atttypmod)
                       || case when a.attnotnull then ' not null' else '' end
                       || case when a.attidentity <> '' then ' identity' else '' end
                       || coalesce(' default ' || pg_get_expr(d.adbin, d.adrelid), '')
                from pg_attribute a
                join pg_class t on t.oid = a.attrelid
                left join pg_attrdef d on d.adrelid = t.oid and d.adnum = a.attnum
                where t.relnamespace = current_schema()::regnamespace and t.relkind = 'r' and a.attnum > 0
                  and not a.attisdropped and t.relname <> 'flyway_schema_history'
                """, String.class));
        jdbc.queryForList("""
                select conrelid::regclass || ' ' || pg_get_constraintdef(oid) from pg_constraint
                where connamespace = current_schema()::regnamespace and contype in ('p', 'u', 'f', 'c')
                  and conrelid <> coalesce(to_regclass('flyway_schema_history'), 0)
                """, String.class).forEach(constraint -> facts.add(withSortedValues(constraint)));
        assertThat(facts).hasSizeGreaterThan(100);
        return facts;
    }

    /** "type in (B, A)" and "type in (A, B)" are the same rule. */
    private static String withSortedValues(String constraint) {
        if (!constraint.contains("CHECK")) return constraint;
        Matcher value = Pattern.compile("'([A-Z_]+)'").matcher(constraint);
        Set<String> values = new TreeSet<>();
        while (value.find()) values.add(value.group(1));
        return constraint.substring(0, constraint.indexOf("ANY")) + values;
    }
}
