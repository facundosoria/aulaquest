package ar.edu.utn.frc.tup.p4.migrations;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.testcontainers.DockerClientFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** HU113 CA1: verifica las tablas y la idempotencia de secuencias en PostgreSQL migrado. */
@EnabledIf("postgresAvailable")
class TelemetryMigrationPostgresTest {
    private static final String ATTEMPT_TABLE = "attempt_telemetry_event";

    static boolean postgresAvailable() {
        return DockerClientFactory.instance().isDockerAvailable();
    }

    @Test
    @DisplayName("HU113 CA1: la migración crea tablas, baja lógica, unique por intento/seq y tipos por tabla de referencia")
    void migrationCreatesTelemetrySchemaAndUniqueAttemptSequence() throws SQLException {
        MigratedPostgres.start();
        final UUID contentId = UUID.randomUUID();
        final UUID attemptId = UUID.randomUUID();
        try (Connection owner = MigratedPostgres.asOwner(); Statement statement = owner.createStatement()) {
            statement.execute("INSERT INTO teoricos.contents (organization_id, id, author_id, total_points, correction, created_at) "
                    + "VALUES ('" + TestOrganizations.PRIMARY + "', '" + contentId + "', 'hu113-migration', 100.00, 'IMMEDIATE', now())");
            statement.execute("INSERT INTO teoricos.draft_attempt "
                    + "(id, delivery_id, content_id, version, closed, student_id) VALUES ('"
                    + UUID.randomUUID() + "', '" + attemptId + "', '" + contentId + "', NULL, FALSE, 'hu113-student')");
            assertThat(columnExists(owner, "attempt_telemetry_event", "deleted_at")).isTrue();
            assertThat(columnExists(owner, "integrity_flag", "deleted_at")).isTrue();
            assertThat(indexExists(owner, "uq_attempt_telemetry_event_attempt_seq")).isTrue();
            insertEvent(owner, attemptId, 9L);
            assertThatThrownBy(() -> deleteEventAsApp(attemptId))
                    .isInstanceOf(SQLException.class)
                    .satisfies(error -> assertThat(((SQLException) error).getSQLState()).isEqualTo("42501"));
            assertThatThrownBy(() -> insertEvent(owner, attemptId, 9L))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("uq_attempt_telemetry_event_attempt_seq");
            assertThat(indexExists(owner, "ix_attempt_telemetry_event_attempt_seq"))
                    .as("el UNIQUE (attempt_id, seq) ya indexa la lectura del intento").isFalse();
            assertThatThrownBy(() -> statement.execute("INSERT INTO teoricos.attempt_telemetry_event "
                    + "(id, attempt_id, seq, type, client_ts, server_ts, data) VALUES ('" + UUID.randomUUID()
                    + "', '" + attemptId + "', 10, 'TYPE_UNKNOWN', now(), now(), '{}'::jsonb)"))
                    .as("el tipo sale de la tabla de referencia telemetry_event_type")
                    .isInstanceOf(SQLException.class)
                    .satisfies(error -> assertThat(((SQLException) error).getSQLState()).isEqualTo("23503"));
        } finally {
            clean(attemptId, contentId);
        }
    }

    private static boolean columnExists(final Connection connection, final String table, final String column)
            throws SQLException {
        try (PreparedStatement query = connection.prepareStatement("SELECT count(*) FROM information_schema.columns "
                + "WHERE table_schema = 'teoricos' AND table_name = ? AND column_name = ?")) {
            query.setString(1, table);
            query.setString(2, column);
            try (var rows = query.executeQuery()) {
                rows.next();
                return rows.getInt(1) == 1;
            }
        }
    }

    private static boolean indexExists(final Connection connection, final String name) throws SQLException {
        try (PreparedStatement query = connection.prepareStatement("SELECT count(*) FROM pg_indexes "
                + "WHERE schemaname = 'teoricos' AND indexname = ?")) {
            query.setString(1, name);
            try (var rows = query.executeQuery()) {
                rows.next();
                return rows.getInt(1) == 1;
            }
        }
    }

    private static void insertEvent(final Connection connection, final UUID attemptId, final long sequence)
            throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement("INSERT INTO teoricos.attempt_telemetry_event "
                + "(id, attempt_id, seq, type, client_ts, server_ts, data) "
                + "VALUES (?, ?, ?, 'WINDOW_BLUR', now(), now(), '{}'::jsonb)")) {
            insert.setObject(1, UUID.randomUUID());
            insert.setObject(2, attemptId);
            insert.setLong(3, sequence);
            insert.executeUpdate();
        }
    }

    private static void deleteEventAsApp(final UUID attemptId) throws SQLException {
        try (Connection app = MigratedPostgres.asAppUser();
             PreparedStatement delete = app.prepareStatement("DELETE FROM teoricos.attempt_telemetry_event "
                     + "WHERE attempt_id = ?")) {
            delete.setObject(1, attemptId);
            delete.executeUpdate();
        }
    }

    private static void clean(final UUID attemptId, final UUID contentId) throws SQLException {
        try (Connection owner = MigratedPostgres.asOwner()) {
            for (final String table : new String[]{"integrity_flag", ATTEMPT_TABLE}) {
                try (PreparedStatement delete = owner.prepareStatement("DELETE FROM teoricos." + table
                        + " WHERE attempt_id = ?")) {
                    delete.setObject(1, attemptId);
                    delete.executeUpdate();
                }
            }
            try (PreparedStatement delete = owner.prepareStatement(
                    "DELETE FROM teoricos.draft_attempt WHERE delivery_id = ?")) {
                delete.setObject(1, attemptId);
                delete.executeUpdate();
            }
            try (PreparedStatement delete = owner.prepareStatement("DELETE FROM teoricos.contents WHERE id = ?")) {
                delete.setObject(1, contentId);
                delete.executeUpdate();
            }
        }
    }
}
