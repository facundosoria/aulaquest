package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;

import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.DockerClientFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HU102 contra PostgreSQL: la busqueda del barrido de respaldo ({@link DraftAttemptRepository#findSubmitOverdue})
 * trae solo los intentos SUBMIT vencidos antes del corte, abiertos, sin cierre del motor, sin baja y sin
 * evaluacion.
 *
 * <p><strong>Necesita Docker.</strong> Sin Docker JUnit lo saltea, y saltado quiere decir que la consulta no
 * se verifico contra PostgreSQL en esa corrida.</p>
 *
 * <p>Este contexto no se comparte con los demas tests de PostgreSQL. Para no sumar un pool abierto al
 * contenedor compartido, que tiene un tope de conexiones, el pool es chico y el contexto se cierra al
 * terminar la clase.</p>
 */
@EnabledIf("postgresAvailable")
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class TimeLimitSubmitSweepPostgresTest {

    static boolean postgresAvailable() {
        return DockerClientFactory.instance().isDockerAvailable();
    }

    private static final Instant CUTOFF = Instant.parse("2026-10-17T12:00:00Z");

    @Autowired private DraftAttemptRepository drafts;
    @Autowired private JdbcTemplate jdbc;

    private final UUID contentId = UUID.randomUUID();
    private final Set<UUID> created = new HashSet<>();

    @DynamicPropertySource
    static void postgres(final DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MigratedPostgres::url);
        registry.add("spring.datasource.username", () -> MigratedPostgres.APP_USER);
        registry.add("spring.datasource.password", () -> MigratedPostgres.APP_PASSWORD);
        registry.add("spring.datasource.driverClassName", () -> "org.postgresql.Driver");
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.jpa.properties.hibernate.default_schema", () -> MigratedPostgres.SCHEMA);
        // El esquema lo migro el helper con el usuario dueno; la app solo lo valida.
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.flyway.enabled", () -> "false");
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "2");
        registry.add("spring.datasource.hikari.minimum-idle", () -> "1");
    }

    @BeforeEach
    void aContent() {
        jdbc.update("INSERT INTO teoricos.contents (organization_id, id, author_id, total_points, correction, created_at) "
                + "VALUES ('" + TestOrganizations.PRIMARY + "', ?, 'prof-hu102-barrido', 100.00, 'IMMEDIATE', now())", contentId);
    }

    /** La app no puede borrar evaluaciones: se limpia con el usuario dueno, como los demas tests. */
    @AfterEach
    void cleanUp() throws SQLException {
        try (Connection owner = MigratedPostgres.asOwner();
             PreparedStatement evaluation = owner.prepareStatement(
                     "DELETE FROM teoricos.evaluation WHERE content_id = ?");
             PreparedStatement draft = owner.prepareStatement(
                     "DELETE FROM teoricos.draft_attempt WHERE content_id = ?");
             PreparedStatement content = owner.prepareStatement("DELETE FROM teoricos.contents WHERE id = ?")) {
            for (final PreparedStatement delete : List.of(evaluation, draft, content)) {
                delete.setObject(1, contentId);
                delete.executeUpdate();
            }
        }
    }

    @Test
    @DisplayName("HU102: el barrido encuentra solo los SUBMIT vencidos, abiertos y sin evaluacion")
    void findsOnlyOverdueOpenSubmitAttemptsWithoutEvaluation() {
        final UUID overdue = draft("SUBMIT", CUTOFF.minusSeconds(1), false, null, null);
        draft("SUBMIT", CUTOFF.plusSeconds(1), false, null, null);
        draft("MARK_LATE", CUTOFF.minusSeconds(60), false, null, null);
        draft("CLOSE", CUTOFF.minusSeconds(60), false, null, null);
        draft(null, CUTOFF.minusSeconds(60), false, null, null);
        draft("SUBMIT", CUTOFF.minusSeconds(60), true, null, null);
        draft("SUBMIT", CUTOFF.minusSeconds(60), false, CUTOFF, null);
        draft("SUBMIT", CUTOFF.minusSeconds(60), false, null, CUTOFF);
        final UUID evaluated = draft("SUBMIT", CUTOFF.minusSeconds(60), false, null, null);
        jdbc.update("INSERT INTO teoricos.evaluation (id, delivery_id, content_id, status, correction, created_at) "
                + "VALUES (?, ?, ?, 'FINAL', 'IMMEDIATE', now())", UUID.randomUUID(), evaluated, contentId);

        // La base es compartida con otros tests: se mira solo lo que sembro este.
        assertThat(drafts.findSubmitOverdue(TestOrganizations.PRIMARY, CUTOFF, TimeLimitSubmitSweep.FIRST, PageRequest.of(0, 1000)))
                .filteredOn(created::contains).containsExactly(overdue);
    }

    private UUID draft(final String onTimeLimit, final Instant closesAt, final boolean closed,
                       final Instant engineClosedAt, final Instant deletedAt) {
        final UUID deliveryId = UUID.randomUUID();
        created.add(deliveryId);
        jdbc.update("INSERT INTO teoricos.draft_attempt (id, delivery_id, content_id, student_id, closed, created_at, "
                        + "updated_at, closes_at, on_time_limit, engine_closed_at, deleted_at) "
                        + "VALUES (?, ?, ?, 'alumno-hu102', ?, now(), now(), ?, ?, ?, ?)",
                UUID.randomUUID(), deliveryId, contentId, closed, Timestamp.from(closesAt), onTimeLimit,
                timestamp(engineClosedAt), timestamp(deletedAt));
        return deliveryId;
    }

    private static Timestamp timestamp(final Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }
}
