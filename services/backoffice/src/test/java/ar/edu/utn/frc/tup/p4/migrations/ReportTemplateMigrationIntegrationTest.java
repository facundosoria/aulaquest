package ar.edu.utn.frc.tup.p4.migrations;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs the real Flyway migrations on PostgreSQL and checks V21, the saved
 * report templates of US-15. The unit test context uses H2 without Flyway, so
 * this is the only test that proves the constraints of the script and the
 * jsonb column.
 */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("Integration tests for the V21 report templates on PostgreSQL")
class ReportTemplateMigrationIntegrationTest {

    /** PostgreSQL SQLSTATE of a CHECK constraint violation. */
    private static final String CHECK_VIOLATION = "23514";

    /** PostgreSQL SQLSTATE of a NOT NULL violation. */
    private static final String NOT_NULL_VIOLATION = "23502";

    /** Minimal valid definition. */
    private static final String CONFIG = "'{\"metrics\": [\"APPROVAL_RATE\"]}'::jsonb";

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

    private static Connection openConnection() throws SQLException {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    private static void execute(String sql) throws SQLException {
        try (Connection connection = openConnection(); Statement statement = connection.createStatement()) {
            statement.executeUpdate(sql);
        }
    }

    private static String insert(String owner, String name, String course) {
        return "INSERT INTO reporting.report_template (owner_id, name, course_id, config, organization_id) VALUES ("
                + owner + ", " + name + ", " + course + ", " + CONFIG + ", "
                + "'11111111-1111-4111-8111-111111111111')";
    }

    @Test
    @DisplayName("A template gets an id, is not a favorite and keeps its JSON definition")
    void insert_template_defaultsToNotFavoriteAndKeepsTheJson() throws SQLException {
        // GIVEN
        execute(insert("'owner-default'", "'Weekly'", "'C-1'"));
        String sql = "SELECT id, is_favorite, config -> 'metrics' ->> 0 FROM reporting.report_template "
                + "WHERE owner_id = 'owner-default'";

        // WHEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {

            // THEN
            assertTrue(resultSet.next());
            assertTrue(resultSet.getLong(1) > 0);
            assertFalse(resultSet.getBoolean(2));
            assertEquals("APPROVAL_RATE", resultSet.getString(3));
        }
    }

    @Test
    @DisplayName("The database stamps the creation and the last change of a template")
    void insert_template_stampsTheCreationAndTheLastChange() throws SQLException {
        // GIVEN
        execute(insert("'owner-stamped'", "'Stamped'", "'C-1'"));
        String sql = "SELECT created_at, updated_at FROM reporting.report_template "
                + "WHERE owner_id = 'owner-stamped'";

        // WHEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {

            // THEN
            assertTrue(resultSet.next());
            assertNotNull(resultSet.getTimestamp(1));
            assertNotNull(resultSet.getTimestamp(2));
        }
    }

    @Test
    @DisplayName("A template of the platform has a null course")
    void insert_platformTemplate_acceptsANullCourse() throws SQLException {
        // GIVEN: no course

        // WHEN
        Executable inserting = () -> execute(insert("'owner-platform'", "'Platform'", "NULL"));

        // THEN
        assertDoesNotThrow(inserting);
    }

    @Test
    @DisplayName("A template named ALL as a course is rejected: ALL is the marker of the platform scope")
    void insert_courseNamedAll_isRejected() {
        // GIVEN
        String sql = insert("'owner-all'", "'Bad'", "'ALL'");

        // WHEN
        SQLException error = assertThrows(SQLException.class, () -> execute(sql));

        // THEN
        assertEquals(CHECK_VIOLATION, error.getSQLState());
    }

    @Test
    @DisplayName("A blank course, name or owner is rejected")
    void insert_blankCourseNameOrOwner_isRejected() {
        // GIVEN
        String blankCourse = insert("'owner-x'", "'Name'", "'   '");
        String blankName = insert("'owner-x'", "'   '", "'C-1'");
        String blankOwner = insert("'   '", "'Name'", "'C-1'");

        // WHEN
        SQLException course = assertThrows(SQLException.class, () -> execute(blankCourse));
        SQLException name = assertThrows(SQLException.class, () -> execute(blankName));
        SQLException owner = assertThrows(SQLException.class, () -> execute(blankOwner));

        // THEN
        assertEquals(CHECK_VIOLATION, course.getSQLState());
        assertEquals(CHECK_VIOLATION, name.getSQLState());
        assertEquals(CHECK_VIOLATION, owner.getSQLState());
    }

    @Test
    @DisplayName("A template without a definition is rejected")
    void insert_withoutDefinition_isRejected() {
        // GIVEN
        String sql = "INSERT INTO reporting.report_template (organization_id, owner_id, name) VALUES ('11111111-1111-4111-8111-111111111111', 'owner-nc', 'No config')";

        // WHEN
        SQLException error = assertThrows(SQLException.class, () -> execute(sql));

        // THEN
        assertEquals(NOT_NULL_VIOLATION, error.getSQLState());
    }
}
