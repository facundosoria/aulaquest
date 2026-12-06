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
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs the real Flyway migrations on PostgreSQL and checks V22, the survey
 * summary behind the CSAT KPIs of HU13. The unit test context uses H2 without
 * Flyway, so this is the only test that proves the constraints of the script.
 */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("Integration tests for the V22 survey summary on PostgreSQL")
class SurveySummaryMigrationIntegrationTest {

    /** PostgreSQL SQLSTATE of a CHECK constraint violation. */
    private static final String CHECK_VIOLATION = "23514";

    /** PostgreSQL SQLSTATE of a unique or primary key violation. */
    private static final String UNIQUE_VIOLATION = "23505";

    /** Organization required by the multi-tenant schema. */
    private static final String TEST_ORG = "'11111111-1111-4111-8111-111111111111'";

    /** Real PostgreSQL instance, same image as the project compose. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    /**
     * Applies every migration with the same schemas as the application configuration.
     */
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
    @DisplayName("The table keeps counts only: no column of date, time or identity")
    void migrate_v22_tableHasOnlyCountColumns() throws SQLException {
        // GIVEN
        String sql = "SELECT column_name, data_type FROM information_schema.columns "
                + "WHERE table_schema = 'reporting' AND table_name = 'survey_summary' ORDER BY ordinal_position";
        List<String> names = new ArrayList<>();
        List<String> types = new ArrayList<>();

        // WHEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            while (resultSet.next()) {
                names.add(resultSet.getString(1));
                types.add(resultSet.getString(2));
            }
        }

        // THEN
        assertEquals(List.of("course_id", "dimension", "one_star", "two_stars", "three_stars", "four_stars",
                "five_stars", "abstentions", "survey_closed", "organization_id", "eligible_students", "submissions"),
                names);
        assertTrue(types.stream().noneMatch(type -> type.contains("timestamp") || type.contains("date")
                || type.contains("time")), "Temporal column found: " + types);
    }

    @Test
    @DisplayName("A new row starts with zero counts and an open survey")
    void insert_courseAndDimensionOnly_defaultsToZeroAndOpen() throws SQLException {
        // GIVEN
        execute(insert("C-DEFAULT", "COURSE"));
        String sql = "SELECT one_star + two_stars + three_stars + four_stars + five_stars + abstentions, "
                + "survey_closed FROM reporting.survey_summary WHERE course_id = 'C-DEFAULT'";

        // WHEN
        int total;
        boolean closed;
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            assertTrue(resultSet.next());
            total = resultSet.getInt(1);
            closed = resultSet.getBoolean(2);
        }

        // THEN
        assertEquals(0, total);
        assertFalse(closed);
    }

    @Test
    @DisplayName("A negative count is rejected")
    void insert_negativeCount_isRejected() {
        // GIVEN
        String sql = "INSERT INTO reporting.survey_summary (course_id, dimension, organization_id, five_stars) "
                + "VALUES ('C-NEGATIVE', 'COURSE', " + TEST_ORG + ", -1)";

        // WHEN
        SQLException error = assertThrows(SQLException.class, () -> execute(sql));

        // THEN
        assertEquals(CHECK_VIOLATION, error.getSQLState());
    }

    @Test
    @DisplayName("A dimension outside course and content is rejected")
    void insert_unknownDimension_isRejected() {
        // GIVEN
        String sql = insert("C-DIM", "TEACHER");

        // WHEN
        SQLException error = assertThrows(SQLException.class, () -> execute(sql));

        // THEN
        assertEquals(CHECK_VIOLATION, error.getSQLState());
    }

    @Test
    @DisplayName("A course called ALL is rejected: ALL is the marker of the platform scope in the RLS of V20")
    void insert_platformScopeMarkerAsCourse_isRejected() {
        // GIVEN
        String sql = insert("ALL", "COURSE");

        // WHEN
        SQLException error = assertThrows(SQLException.class, () -> execute(sql));

        // THEN
        assertEquals(CHECK_VIOLATION, error.getSQLState());
    }

    @Test
    @DisplayName("A course has one row per dimension")
    void insert_sameCourseAndDimensionTwice_isRejected() throws SQLException {
        // GIVEN
        execute(insert("C-DUP", "CONTENT"));

        // WHEN
        SQLException error = assertThrows(SQLException.class, () -> execute(
                insert("C-DUP", "CONTENT")));

        // THEN
        assertEquals(UNIQUE_VIOLATION, error.getSQLState());
    }

    private static String insert(String courseId, String dimension) {
        return "INSERT INTO reporting.survey_summary (course_id, dimension, organization_id) VALUES ('"
                + courseId + "', '" + dimension + "', " + TEST_ORG + ")";
    }

    /**
     * Runs one statement on the migrated container.
     *
     * @param sql the statement
     * @throws SQLException if the database rejects it
     */
    private static void execute(String sql) throws SQLException {
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate(sql);
        }
    }

    /**
     * Opens a JDBC connection to the migrated container.
     *
     * @return an open connection
     * @throws SQLException if the database is not reachable
     */
    private static Connection openConnection() throws SQLException {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }
}
