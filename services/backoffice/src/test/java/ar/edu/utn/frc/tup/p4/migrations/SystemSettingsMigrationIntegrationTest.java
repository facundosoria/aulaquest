package ar.edu.utn.frc.tup.p4.migrations;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs V36 and checks the SYS-01..05 catalog (HU19, S3-09). It has its own container
 * so its writes never reach the database {@link FlywayMigrationsIntegrationTest} reads.
 */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("V36 creates the system settings catalog")
class SystemSettingsMigrationIntegrationTest {

    /** Real PostgreSQL instance, same image as the project compose. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    /** Applies every migration once for the whole class. */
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
    @DisplayName("V36, V41, V44, V53 and V177 seed SYS-01..09 in version 1 with their default values")
    void migrate_v36V41V44AndV53_seedsTheEightSystemSettings() throws SQLException {
        // GIVEN
        String sql = "SELECT setting_key, value, value_type, version, updated_by "
                + "FROM administration.system_setting ORDER BY setting_key";

        // WHEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {

            // THEN
            assertRow(resultSet, "SYS-01", "es", "TEXT");
            assertRow(resultSet, "SYS-02", "America/Argentina/Cordoba", "TEXT");
            assertRow(resultSet, "SYS-03", "dd/MM/yyyy HH:mm", "TEXT");
            assertRow(resultSet, "SYS-04", "es-AR", "TEXT");
            assertRow(resultSet, "SYS-05", "{\"min_days\": 7, \"default_days\": 30, \"max_days\": 180}", "JSON");
            assertRow(resultSet, "SYS-06", "[\"institucion.edu\"]", "JSON");
            assertRow(resultSet, "SYS-07", "null", "JSON");
            assertRow(resultSet, "SYS-08", "null", "JSON");
            assertRow(resultSet, "SYS-09", "donut", "TEXT");
            assertFalse(resultSet.next(), "V36, V41, V42, V44, V53 and V177 configure exactly nine settings");
        }
    }

    @Test
    @DisplayName("The SYS-05 seed is a JSON object with the report limits")
    void migrate_v36_seedsReportLimitsAsJson() throws SQLException {
        // GIVEN
        String sql = "SELECT (value::jsonb ->> 'min_days')::int AS min_days, "
                + "(value::jsonb ->> 'default_days')::int AS default_days, "
                + "(value::jsonb ->> 'max_days')::int AS max_days "
                + "FROM administration.system_setting WHERE setting_key = 'SYS-05'";

        // WHEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {

            // THEN
            assertTrue(resultSet.next(), "V36 must seed SYS-05");
            assertEquals(7, resultSet.getInt("min_days"));
            assertEquals(30, resultSet.getInt("default_days"));
            assertEquals(180, resultSet.getInt("max_days"));
        }
    }

    @Test
    @DisplayName("The SYS-06 seed is a JSON array with the institutional domains")
    void migrate_v42_seedsInstitutionalDomainsAsJsonArray() throws SQLException {
        // GIVEN
        String sql = "SELECT jsonb_array_length(value::jsonb) AS domain_count, "
                + "value::jsonb ->> 0 AS first_domain "
                + "FROM administration.system_setting WHERE setting_key = 'SYS-06'";

        // WHEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {

            // THEN
            assertTrue(resultSet.next(), "SYS-06 must exist");
            assertEquals(1, resultSet.getInt("domain_count"));
            assertEquals("institucion.edu", resultSet.getString("first_domain"));
        }
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
        "('PAR-01', 'n', 'v', 'TEXT', 1)",
        "('SYS-7', 'n', 'v', 'TEXT', 1)",
        "('SYS-99', 'n', 'v', 'XML', 1)",
        "('SYS-99', 'n', '   ', 'TEXT', 1)",
        "('SYS-99', 'n', 'v', 'TEXT', 0)",
        "('SYS-01', 'n', 'v', 'TEXT', 1)",
        "('SYS-06', 'n', 'v', 'TEXT', 1)",
        "('SYS-07', 'n', 'v', 'TEXT', 1)",
        "('SYS-08', 'n', 'v', 'TEXT', 1)",
        "('SYS-09', 'n', 'v', 'TEXT', 1)"
    })
    @DisplayName("The table rejects a bad key, value type, blank value, version below 1 or a repeated key")
    void insert_rowBreakingAConstraint_isRejected(String row) throws SQLException {
        // GIVEN
        String sql = "INSERT INTO administration.system_setting "
                + "(setting_key, name, value, value_type, version) VALUES " + row;

        // WHEN / THEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement()) {
            assertThrows(SQLException.class, () -> statement.executeUpdate(sql));
        }
    }

    @Test
    @DisplayName("Running V36 again keeps a value an admin already changed")
    void migrate_v36_rerunKeepsAdminChange() throws SQLException {
        // GIVEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("UPDATE administration.system_setting "
                    + "SET value = 'en', version = 2, updated_by = 'admin@utn' WHERE setting_key = 'SYS-01'");

            // WHEN
            statement.executeUpdate("INSERT INTO administration.system_setting "
                    + "(setting_key, name, value, value_type, version, updated_by) "
                    + "VALUES ('SYS-01', 'Idioma predeterminado', 'es', 'TEXT', 1, 'SYSTEM_SEED') "
                    + "ON CONFLICT (setting_key) DO NOTHING");

            // THEN
            try (ResultSet resultSet = statement.executeQuery("SELECT value, version "
                    + "FROM administration.system_setting WHERE setting_key = 'SYS-01'")) {
                assertTrue(resultSet.next());
                assertEquals("en", resultSet.getString("value"));
                assertEquals(2, resultSet.getInt("version"));
            }
            statement.executeUpdate("UPDATE administration.system_setting "
                    + "SET value = 'es', version = 1, updated_by = 'SYSTEM_SEED' WHERE setting_key = 'SYS-01'");
        }
    }

    private static void assertRow(ResultSet resultSet, String key, String value, String valueType)
            throws SQLException {
        assertTrue(resultSet.next(), "V36 must seed " + key);
        assertEquals(key, resultSet.getString("setting_key"));
        assertEquals(value, resultSet.getString("value"));
        assertEquals(valueType, resultSet.getString("value_type"));
        assertEquals(1, resultSet.getInt("version"));
        assertEquals("SYSTEM_SEED", resultSet.getString("updated_by"));
    }

    private static Connection openConnection() throws SQLException {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }
}
