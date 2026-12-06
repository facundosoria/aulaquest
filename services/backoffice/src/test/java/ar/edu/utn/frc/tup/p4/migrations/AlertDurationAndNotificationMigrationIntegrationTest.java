package ar.edu.utn.frc.tup.p4.migrations;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Integration tests for the V37 alert duration and notification migration on PostgreSQL.
 */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("Integration tests for V37 alert duration and notification on PostgreSQL")
class AlertDurationAndNotificationMigrationIntegrationTest {

    private static final String CHECK_VIOLATION = "23514";

    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    @BeforeAll
    static void migrate() {
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .schemas("administration", "reporting")
                .defaultSchema("administration")
                .locations("classpath:db/migration")
                .load()
                .migrate();
    }

    @Test
    @DisplayName("V37 adds duration_minutes to alert_threshold table")
    void migrate_v37_alertThresholdHasDurationMinutesColumn() throws SQLException {
        // GIVEN
        String sql = "SELECT column_name FROM information_schema.columns "
                + "WHERE table_schema = 'reporting' AND table_name = 'alert_threshold' "
                + "AND column_name = 'duration_minutes'";
        List<String> names = new ArrayList<>();

        // WHEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            while (resultSet.next()) {
                names.add(resultSet.getString(1));
            }
        }

        // THEN
        assertEquals(List.of("duration_minutes"), names);
    }

    @Test
    @DisplayName("V37 adds duration_minutes, notified_at and notified_by to alert table")
    void migrate_v37_alertHasExpectedColumns() throws SQLException {
        // GIVEN
        String sql = "SELECT column_name FROM information_schema.columns "
                + "WHERE table_schema = 'reporting' AND table_name = 'alert' "
                + "AND column_name IN ('duration_minutes', 'notified_at', 'notified_by') "
                + "ORDER BY column_name";
        List<String> names = new ArrayList<>();

        // WHEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            while (resultSet.next()) {
                names.add(resultSet.getString(1));
            }
        }

        // THEN
        assertEquals(List.of("duration_minutes", "notified_at", "notified_by"), names);
    }

    @Test
    @DisplayName("V37 enforces check constraint when duration_minutes is less than 15 on alert_threshold")
    void insert_thresholdWithDurationLessThan15_violatesCheckConstraint() throws SQLException {
        // GIVEN
        UUID thresholdId = UUID.randomUUID();
        String sql = "INSERT INTO reporting.alert_threshold "
                + "(organization_id, id, indicator, course_id, min_value, max_value, enabled, duration_minutes) "
                + "VALUES ('11111111-1111-4111-8111-111111111111', ?, 'FAILURE_RATE', 'COH-1', 10.00, 50.00, true, ?)";

        // WHEN / THEN
        try (Connection connection = openConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setObject(1, thresholdId);
            statement.setInt(2, 10);

            SQLException exception = assertThrows(SQLException.class, statement::executeUpdate);
            assertEquals(CHECK_VIOLATION, exception.getSQLState());
        }
    }

    @Test
    @DisplayName("V37 enforces check constraint when duration_minutes is not a multiple of 15 on alert_threshold")
    void insert_thresholdWithDurationNotMultipleOf15_violatesCheckConstraint() throws SQLException {
        // GIVEN
        UUID thresholdId = UUID.randomUUID();
        String sql = "INSERT INTO reporting.alert_threshold "
                + "(organization_id, id, indicator, course_id, min_value, max_value, enabled, duration_minutes) "
                + "VALUES ('11111111-1111-4111-8111-111111111111', ?, 'FAILURE_RATE', 'COH-2', 10.00, 50.00, true, ?)";

        // WHEN / THEN
        try (Connection connection = openConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setObject(1, thresholdId);
            statement.setInt(2, 20);

            SQLException exception = assertThrows(SQLException.class, statement::executeUpdate);
            assertEquals(CHECK_VIOLATION, exception.getSQLState());
        }
    }

    @Test
    @DisplayName("V37 accepts duration_minutes >= 15 and multiple of 15 on alert_threshold and alert")
    void insert_validDurationMinutes_succeeds() throws SQLException {
        // GIVEN
        UUID thresholdId = UUID.randomUUID();
        UUID alertId = UUID.randomUUID();
        String insertThreshold = "INSERT INTO reporting.alert_threshold "
                + "(organization_id, id, indicator, course_id, min_value, max_value, enabled, duration_minutes) "
                + "VALUES ('11111111-1111-4111-8111-111111111111', ?, 'FAILURE_RATE', 'COH-3', 10.00, 50.00, true, ?)";
        String insertAlert = "INSERT INTO reporting.alert "
                + "(organization_id, id, threshold_id, indicator, course_id, current_value, status, duration_minutes, notified_at, notified_by) "
                + "VALUES ('11111111-1111-4111-8111-111111111111', ?, ?, 'FAILURE_RATE', 'COH-3', 60.00, 'ACTIVE', ?, NOW(), ?)";

        // WHEN
        int thresholdRows;
        int alertRows;
        try (Connection connection = openConnection();
             PreparedStatement statement1 = connection.prepareStatement(insertThreshold);
             PreparedStatement statement2 = connection.prepareStatement(insertAlert)) {
            statement1.setObject(1, thresholdId);
            statement1.setInt(2, 45);
            thresholdRows = statement1.executeUpdate();

            statement2.setObject(1, alertId);
            statement2.setObject(2, thresholdId);
            statement2.setInt(3, 45);
            statement2.setString(4, "teacher-1");
            alertRows = statement2.executeUpdate();
        }

        // THEN
        assertEquals(1, thresholdRows);
        assertEquals(1, alertRows);
    }

    private static Connection openConnection() throws SQLException {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }
}
