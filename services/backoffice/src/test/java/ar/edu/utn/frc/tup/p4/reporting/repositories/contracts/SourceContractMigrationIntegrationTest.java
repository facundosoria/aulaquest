package ar.edu.utn.frc.tup.p4.reporting.repositories.contracts;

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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs the real Flyway migrations on PostgreSQL and checks the V14 read
 * contracts seed (S8, HT01). The unit test context uses H2 without Flyway, so
 * this is the only test that proves the seed and its constraints.
 */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("Integration tests for the V14 read contracts registry on PostgreSQL")
class SourceContractMigrationIntegrationTest {

    /** PostgreSQL SQLSTATE of a CHECK constraint violation. */
    private static final String CHECK_VIOLATION = "23514";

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
    @DisplayName("V14 seeds the seven source themes, with the status updated by V170 (T02) and V171 (T04)")
    void migrate_v14_seedsSevenThemesWithTheirStatus() throws SQLException {
        // GIVEN
        String sql = "SELECT source_team || ':' || mechanism || ':' || contract_status "
                + "FROM reporting.source_contract ORDER BY source_team";
        List<String> rows = new ArrayList<>();

        // WHEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            while (resultSet.next()) {
                rows.add(resultSet.getString(1));
            }
        }

        // THEN
        assertEquals(List.of(
                "T02:KAFKA:AGREED",
                "T03:KAFKA:AGREED",
                "T04:REST:AGREED",
                "T05:KAFKA:PENDING",
                "T07:KAFKA:IN_PROGRESS",
                "T08:KAFKA_REST:AGREED",
                "T10:KAFKA:IN_PROGRESS"), rows);
    }

    @Test
    @DisplayName("V14 rejects a mechanism outside the enum")
    void insert_unknownMechanism_isRejected() {
        // GIVEN
        String sql = "INSERT INTO reporting.source_contract (source_team, source_name, mechanism, contract_status) "
                + "VALUES ('T99', 'Unknown', 'FTP', 'PENDING')";

        // WHEN / THEN
        assertRejectedBy("ck_source_contract_mechanism", sql);
    }

    @Test
    @DisplayName("V14 rejects a contract status outside the enum")
    void insert_unknownContractStatus_isRejected() {
        // GIVEN
        String sql = "INSERT INTO reporting.source_contract (source_team, source_name, mechanism, contract_status) "
                + "VALUES ('T97', 'Unknown', 'KAFKA', 'SIGNED')";

        // WHEN / THEN
        assertRejectedBy("ck_source_contract_status", sql);
    }

    @Test
    @DisplayName("After V18, V27 and V29 each source theme points to the topic it publishes on")
    void migrate_v29_pointsEachThemeToItsOwnTopic() throws SQLException {
        // GIVEN
        String sql = "SELECT source_team || ':' || topic FROM reporting.source_contract "
                + "WHERE topic IS NOT NULL ORDER BY source_team";
        List<String> rows = new ArrayList<>();

        // WHEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            while (resultSet.next()) {
                rows.add(resultSet.getString(1));
            }
        }

        // THEN
        assertEquals(List.of(
                "T02:courses.events",
                "T03:challenges.events",
                "T05:challenges.events",
                "T07:llm.events",
                "T08:accounting.events",
                "T10:roadmap.events"), rows);
    }

    @Test
    @DisplayName("V14 rejects a theme without data mechanism that declares a topic")
    void insert_noneMechanismWithTopic_isRejected() {
        // GIVEN
        String sql = "INSERT INTO reporting.source_contract (source_team, source_name, topic, mechanism, contract_status) "
                + "VALUES ('T98', 'Unknown', 'some.topic', 'NONE', 'NO_CONTRACT')";

        // WHEN / THEN
        assertRejectedBy("ck_source_contract_none_without_topic", sql);
    }

    @Test
    @DisplayName("V171 agrees the REST contract of T04 (v1) without topic or event types")
    void migrate_v171_agreesTheRestContractOfTheoretical() throws SQLException {
        // GIVEN
        String sql = "SELECT mechanism, contract_status, contract_version, topic, event_types "
                + "FROM reporting.source_contract WHERE source_team = 'T04'";

        // WHEN / THEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            assertTrue(resultSet.next());
            assertEquals("REST", resultSet.getString("mechanism"));
            assertEquals("AGREED", resultSet.getString("contract_status"));
            assertEquals("v1", resultSet.getString("contract_version"));
            assertNull(resultSet.getString("topic"));
            assertNull(resultSet.getString("event_types"));
        }
    }

    @Test
    @DisplayName("V172 adds COURSE_COHORT_ARCHIVED to the event types of T02 and keeps its contract agreed")
    void migrate_v172_addsTheArchivedCohortEventToCourses() throws SQLException {
        // GIVEN
        String sql = "SELECT contract_status, contract_version, event_types "
                + "FROM reporting.source_contract WHERE source_team = 'T02'";

        // WHEN / THEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            assertTrue(resultSet.next());
            assertEquals("AGREED", resultSet.getString("contract_status"));
            assertEquals("v1", resultSet.getString("contract_version"));
            assertEquals("ROSTER_UPDATED,SURVEY_SUBMITTED,SURVEY_SUMMARY_CLOSED,COURSE_COHORT_ARCHIVED",
                    resultSet.getString("event_types"));
        }
    }

    /**
     * Runs the statement and asserts that this CHECK constraint rejected it.
     *
     * @param constraint name of the constraint that must fail
     * @param sql the statement
     */
    private static void assertRejectedBy(String constraint, String sql) {
        SQLException ex = assertThrows(SQLException.class, () -> execute(sql));
        assertEquals(CHECK_VIOLATION, ex.getSQLState());
        assertTrue(ex.getMessage().contains(constraint),
                () -> "Expected " + constraint + " to reject the row, got: " + ex.getMessage());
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
