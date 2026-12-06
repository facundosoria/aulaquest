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

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** D22 - La migracion que ata cada entrega a su alumno, sobre PostgreSQL con entregas anteriores. */
@EnabledIfDockerAvailable
class EvaluationStudentMigrationPostgresTest {

    /** La ultima migracion antes de D22. */
    private static final String BEFORE_D22 = "20261028000000";

    /** La migracion de D22. */
    private static final String D22 = "20261029233747";

    private static final UUID ORGANIZATION = UUID.fromString("11111111-1111-4111-8111-111111111111");

    @Test
    @DisplayName("D22 - las entregas anteriores toman el alumno de su borrador, tambien las dadas de baja; sin borrador "
            + "queda null")
    void d22BackfillsTheStudentFromTheDraft() {
        try (PostgreSQLContainer container = new PostgreSQLContainer("postgres:16-alpine")) {
            container.withDatabaseName(MigratedPostgres.SCHEMA)
                    .withUsername(MigratedPostgres.OWNER_USER).withPassword(MigratedPostgres.OWNER_PASSWORD);
            container.start();
            configure(container).target(MigrationVersion.fromVersion(BEFORE_D22)).load().migrate();
            final JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(container.getJdbcUrl(),
                    MigratedPostgres.OWNER_USER, MigratedPostgres.OWNER_PASSWORD));
            final UUID content = content(jdbc);
            final UUID submitted = delivery(jdbc, content, "student-a", false);
            final UUID deleted = delivery(jdbc, content, "student-b", true);
            final UUID dispatched = UUID.randomUUID();
            evaluation(jdbc, content, dispatched, false);

            configure(container).target(MigrationVersion.fromVersion(D22)).load().migrate();

            assertThat(studentOf(jdbc, submitted)).isEqualTo("student-a");
            assertThat(studentOf(jdbc, deleted)).isEqualTo("student-b");
            assertThat(studentOf(jdbc, dispatched)).isNull();

            final JdbcTemplate app = new JdbcTemplate(new DriverManagerDataSource(container.getJdbcUrl(),
                    MigratedPostgres.APP_USER, MigratedPostgres.APP_PASSWORD));
            app.update("UPDATE teoricos.evaluation SET student_id = 'anon-code' WHERE delivery_id = ?", submitted);
            assertThat(studentOf(app, submitted)).isEqualTo("anon-code");
        }
    }

    private static FluentConfiguration configure(final PostgreSQLContainer container) {
        return Flyway.configure().dataSource(container.getJdbcUrl(), MigratedPostgres.OWNER_USER,
                        MigratedPostgres.OWNER_PASSWORD).schemas(MigratedPostgres.SCHEMA)
                .defaultSchema(MigratedPostgres.SCHEMA).locations("classpath:db/migration")
                .placeholders(Map.of("app_user", MigratedPostgres.APP_USER, "app_password", MigratedPostgres.APP_PASSWORD));
    }

    private static UUID content(final JdbcTemplate jdbc) {
        final UUID content = UUID.randomUUID();
        jdbc.update("INSERT INTO teoricos.contents (id, organization_id, author_id, total_points, correction, created_at) "
                + "VALUES (?, ?, 'teacher-migration', 100, 'IMMEDIATE', now())", content, ORGANIZATION);
        return content;
    }

    private static UUID delivery(final JdbcTemplate jdbc, final UUID content, final String student,
                                 final boolean deleted) {
        final UUID delivery = UUID.randomUUID();
        jdbc.update("INSERT INTO teoricos.draft_attempt (id, delivery_id, content_id, student_id, closed) "
                + "VALUES (?, ?, ?, ?, true)", UUID.randomUUID(), delivery, content, student);
        evaluation(jdbc, content, delivery, deleted);
        return delivery;
    }

    private static void evaluation(final JdbcTemplate jdbc, final UUID content, final UUID delivery,
                                   final boolean deleted) {
        jdbc.update("INSERT INTO teoricos.evaluation (id, delivery_id, content_id, status, correction, deleted_at) "
                + "VALUES (?, ?, ?, 'NO_ANSWERS', 'IMMEDIATE', " + (deleted ? "now()" : "null") + ")",
                UUID.randomUUID(), delivery, content);
    }

    private static String studentOf(final JdbcTemplate jdbc, final UUID delivery) {
        return jdbc.queryForObject("SELECT student_id FROM teoricos.evaluation WHERE delivery_id = ?", String.class,
                delivery);
    }
}
