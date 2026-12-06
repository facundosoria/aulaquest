package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentItemRequest;
import ar.edu.utn.frc.tup.p4.entities.ChallengeOwnerEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeOwnerRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.services.ContentComposer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU64, review del PR #27: dos profesores componen a la vez sobre el mismo desafio
 * nuevo. Contra PostgreSQL real, porque lo que se prueba es la clave primaria de
 * {@code challenge_owner} bajo transacciones concurrentes.
 */
@EnabledIfDockerAvailable
@SpringBootTest
class ChallengeOwnerRacePostgresTest {

    private static final Instant NOW = Instant.parse("2026-09-26T12:00:00Z");

    @Autowired private ContentComposer composer;
    @Autowired private ItemRepository items;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ChallengeOwnerRepository owners;

    @DynamicPropertySource
    static void postgres(final DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MigratedPostgres::url);
        registry.add("spring.datasource.username", () -> MigratedPostgres.APP_USER);
        registry.add("spring.datasource.password", () -> MigratedPostgres.APP_PASSWORD);
        registry.add("spring.datasource.driverClassName", () -> "org.postgresql.Driver");
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.jpa.properties.hibernate.default_schema", () -> MigratedPostgres.SCHEMA);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.flyway.enabled", () -> "false");
    }

    @AfterEach
    void cleanup() throws SQLException {
        try (Connection owner = MigratedPostgres.asOwner();
             Statement statement = owner.createStatement()) {
            statement.execute("DELETE FROM teoricos.outbox_event");
            statement.execute("DELETE FROM teoricos.content_items");
            statement.execute("DELETE FROM teoricos.contents");
            statement.execute("DELETE FROM teoricos.challenge_owner");
            statement.execute("DELETE FROM teoricos.item_audit");
            // HU50: las copias apuntan a la pregunta y a la version del banco.
            statement.execute("UPDATE teoricos.items SET source_item_id = NULL, source_item_version_id = NULL");
            statement.execute("DELETE FROM teoricos.item_versions");
            statement.execute("DELETE FROM teoricos.items");
        }
    }

    @Test
    @DisplayName("HU64: de dos profesores que componen a la vez el mismo desafio, gana uno solo")
    void twoTeachersComposingTheSameNewChallengeAtOnceLeaveOneOwner() throws Exception {
        final UUID challenge = UUID.randomUUID();
        final ComposeContentRequest fromA = request(challenge, question("A"));
        final ComposeContentRequest fromB = request(challenge, question("B"));
        final CountDownLatch start = new CountDownLatch(1);
        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            final Future<?> a = pool.submit(compose(start, "A", fromA));
            final Future<?> b = pool.submit(compose(start, "B", fromB));
            start.countDown();

            final List<Throwable> failures = new java.util.ArrayList<>();
            for (final Future<?> result : List.of(a, b)) {
                try {
                    result.get(30, TimeUnit.SECONDS);
                } catch (ExecutionException ex) {
                    failures.add(ex.getCause());
                }
            }

            assertEquals(1, failures.size(), "exactamente una composicion tiene que fallar");
            final ResponseStatusException rejected = assertInstanceOf(ResponseStatusException.class, failures.get(0));
            assertTrue(rejected.getStatusCode() == HttpStatus.FORBIDDEN
                    || rejected.getStatusCode() == HttpStatus.CONFLICT, "fallo con " + rejected.getStatusCode());
        } finally {
            pool.shutdownNow();
        }

        assertEquals(1, count("SELECT count(*) FROM teoricos.contents WHERE challenge_id = ?", challenge));
        assertEquals(1, count("SELECT count(*) FROM teoricos.outbox_event WHERE kafka_key = ?", challenge.toString()));
        final String owner = jdbc.queryForObject(
                "SELECT author_id FROM teoricos.challenge_owner WHERE challenge_id = ?", String.class, challenge);
        final String author = jdbc.queryForObject(
                "SELECT author_id FROM teoricos.contents WHERE challenge_id = ?", String.class, challenge);
        assertEquals(owner, author);
    }

    @Test
    @DisplayName("A6: un reclamo que vio la tabla vacia no le borra la baja al archivado que inserto antes")
    void aClaimThatArrivesAfterTheArchiveDoesNotUndoIt() {
        final UUID challenge = UUID.randomUUID();
        // El archivado ya confirmo su fila; el reclamo la busco antes y no la vio.
        jdbc.update("INSERT INTO teoricos.challenge_owner (challenge_id, organization_id, author_id, claimed_at, "
                + "deactivated_at, deactivated_by) VALUES (?, ?, 'motor', now(), now(), 'motor')", challenge,
                TestOrganizations.PRIMARY);

        assertThrows(DataIntegrityViolationException.class,
                () -> owners.saveAndFlush(new ChallengeOwnerEntity(challenge, TestOrganizations.PRIMARY, "profe", NOW)));

        assertEquals(1, count("SELECT count(*) FROM teoricos.challenge_owner WHERE challenge_id = ? "
                + "AND deactivated_at IS NOT NULL AND author_id = 'motor'", challenge));
    }

    private Callable<Object> compose(final CountDownLatch start, final String teacher,
                                     final ComposeContentRequest request) {
        return () -> {
            start.await();
            return composer.compose(TestOrganizations.PRIMARY, teacher, request);
        };
    }

    private long question(final String teacher) {
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, teacher, NOW);
        item.addVersion("Pregunta de " + teacher, ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", NOW);
        return items.saveAndFlush(item).getVersions().getFirst().getId();
    }

    private static ComposeContentRequest request(final UUID challenge, final long versionId) {
        return new ComposeContentRequest(challenge,
                List.of(new ContentItemRequest(versionId, 1, new BigDecimal("100.00"))));
    }

    private long count(final String sql, final Object arg) {
        final Long value = jdbc.queryForObject(sql, Long.class, arg);
        return value == null ? 0 : value;
    }
}
