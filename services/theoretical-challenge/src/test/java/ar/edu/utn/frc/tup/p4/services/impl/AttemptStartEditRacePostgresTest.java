package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.attempts.StartAttemptRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ComposedContentResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentItemRequest;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptService;
import ar.edu.utn.frc.tup.p4.services.ChallengeLifecycleService;
import ar.edu.utn.frc.tup.p4.services.ContentComposer;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Edicion del cuestionario: una apertura de intento y una edicion simultaneas se ordenan.
 *
 * <p>Contra PostgreSQL real, porque lo que se prueba es el bloqueo de la fila del contenido: la
 * edicion lo toma en modo exclusivo antes de mirar si hubo intentos, y la apertura lo toma en modo
 * compartido. Sin eso, el borrador podia nacer sobre el contenido que la edicion estaba
 * reemplazando, y un alumno quedaba con las preguntas viejas. Con intentos, la edicion deja vivo el
 * contenido anterior para ellos: la apertura que la espero tiene que ver que ya no es el vigente.</p>
 */
@EnabledIfDockerAvailable
@SpringBootTest
class AttemptStartEditRacePostgresTest {

    private static final Instant NOW = Instant.parse("2026-10-23T12:00:00Z");
    private static final String TEACHER = "prof-carrera";
    private static final long WAIT_SECONDS = 30;
    private static final long BLOCKED_MILLIS = 700;

