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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs V24 over a PAR-14 that an admin changed with release 1.0.0 (review of PR #171).
 * It migrates to V23, writes the admin value the way the API does (new version plus its
 * history row), and then applies the rest. A second database holds a PAR-14 that already uses
 * the average key, to prove V24 leaves it alone. It has its own container because the shared one
 * in {@link FlywayMigrationsIntegrationTest} is already migrated to the last version.
 */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("V24 renames the PAR-14 key and keeps the values in force")
class Par14AlignmentMigrationIntegrationTest {

    /** Database whose PAR-14 already uses the average key before V24 runs. */
    private static final String RENAMED_DATABASE = "par14_already_renamed";

    /** Real PostgreSQL instance, same image as the project compose. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    /**
     * Migrates up to V23 in both databases, leaves PAR-14 as an admin change in version 2
     * (with the old key in the main one, with the average key in the second one) and applies the rest.
     *
     * @throws SQLException if the database is not reachable
     */
    @BeforeAll
    static void migrateWithAdminChange() throws SQLException {
        try (Connection connection = openConnection(POSTGRES.getJdbcUrl());
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("CREATE DATABASE " + RENAMED_DATABASE);
        }
        prepareAdminChange(POSTGRES.getJdbcUrl(), "{\"promedio\": 8, \"dimension\": 15}");
        prepareAdminChange(renamedUrl(), "{\"average\": 7, \"dimension\": 12}");
    }

    @Test
    @DisplayName("PAR-14 keeps the admin numbers under the average key, as a new version")
    void migrate_v24_keepsAdminValuesUnderAverage() throws SQLException {
        // GIVEN
        String current = "SELECT value = '{\"average\": 8, \"dimension\": 15}'::jsonb AS same_values, "
                + "value ? 'promedio' AS has_old_key, version, updated_by "
                + "FROM administration.global_parameter WHERE param_key = 'PAR-14'";

        // WHEN
        try (Connection connection = openConnection(POSTGRES.getJdbcUrl());
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(current)) {

            // THEN
            assertTrue(resultSet.next(), "PAR-14 must stay seeded");
            assertTrue(resultSet.getBoolean("same_values"), "the admin numbers must survive the rename");
            assertFalse(resultSet.getBoolean("has_old_key"), "the promedio key must be gone");
            assertEquals(3, resultSet.getInt("version"));
            assertEquals("SYSTEM_ALIGN", resultSet.getString("updated_by"));
        }
    }

    @Test
    @DisplayName("PAR-14 records the renamed version in the history")
    void migrate_v24_recordsRenameInTheHistory() throws SQLException {
        // GIVEN
        String history = "SELECT version, reason, value = '{\"average\": 8, \"dimension\": 15}'::jsonb AS same_values "
                + "FROM administration.global_parameter_history WHERE param_key = 'PAR-14' AND version >= 2 "
                + "ORDER BY version";

        // WHEN
        try (Connection connection = openConnection(POSTGRES.getJdbcUrl());
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(history)) {

            // THEN
            assertTrue(resultSet.next(), "the admin change keeps its history row");
            assertEquals(2, resultSet.getInt("version"));
            assertTrue(resultSet.next(), "V24 must record the renamed version");
            assertEquals(3, resultSet.getInt("version"));
            assertEquals("PAR-14 average key (Skill Hub)", resultSet.getString("reason"));
            assertTrue(resultSet.getBoolean("same_values"), "the history row holds the kept numbers");
            assertFalse(resultSet.next(), "V24 records exactly one new version");
        }
    }

    @Test
    @DisplayName("A PAR-14 that already uses the average key keeps its value, version and history")
    void migrate_v24_leavesRenamedPar14Untouched() throws SQLException {
        // GIVEN
        String current = "SELECT value = '{\"average\": 7, \"dimension\": 12}'::jsonb AS same_values, version, "
                + "(SELECT count(*) FROM administration.global_parameter_history h "
                + "WHERE h.param_key = 'PAR-14' AND h.version > 2) AS new_rows "
                + "FROM administration.global_parameter WHERE param_key = 'PAR-14'";

        // WHEN
        try (Connection connection = openConnection(renamedUrl());
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(current)) {

            // THEN
            assertTrue(resultSet.next(), "PAR-14 must stay seeded");
            assertTrue(resultSet.getBoolean("same_values"), "V24 must not touch a PAR-14 without promedio");
            assertEquals(2, resultSet.getInt("version"));
            assertEquals(0, resultSet.getInt("new_rows"), "V24 must not record a history row");
        }
    }

    private static void prepareAdminChange(String url, String adminValue) throws SQLException {
        flyway(url, "23").migrate();
        try (Connection connection = openConnection(url);
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("UPDATE administration.global_parameter "
                    + "SET value = '" + adminValue + "'::jsonb, version = 2, "
                    + "updated_by = 'admin@utn', updated_at = CURRENT_TIMESTAMP "
                    + "WHERE param_key = 'PAR-14'");
            statement.executeUpdate("INSERT INTO administration.global_parameter_history "
                    + "(param_key, value, version, reason, updated_by, updated_at) "
                    + "VALUES ('PAR-14', '" + adminValue + "'::jsonb, 2, "
                    + "'admin change', 'admin@utn', CURRENT_TIMESTAMP)");
        }
        flyway(url, null).migrate();
    }

    private static String renamedUrl() {
        String url = POSTGRES.getJdbcUrl();
        int queryStart = url.indexOf('?');
        String base = queryStart < 0 ? url : url.substring(0, queryStart);
        String query = queryStart < 0 ? "" : url.substring(queryStart);
        return base.substring(0, base.lastIndexOf('/') + 1) + RENAMED_DATABASE + query;
    }

    private static Flyway flyway(String url, String target) {
        return Flyway.configure()
                .dataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword())
                .schemas("administration", "reporting")
                .defaultSchema("administration")
                .locations("classpath:db/migration")
                .target(target == null ? "latest" : target)
                .load();
    }

    private static Connection openConnection(String url) throws SQLException {
        return DriverManager.getConnection(url, POSTGRES.getUsername(), POSTGRES.getPassword());
    }
}
