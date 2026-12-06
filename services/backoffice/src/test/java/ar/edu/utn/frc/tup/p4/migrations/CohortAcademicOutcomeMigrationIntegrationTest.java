package ar.edu.utn.frc.tup.p4.migrations;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * V172 on a real PostgreSQL: the final academic status counts of the archived cohorts (tpi-course#289),
 * their constraints and their row level security by organization and course, read the way
 * PostgresTenantContext sets it up (the scope in the transaction and the backoffice_rls role).
 */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("Integration tests for the cohort academic outcome table (V172)")
class CohortAcademicOutcomeMigrationIntegrationTest {

    /** Role created by V20 for report reads. */
    private static final String RLS_ROLE = "backoffice_rls";

    /** The organization of the tests. */
    private static final String ORGANIZATION = TestOrganizations.ORGANIZATION_ID.toString();

    /** Another organization, owner of cohort C. */
    private static final String OTHER_ORGANIZATION = "22222222-2222-4222-8222-222222222222";

    /** SQLSTATE of a violated CHECK constraint. */
    private static final String CHECK_VIOLATION = "23514";

    /** SQLSTATE of a violated unique constraint. */
    private static final String UNIQUE_VIOLATION = "23505";

    /** SQLSTATE of a missing privilege. */
    private static final String INSUFFICIENT_PRIVILEGE = "42501";

    /** Real PostgreSQL instance, same image as the project compose. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    /**
     * Migrates and loads two cohorts of one organization and one of another.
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
        execute("INSERT INTO reporting.cohort_academic_outcome "
                + "(course_id, organization_id, validated_enrollments, status_counts) VALUES "
                + "('A', '" + ORGANIZATION + "', 31, '{\"PROMOTED\":20,\"REGULAR\":8,\"NOT_REGULAR\":2,\"DROPPED_OUT\":1}'), "
                + "('B', '" + ORGANIZATION + "', 0, '{}'), "
                + "('C', '" + OTHER_ORGANIZATION + "', 5, '{\"PROMOTED\":5}')");
    }

    private static Connection openConnection() throws SQLException {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    private static void execute(String sql) throws SQLException {
        try (Connection connection = openConnection(); Statement statement = connection.createStatement()) {
            statement.executeUpdate(sql);
        }
    }

    /**
     * Counts the cohort rows a report transaction sees.
     *
     * @param organization organization of the scope, or SYSTEM
     * @param course course of the scope, or ALL
     * @param role role the transaction switches to
     * @return rows visible
     * @throws SQLException when the query fails
     */
    private static int visibleRows(String organization, String course, String role) throws SQLException {
        try (Connection connection = openConnection()) {
            connection.setAutoCommit(false);
            try (PreparedStatement context = connection.prepareStatement(
                    "select set_config('app.current_organization', ?, true), "
                            + "set_config('app.current_course', ?, true), set_config('role', ?, true)")) {
                context.setString(1, organization);
                context.setString(2, course);
                context.setString(3, role);
                context.executeQuery().close();
            }
            try (Statement statement = connection.createStatement();
                 ResultSet resultSet = statement.executeQuery(
                         "SELECT count(*) FROM reporting.cohort_academic_outcome")) {
                resultSet.next();
                return resultSet.getInt(1);
            } finally {
                connection.rollback();
            }
        }
    }

    private static void assertRejectedBy(String state, String constraint, String sql) {
        SQLException ex = assertThrows(SQLException.class, () -> execute(sql));
        assertEquals(state, ex.getSQLState());
        assertTrue(ex.getMessage().contains(constraint), ex.getMessage());
    }

    @Test
    @DisplayName("The counts are stored as they came, with the total and the organization")
    void insert_counts_areStoredAsTheyCame() throws SQLException {
        try (Connection connection = openConnection(); Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(
                     "SELECT validated_enrollments, status_counts ->> 'PROMOTED' AS promoted, "
                             + "(status_counts ->> 'DROPPED_OUT')::int AS dropped, organization_id::text AS organization "
                             + "FROM reporting.cohort_academic_outcome WHERE course_id = 'A'")) {
            assertTrue(resultSet.next());
            assertEquals(31, resultSet.getInt("validated_enrollments"));
            assertEquals("20", resultSet.getString("promoted"));
            assertEquals(1, resultSet.getInt("dropped"));
            assertEquals(ORGANIZATION, resultSet.getString("organization"));
        }
    }

    @Test
    @DisplayName("A cohort is stored once: its id is the key")
    void insert_sameCohortTwice_isRejected() {
        assertRejectedBy(UNIQUE_VIOLATION, "pk_cohort_academic_outcome",
                "INSERT INTO reporting.cohort_academic_outcome (course_id, organization_id, validated_enrollments, "
                        + "status_counts) VALUES ('A', '" + ORGANIZATION + "', 1, '{}')");
    }

    @Test
    @DisplayName("A blank cohort id, the ALL scope marker, a negative total and a non-object map are rejected")
    void insert_invalidRows_areRejected() {
        String head = "INSERT INTO reporting.cohort_academic_outcome (course_id, organization_id, "
                + "validated_enrollments, status_counts) VALUES (";
        assertRejectedBy(CHECK_VIOLATION, "ck_cohort_academic_outcome_course_not_blank",
                head + "' ', '" + ORGANIZATION + "', 1, '{}')");
        assertRejectedBy(CHECK_VIOLATION, "ck_cohort_academic_outcome_course_not_scope_marker",
                head + "'ALL', '" + ORGANIZATION + "', 1, '{}')");
        assertRejectedBy(CHECK_VIOLATION, "ck_cohort_academic_outcome_validated",
                head + "'Z', '" + ORGANIZATION + "', -1, '{}')");
        assertRejectedBy(CHECK_VIOLATION, "ck_cohort_academic_outcome_counts_object",
                head + "'Z', '" + ORGANIZATION + "', 1, '[1]')");
    }

    @Test
    @DisplayName("A course scope sees only that cohort")
    void rls_courseScope_seesOnlyItsCohort() throws SQLException {
        assertEquals(1, visibleRows(ORGANIZATION, "A", RLS_ROLE));
        assertEquals(1, visibleRows(ORGANIZATION, "B", RLS_ROLE));
    }

    @Test
    @DisplayName("A course scope never reads the cohort of another organization, even naming it")
    void rls_courseOfAnotherOrganization_returnsNothing() throws SQLException {
        assertEquals(0, visibleRows(ORGANIZATION, "C", RLS_ROLE));
        assertEquals(1, visibleRows(OTHER_ORGANIZATION, "C", RLS_ROLE));
    }

    @Test
    @DisplayName("The ALL scope of an organization sees its cohorts and not the ones of another")
    void rls_allScope_seesOnlyTheCohortsOfItsOrganization() throws SQLException {
        assertEquals(2, visibleRows(ORGANIZATION, "ALL", RLS_ROLE));
        assertEquals(1, visibleRows(OTHER_ORGANIZATION, "ALL", RLS_ROLE));
    }

    @Test
    @DisplayName("The platform scope (SYSTEM) sees every organization")
    void rls_systemScope_seesEveryCohort() throws SQLException {
        assertEquals(3, visibleRows("SYSTEM", "ALL", RLS_ROLE));
    }

    @Test
    @DisplayName("Without a scope the role sees nothing: fail-closed")
    void rls_noScope_seesNothing() throws SQLException {
        assertEquals(0, visibleRows("", "", RLS_ROLE));
        assertEquals(0, visibleRows(ORGANIZATION, "", RLS_ROLE));
    }

    @Test
    @DisplayName("The reading role can only read: it cannot write a cohort")
    void rls_readingRole_cannotWrite() throws SQLException {
        try (Connection connection = openConnection()) {
            connection.setAutoCommit(false);
            try (PreparedStatement context = connection.prepareStatement(
                    "select set_config('app.current_organization', 'SYSTEM', true), "
                            + "set_config('app.current_course', 'ALL', true), set_config('role', ?, true)")) {
                context.setString(1, RLS_ROLE);
                context.executeQuery().close();
            }
            try (Statement statement = connection.createStatement()) {
                SQLException ex = assertThrows(SQLException.class, () -> statement.executeUpdate(
                        "INSERT INTO reporting.cohort_academic_outcome (course_id, organization_id, "
                                + "validated_enrollments, status_counts) VALUES ('W', '" + ORGANIZATION + "', 1, '{}')"));
                assertEquals(INSUFFICIENT_PRIVILEGE, ex.getSQLState());
            } finally {
                connection.rollback();
            }
        }
    }
}
