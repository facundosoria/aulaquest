package ar.edu.utn.frc.tup.p4.migrations;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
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
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * V157 upgrade proof: empty database, archived legacy integration rows without
 * inferred ownership, and the untampered archive of flows and idempotency keys.
 */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("V157 organization Git integration migration on PostgreSQL")
class OrganizationGitIntegrationMigrationIntegrationTest {

    /** GitHub login of the authorized legacy row. */
    private static final String LEGACY_GITHUB_ORGANIZATION = "Plataforma-Unificada-TPI";

    /** Installation id of the authorized legacy row. */
    private static final long LEGACY_INSTALLATION_ID = 176609885L;

    /** Fixed id used to prove that the legacy primary key is preserved. */
    private static final UUID LEGACY_INTEGRATION_ID =
            UUID.fromString("33333333-3333-4333-8333-333333333333");

    /** Real PostgreSQL used to run Flyway targets 154 and latest. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    @BeforeEach
    void resetDatabase() throws SQLException {
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("DROP SCHEMA IF EXISTS administration CASCADE");
            statement.execute("DROP SCHEMA IF EXISTS reporting CASCADE");
        }
    }

    private void migrateTo(String target) {
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .schemas("administration", "reporting")
                .defaultSchema("administration")
                .locations("classpath:db/migration")
                .target(target)
                .load()
                .migrate();
    }

    private void migrateToLatest() {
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

    private void insertLegacyIntegration(String organization, long installationId) throws SQLException {
        String sql = "INSERT INTO administration.git_integration "
                + "(id, scope, provider, organization, api_base_url, installation_id, enabled, status, "
                + "created_by, created_at, updated_by, updated_at, version) "
                + "VALUES (?, 'GLOBAL_REPOSITORY', 'GITHUB', ?, 'https://api.github.com', ?, false, 'DISABLED', "
                + "'creator', TIMESTAMP '2026-10-01 10:00:00+00', 'updater', TIMESTAMP '2026-10-02 11:00:00+00', 3)";
        try (Connection connection = openConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setObject(1, LEGACY_INTEGRATION_ID);
            statement.setString(2, organization);
            statement.setLong(3, installationId);
            assertEquals(1, statement.executeUpdate());
        }
    }

    @Test
    @DisplayName("An empty database migrates to the active schema without seeding an integration")
    void migrate_emptyDatabase_doesNotSeedIntegration() throws SQLException {
        // WHEN
        migrateToLatest();

        // THEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("SELECT count(*) FROM administration.git_integration")) {
            assertTrue(resultSet.next());
            assertEquals(0, resultSet.getInt(1));
        }
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(
                     "SELECT count(*) FROM administration.git_installation_flow")) {
            assertTrue(resultSet.next());
            assertEquals(0, resultSet.getInt(1));
        }
    }

    @Test
    @DisplayName("The exact legacy row is archived without assigning an organization")
    void migrate_exactLegacyRow_archivesWithoutAssigningOrganization() throws SQLException {
        // GIVEN
        migrateTo("154");
        insertLegacyIntegration(LEGACY_GITHUB_ORGANIZATION, LEGACY_INSTALLATION_ID);

        // WHEN
        migrateToLatest();

        // THEN
        String sql = "SELECT id, installation_id, enabled, status, created_by, updated_by "
                + "FROM administration.git_integration_legacy";
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            assertTrue(resultSet.next(), "The authorized legacy row must survive");
            assertEquals(LEGACY_INTEGRATION_ID, resultSet.getObject("id", UUID.class));
            assertEquals(LEGACY_INSTALLATION_ID, resultSet.getLong("installation_id"));
            assertFalse(resultSet.getBoolean("enabled"));
            assertEquals("DISABLED", resultSet.getString("status"));
            assertEquals("creator", resultSet.getString("created_by"));
            assertEquals("updater", resultSet.getString("updated_by"));
            assertFalse(resultSet.next(), "Exactly the legacy row is archived");
        }
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("SELECT count(*) FROM administration.git_integration")) {
            assertTrue(resultSet.next());
            assertEquals(0, resultSet.getInt(1), "Legacy rows must not enter the active tenant table");
        }
    }

    @Test
    @DisplayName("An unknown legacy integration is archived without blocking schema migration")
    void migrate_unknownLegacyRow_archivesWithoutAssigningOrganization() throws SQLException {
        // GIVEN
        migrateTo("154");
        insertLegacyIntegration("Another-Organization", 999999L);

        // WHEN
        migrateToLatest();

        // THEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(
                     "SELECT organization FROM administration.git_integration_legacy")) {
            assertTrue(resultSet.next(), "The unknown row must be retained for operator review");
            assertEquals("Another-Organization", resultSet.getString(1));
            assertFalse(resultSet.next());
        }
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("SELECT count(*) FROM administration.git_integration")) {
            assertTrue(resultSet.next());
            assertEquals(0, resultSet.getInt(1), "Unknown rows must not become active integrations");
        }
    }

    @Test
    @DisplayName("Legacy pending flows are archived intact, without a fabricated tenant or consumed_at")
    void migrate_legacyFlows_archivesWithoutFabricatingConsumedAt() throws SQLException {
        // GIVEN
        migrateTo("154");
        String flowSql = "INSERT INTO administration.git_installation_flow "
                + "(id, integration_scope, requested_organization, state_hash, requested_by, expires_at, consumed_at) "
                + "VALUES (?, 'GLOBAL_REPOSITORY', 'Plataforma-Unificada-TPI', 'legacy-hash', 'legacy-admin', "
                + "TIMESTAMP '2026-10-10 10:00:00+00', NULL)";
        UUID flowId = UUID.randomUUID();
        String idempotencySql = "INSERT INTO administration.git_integration_idempotency "
                + "(id, request_hash, created_at) VALUES ('legacy-key', 'legacy-hash', "
                + "TIMESTAMP '2026-10-10 10:00:00+00')";
        try (Connection connection = openConnection()) {
            try (PreparedStatement statement = connection.prepareStatement(flowSql)) {
                statement.setObject(1, flowId);
                assertEquals(1, statement.executeUpdate());
            }
            try (Statement statement = connection.createStatement()) {
                assertEquals(1, statement.executeUpdate(idempotencySql));
            }
        }

        // WHEN
        migrateToLatest();

        // THEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(
                     "SELECT id, consumed_at FROM administration.git_installation_flow_legacy")) {
            assertTrue(resultSet.next(), "The legacy flow must be archived");
            assertEquals(flowId, resultSet.getObject("id", UUID.class));
            assertNull(resultSet.getObject("consumed_at"), "Legacy pending must not be marked consumed");
            assertFalse(resultSet.next());
        }
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(
                     "SELECT count(*) FROM administration.git_installation_flow")) {
            assertTrue(resultSet.next());
            assertEquals(0, resultSet.getInt(1), "Archived flows must not leak into the active table");
        }
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(
                     "SELECT id, request_hash FROM administration.git_integration_idempotency_legacy")) {
            assertTrue(resultSet.next(), "The legacy idempotency key must be archived");
            assertEquals("legacy-key", resultSet.getString("id"));
            assertEquals("legacy-hash", resultSet.getString("request_hash"));
            assertFalse(resultSet.next());
        }
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(
                     "SELECT count(*) FROM administration.git_integration_idempotency")) {
            assertTrue(resultSet.next());
            assertEquals(0, resultSet.getInt(1), "Archived keys must not be reused by the active table");
        }
    }
}
