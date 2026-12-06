package ar.edu.utn.frc.tup.p4;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Applies the real migrations on a fresh PostgreSQL and checks the late-delivery columns of the attempts: three
 * nullable columns and a check that only admits the time-limit policies Motor sends. Skipped when Docker is not
 * available, like the other PostgreSQL tests.
 */
@Testcontainers(disabledWithoutDocker = true)
class AttemptLateDeliveryMigrationPostgresTest {

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(AttemptLateDeliveryMigrationPostgresTest.class);

    private static JdbcTemplate jdbc;

    @BeforeAll
    static void migrate() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").target("226").load().migrate();
        jdbc = new JdbcTemplate(dataSource);
    }

    @Test
    void theLateDeliveryColumnsAreNullable() {
        List<String> nullable = jdbc.queryForList("SELECT column_name FROM information_schema.columns "
                + "WHERE table_schema = current_schema() AND table_name = 'attempts' "
                + "AND column_name IN ('on_time_limit', 'late_until', 'late_close_at') AND is_nullable = 'YES'",
                String.class);

        assertThat(nullable).containsExactlyInAnyOrder("on_time_limit", "late_until", "late_close_at");
    }

    @Test
    void theCheckOnlyAdmitsTheKnownPolicies() {
        String definition = jdbc.queryForObject("SELECT pg_get_constraintdef(oid) FROM pg_constraint "
                + "WHERE conname = 'ck_attempts_on_time_limit'", String.class);

        assertThat(definition).contains("CLOSE", "SUBMIT", "MARK_LATE").doesNotContain("EXTEND");
    }
}
