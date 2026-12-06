package ar.edu.utn.frc.tup.p4.migrations;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Decision del usuario 2026-10-25 / CI-75: migracion aditiva con datos anteriores y UUID anonimos persistidos. */
@EnabledIfDockerAvailable
class TeacherFixedScoreMigrationPostgresTest {

    private static final String BEFORE_FIXED_SCORES = "20261024185014";

    @Test
    @DisplayName("Decision del usuario 2026-10-25: relleno de cortas sin tocar puntajes, UUID existentes, bajas ni pendientes")
    void userDecision20261025BackfillsOnlyActiveSettledShortAnswers() {
        try (PostgreSQLContainer container = new PostgreSQLContainer("postgres:16-alpine")) {
            container.withDatabaseName(MigratedPostgres.SCHEMA)
                    .withUsername(MigratedPostgres.OWNER_USER).withPassword(MigratedPostgres.OWNER_PASSWORD);
            container.start();
            configure(container).target(MigrationVersion.fromVersion(BEFORE_FIXED_SCORES)).load().migrate();
            final JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(container.getJdbcUrl(),
                    MigratedPostgres.OWNER_USER, MigratedPostgres.OWNER_PASSWORD));
            final Long shortAnswer = seed(jdbc, "SHORT_ANSWER", new BigDecimal("40.00"));
            final Long registered = seed(jdbc, "SHORT_ANSWER", new BigDecimal("50.00"));
            final Long deleted = seed(jdbc, "SHORT_ANSWER", new BigDecimal("30.00"));
            final Long openAnswer = seed(jdbc, "OPEN_ANSWER", new BigDecimal("20.00"));
            final Long pending = seed(jdbc, "SHORT_ANSWER", null);
            final UUID previousId = UUID.randomUUID();
            jdbc.update("INSERT INTO teoricos.manual_correction (id, evaluation_item_id, created_at) VALUES (?, ?, now())",
                    previousId, registered);
            jdbc.update("UPDATE teoricos.evaluation_item SET deleted_at = now() WHERE id = ?", deleted);

            // HU112: este escenario poblado prueba la migracion historica de puntajes, no el corte de bases vacias.
            configure(container).target(MigrationVersion.fromVersion("20261025104800")).load().migrate();

            assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.manual_correction", Integer.class)).isEqualTo(2);
            final UUID generated = jdbc.queryForObject("SELECT id FROM teoricos.manual_correction WHERE evaluation_item_id = ?",
                    UUID.class, shortAnswer);
            assertThat(generated).isNotNull();
            assertThat(generated.version()).isEqualTo(4);
            assertThat(jdbc.queryForObject("SELECT id FROM teoricos.manual_correction WHERE evaluation_item_id = ?",
                    UUID.class, registered)).isEqualTo(previousId);
            assertThat(jdbc.queryForList("SELECT teacher_score_fixed FROM teoricos.evaluation_item", Boolean.class))
                    .containsOnly(false);
            assertThat(jdbc.queryForObject("SELECT points_obtained FROM teoricos.evaluation_item WHERE id = ?",
                    BigDecimal.class, shortAnswer)).isEqualByComparingTo("40.00");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.manual_correction WHERE evaluation_item_id IN (?, ?, ?)",
                    Integer.class, deleted, openAnswer, pending)).isZero();

            final JdbcTemplate app = new JdbcTemplate(new DriverManagerDataSource(container.getJdbcUrl(),
                    MigratedPostgres.APP_USER, MigratedPostgres.APP_PASSWORD));
            app.update("UPDATE teoricos.evaluation_item SET teacher_score_fixed = true WHERE id = ?", shortAnswer);
            assertThat(app.queryForObject("SELECT teacher_score_fixed FROM teoricos.evaluation_item WHERE id = ?",
                    Boolean.class, shortAnswer)).isTrue();
        }
    }

    private static FluentConfiguration configure(final PostgreSQLContainer container) {
        return Flyway.configure().dataSource(container.getJdbcUrl(), MigratedPostgres.OWNER_USER,
                        MigratedPostgres.OWNER_PASSWORD).schemas(MigratedPostgres.SCHEMA)
                .defaultSchema(MigratedPostgres.SCHEMA).locations("classpath:db/migration")
                .placeholders(Map.of("app_user", MigratedPostgres.APP_USER, "app_password", MigratedPostgres.APP_PASSWORD));
    }

    private static Long seed(final JdbcTemplate jdbc, final String type, final BigDecimal points) {
        final Long item = jdbc.queryForObject("INSERT INTO teoricos.items (author_id) VALUES ('teacher-migration') RETURNING id",
                Long.class);
        final Long version = jdbc.queryForObject("INSERT INTO teoricos.item_versions "
                + "(item_id, version_number, statement, type, payload, criterion) "
                + "VALUES (?, 1, 'Enunciado', ?, '{}', '{}') RETURNING id", Long.class, item, type);
        final UUID content = UUID.randomUUID();
        jdbc.update("INSERT INTO teoricos.contents (id, author_id, total_points, correction, created_at) "
                + "VALUES (?, 'teacher-migration', 100, 'DEFERRED', now())", content);
        final Long question = jdbc.queryForObject("INSERT INTO teoricos.content_items "
                + "(content_id, item_version_id, item_order, points) VALUES (?, ?, 1, 100) RETURNING id",
                Long.class, content, version);
        final UUID evaluation = UUID.randomUUID();
        jdbc.update("INSERT INTO teoricos.evaluation (id, delivery_id, content_id, status, correction, grade) "
                + "VALUES (?, ?, ?, ?, 'DEFERRED', ?)", evaluation, UUID.randomUUID(), content,
                points == null ? "PENDING" : "FINAL", points);
        return jdbc.queryForObject("INSERT INTO teoricos.evaluation_item "
                + "(evaluation_id, content_item_id, points_assigned, points_obtained, status) "
                + "VALUES (?, ?, 100, ?, ?) RETURNING id", Long.class, evaluation, question, points,
                points == null ? "PENDING" : "FINAL");
    }
}