    @Autowired private ContentComposer composer;
    @Autowired private AttemptService attempts;
    @Autowired private ChallengeLifecycleService lifecycle;
    @Autowired private ContentRepository contents;
    @Autowired private ItemRepository items;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private TransactionTemplate transactions;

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
        // La edicion, la apertura y la prueba misma: tres conexiones a la vez, una de reserva.
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "4");
    }

    @AfterEach
    void cleanup() throws SQLException {
        try (Connection owner = MigratedPostgres.asOwner();
             Statement statement = owner.createStatement()) {
            statement.execute("DELETE FROM teoricos.calculated_item_draw");
            statement.execute("DELETE FROM teoricos.draft_attempt");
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
    @DisplayName("Edicion: si la edicion tiene el contenido, la apertura espera y el borrador nace sobre el nuevo")
    void anOpeningDuringAnEditWaitsAndLandsOnTheNewContent() throws Exception {
        final UUID challenge = UUID.randomUUID();
        final ComposedContentResponse original = composer.compose(TestOrganizations.PRIMARY, TEACHER,
                request(challenge, question("vieja")));
        final long replacement = question("nueva");
        final CountDownLatch locked = new CountDownLatch(1);
        final CountDownLatch proceed = new CountDownLatch(1);
        final UUID attempt = UUID.randomUUID();
        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            // La edicion toma el bloqueo exclusivo del contenido, como hace JpaContentEditor.
            final Future<UUID> edit = pool.submit(() -> transactions.execute(status -> {
                lifecycle.requireActive(challenge);
                final ContentEntity current = contents.lockById(original.contentId()).orElseThrow();
                locked.countDown();
                await(proceed);
                final UUID replacementId = composer.compose(TestOrganizations.PRIMARY, TEACHER,
                        request(challenge, replacement)).contentId();
                current.markDeleted(NOW);
                contents.save(current);
                return replacementId;
            }));
            assertTrue(locked.await(WAIT_SECONDS, TimeUnit.SECONDS));

            final Future<?> opening = pool.submit(() -> attempts.start(
                    new StartAttemptRequest(attempt, challenge, "alumno-carrera", null, 72)));
            assertThrows(TimeoutException.class, () -> opening.get(BLOCKED_MILLIS, TimeUnit.MILLISECONDS),
                    "la apertura no tiene que avanzar mientras la edicion tiene el contenido");

            proceed.countDown();
            final UUID replacementId = edit.get(WAIT_SECONDS, TimeUnit.SECONDS);
            opening.get(WAIT_SECONDS, TimeUnit.SECONDS);

            final UUID draftContent = jdbc.queryForObject(
                    "SELECT content_id FROM teoricos.draft_attempt WHERE delivery_id = ?", UUID.class, attempt);
            assertEquals(replacementId, draftContent, "el borrador tiene que nacer sobre el contenido nuevo");
            assertFalse(original.contentId().equals(draftContent));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("Edicion: si la apertura gana, la edicion espera y despues ve el borrador, que sigue con su version")
    void anEditDuringAnOpeningWaitsAndSeesTheDraft() throws Exception {
        final UUID challenge = UUID.randomUUID();
        final ComposedContentResponse original = composer.compose(TestOrganizations.PRIMARY, TEACHER,
                request(challenge, question("vieja")));
        final CountDownLatch locked = new CountDownLatch(1);
        final CountDownLatch proceed = new CountDownLatch(1);
        final UUID attempt = UUID.randomUUID();
        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            // La apertura toma el bloqueo compartido y mantiene su transaccion abierta.
            final Future<?> opening = pool.submit(() -> transactions.execute(status -> {
                attempts.start(new StartAttemptRequest(attempt, challenge, "alumno-carrera", null, 72));
                locked.countDown();
                await(proceed);
                return null;
            }));
            assertTrue(locked.await(WAIT_SECONDS, TimeUnit.SECONDS));

            final Future<Boolean> editSawNoAttempts = pool.submit(() -> transactions.execute(status -> {
                lifecycle.requireActive(challenge);
                contents.lockById(original.contentId()).orElseThrow();
                return !hasDraft(original.contentId());
            }));
            assertThrows(TimeoutException.class, () -> editSawNoAttempts.get(BLOCKED_MILLIS, TimeUnit.MILLISECONDS),
                    "la edicion no tiene que avanzar mientras la apertura tiene el contenido");

            proceed.countDown();
            opening.get(WAIT_SECONDS, TimeUnit.SECONDS);

            assertFalse(editSawNoAttempts.get(WAIT_SECONDS, TimeUnit.SECONDS),
                    "al obtener el bloqueo la edicion tiene que ver el borrador y dejarle vivo su contenido");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("Edicion con intentos: la apertura que la espero nace sobre la version nueva, no sobre la que quedo viva")
    void anOpeningDuringAnEditThatKeepsTheOldContentLandsOnTheNewOne() throws Exception {
        final UUID challenge = UUID.randomUUID();
        final ComposedContentResponse original = composer.compose(TestOrganizations.PRIMARY, TEACHER,
                request(challenge, question("vieja")));
        final long replacement = question("nueva");
        final CountDownLatch locked = new CountDownLatch(1);
        final CountDownLatch proceed = new CountDownLatch(1);
        final UUID attempt = UUID.randomUUID();
        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            // Como JpaContentEditor con intentos: bloquea, compone la version nueva y no da de baja la anterior.
            final Future<UUID> edit = pool.submit(() -> transactions.execute(status -> {
                lifecycle.requireActive(challenge);
                contents.lockById(original.contentId()).orElseThrow();
                locked.countDown();
                await(proceed);
                return composer.compose(TestOrganizations.PRIMARY, TEACHER,
                        request(challenge, replacement)).contentId();
            }));
            assertTrue(locked.await(WAIT_SECONDS, TimeUnit.SECONDS));

            final Future<?> opening = pool.submit(() -> attempts.start(
                    new StartAttemptRequest(attempt, challenge, "alumno-carrera", null, 72)));
            assertThrows(TimeoutException.class, () -> opening.get(BLOCKED_MILLIS, TimeUnit.MILLISECONDS),
                    "la apertura no tiene que avanzar mientras la edicion tiene el contenido");

            proceed.countDown();
            final UUID replacementId = edit.get(WAIT_SECONDS, TimeUnit.SECONDS);
            opening.get(WAIT_SECONDS, TimeUnit.SECONDS);

            assertEquals(replacementId, jdbc.queryForObject(
                    "SELECT content_id FROM teoricos.draft_attempt WHERE delivery_id = ?", UUID.class, attempt),
                    "el borrador tiene que nacer sobre la version nueva aunque la anterior siga viva");
        } finally {
            pool.shutdownNow();
        }
    }

    private boolean hasDraft(final UUID contentId) {
        final Long count = jdbc.queryForObject(
                "SELECT count(*) FROM teoricos.draft_attempt WHERE content_id = ? AND deleted_at IS NULL",
                Long.class, contentId);
        return count != null && count > 0;
    }

    private static void await(final CountDownLatch latch) {
        try {
            latch.await(WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        }
    }

    private long question(final String statement) {
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, NOW);
        item.addVersion("Pregunta " + statement, ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", NOW);
        return items.saveAndFlush(item).getVersions().getFirst().getId();
    }

    private static ComposeContentRequest request(final UUID challenge, final long versionId) {
        return new ComposeContentRequest(challenge,
                List.of(new ContentItemRequest(versionId, 1, new BigDecimal("100.00"))));
    }
}
