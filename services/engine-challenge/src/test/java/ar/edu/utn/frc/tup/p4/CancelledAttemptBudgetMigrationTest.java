package ar.edu.utn.frc.tup.p4;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Verifies that V136 releases the budget of cancelled attempts without guessing which historical
 * cancellations were staff annulments.
 */
class CancelledAttemptBudgetMigrationTest {
    private static final PostgresTestDatabase DATABASE =
            PostgresTestDatabase.forClass(CancelledAttemptBudgetMigrationTest.class);

    @Test
    void releasesTheBudgetOfCancelledAttemptsAndKeepsFinishedOnesCounting() {
        PGSimpleDataSource source = new PGSimpleDataSource();
        source.setUrl(DATABASE.getJdbcUrl());
        source.setUser(DATABASE.getUsername());
        source.setPassword(DATABASE.getPassword());
        Flyway.configure().dataSource(source).target(MigrationVersion.fromVersion("135")).load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(source);
        UUID author = UUID.randomUUID();
        UUID challenge = UUID.randomUUID();
        UUID version = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        UUID course = UUID.randomUUID();
        UUID cancelled = UUID.randomUUID();
        UUID technicalWithFalse = UUID.randomUUID();
        UUID technicalWithNull = UUID.randomUUID();
        UUID finished = UUID.randomUUID();
        jdbc.update("INSERT INTO challenge (id, author_id, type, status, created_by, organization_id) "
                        + "VALUES (?, ?, 'THEORETICAL', 'PUBLISHED', ?, ?)",
                challenge, author, author, TestOrganizations.TEST_ORGANIZATION);
        jdbc.update("INSERT INTO challenge_version (id, challenge_id, version_number, title, difficulty, created_by) "
                        + "VALUES (?, ?, 1, 'Series', 'BASIC', ?)", version, challenge, author);
        insert(jdbc, cancelled, student, challenge, version, course, author, "FAILED", "CANCELLED");
        insert(jdbc, technicalWithFalse, student, challenge, version, course, author, "FAILED", "CANCELLED");
        jdbc.update("UPDATE attempt SET counts_toward_budget = FALSE WHERE id = ?", technicalWithFalse);
        insert(jdbc, technicalWithNull, student, challenge, version, course, author, "FAILED", "CANCELLED");
        insert(jdbc, finished, student, challenge, version, course, author, "COMPLETED", null);

        Flyway upgraded = Flyway.configure().dataSource(source).target(MigrationVersion.fromVersion("136")).load();
        upgraded.migrate();
        upgraded.validate();

        // Every cancellation stops spending the series, but the migration does not guess which
        // historical rows were staff annulments: technical cancellations keep the marker false.
        assertThat(budgetOf(jdbc, cancelled)).isFalse();
        assertThat(staffAnnulledOf(jdbc, cancelled)).isFalse();
        assertThat(budgetOf(jdbc, technicalWithFalse)).isFalse();
        assertThat(staffAnnulledOf(jdbc, technicalWithFalse)).isFalse();
        assertThat(budgetOf(jdbc, technicalWithNull)).isFalse();
        assertThat(staffAnnulledOf(jdbc, technicalWithNull)).isFalse();
        // A finished attempt keeps counting and is not an annulment.
        assertThat(budgetOf(jdbc, finished)).isNull();
        assertThat(staffAnnulledOf(jdbc, finished)).isFalse();
    }

    private static void insert(JdbcTemplate jdbc, UUID attempt, UUID student, UUID challenge, UUID version,
            UUID course, UUID author, String status, String closureReason) {
        jdbc.update("INSERT INTO attempt (id, student_id, challenge_id, challenge_version_id, course_id, "
                        + "status, closure_reason, correction_idempotency_key, created_by, organization_id) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                attempt, student, challenge, version, course, status, closureReason, attempt.toString(),
                author, TestOrganizations.TEST_ORGANIZATION);
    }

    private static Boolean budgetOf(JdbcTemplate jdbc, UUID attempt) {
        return jdbc.queryForObject(
                "SELECT counts_toward_budget FROM attempt WHERE id = ?", Boolean.class, attempt);
    }

    private static Boolean staffAnnulledOf(JdbcTemplate jdbc, UUID attempt) {
        return jdbc.queryForObject(
                "SELECT staff_annulled FROM attempt WHERE id = ?", Boolean.class, attempt);
    }
}
