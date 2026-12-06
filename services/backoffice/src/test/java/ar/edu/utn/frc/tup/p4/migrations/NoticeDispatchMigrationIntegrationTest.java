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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Integration tests for the V38 notice_dispatch migration on PostgreSQL.
 */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("Integration tests for V38 notice dispatch on PostgreSQL")
class NoticeDispatchMigrationIntegrationTest {

    private static final String UNIQUE_VIOLATION = "23505";

    private static final String NOT_NULL_VIOLATION = "23502";

    private static final UUID ORGANIZATION = UUID.fromString("5a1e0c2d-7b3f-4c8e-9d41-0f6a2b7c8d90");

    private static final UUID OTHER_ORGANIZATION = UUID.fromString("b7d3e9f1-2a4c-4b6d-8e0f-1c3a5e7f9b2d");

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
    @DisplayName("V38 creates notice_dispatch table with all expected columns")
    void migrate_v38_tableHasExpectedColumns() throws SQLException {
        // GIVEN
        String sql = "SELECT column_name, character_maximum_length FROM information_schema.columns "
                + "WHERE table_schema = 'reporting' AND table_name = 'notice_dispatch' "
                + "ORDER BY ordinal_position";
        List<String> names = new ArrayList<>();
        int idempotencyKeyLength = 0;

        // WHEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            while (resultSet.next()) {
                String name = resultSet.getString(1);
                names.add(name);
                if ("idempotency_key".equals(name)) {
                    idempotencyKeyLength = resultSet.getInt(2);
                }
            }
        }

        // THEN
        assertEquals(List.of("id", "idempotency_key", "course_id", "student_id", "reason",
                "requested_by", "created_at", "organization_id"), names);
        assertEquals(200, idempotencyKeyLength);
    }

    @Test
    @DisplayName("V164 enforces unique constraint on organization and idempotency_key")
    void insert_duplicateIdempotencyKey_violatesUniqueConstraint() throws SQLException {
        // GIVEN
        String key = "unique-key-" + UUID.randomUUID();
        String insert1 = "INSERT INTO reporting.notice_dispatch "
                + "(id, organization_id, idempotency_key, course_id, student_id, reason, requested_by, created_at) "
                + "VALUES ('" + UUID.randomUUID() + "', '" + ORGANIZATION + "', '" + key + "', 'COH-1', '"
                + UUID.randomUUID() + "', 'Reason 1', 'user-1', NOW())";
        String insert2 = "INSERT INTO reporting.notice_dispatch "
                + "(id, organization_id, idempotency_key, course_id, student_id, reason, requested_by, created_at) "
                + "VALUES ('" + UUID.randomUUID() + "', '" + ORGANIZATION + "', '" + key + "', 'COH-1', '"
                + UUID.randomUUID() + "', 'Reason 2', 'user-1', NOW())";

        // WHEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement()) {
            statement.execute(insert1);
        }

        // THEN
        SQLException sqlException = assertThrows(SQLException.class, () -> {
            try (Connection connection = openConnection();
                 Statement statement = connection.createStatement()) {
                statement.execute(insert2);
            }
        });
        assertEquals(UNIQUE_VIOLATION, sqlException.getSQLState());
    }

    @Test
    @DisplayName("V164 lets two organizations use the same idempotency key")
    void insert_sameKeyInAnotherOrganization_isAccepted() throws SQLException {
        // GIVEN
        String key = "tenant-key-" + UUID.randomUUID();
        String sql = "INSERT INTO reporting.notice_dispatch "
                + "(id, organization_id, idempotency_key, course_id, student_id, reason, requested_by, created_at) "
                + "VALUES (?, ?, ?, 'COH-1', ?, 'Reason', 'user-1', NOW())";

        // WHEN
        int inserted = 0;
        try (Connection connection = openConnection()) {
            for (UUID organization : List.of(ORGANIZATION, OTHER_ORGANIZATION)) {
                try (PreparedStatement statement = connection.prepareStatement(sql)) {
                    statement.setObject(1, UUID.randomUUID());
                    statement.setObject(2, organization);
                    statement.setString(3, key);
                    statement.setObject(4, UUID.randomUUID());
                    inserted += statement.executeUpdate();
                }
            }
        }

        // THEN
        assertEquals(2, inserted);
    }

    @Test
    @DisplayName("V164 refuses a notice without organization, there is no default")
    void insert_withoutOrganization_violatesNotNull() {
        // GIVEN
        String sql = "INSERT INTO reporting.notice_dispatch "
                + "(id, idempotency_key, course_id, student_id, reason, requested_by, created_at) "
                + "VALUES ('" + UUID.randomUUID() + "', 'no-org-" + UUID.randomUUID() + "', 'COH-1', '"
                + UUID.randomUUID() + "', 'Reason', 'user-1', NOW())";

        // WHEN
        SQLException sqlException = assertThrows(SQLException.class, () -> {
            try (Connection connection = openConnection();
                 Statement statement = connection.createStatement()) {
                statement.execute(sql);
            }
        });

        // THEN
        assertEquals(NOT_NULL_VIOLATION, sqlException.getSQLState());
    }

    @Test
    @DisplayName("V38 ON CONFLICT DO NOTHING returns 0 on duplicate key without aborting transaction")
    void insert_whenConflictDoNothing_returnsZeroAndKeepsTransactionValid() throws SQLException {
        // GIVEN
        String key = "conflict-key-" + UUID.randomUUID();
        UUID initialId = UUID.randomUUID();
        String upsertSql = "INSERT INTO reporting.notice_dispatch "
                + "(id, organization_id, idempotency_key, course_id, student_id, reason, requested_by, created_at) "
                + "VALUES (?, ?, ?, 'COH-1', ?, 'Initial Reason', 'user-1', NOW()) "
                + "ON CONFLICT (organization_id, idempotency_key) DO NOTHING";

        // WHEN
        int firstResult;
        int secondResult;
        String readReason = null;
        try (Connection connection = openConnection()) {
            connection.setAutoCommit(false);
            try (PreparedStatement ps1 = connection.prepareStatement(upsertSql)) {
                ps1.setObject(1, initialId);
                ps1.setObject(2, ORGANIZATION);
                ps1.setString(3, key);
                ps1.setObject(4, UUID.randomUUID());
                firstResult = ps1.executeUpdate();
            }

            try (PreparedStatement ps2 = connection.prepareStatement(upsertSql)) {
                ps2.setObject(1, UUID.randomUUID());
                ps2.setObject(2, ORGANIZATION);
                ps2.setString(3, key);
                ps2.setObject(4, UUID.randomUUID());
                secondResult = ps2.executeUpdate();
            }

            try (PreparedStatement psSelect = connection.prepareStatement(
                    "SELECT reason FROM reporting.notice_dispatch WHERE organization_id = ? AND idempotency_key = ?")) {
                psSelect.setObject(1, ORGANIZATION);
                psSelect.setString(2, key);
                try (ResultSet rs = psSelect.executeQuery()) {
                    if (rs.next()) {
                        readReason = rs.getString(1);
                    }
                }
            }
            connection.commit();
        }

        // THEN
        assertEquals(1, firstResult);
        assertEquals(0, secondResult);
        assertEquals("Initial Reason", readReason);
    }

    private static Connection openConnection() throws SQLException {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }
}
