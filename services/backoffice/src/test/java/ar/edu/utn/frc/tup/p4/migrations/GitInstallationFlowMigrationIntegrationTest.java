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
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Integration tests for the V157 organization flow schema on PostgreSQL.
 */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("Integration tests for the V157 git installation flow on PostgreSQL")
class GitInstallationFlowMigrationIntegrationTest {

    private static final String UNIQUE_VIOLATION = "23505";
    private static final String NOT_NULL_VIOLATION = "23502";
    /** Tenant A for the flow constraints. */
    private static final String ORGANIZATION_A = "11111111-1111-4111-8111-111111111111";

    /** Tenant B for the flow constraints. */
    private static final String ORGANIZATION_B = "22222222-2222-4222-8222-222222222222";

    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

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
    @DisplayName("V157 keeps the legacy flow table archived and creates an active table without the old scope")
    void migrate_v157_archivesLegacyAndCreatesActiveFlowTable() throws SQLException {
        // GIVEN
        String legacySql = "SELECT to_regclass('administration.git_installation_flow_legacy') IS NOT NULL AS legacy";
        String oldColumnSql = "SELECT count(*) FROM information_schema.columns "
                + "WHERE table_schema = 'administration' AND table_name = 'git_installation_flow' "
                + "AND column_name IN ('integration_scope', 'requested_organization')";
        String organizationSql = "SELECT is_nullable FROM information_schema.columns "
                + "WHERE table_schema = 'administration' AND table_name = 'git_installation_flow' "
                + "AND column_name = 'organization_id'";
        String returnPathSql = "SELECT count(*) FROM information_schema.columns "
                + "WHERE table_schema = 'administration' AND table_name = 'git_installation_flow' "
                + "AND column_name = 'return_path'";

        // WHEN / THEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement()) {
            try (ResultSet resultSet = statement.executeQuery(legacySql)) {
                assertTrue(resultSet.next());
                assertTrue(resultSet.getBoolean("legacy"), "The legacy flow table must be archived");
            }
            try (ResultSet resultSet = statement.executeQuery(oldColumnSql)) {
                assertTrue(resultSet.next());
                assertEquals(0, resultSet.getInt(1), "The active table must not keep the singleton columns");
            }
            try (ResultSet resultSet = statement.executeQuery(organizationSql)) {
                assertTrue(resultSet.next());
                assertEquals("NO", resultSet.getString("is_nullable"), "organization_id must be NOT NULL");
            }
            try (ResultSet resultSet = statement.executeQuery(returnPathSql)) {
                assertTrue(resultSet.next());
                assertEquals(1, resultSet.getInt(1), "The active flow must persist return_path");
            }
        }
    }

    @Test
    @DisplayName("The active flow table requires an organization")
    void insert_flowWithoutOrganization_isRejected() throws SQLException {
        // GIVEN
        String sql = "INSERT INTO administration.git_installation_flow "
                + "(id, state_hash, requested_by, expires_at) "
                + "VALUES (?, 'no-org-state', 'admin', CURRENT_TIMESTAMP + INTERVAL '15 minutes')";

        // WHEN / THEN
        try (Connection connection = openConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setObject(1, UUID.randomUUID());
            SQLException violation = assertThrows(SQLException.class, statement::executeUpdate);
            assertEquals(NOT_NULL_VIOLATION, violation.getSQLState());
        }
    }

    @Test
    @DisplayName("Two simultaneous pending flows of one organization violate the partial unique index")
    void insert_twoPendingFlowsOfOneOrganization_violatesPartialUniqueIndex() throws SQLException {
        // GIVEN
        String sql = "INSERT INTO administration.git_installation_flow "
                + "(id, organization_id, state_hash, requested_by, expires_at) "
                + "VALUES (?, ?::uuid, ?, 'admin', CURRENT_TIMESTAMP + INTERVAL '15 minutes')";

        // WHEN / THEN
        try (Connection connection = openConnection()) {
            try (PreparedStatement first = connection.prepareStatement(sql)) {
                first.setObject(1, UUID.randomUUID());
                first.setString(2, ORGANIZATION_A);
                first.setString(3, "state-hash-1");
                assertEquals(1, first.executeUpdate());
            }

            try (PreparedStatement second = connection.prepareStatement(sql)) {
                second.setObject(1, UUID.randomUUID());
                second.setString(2, ORGANIZATION_A);
                second.setString(3, "state-hash-2");
                SQLException violation = assertThrows(SQLException.class, second::executeUpdate);
                assertEquals(UNIQUE_VIOLATION, violation.getSQLState(), "Pending organization must be unique");
            } finally {
                try (Statement cleanup = connection.createStatement()) {
                    cleanup.executeUpdate("DELETE FROM administration.git_installation_flow");
                }
            }
        }
    }

    @Test
    @DisplayName("Two organizations can hold a pending flow at the same time")
    void insert_pendingFlowsOfTwoOrganizations_succeeds() throws SQLException {
        // GIVEN
        String sql = "INSERT INTO administration.git_installation_flow "
                + "(id, organization_id, state_hash, requested_by, expires_at) "
                + "VALUES (?, ?::uuid, ?, 'admin', CURRENT_TIMESTAMP + INTERVAL '15 minutes')";

        // WHEN / THEN
        try (Connection connection = openConnection()) {
            try (PreparedStatement first = connection.prepareStatement(sql);
                 PreparedStatement second = connection.prepareStatement(sql)) {
                first.setObject(1, UUID.randomUUID());
                first.setString(2, ORGANIZATION_A);
                first.setString(3, "state-hash-a");
                assertEquals(1, first.executeUpdate());

                second.setObject(1, UUID.randomUUID());
                second.setString(2, ORGANIZATION_B);
                second.setString(3, "state-hash-b");
                assertEquals(1, second.executeUpdate());
            } finally {
                try (Statement cleanup = connection.createStatement()) {
                    cleanup.executeUpdate("DELETE FROM administration.git_installation_flow");
                }
            }
        }
    }

    @Test
    @DisplayName("Concurrent insertions for one organization yield exactly one winner")
    void insert_concurrentPendingFlows_exactlyOneSucceeds() throws Exception {
        // GIVEN
        String sql = "INSERT INTO administration.git_installation_flow "
                + "(id, organization_id, state_hash, requested_by, expires_at) "
                + "VALUES (?, ?::uuid, ?, 'admin', CURRENT_TIMESTAMP + INTERVAL '15 minutes')";

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> task1 = () -> {
                try (Connection conn = openConnection();
                     PreparedStatement stmt = conn.prepareStatement(sql)) {
                    stmt.setObject(1, UUID.randomUUID());
                    stmt.setString(2, ORGANIZATION_A);
                    stmt.setString(3, "concurrent-state-hash-1");
                    return stmt.executeUpdate();
                }
            };
            Callable<Integer> task2 = () -> {
                try (Connection conn = openConnection();
                     PreparedStatement stmt = conn.prepareStatement(sql)) {
                    stmt.setObject(1, UUID.randomUUID());
                    stmt.setString(2, ORGANIZATION_A);
                    stmt.setString(3, "concurrent-state-hash-2");
                    return stmt.executeUpdate();
                }
            };

            List<Callable<Integer>> tasks = new ArrayList<>();
            tasks.add(task1);
            tasks.add(task2);

            // WHEN
            List<Future<Integer>> futures = executor.invokeAll(tasks);

            // THEN
            int successCount = 0;
            int conflictCount = 0;
            for (Future<Integer> future : futures) {
                try {
                    int rows = future.get();
                    if (rows == 1) {
                        successCount++;
                    }
                } catch (ExecutionException ex) {
                    if (ex.getCause() instanceof SQLException sqlEx
                            && UNIQUE_VIOLATION.equals(sqlEx.getSQLState())) {
                        conflictCount++;
                    } else {
                        throw ex;
                    }
                }
            }

            assertEquals(1, successCount, "Exactly one concurrent insert must succeed");
            assertEquals(1, conflictCount, "The other concurrent insert must fail with 23505");
        } finally {
            executor.shutdown();
            try (Connection conn = openConnection();
                 Statement cleanup = conn.createStatement()) {
                cleanup.executeUpdate("DELETE FROM administration.git_installation_flow");
            }
        }
    }

    @Test
    @DisplayName("V157 archives the idempotency keys and gives the active table a tenant key")
    void migrate_v157_archivesIdempotencyAndCreatesCompositeKey() throws SQLException {
        // GIVEN
        String legacySql = "SELECT to_regclass('administration.git_integration_idempotency_legacy') IS NOT NULL AS legacy";
        String pkSql = "SELECT a.attname FROM pg_index i "
                + "JOIN pg_attribute a ON a.attrelid = i.indrelid AND a.attnum = ANY(i.indkey) "
                + "WHERE i.indrelid = 'administration.git_integration_idempotency'::regclass "
                + "AND i.indisprimary ORDER BY a.attname";

        // WHEN / THEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement()) {
            try (ResultSet resultSet = statement.executeQuery(legacySql)) {
                assertTrue(resultSet.next());
                assertTrue(resultSet.getBoolean("legacy"), "The legacy idempotency table must be archived");
            }
            List<String> primaryKey = new ArrayList<>();
            try (ResultSet resultSet = statement.executeQuery(pkSql)) {
                while (resultSet.next()) {
                    primaryKey.add(resultSet.getString("attname"));
                }
            }
            assertEquals(List.of("id", "organization_id"), primaryKey);
            assertFalse(primaryKey.isEmpty());
        }
    }

    private static Connection openConnection() throws SQLException {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }
}
