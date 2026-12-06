package ar.edu.utn.frc.tup.p4.migrations;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** #84: Flyway debe convertir el outbox histórico antes de reanudar el relay. */
@EnabledIfDockerAvailable
class KafkaSnakeCaseMigrationPostgresTest {

    private static final String LAST_DEVELOP_MIGRATION = "20261011193905";
    private static final String FIXED_CREATED_AT = "2026-10-11T21:00:00Z";
    private static final String FIXED_PUBLISHED_AT = "2026-10-11T21:10:00Z";

    @Test
    @DisplayName("#84: Flyway convierte filas previas y conserva historial, identidad y estado")
    void migratesExistingOutboxRowsBeforeTheRelayCanPublishThem() throws Exception {
        final String migration = new ClassPathResource("db/migration/V20261012084856__issue84_kafka_snake_case.sql")
                .getContentAsString(StandardCharsets.UTF_8);
        final JsonMapper mapper = JsonMapper.builder().build();
        try (PostgreSQLContainer container = new PostgreSQLContainer("postgres:16-alpine")) {
            container.withDatabaseName(MigratedPostgres.SCHEMA)
                    .withUsername(MigratedPostgres.OWNER_USER)
                    .withPassword(MigratedPostgres.OWNER_PASSWORD);
            container.start();
            final Flyway flywayBeforeIssue84 = configureFlyway(container)
                    .target(MigrationVersion.fromVersion(LAST_DEVELOP_MIGRATION))
                    .load();
            flywayBeforeIssue84.migrate();

            final UUID[] ids = insertLegacyRows(container);
            // Este test verifica #84, antes de que v0.5 retire FAILED y reactive sus filas.
            configureFlyway(container).target(MigrationVersion.fromVersion("20261012084856")).load().migrate();
            assertMigratedRows(container, ids, mapper);

            try (Connection connection = ownerConnection(container); Statement statement = connection.createStatement()) {
                statement.execute(migration);
                statement.execute(migration);
            }
            assertMigratedRows(container, ids, mapper);
        }
    }

    private static FluentConfiguration configureFlyway(final PostgreSQLContainer container) {
        return Flyway.configure()
                .dataSource(container.getJdbcUrl(), MigratedPostgres.OWNER_USER, MigratedPostgres.OWNER_PASSWORD)
                .schemas(MigratedPostgres.SCHEMA)
                .defaultSchema(MigratedPostgres.SCHEMA)
                .locations("classpath:db/migration")
                .placeholders(Map.of("app_user", MigratedPostgres.APP_USER,
                        "app_password", MigratedPostgres.APP_PASSWORD));
    }

    private static UUID[] insertLegacyRows(final PostgreSQLContainer container) throws Exception {
        final UUID[] ids = new UUID[9];
        try (Connection connection = ownerConnection(container)) {
            int index = 0;
            for (final String status : List.of("PENDING", "FAILED", "PUBLISHED")) {
                for (final String type : List.of(
                        "CHALLENGE_CORRECTED", "ATTEMPT_FINALIZED", "THEORETICAL_CONTENT_PERSISTED")) {
                    final UUID id = UUID.randomUUID();
                    ids[index++] = id;
                    insert(connection, id, type, status, index, legacyEnvelope(id, type));
                }
            }
        }
        return ids;
    }

