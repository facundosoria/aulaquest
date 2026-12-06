package ar.edu.utn.frc.tup.p4;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.jdbc.core.JdbcTemplate;

/** Verifies the reward policy upgrade from an already migrated V107 database. */
class RepeatRewardsMigrationTest {
    private static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(RepeatRewardsMigrationTest.class);

    @Test
    void upgradeFromV107AddsSuppressionWithoutChangingHistoricalAwards() {
        PGSimpleDataSource source = new PGSimpleDataSource();
        source.setUrl(DATABASE.getJdbcUrl());
        source.setUser(DATABASE.getUsername());
        source.setPassword(DATABASE.getPassword());
        Flyway.configure().dataSource(source).target(MigrationVersion.fromVersion("107")).load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(source);
        UUID author = UUID.randomUUID();
        UUID challenge = UUID.randomUUID();
        UUID version = UUID.randomUUID();
        UUID attempt = UUID.randomUUID();
        jdbc.update("INSERT INTO challenge (id, author_id, type, status, created_by, organization_id) "
                        + "VALUES (?, ?, 'THEORETICAL', 'PUBLISHED', ?, ?)",
                challenge, author, author, TestOrganizations.TEST_ORGANIZATION);
        jdbc.update("INSERT INTO challenge_version (id, challenge_id, version_number, title, difficulty, created_by) "
                        + "VALUES (?, ?, 1, 'Historical reward', 'BASIC', ?)", version, challenge, author);
        jdbc.update("INSERT INTO attempt (id, student_id, challenge_id, challenge_version_id, course_id, "
                        + "status, correction_idempotency_key, created_by, organization_id, coins, experience) "
                        + "VALUES (?, ?, ?, ?, ?, 'COMPLETED', ?, ?, ?, 75.50, 120)",
                attempt, UUID.randomUUID(), challenge, version, UUID.randomUUID(), attempt.toString(), author,
                TestOrganizations.TEST_ORGANIZATION);

        Flyway upgraded = Flyway.configure().dataSource(source).target(MigrationVersion.fromVersion("108")).load();
        upgraded.migrate();
        upgraded.validate();

        assertThat(upgraded.info().current().getVersion()).isEqualTo(MigrationVersion.fromVersion("108"));
        assertThat(jdbc.queryForObject("SELECT rewards_suppressed FROM attempt WHERE id = ?", Boolean.class, attempt))
                .isFalse();
        assertThat(jdbc.queryForObject("SELECT coins FROM attempt WHERE id = ?", BigDecimal.class, attempt))
                .isEqualByComparingTo("75.50");
        assertThat(jdbc.queryForObject("SELECT experience FROM attempt WHERE id = ?", Integer.class, attempt))
                .isEqualTo(120);
    }
}
