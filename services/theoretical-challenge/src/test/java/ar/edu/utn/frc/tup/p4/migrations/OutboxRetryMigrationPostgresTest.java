package ar.edu.utn.frc.tup.p4.migrations;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** HU54, contrato G04-Motor v0.5 T4: recupera FAILED sin perder identidad ni historial. */
@EnabledIfDockerAvailable
class OutboxRetryMigrationPostgresTest {

    private static final String BEFORE_RETRY_MIGRATION = "20261022163716";
    private static final Instant CREATED_AT = Instant.parse("2026-10-22T15:00:00Z");

    @Test
    @DisplayName("HU54, contrato v0.5 T4: migra PENDING, FAILED y PUBLISHED sin alterar payload, intentos ni identidad")
    void requeuesHistoricalFailuresAndRejectsTheRetiredStatus() throws SQLException {
        try (PostgreSQLContainer container = new PostgreSQLContainer("postgres:16-alpine")) {
            container.withDatabaseName(MigratedPostgres.SCHEMA)
                    .withUsername(MigratedPostgres.OWNER_USER).withPassword(MigratedPostgres.OWNER_PASSWORD);
            container.start();
            configure(container).target(MigrationVersion.fromVersion(BEFORE_RETRY_MIGRATION)).load().migrate();
            try (Connection owner = DriverManager.getConnection(container.getJdbcUrl(),
                    MigratedPostgres.OWNER_USER, MigratedPostgres.OWNER_PASSWORD)) {
                final UUID pending = insert(owner, "PENDING");
                final UUID failed = insert(owner, "FAILED");
                final UUID published = insert(owner, "PUBLISHED");

                // HU112: se prueba la recuperacion historica, no una actualizacion poblada a multi-organizacion.
                configure(container).target(MigrationVersion.fromVersion("20261023044341")).load().migrate();

                assertRow(owner, pending, "PENDING");
                assertRow(owner, failed, "PENDING");
                assertRow(owner, published, "PUBLISHED");
                assertThatThrownBy(() -> insert(owner, "FAILED")).isInstanceOf(SQLException.class)
                        .satisfies(error -> assertThat(((SQLException) error).getSQLState()).isEqualTo("23514"));
                try (Statement statement = owner.createStatement(); ResultSet result = statement.executeQuery(
                        "SELECT count(*) FROM pg_indexes WHERE schemaname = 'teoricos' "
                                + "AND indexname = 'idx_outbox_pending_key_created_at'")) {
                    assertThat(result.next()).isTrue();
                    assertThat(result.getInt(1)).isEqualTo(1);
                }
            }
        }
    }

    private static FluentConfiguration configure(final PostgreSQLContainer container) {
        return Flyway.configure().dataSource(container.getJdbcUrl(), MigratedPostgres.OWNER_USER,
                        MigratedPostgres.OWNER_PASSWORD).schemas(MigratedPostgres.SCHEMA)
                .defaultSchema(MigratedPostgres.SCHEMA).locations("classpath:db/migration")
                .placeholders(Map.of("app_user", MigratedPostgres.APP_USER, "app_password", MigratedPostgres.APP_PASSWORD));
    }

    private static UUID insert(final Connection owner, final String status) throws SQLException {
        return insert(owner, status, "", "");
    }

    private static UUID insert(final Connection owner, final String status, final String organizationColumn,
                               final String organizationValue) throws SQLException {
        final UUID id = UUID.randomUUID();
        try (PreparedStatement statement = owner.prepareStatement("""
                INSERT INTO teoricos.outbox_event
                (%soutbox_id, event_id, event_type, aggregate_type, aggregate_id, destination_topic,
                 kafka_key, payload, status, attempts, created_at, published_at)
                VALUES (%s?, ?, 'CHALLENGE_CORRECTED', 'EVALUATION', 'evaluation', 'challenges.events',
                        'attempt', jsonb_build_object('event_id', CAST(? AS text)), ?, 11,
                        '2026-10-22T15:00:00Z'::timestamptz,
                        CASE WHEN ? = 'PUBLISHED' THEN '2026-10-22T15:05:00Z'::timestamptz ELSE NULL END)
                """.formatted(organizationColumn, organizationValue))) {
            statement.setObject(1, id);
            statement.setObject(2, id);
            statement.setString(3, id.toString());
            statement.setString(4, status);
            statement.setString(5, status);
            statement.executeUpdate();
        }
        return id;
    }

    private static void assertRow(final Connection owner, final UUID id, final String status) throws SQLException {
        try (PreparedStatement statement = owner.prepareStatement("SELECT *, payload->>'event_id' AS payload_id "
                + "FROM teoricos.outbox_event WHERE outbox_id = ?")) {
            statement.setObject(1, id);
            try (ResultSet row = statement.executeQuery()) {
                assertThat(row.next()).isTrue();
                assertThat(row.getObject("event_id", UUID.class)).isEqualTo(id);
                assertThat(row.getString("payload_id")).isEqualTo(id.toString());
                assertThat(row.getString("status")).isEqualTo(status);
                assertThat(row.getString("kafka_key")).isEqualTo("attempt");
                assertThat(row.getInt("attempts")).isEqualTo(11);
                assertThat(row.getTimestamp("created_at").toInstant()).isEqualTo(CREATED_AT);
                assertThat(row.getTimestamp("next_attempt_at").toInstant()).isEqualTo(CREATED_AT);
                if ("PUBLISHED".equals(status)) {
                    assertThat(row.getTimestamp("published_at").toInstant()).isEqualTo(CREATED_AT.plusSeconds(300));
                } else {
                    assertThat(row.getTimestamp("published_at")).isNull();
                }
            }
        }
    }
}