    private static void assertMigratedRows(final PostgreSQLContainer container, final UUID[] ids,
                                           final JsonMapper mapper) throws Exception {
        int index = 0;
        for (final String status : List.of("PENDING", "FAILED", "PUBLISHED")) {
            for (final String type : List.of(
                    "CHALLENGE_CORRECTED", "ATTEMPT_FINALIZED", "THEORETICAL_CONTENT_PERSISTED")) {
                final UUID id = ids[index++];
                try (Connection connection = ownerConnection(container);
                     PreparedStatement select = connection.prepareStatement(
                             "SELECT payload, status, attempts, kafka_key, created_at, published_at "
                                     + "FROM teoricos.outbox_event WHERE outbox_id = ?")) {
                    select.setObject(1, id);
                    try (ResultSet row = select.executeQuery()) {
                        assertThat(row.next()).isTrue();
                        final JsonNode json = mapper.readTree(row.getString("payload"));
                        assertThat(row.getString("status")).isEqualTo(status);
                        assertThat(row.getInt("attempts")).isEqualTo(index);
                        assertThat(row.getString("kafka_key")).isEqualTo("key-" + type);
                        assertThat(row.getTimestamp("created_at").toInstant().toString()).isEqualTo(FIXED_CREATED_AT);
                        if ("PUBLISHED".equals(status)) {
                            assertThat(row.getTimestamp("published_at").toInstant().toString()).isEqualTo(FIXED_PUBLISHED_AT);
                            assertThat(json).isEqualTo(mapper.readTree(legacyEnvelope(id, type)));
                        } else {
                            assertThat(row.getTimestamp("published_at")).isNull();
                            assertThat(json.propertyNames()).containsExactlyInAnyOrder(
                                    "event_id", "event_type", "event_version", "timestamp", "producer", "payload");
                            assertThat(json.path("event_id").asText()).isEqualTo(id.toString());
                            assertThat(json.path("event_type").asText()).isEqualTo(type);
                            assertThat(json.path("event_version").asInt()).isEqualTo(1);
                            assertPayload(type, json.path("payload"));
                        }
                    }
                }
            }
        }
    }

    private static void assertPayload(final String type, final JsonNode payload) {
        switch (type) {
            case "CHALLENGE_CORRECTED" -> {
                assertThat(payload.propertyNames()).containsExactlyInAnyOrder("attempt_id", "quality", "status");
                assertThat(payload.path("quality").decimalValue()).isEqualByComparingTo("87.50");
            }
            case "ATTEMPT_FINALIZED" -> assertThat(payload.propertyNames())
                    .containsExactlyInAnyOrder("attempt_id", "submitted_at");
            case "THEORETICAL_CONTENT_PERSISTED" -> assertThat(payload.propertyNames())
                    .containsExactlyInAnyOrder("challenge_id", "content_id");
            default -> throw new IllegalArgumentException("Unsupported event type " + type);
        }
    }

    private static String legacyEnvelope(final UUID id, final String type) {
        final String payload = switch (type) {
            case "CHALLENGE_CORRECTED" -> "\"attemptId\":\"attempt\",\"quality\":87.50,\"status\":\"COMPLETED\"";
            case "ATTEMPT_FINALIZED" -> "\"attemptId\":\"attempt\",\"submittedAt\":\"2026-10-11T21:00:00Z\"";
            case "THEORETICAL_CONTENT_PERSISTED" -> "\"challengeId\":\"challenge\",\"contentId\":\"content\"";
            default -> throw new IllegalArgumentException("Unsupported event type " + type);
        };
        return "{\"eventId\":\"" + id + "\",\"eventType\":\"" + type
                + "\",\"eventVersion\":1,\"timestamp\":\"2026-10-11T21:00:00Z\","
                + "\"producer\":\"theoretical-challenge-service\",\"payload\":{" + payload + "}}";
    }

    private static void insert(final Connection connection, final UUID id, final String type,
                               final String status, final int attempts, final String payload) throws Exception {
        try (PreparedStatement insert = connection.prepareStatement("""
                INSERT INTO teoricos.outbox_event
                (outbox_id, event_id, event_type, aggregate_type, aggregate_id, destination_topic,
                 kafka_key, payload, status, attempts, created_at, published_at)
                VALUES (?, ?, ?, 'EVALUATION', 'evaluation', 'challenges.events', ?, ?::jsonb, ?, ?,
                        '2026-10-11T21:00:00Z'::timestamptz,
                        CASE WHEN ? = 'PUBLISHED' THEN '2026-10-11T21:10:00Z'::timestamptz ELSE NULL END)
                """)) {
            insert.setObject(1, id);
            insert.setObject(2, id);
            insert.setString(3, type);
            insert.setString(4, "key-" + type);
            insert.setString(5, payload);
            insert.setString(6, status);
            insert.setInt(7, attempts);
            insert.setString(8, status);
            insert.executeUpdate();
        }
    }

    private static Connection ownerConnection(final PostgreSQLContainer container) throws Exception {
        return DriverManager.getConnection(container.getJdbcUrl(),
                MigratedPostgres.OWNER_USER, MigratedPostgres.OWNER_PASSWORD);
    }
}
