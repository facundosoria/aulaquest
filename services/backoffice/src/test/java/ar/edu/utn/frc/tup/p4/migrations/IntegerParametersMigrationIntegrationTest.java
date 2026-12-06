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

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs V33 over rows that hold the wrong number type (issue #172). It migrates to V32,
 * writes the bad values the way an old deployment could have left them, and then applies V33.
 * It has its own container because the shared one in {@link FlywayMigrationsIntegrationTest}
 * is already migrated to the last version.
 */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("V33 writes the INTEGER parameters as integers")
class IntegerParametersMigrationIntegrationTest {

    /** File of the migration under test. */
    private static final String V33_SCRIPT = "V33__integer_parameters_whole_numbers.sql";

    /** Real PostgreSQL instance, same image as the project compose. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    /**
     * Migrates up to V32, leaves dirty values in PAR-12, PAR-06 and PAR-07, and applies V33.
     * PAR-24 and PAR-03 stay as the seed left them (integers), to prove V33 does not touch them.
     *
     * @throws SQLException if the database is not reachable
     */
    @BeforeAll
    static void migrateWithDirtyValues() throws SQLException {
        flyway("32").migrate();
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("UPDATE administration.global_parameter "
                    + "SET value = '{\"initial_lives\": \"3\", \"max_lives\": 3.0}'::jsonb "
                    + "WHERE param_key = 'PAR-12'");
            statement.executeUpdate("UPDATE administration.global_parameter "
                    + "SET value = '300.0'::jsonb WHERE param_key = 'PAR-06'");
            statement.executeUpdate("UPDATE administration.global_parameter "
                    + "SET value = '{\"avatarBorder\": 150.0, \"badgeGlow\": \"300\", \"titleColor\": 500}'::jsonb "
                    + "WHERE param_key = 'PAR-07'");
        }
        flyway(null).migrate();
    }

    @Test
    @DisplayName("PAR-12 with a text and a decimal comes out as two integers, as a new version")
    void migrate_v33_writesPar12AsIntegers() throws SQLException {
        // GIVEN
        String current = "SELECT jsonb_typeof(value -> 'initial_lives') AS initial_type, "
                + "jsonb_typeof(value -> 'max_lives') AS max_type, value::text AS body, version, "
                + "value = '{\"initial_lives\": 3, \"max_lives\": 3}'::jsonb AS same_fields "
                + "FROM administration.global_parameter WHERE param_key = 'PAR-12'";

        // WHEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(current)) {

            // THEN
            assertTrue(resultSet.next(), "PAR-12 must stay seeded");
            assertEquals("number", resultSet.getString("initial_type"));
            assertEquals("number", resultSet.getString("max_type"));
            assertTrue(resultSet.getBoolean("same_fields"), "both keys stay, with the value 3");
            assertEquals("{\"max_lives\": 3, \"initial_lives\": 3}", resultSet.getString("body"));
            assertEquals(3, resultSet.getInt("version"));
        }
    }

    @Test
    @DisplayName("PAR-12 records the new version in the history")
    void migrate_v33_recordsPar12InTheHistory() throws SQLException {
        // GIVEN
        String history = "SELECT version, reason FROM administration.global_parameter_history "
                + "WHERE param_key = 'PAR-12' ORDER BY version";

        // WHEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(history)) {

            // THEN
            assertTrue(resultSet.next(), "the V24 seed keeps its history row");
            assertEquals(1, resultSet.getInt("version"));
            assertTrue(resultSet.next(), "V31 keeps its history row");
            assertEquals(2, resultSet.getInt("version"));
            assertTrue(resultSet.next(), "V33 must record the new version in the history");
            assertEquals(3, resultSet.getInt("version"));
            assertFalse(resultSet.next(), "V33 records exactly one new version");
        }
    }

    @Test
    @DisplayName("A scalar stored as 300.0 comes out as the integer 300, as a new version")
    void migrate_v33_writesScalarAsInteger() throws SQLException {
        // GIVEN
        String current = "SELECT value::text AS body, version FROM administration.global_parameter "
                + "WHERE param_key = 'PAR-06'";

        // WHEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(current)) {

            // THEN
            assertTrue(resultSet.next(), "PAR-06 must stay seeded");
            assertEquals("300", resultSet.getString("body"));
            assertEquals(2, resultSet.getInt("version"));
        }
    }

    @Test
    @DisplayName("A parameter that was already an integer keeps its version and gets no history row")
    void migrate_v33_leavesIntegersUntouched() throws SQLException {
        // GIVEN
        String current = "SELECT value::text AS body, version, "
                + "(SELECT count(*) FROM administration.global_parameter_history h "
                + "WHERE h.param_key = 'PAR-24') AS history_rows "
                + "FROM administration.global_parameter WHERE param_key = 'PAR-24'";

        // WHEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(current)) {

            // THEN
            assertTrue(resultSet.next(), "PAR-24 must stay seeded");
            assertEquals("30", resultSet.getString("body"));
            assertEquals(1, resultSet.getInt("version"));
            assertEquals(1, resultSet.getInt("history_rows"));
        }
    }

    @Test
    @DisplayName("PAR-07 prices stored as a decimal and a text come out as integers; PAR-03 is left alone")
    void migrate_v33_writesPricesAsIntegers() throws SQLException {
        // GIVEN
        String current = "SELECT param_key, value::text AS body, version, "
                + "jsonb_typeof(value -> 'avatarBorder') AS border_type, "
                + "jsonb_typeof(value -> 'badgeGlow') AS glow_type, "
                + "value = '{\"avatarBorder\": 150, \"badgeGlow\": 300, \"titleColor\": 500}'::jsonb "
                + "AS same_fields "
                + "FROM administration.global_parameter WHERE param_key IN ('PAR-03', 'PAR-07') "
                + "ORDER BY param_key";

        // WHEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(current)) {

            // THEN
            assertTrue(resultSet.next(), "PAR-03 must stay seeded");
            assertEquals(1, resultSet.getInt("version"), "PAR-03 already held integers");
            assertTrue(resultSet.next(), "PAR-07 must stay seeded");
            assertEquals("number", resultSet.getString("border_type"));
            assertEquals("number", resultSet.getString("glow_type"));
            assertTrue(resultSet.getBoolean("same_fields"), "every price stays, with its value");
            assertEquals("{\"badgeGlow\": 300, \"titleColor\": 500, \"avatarBorder\": 150}",
                    resultSet.getString("body"));
            assertEquals(2, resultSet.getInt("version"));
        }
    }

    @Test
    @DisplayName("Running V33 twice more on one connection changes nothing and leaves no temporary function")
    void migrate_v33_isIdempotent() throws SQLException, IOException {
        // GIVEN
        String before = readState();
        String script;
        try (InputStream in = IntegerParametersMigrationIntegrationTest.class
                .getResourceAsStream("/db/migration/" + V33_SCRIPT)) {
            assertNotNull(in, V33_SCRIPT + " must be on the classpath");
            script = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }

        // WHEN the V33 script runs twice over the normalized rows, in one session as Flyway does
        int temporaryFunctions;
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement()) {
            statement.execute(script);
            statement.execute(script);
            try (ResultSet resultSet = statement.executeQuery("SELECT count(*) FROM pg_proc p "
                    + "WHERE p.pronamespace = pg_my_temp_schema() "
                    + "AND p.proname IN ('whole_int', 'whole_fields')")) {
                assertTrue(resultSet.next());
                temporaryFunctions = resultSet.getInt(1);
            }
        }

        // THEN no version moves, no history row is added and the DROP FUNCTION lines left nothing behind
        assertEquals(before, readState());
        assertEquals(0, temporaryFunctions, "V33 must drop its pg_temp functions");
    }

    /**
     * Reads the versions of the rows V33 touched and the size of the history.
     *
     * @return the versions of PAR-06, PAR-07 and PAR-12 and the history row count, as one text
     * @throws SQLException if the database is not reachable
     */
    private static String readState() throws SQLException {
        String state = "SELECT string_agg(param_key || '=' || version, ',' ORDER BY param_key) "
                + "|| ';history=' || (SELECT count(*) FROM administration.global_parameter_history) "
                + "FROM administration.global_parameter WHERE param_key IN ('PAR-06', 'PAR-07', 'PAR-12')";
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(state)) {
            assertTrue(resultSet.next());
            return resultSet.getString(1);
        }
    }

    /**
     * Builds Flyway with the same schemas as the application configuration.
     *
     * @param target last version to apply, or null for all of them
     * @return the configured Flyway
     */
    private static Flyway flyway(String target) {
        return Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .schemas("administration", "reporting")
                .defaultSchema("administration")
                .locations("classpath:db/migration")
                .target(target == null ? "latest" : target)
                .load();
    }

    /**
     * Opens a plain JDBC connection to the container.
     *
     * @return an open connection
     * @throws SQLException if the database is not reachable
     */
    private static Connection openConnection() throws SQLException {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }
}
