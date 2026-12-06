package ar.edu.utn.frc.tup.p4.migrations;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Row level security of V20 on a real PostgreSQL (#311, HU12 CA1/CA3). The
 * container user is a superuser, like the compose one, so it also proves why
 * report reads switch to the backoffice_rls role.
 */
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("Integration tests for the reporting row level security (V20)")
class ReportingRlsIntegrationTest {

    /** Role created by V20 for report reads. */
    private static final String RLS_ROLE = "backoffice_rls";

    /** Real PostgreSQL instance, same image as the project compose. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    /**
     * Migrates and loads two courses: A with two students, B with one.
     *
     * @throws SQLException when the data cannot be loaded
     */
    @BeforeAll
    static void migrateAndLoad() throws SQLException {
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .schemas("administration", "reporting")
                .defaultSchema("administration")
                .locations("classpath:db/migration")
                .load()
                .migrate();
        try (Connection connection = openConnection(); Statement statement = connection.createStatement()) {
            statement.executeUpdate("INSERT INTO reporting.student_activity_summary (organization_id, course_id, student_id) "
                    + "VALUES ('11111111-1111-4111-8111-111111111111', 'A', 's1'), ('11111111-1111-4111-8111-111111111111', 'A', 's2'), ('11111111-1111-4111-8111-111111111111', 'B', 's3')");
            statement.executeUpdate("INSERT INTO reporting.cohort_roster (organization_id, course_id, student_id) "
                    + "VALUES ('11111111-1111-4111-8111-111111111111', 'A', 's1'), ('11111111-1111-4111-8111-111111111111', 'A', 's2'), ('11111111-1111-4111-8111-111111111111', 'B', 's3')");
        }
    }

    private static Connection openConnection() throws SQLException {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    /**
     * Counts the rows a report transaction sees, as PostgresTenantContext sets it up.
     */
    private static int visibleRows(String table, String course, String role, String filter) throws SQLException {
        try (Connection connection = openConnection()) {
            connection.setAutoCommit(false);
            try (PreparedStatement context = connection.prepareStatement(
                    "select set_config('app.current_organization', ?, true), "
                            + "set_config('app.current_course', ?, true), set_config('role', ?, true)")) {
                context.setString(1, TestOrganizations.ORGANIZATION_ID.toString());
                context.setString(2, course);
                context.setString(3, role);
                context.executeQuery().close();
            }
            try (Statement statement = connection.createStatement();
                 ResultSet resultSet = statement.executeQuery(
                         "SELECT count(*) FROM reporting." + table + filter)) {
                resultSet.next();
                return resultSet.getInt(1);
            } finally {
                connection.rollback();
            }
        }
    }

    @Test
    @DisplayName("A course scope sees only the rows of that course (CA1)")
    void rls_courseScope_seesOnlyItsCourse() throws SQLException {
        // GIVEN / WHEN
        int courseA = visibleRows("student_activity_summary", "A", RLS_ROLE, "");
        int courseB = visibleRows("cohort_roster", "B", RLS_ROLE, "");

        // THEN
        assertEquals(2, courseA);
        assertEquals(1, courseB);
    }

    @Test
    @DisplayName("Filtering by a foreign course inside a course scope returns nothing (CA3)")
    void rls_courseScopeQueryingForeignCourse_returnsNothing() throws SQLException {
        // GIVEN / WHEN
        int leaked = visibleRows("student_activity_summary", "A", RLS_ROLE, " WHERE course_id = 'B'");

        // THEN
        assertEquals(0, leaked);
    }

    @Test
    @DisplayName("The platform scope (ADMIN) sees every course")
    void rls_allScope_seesEveryCourse() throws SQLException {
        // GIVEN / WHEN
        int all = visibleRows("student_activity_summary", "ALL", RLS_ROLE, "");

        // THEN
        assertEquals(3, all);
    }

    @Test
    @DisplayName("Without a course the role sees nothing: fail-closed")
    void rls_noCourse_seesNothing() throws SQLException {
        // GIVEN / WHEN
        int none = visibleRows("cohort_roster", "", RLS_ROLE, "");

        // THEN
        assertEquals(0, none);
    }

    @Test
    @DisplayName("A superuser without the role bypasses RLS: that is why reads switch role")
    void rls_superuserWithoutRole_bypassesPolicies() throws SQLException {
        // GIVEN / WHEN: same course scope, but the role is left as the connecting superuser
        int bypassed = visibleRows("student_activity_summary", "A", POSTGRES.getUsername(), "");

        // THEN
        assertEquals(3, bypassed);
    }

    @Test
    @DisplayName("The scope and the role end with the transaction: a pooled connection keeps nothing")
    void rls_afterTransaction_contextIsCleared() throws SQLException {
        // GIVEN
        try (Connection connection = openConnection()) {
            connection.setAutoCommit(false);
            try (Statement statement = connection.createStatement()) {
                statement.executeQuery("select set_config('app.current_course', 'A', true), "
                        + "set_config('role', '" + RLS_ROLE + "', true)").close();
            }
            connection.commit();

            // WHEN
            try (Statement statement = connection.createStatement();
                 ResultSet resultSet = statement.executeQuery(
                         "select current_user, coalesce(current_setting('app.current_course', true), '')")) {
                resultSet.next();

                // THEN
                assertEquals(POSTGRES.getUsername(), resultSet.getString(1));
                assertEquals("", resultSet.getString(2));
            }
        }
    }

    @Test
    @DisplayName("No course can be named like the ALL marker")
    void rls_courseNamedAll_isRejectedByConstraint() throws SQLException {
        // GIVEN
        try (Connection connection = openConnection(); Statement statement = connection.createStatement()) {

            // WHEN
            SQLException failure = assertThrows(SQLException.class, () -> statement.executeUpdate(
                    "INSERT INTO reporting.cohort_roster (organization_id, course_id, student_id) VALUES ('11111111-1111-4111-8111-111111111111', 'ALL', 's9')"));

            // THEN
            assertTrue(failure.getMessage().contains("ck_cohort_roster_course_not_scope_marker"));
        }
    }
}
