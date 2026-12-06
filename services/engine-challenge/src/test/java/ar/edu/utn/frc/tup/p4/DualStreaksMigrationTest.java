package ar.edu.utn.frc.tup.p4;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Dual-streaks migration (V94) against real PostgreSQL: the snapshot and claim tables, the
 * partial unique index on daily claims, the modifier shape checks and the history index.
 *
 * <p>Requires Docker to start PostgreSQL with Testcontainers.
 */
@Testcontainers
class DualStreaksMigrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("dual_streaks_it")
            .withUsername("challenge")
            .withPassword("challenge");

    private static PGSimpleDataSource dataSource() {
        PGSimpleDataSource datasource = new PGSimpleDataSource();
        datasource.setUrl(postgres.getJdbcUrl());
        datasource.setUser(postgres.getUsername());
        datasource.setPassword(postgres.getPassword());
        return datasource;
    }

    @BeforeAll
    static void migrate() {
        Flyway.configure().dataSource(dataSource()).load().migrate();
    }

    @Test
    void createsTheHistoryIndexAndTheModifierColumns() throws Exception {
        try (Connection connection = dataSource().getConnection()) {
            assertThat(scalar(connection, "SELECT COUNT(*) FROM pg_indexes WHERE indexname = "
                    + "'idx_attempt_student_history'")).isEqualTo(1);
            assertThat(scalar(connection, "SELECT COUNT(*) FROM information_schema.columns "
                    + "WHERE table_name = 'attempt_experience_modifier' AND column_name IN "
                    + "('streak_length', 'bonus_coins', 'boost_percent') AND is_nullable = 'YES'"))
                    .isEqualTo(3);
        }
    }

    @Test
    void storesOneClaimPerAttemptAndTypeAndOneDailyClaimPerDay() throws Exception {
        UUID cohort = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        UUID first = insertAttempt();
        UUID second = insertAttempt();
        LocalDate day = LocalDate.of(2026, 10, 22);
        try (Connection connection = dataSource().getConnection()) {
            insertClaim(connection, cohort, student, first, "DAILY_GOAL", day, 1, 0);
            insertClaim(connection, cohort, student, first, "DAILY_STREAK", day, 3, 0);
            insertClaim(connection, cohort, student, first, "CHALLENGE_STREAK", null, 3, 0);

            assertThatThrownBy(() -> insertClaim(
                    connection, cohort, student, first, "DAILY_GOAL", day.plusDays(1), 1, 0))
                    .as("one claim per attempt and type")
                    .isInstanceOf(SQLException.class);
            assertThatThrownBy(() -> insertClaim(
                    connection, cohort, student, second, "DAILY_STREAK", day, 4, 0))
                    .as("one daily claim per cohort, student, type and day")
                    .isInstanceOf(SQLException.class);
            insertClaim(connection, cohort, student, second, "CHALLENGE_STREAK", null, 4, 0);
        }
    }

    @Test
    void rejectsInvalidClaims() throws Exception {
        UUID attempt = insertAttempt();
        try (Connection connection = dataSource().getConnection()) {
            assertThatThrownBy(() -> insertClaim(connection, UUID.randomUUID(), UUID.randomUUID(),
                    attempt, "UNKNOWN", null, 1, 0)).isInstanceOf(SQLException.class);
            assertThatThrownBy(() -> insertClaim(connection, UUID.randomUUID(), UUID.randomUUID(),
                    attempt, "DAILY_GOAL", null, 1, 0)).isInstanceOf(SQLException.class);
            assertThatThrownBy(() -> insertClaim(connection, UUID.randomUUID(), UUID.randomUUID(),
                    attempt, "CHALLENGE_STREAK", null, 1, -1)).isInstanceOf(SQLException.class);
        }
    }

    @Test
    void enforcesTheModifierShapeAndKeepsTheLegacyTypes() throws Exception {
        UUID attempt = insertAttempt();
        try (Connection connection = dataSource().getConnection()) {
            execute(connection, "INSERT INTO attempt_experience_modifier (id, attempt_id, type, "
                    + "bonus_xp, position) VALUES (?, ?, 'CAP', -3, 1)", UUID.randomUUID(), attempt);
            execute(connection, "INSERT INTO attempt_experience_modifier (id, attempt_id, type, "
                    + "bonus_xp, streak_length, boost_percent, position) "
                    + "VALUES (?, ?, 'DAILY_STREAK_BOOST', 7, 12, 10, 2)", UUID.randomUUID(), attempt);
            execute(connection, "INSERT INTO attempt_experience_modifier (id, attempt_id, type, "
                    + "bonus_xp, streak_length, bonus_coins, position) "
                    + "VALUES (?, ?, 'CHALLENGE_STREAK', 5, 6, 1, 3)", UUID.randomUUID(), attempt);

            assertThatThrownBy(() -> execute(connection, "INSERT INTO attempt_experience_modifier "
                    + "(id, attempt_id, type, bonus_xp, boost_percent, position) "
                    + "VALUES (?, ?, 'CAP', 1, 5, 4)", UUID.randomUUID(), attempt))
                    .isInstanceOf(SQLException.class);
            assertThatThrownBy(() -> execute(connection, "INSERT INTO attempt_experience_modifier "
                    + "(id, attempt_id, type, bonus_xp, position) "
                    + "VALUES (?, ?, 'DAILY_GOAL', 1, 5)", UUID.randomUUID(), attempt))
                    .isInstanceOf(SQLException.class);
        }
    }

    @Test
    void storesTheSnapshotAndRejectsNegativeCounters() throws Exception {
        UUID attempt = insertAttempt();
        try (Connection connection = dataSource().getConnection()) {
            execute(connection, "INSERT INTO attempt_streak_snapshot (attempt_id, daily_passed_count, "
                    + "daily_streak_days, challenge_streak_count, daily_boost_percent, "
                    + "challenge_boost_percent) VALUES (?, 2, 12, 6, 10, 1)", attempt);
            assertThat(scalar(connection, "SELECT COUNT(*) FROM attempt_streak_snapshot "
                    + "WHERE computed_at IS NOT NULL")).isGreaterThanOrEqualTo(1);
            assertThatThrownBy(() -> execute(connection, "INSERT INTO attempt_streak_snapshot "
                    + "(attempt_id, daily_passed_count, daily_streak_days, challenge_streak_count, "
                    + "daily_boost_percent, challenge_boost_percent) VALUES (?, -1, 0, 0, 0, 0)",
                    insertAttempt())).isInstanceOf(SQLException.class);
        }
    }

    private static void insertClaim(Connection connection, UUID cohort, UUID student, UUID attempt,
            String type, LocalDate day, int length, int coins) throws SQLException {
        execute(connection, "INSERT INTO student_streak_claim (id, course_cohort_id, user_id, "
                + "attempt_id, type, claim_date, streak_length, bonus_xp, bonus_coins) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, 0, ?)",
                UUID.randomUUID(), cohort, student, attempt, type, day, length, coins);
    }

    private static UUID insertAttempt() throws SQLException {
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
                            + "difficulty, created_by) VALUES (?, ?, 1, 'Streak version', 'BASIC', ?)",
                    version, challenge, author);
            execute(connection,
                    "INSERT INTO attempt (id, student_id, challenge_id, challenge_version_id, "
                            + "course_id, status, correction_idempotency_key, created_by, organization_id) "
                            + "VALUES (?, ?, ?, ?, ?, 'COMPLETED', ?, ?, ?)",
                    attempt, UUID.randomUUID(), challenge, version, UUID.randomUUID(), attempt, author,
                    TestOrganizations.TEST_ORGANIZATION);
        }
        return attempt;
    }

    private static long scalar(Connection connection, String sql) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql);
                ResultSet result = statement.executeQuery()) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static void execute(Connection connection, String sql, Object... parameters)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int index = 0; index < parameters.length; index++) {
                statement.setObject(index + 1, parameters[index]);
            }
            statement.executeUpdate();
        }
    }
}
