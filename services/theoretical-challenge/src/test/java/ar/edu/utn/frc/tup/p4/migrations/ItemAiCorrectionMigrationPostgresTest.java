package ar.edu.utn.frc.tup.p4.migrations;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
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
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HU123 - La migracion de {@code ai_correction} sobre preguntas que ya estaban: se conserva exactamente lo que HU91
 * pedia hasta hoy (las abiertas con origen completo del generador, leido del banco si el item es una copia, HU50) y
 * el resto queda apagado.
 */
@EnabledIfDockerAvailable
class ItemAiCorrectionMigrationPostgresTest {

    /** La ultima migracion antes de la de HU123. */
    private static final String BEFORE_AI_CORRECTION = "20261025104800";

    private static final String OPEN_ANSWER = "OPEN_ANSWER";
    private static final String GENERATOR = "GENERATOR";

    @Test
    @DisplayName("HU123: solo las abiertas con origen completo del generador, propio o del banco, quedan con ai_correction")
    void existingOpenQuestionsKeepTheirSuggestionBehaviour() throws SQLException {
        try (PostgreSQLContainer container = new PostgreSQLContainer("postgres:16-alpine")) {
            container.withDatabaseName(MigratedPostgres.SCHEMA)
                    .withUsername(MigratedPostgres.OWNER_USER).withPassword(MigratedPostgres.OWNER_PASSWORD);
            container.start();
            configure(container).target(MigrationVersion.fromVersion(BEFORE_AI_CORRECTION)).load().migrate();
            try (Connection owner = DriverManager.getConnection(container.getJdbcUrl(),
                    MigratedPostgres.OWNER_USER, MigratedPostgres.OWNER_PASSWORD)) {
                final UUID cohort = UUID.randomUUID();
                final long[] generatorBank = item(owner, GENERATOR, cohort, OPEN_ANSWER, null);
                final long[] handWrittenBank = item(owner, null, null, OPEN_ANSWER, null);
                final long generator = generatorBank[0];
                final long handWritten = handWrittenBank[0];
                final long noCohort = item(owner, GENERATOR, null, OPEN_ANSWER, null)[0];
                final long closed = item(owner, GENERATOR, cohort, "TRUE_FALSE", null)[0];
                final long fromFile = item(owner, "FILE", cohort, OPEN_ANSWER, null)[0];
                final long copyOfGenerator = item(owner, null, null, OPEN_ANSWER, generatorBank)[0];
                final long copyOfHandWritten = item(owner, null, null, OPEN_ANSWER, handWrittenBank)[0];

                // HU112: este escenario poblado prueba HU123, anterior al corte de bases vacias.
                configure(container).target(MigrationVersion.fromVersion("20261025190000")).load().migrate();

                assertThat(aiCorrectionOf(owner, generator)).as("del generador").isTrue();
                assertThat(aiCorrectionOf(owner, handWritten)).as("a mano").isFalse();
                assertThat(aiCorrectionOf(owner, noCohort)).as("origen sin cohorte del pedido").isFalse();
                assertThat(aiCorrectionOf(owner, closed)).as("no es abierta").isFalse();
                assertThat(aiCorrectionOf(owner, fromFile)).as("de un archivo, Tema 07 no la conoce").isFalse();
                assertThat(aiCorrectionOf(owner, copyOfGenerator)).as("copia de una del generador (HU50)").isTrue();
                assertThat(aiCorrectionOf(owner, copyOfHandWritten)).as("copia de una a mano").isFalse();
            }
        }
    }

    @Test
    @DisplayName("HU123: una version nueva sin la marca nace apagada")
    void aNewVersionDefaultsToOff() throws SQLException {
        try (Connection owner = MigratedPostgres.asOwner()) {
            final long version = item(owner, null, null, OPEN_ANSWER, null, true)[0];

            assertThat(aiCorrectionOf(owner, version)).isFalse();
        }
    }

    private static FluentConfiguration configure(final PostgreSQLContainer container) {
        return Flyway.configure().dataSource(container.getJdbcUrl(), MigratedPostgres.OWNER_USER,
                        MigratedPostgres.OWNER_PASSWORD).schemas(MigratedPostgres.SCHEMA)
                .defaultSchema(MigratedPostgres.SCHEMA).locations("classpath:db/migration")
                .placeholders(Map.of("app_user", MigratedPostgres.APP_USER, "app_password", MigratedPostgres.APP_PASSWORD));
    }

    /**
     * Inserta un item con su version 1.
     *
     * @param source la copia sale de este item del banco ({@code [itemId, versionId]}), o {@code null}
     * @return {@code [itemId, versionId]}
     */
    private static long[] item(final Connection owner, final String originSource, final UUID originCohort,
                               final String type, final long[] source) throws SQLException {
        return item(owner, originSource, originCohort, type, source, false);
    }

    /**
     * Inserta un item con su version 1.
     *
     * @param withOrganization {@code true} cuando el esquema ya tiene {@code organization_id} (HU112, NOT NULL sin
     *                         DEFAULT); {@code false} para el esquema anterior a esa migracion
     * @return {@code [itemId, versionId]}
     */
    private static long[] item(final Connection owner, final String originSource, final UUID originCohort,
                               final String type, final long[] source, final boolean withOrganization)
            throws SQLException {
        final boolean origin = originSource != null;
        final long itemId;
        final String organizationColumn = withOrganization ? ", organization_id" : "";
        final String organizationValue = withOrganization ? ", '" + TestOrganizations.PRIMARY + "'" : "";
        try (PreparedStatement statement = owner.prepareStatement("INSERT INTO teoricos.items (author_id, created_at, "
                + "origin_generation_request_id, origin_position, origin_source, origin_course_cohort_id, "
                + "source_item_id, source_item_version_id" + organizationColumn + ") VALUES ('hu123', now(), ?, ?, ?, ?, ?, ?"
                + organizationValue + ") RETURNING id")) {
            statement.setObject(1, origin ? UUID.randomUUID() : null);
            statement.setObject(2, origin ? 1 : null);
            statement.setString(3, originSource);
            statement.setObject(4, originCohort);
            statement.setObject(5, source == null ? null : source[0]);
            statement.setObject(6, source == null ? null : source[1]);
            try (ResultSet row = statement.executeQuery()) {
                row.next();
                itemId = row.getLong(1);
            }
        }
        try (PreparedStatement statement = owner.prepareStatement("INSERT INTO teoricos.item_versions (item_id, "
                + "version_number, statement, type, payload, criterion, created_at) "
                + "VALUES (?, 1, 'Enunciado', ?, '{}'::jsonb, '{}'::jsonb, now()) RETURNING id")) {
            statement.setLong(1, itemId);
            statement.setString(2, type);
            try (ResultSet row = statement.executeQuery()) {
                row.next();
                return new long[] {itemId, row.getLong(1)};
            }
        }
    }

    private static boolean aiCorrectionOf(final Connection owner, final long itemId) throws SQLException {
        try (PreparedStatement statement = owner.prepareStatement(
                "SELECT ai_correction FROM teoricos.item_versions WHERE item_id = ?")) {
            statement.setLong(1, itemId);
            try (ResultSet row = statement.executeQuery()) {
                assertThat(row.next()).isTrue();
                return row.getBoolean(1);
            }
        }
    }
}
