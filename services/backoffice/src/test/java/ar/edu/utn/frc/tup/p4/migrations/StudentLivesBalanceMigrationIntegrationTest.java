package ar.edu.utn.frc.tup.p4.migrations;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
 * V51 on a real PostgreSQL: the current lives of the students follow the same
 * row level security as the other tables of the teacher panel (V20), and the
 * constraints keep a balance consistent with its source.
 */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("Integration tests for the student lives balance (V51)")
class StudentLivesBalanceMigrationIntegrationTest {

    /** Role created by V20 for report reads. */
    private static final String RLS_ROLE = "backoffice_rls";

    /** Login role without SUPERUSER nor BYPASSRLS that owns the table in one test. */
    private static final String OWNER = "lives_owner";

    /** Password of that role, local to the container. */
    private static final String OWNER_PASSWORD = "lives-owner-pw";

    /** Real PostgreSQL instance, same image as the project compose. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    /**
     * Migrates and loads course A with two balances and course B with one.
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
            statement.executeUpdate("INSERT INTO reporting.student_lives_balance "
                    + "(course_id, student_id, current_lives, source, as_of, last_event_id) VALUES "
                    + "('A', 's1', 3, 'EVENT', now(), 'e-1'), ('A', 's2', 5, 'SEED', now(), NULL), "
                    + "('B', 's3', NULL, 'NO_ACCOUNT', now(), NULL)");
        }
    }

    private static Connection openConnection() throws SQLException {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    /**
     * Counts the balances a report transaction sees, as PostgresTenantContext sets it up.
     */
    private static int visibleRows(String course, String filter) throws SQLException {
        try (Connection connection = openConnection()) {
            connection.setAutoCommit(false);
            try (PreparedStatement context = connection.prepareStatement(
                    "select set_config('app.current_course', ?, true), set_config('role', ?, true)")) {
                context.setString(1, course);
                context.setString(2, RLS_ROLE);
                context.executeQuery().close();
            }
            try (Statement statement = connection.createStatement();
                 ResultSet resultSet = statement.executeQuery(
                         "SELECT count(*) FROM reporting.student_lives_balance" + filter)) {
                resultSet.next();
                return resultSet.getInt(1);
            } finally {
                connection.rollback();
            }
        }
    }

    @Test
    @DisplayName("The RLS role reads only the balances of its course, and every course with ALL")
    void rls_courseScope_seesOnlyItsCourse() throws SQLException {
        // GIVEN / WHEN
        int courseA = visibleRows("A", "");
        int courseB = visibleRows("B", "");
        int all = visibleRows("ALL", "");

        // THEN
        assertEquals(2, courseA);
        assertEquals(1, courseB);
        assertEquals(3, all);
    }

    @Test
    @DisplayName("Filtering by a foreign course inside a course scope returns nothing")
    void rls_courseScopeQueryingForeignCourse_returnsNothing() throws SQLException {
        // GIVEN / WHEN
        int leaked = visibleRows("A", " WHERE course_id = 'B'");

        // THEN
        assertEquals(0, leaked);
    }

    @Test
    @DisplayName("Without a course the RLS role sees nothing: fail-closed")
    void rls_noCourse_seesNothing() throws SQLException {
        // GIVEN / WHEN
        int none = visibleRows("", "");

        // THEN
        assertEquals(0, none);
    }

