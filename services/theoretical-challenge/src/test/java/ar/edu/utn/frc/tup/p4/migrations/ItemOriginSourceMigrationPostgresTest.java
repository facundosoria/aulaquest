package ar.edu.utn.frc.tup.p4.migrations;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * HU108 (#8212) - La migracion de {@code origin_source} sobre preguntas que ya estaban: las importadas de un archivo
 * por el spike HU93, las del generador (HU84) y las cargadas a mano.
 */
@EnabledIfDockerAvailable
class ItemOriginSourceMigrationPostgresTest {

    /** La ultima migracion antes de la de HU108. */
    private static final String BEFORE_ORIGIN_SOURCE = "20261024155805";

    private static final String CHECK_VIOLATION = "23514";
    private static final String FOREIGN_KEY_VIOLATION = "23503";

    @Test
    @DisplayName("HU108 (#8212): las preguntas con origin quedan FILE o GENERATOR segun su pedido, y las cargadas a mano sin origen")
    void existingItemsGetTheirOriginSource() throws SQLException {
        try (PostgreSQLContainer container = new PostgreSQLContainer("postgres:16-alpine")) {
            container.withDatabaseName(MigratedPostgres.SCHEMA)
                    .withUsername(MigratedPostgres.OWNER_USER).withPassword(MigratedPostgres.OWNER_PASSWORD);
            container.start();
            configure(container).target(MigrationVersion.fromVersion(BEFORE_ORIGIN_SOURCE)).load().migrate();
            try (Connection owner = DriverManager.getConnection(container.getJdbcUrl(),
                    MigratedPostgres.OWNER_USER, MigratedPostgres.OWNER_PASSWORD)) {
                // El spike calcula el pedido de una fila con UUID.nameUUIDFromBytes (version 3).
                final long fromFile = insert(owner, UUID.nameUUIDFromBytes("HU93\nTRUE_FALSE".getBytes(StandardCharsets.UTF_8)));
                final long fromGenerator = insert(owner, UUID.randomUUID());
                final long handWritten = insert(owner, null);

                // HU112: este escenario poblado prueba HU108, anterior al corte de bases vacias.
                configure(container).target(MigrationVersion.fromVersion("20261024185014")).load().migrate();

                assertThat(sourceOf(owner, fromFile)).isEqualTo("FILE");
                assertThat(sourceOf(owner, fromGenerator)).isEqualTo("GENERATOR");
                assertThat(sourceOf(owner, handWritten)).isNull();
            }
        }
    }

    @Test
    @DisplayName("HU108 (#8212): la base no acepta un origin sin su origen, un origen sin origin ni un origen desconocido")
    void theDatabaseKeepsTheOriginSourceConsistent() throws SQLException {
        try (Connection owner = MigratedPostgres.asOwner()) {
            assertRejected(owner, "INSERT INTO teoricos.items (organization_id, author_id, created_at, origin_generation_request_id, "
                    + "origin_position) VALUES ('" + TestOrganizations.PRIMARY + "', 'hu108', now(), gen_random_uuid(), 1)", CHECK_VIOLATION);
            assertRejected(owner, "INSERT INTO teoricos.items (organization_id, author_id, created_at, origin_source) "
                    + "VALUES ('" + TestOrganizations.PRIMARY + "', 'hu108', now(), 'FILE')", CHECK_VIOLATION);
            assertRejected(owner, "INSERT INTO teoricos.items (organization_id, author_id, created_at, origin_generation_request_id, "
                    + "origin_position, origin_source) VALUES ('" + TestOrganizations.PRIMARY + "', 'hu108', now(), gen_random_uuid(), 1, 'MOODLE')",
                    FOREIGN_KEY_VIOLATION);
        }
    }

    private static FluentConfiguration configure(final PostgreSQLContainer container) {
        return Flyway.configure().dataSource(container.getJdbcUrl(), MigratedPostgres.OWNER_USER,
                        MigratedPostgres.OWNER_PASSWORD).schemas(MigratedPostgres.SCHEMA)
                .defaultSchema(MigratedPostgres.SCHEMA).locations("classpath:db/migration")
                .placeholders(Map.of("app_user", MigratedPostgres.APP_USER, "app_password", MigratedPostgres.APP_PASSWORD));
    }

    private static long insert(final Connection owner, final UUID generationRequestId) throws SQLException {
        try (PreparedStatement statement = owner.prepareStatement("INSERT INTO teoricos.items (author_id, created_at, "
                + "origin_generation_request_id, origin_position) VALUES ('hu108', now(), ?, ?) RETURNING id")) {
            statement.setObject(1, generationRequestId);
            statement.setObject(2, generationRequestId == null ? null : 1);
            try (ResultSet row = statement.executeQuery()) {
                row.next();
                return row.getLong(1);
            }
        }
    }

    private static String sourceOf(final Connection owner, final long itemId) throws SQLException {
        try (PreparedStatement statement = owner.prepareStatement("SELECT origin_source FROM teoricos.items WHERE id = ?")) {
            statement.setLong(1, itemId);
            try (ResultSet row = statement.executeQuery()) {
                assertThat(row.next()).isTrue();
                return row.getString(1);
            }
        }
    }

    private static void assertRejected(final Connection owner, final String sql, final String sqlState) {
        assertThatThrownBy(() -> {
            try (PreparedStatement statement = owner.prepareStatement(sql)) {
                statement.executeUpdate();
            }
        }).isInstanceOf(SQLException.class)
                .satisfies(error -> assertThat(((SQLException) error).getSQLState()).isEqualTo(sqlState));
    }
}
