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
 * V174 on a real PostgreSQL: the attempt counts of each course as Practicals (T05) answers them
 * (tpi-practical-challenge#293), their constraints and their row level security by organization and
 * course, read the way PostgresTenantContext sets it up (the scope in the transaction and the
 * backoffice_rls role).
 */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("Integration tests for the practice course summary table (V174)")
class PracticeCourseSummaryMigrationIntegrationTest {

    /** Role created by V20 for report reads. */
    private static final String RLS_ROLE = "backoffice_rls";

    /** The organization of the tests. */
    private static final String ORGANIZATION = TestOrganizations.ORGANIZATION_ID.toString();

    /** Another organization, owner of course C. */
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
     * Migrates and loads two courses of one organization and one of another.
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
        execute("INSERT INTO reporting.practice_course_summary "
                + "(course_id, organization_id, attempts_total, attempts_submitted, attempts_late, synced_at) VALUES "
                + "('A', '" + ORGANIZATION + "', 120, 96, 9, now()), "
                + "('B', '" + ORGANIZATION + "', 0, 0, 0, now()), "
                + "('C', '" + OTHER_ORGANIZATION + "', 10, 8, 2, now())");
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
     * Counts the course rows a report transaction sees.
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
                         "SELECT count(*) FROM reporting.practice_course_summary")) {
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
    @DisplayName("The counts are stored as they came, with the organization")
    void insert_counts_areStoredAsTheyCame() throws SQLException {
        try (Connection connection = openConnection(); Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(
                     "SELECT attempts_total, attempts_submitted, attempts_late, organization_id::text AS organization "
                             + "FROM reporting.practice_course_summary WHERE course_id = 'A'")) {
            assertTrue(resultSet.next());
            assertEquals(120, resultSet.getInt("attempts_total"));
            assertEquals(96, resultSet.getInt("attempts_submitted"));
            assertEquals(9, resultSet.getInt("attempts_late"));
            assertEquals(ORGANIZATION, resultSet.getString("organization"));
        }
    }

    @Test
    @DisplayName("A course is stored once: its id is the key")
    void insert_sameCourseTwice_isRejected() {
        assertRejectedBy(UNIQUE_VIOLATION, "pk_practice_course_summary",
                "INSERT INTO reporting.practice_course_summary (course_id, organization_id, attempts_total, "
                        + "attempts_submitted, attempts_late, synced_at) VALUES ('A', '" + ORGANIZATION
                        + "', 1, 1, 0, now())");
    }

    @Test
    @DisplayName("A blank course id, the ALL scope marker and incoherent counts are rejected")
    void insert_invalidRows_areRejected() {
        String head = "INSERT INTO reporting.practice_course_summary (course_id, organization_id, attempts_total, "
                + "attempts_submitted, attempts_late, synced_at) VALUES (";
        assertRejectedBy(CHECK_VIOLATION, "ck_practice_course_summary_course_not_blank",
                head + "' ', '" + ORGANIZATION + "', 1, 1, 0, now())");
        assertRejectedBy(CHECK_VIOLATION, "ck_practice_course_summary_course_not_scope_marker",
                head + "'ALL', '" + ORGANIZATION + "', 1, 1, 0, now())");
        assertRejectedBy(CHECK_VIOLATION, "ck_practice_course_summary_counts",
                head + "'Z', '" + ORGANIZATION + "', 1, 1, -1, now())");
        assertRejectedBy(CHECK_VIOLATION, "ck_practice_course_summary_counts",
                head + "'Z', '" + ORGANIZATION + "', 5, 6, 0, now())");
        assertRejectedBy(CHECK_VIOLATION, "ck_practice_course_summary_counts",
                head + "'Z', '" + ORGANIZATION + "', 5, 3, 4, now())");
    }

    @Test
    @DisplayName("A course scope sees only that course")
    void rls_courseScope_seesOnlyItsCourse() throws SQLException {
        assertEquals(1, visibleRows(ORGANIZATION, "A", RLS_ROLE));
        assertEquals(1, visibleRows(ORGANIZATION, "B", RLS_ROLE));
    }

    @Test
    @DisplayName("A course scope never reads the course of another organization, even naming it")
    void rls_courseOfAnotherOrganization_returnsNothing() throws SQLException {
        assertEquals(0, visibleRows(ORGANIZATION, "C", RLS_ROLE));
        assertEquals(1, visibleRows(OTHER_ORGANIZATION, "C", RLS_ROLE));
    }

    @Test
    @DisplayName("The ALL scope of an organization sees its courses and not the ones of another")
    void rls_allScope_seesOnlyTheCoursesOfItsOrganization() throws SQLException {
        assertEquals(2, visibleRows(ORGANIZATION, "ALL", RLS_ROLE));
        assertEquals(1, visibleRows(OTHER_ORGANIZATION, "ALL", RLS_ROLE));
    }

    @Test
    @DisplayName("The platform scope (SYSTEM) sees every organization")
    void rls_systemScope_seesEveryCourse() throws SQLException {
        assertEquals(3, visibleRows("SYSTEM", "ALL", RLS_ROLE));
    }

    @Test
    @DisplayName("Without a scope the role sees nothing: fail-closed")
    void rls_noScope_seesNothing() throws SQLException {
        assertEquals(0, visibleRows("", "", RLS_ROLE));
        assertEquals(0, visibleRows(ORGANIZATION, "", RLS_ROLE));
    }

    @Test
    @DisplayName("The reading role can only read: it cannot write a course")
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
                        "INSERT INTO reporting.practice_course_summary (course_id, organization_id, attempts_total, "
                                + "attempts_submitted, attempts_late, synced_at) VALUES ('W', '" + ORGANIZATION
                                + "', 1, 1, 0, now())"));
                assertEquals(INSUFFICIENT_PRIVILEGE, ex.getSQLState());
            } finally {
                connection.rollback();
            }
        }
    }
}