    @Test
    @DisplayName("The RLS role only reads: it cannot write a balance")
    void rls_role_cannotWrite() throws SQLException {
        // GIVEN
        try (Connection connection = openConnection()) {
            connection.setAutoCommit(false);
            try (Statement statement = connection.createStatement()) {
                statement.executeQuery("select set_config('app.current_course', 'A', true), "
                        + "set_config('role', '" + RLS_ROLE + "', true)").close();

                // WHEN
                SQLException failure = assertThrows(SQLException.class, () -> statement.executeUpdate(
                        "UPDATE reporting.student_lives_balance SET current_lives = 0 WHERE course_id = 'A'"));

                // THEN
                assertTrue(failure.getMessage().contains("permission denied"), failure.getMessage());
            } finally {
                connection.rollback();
            }
        }
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', quoteCharacter = '"', value = {
        "ck_lives_balance_course_not_scope_marker | 'ALL', 's9', 1, 'EVENT', 'e-9'",
        "ck_lives_balance_course_not_scope_marker | 'all', 's9', 1, 'EVENT', 'e-9'",
        "ck_lives_balance_course_not_scope_marker | 'All', 's9', 1, 'EVENT', 'e-9'",
        "ck_lives_balance_event_id_by_source | 'A', 's9', 1, 'EVENT', NULL",
        "ck_lives_balance_source | 'A', 's9', 1, 'GUESS', NULL",
        "ck_lives_balance_current_non_negative | 'A', 's9', -1, 'EVENT', 'e-9'",
        "ck_lives_balance_lives_by_source | 'A', 's9', NULL, 'EVENT', 'e-9'",
        "ck_lives_balance_lives_by_source | 'A', 's9', 2, 'NO_ACCOUNT', NULL",
        "ck_lives_balance_lives_by_source | 'A', 's9', 2, 'LOOKUP_FAILED', NULL",
        "ck_lives_balance_event_id_by_source | 'A', 's9', 2, 'SEED', 'e-9'",
        "ck_lives_balance_student_not_blank | 'A', ' ', 1, 'EVENT', 'e-9'"
    })
    @DisplayName("An inconsistent balance is rejected by its constraint")
    void insert_inconsistentBalance_isRejected(String constraint, String values) throws SQLException {
        // GIVEN
        try (Connection connection = openConnection(); Statement statement = connection.createStatement()) {

            // WHEN
            SQLException failure = assertThrows(SQLException.class, () -> statement.executeUpdate(
                    "INSERT INTO reporting.student_lives_balance "
                            + "(course_id, student_id, current_lives, source, last_event_id, as_of) VALUES ("
                            + values + ", now())"));

            // THEN
            assertTrue(failure.getMessage().contains(constraint), failure.getMessage());
        }
    }

    @Test
    @DisplayName("Lives above any PAR-12 maximum are a valid balance")
    void insert_livesAboveMax_isAccepted() throws SQLException {
        // GIVEN
        try (Connection connection = openConnection(); Statement statement = connection.createStatement()) {
            connection.setAutoCommit(false);

            // WHEN
            int inserted = statement.executeUpdate("INSERT INTO reporting.student_lives_balance "
                    + "(course_id, student_id, current_lives, source, as_of) "
                    + "VALUES ('A', 's-rich', 99, 'SEED', now())");

            // THEN
            assertEquals(1, inserted);
            connection.rollback();
        }
    }

    @Test
    @DisplayName("FORCE applies to a non-superuser owner: it writes only the course it sets")
    void rls_nonSuperuserOwner_writesOnlyItsCourse() throws SQLException {
        // GIVEN: the table owned by a login role without SUPERUSER nor BYPASSRLS
        try (Connection admin = openConnection(); Statement statement = admin.createStatement()) {
            statement.execute("DO $$ BEGIN IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '" + OWNER
                    + "') THEN CREATE ROLE " + OWNER + " LOGIN PASSWORD '" + OWNER_PASSWORD
                    + "' NOSUPERUSER NOBYPASSRLS; END IF; END $$");
            statement.execute("GRANT USAGE ON SCHEMA reporting TO " + OWNER);
            statement.execute("ALTER TABLE reporting.student_lives_balance OWNER TO " + OWNER);
        }

        // WHEN / THEN
        try (Connection owner = DriverManager.getConnection(POSTGRES.getJdbcUrl(), OWNER, OWNER_PASSWORD)) {
            owner.setAutoCommit(false);
            try (Statement statement = owner.createStatement()) {
                statement.executeQuery("select set_config('app.current_course', 'A', true)").close();
                assertEquals(1, statement.executeUpdate(insertOwnerRow("A")), "its own course is written");
                SQLException otherCourse = assertThrows(SQLException.class,
                        () -> statement.executeUpdate(insertOwnerRow("B")));
                assertTrue(otherCourse.getMessage().contains("row-level security"), otherCourse.getMessage());
            } finally {
                owner.rollback();
            }
            try (Statement statement = owner.createStatement()) {
                SQLException noCourse = assertThrows(SQLException.class,
                        () -> statement.executeUpdate(insertOwnerRow("A")));
                assertTrue(noCourse.getMessage().contains("row-level security"), noCourse.getMessage());
            } finally {
                owner.rollback();
            }
        }
    }

    private static String insertOwnerRow(String course) {
        return "INSERT INTO reporting.student_lives_balance (course_id, student_id, current_lives, source, as_of) "
                + "VALUES ('" + course + "', 's-owner', 1, 'SEED', now())";
    }
}
