package ar.edu.utn.frc.tup.p4;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * V95 backfills {@code is_exam} from the exam flag Roadmap already reported on the attempt, so an
 * exam opened before the deploy does not start staking a life once the column exists.
 */
@Testcontainers
class ExamFlagMigrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("exam_flag_it")
            .withUsername("challenge")
            .withPassword("challenge");

    private static PGSimpleDataSource dataSource() {
        PGSimpleDataSource datasource = new PGSimpleDataSource();
        datasource.setUrl(postgres.getJdbcUrl());
        datasource.setUser(postgres.getUsername());
        datasource.setPassword(postgres.getPassword());
        return datasource;
    }

    @Test
    void theBackfillMarksTheAttemptsRoadmapAlreadyReportedAsExams() throws Exception {
        Flyway.configure().dataSource(dataSource())
                .target(MigrationVersion.fromVersion("94")).load().migrate();

        UUID exam = insertAttempt(true);
        UUID regular = insertAttempt(false);

        Flyway.configure().dataSource(dataSource()).load().migrate();

        try (Connection connection = dataSource().getConnection()) {
            assertThat(isExam(connection, exam)).isTrue();
            assertThat(isExam(connection, regular)).isFalse();
        }
    }

    private static UUID insertAttempt(boolean nodeIsExam) throws SQLException {
        UUID challenge = UUID.randomUUID();
        UUID version = UUID.randomUUID();
        UUID author = UUID.randomUUID();
        UUID attempt = UUID.randomUUID();
        try (Connection connection = dataSource().getConnection()) {
            execute(connection,
                    "INSERT INTO challenge (id, author_id, type, status, created_by, organization_id) "
                            + "VALUES (?, ?, 'THEORETICAL', 'DRAFT', ?, ?)",
                    challenge, author, author, TestOrganizations.TEST_ORGANIZATION);
            execute(connection,
                    "INSERT INTO challenge_version (id, challenge_id, version_number, title, "
                            + "difficulty, created_by) VALUES (?, ?, 1, 'Exam version', 'BASIC', ?)",
                    version, challenge, author);
            execute(connection,
                    "INSERT INTO attempt (id, student_id, challenge_id, challenge_version_id, "
                            + "course_id, status, correction_idempotency_key, created_by, organization_id, "
                            + "node_is_exam) VALUES (?, ?, ?, ?, ?, 'COMPLETED', ?, ?, ?, ?)",
                    attempt, UUID.randomUUID(), challenge, version, UUID.randomUUID(), attempt, author,
                    TestOrganizations.TEST_ORGANIZATION, nodeIsExam);
        }
        return attempt;
    }

    private static boolean isExam(Connection connection, UUID attemptId) throws SQLException {
        try (PreparedStatement statement =
                     connection.prepareStatement("SELECT is_exam FROM attempt WHERE id = ?")) {
            statement.setObject(1, attemptId);
            try (ResultSet rows = statement.executeQuery()) {
                assertThat(rows.next()).isTrue();
                return rows.getBoolean(1);
            }
        }
    }

    private static void execute(Connection connection, String sql, Object... args) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int index = 0; index < args.length; index++) {
                statement.setObject(index + 1, args[index]);
            }
            statement.executeUpdate();
        }
    }
}
