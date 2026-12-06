package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.attempts.StartAttemptRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentItemRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.DrawRuleRequest;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.models.DistributionMode;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AttemptDrawnItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttemptDrawnItemRepository.OriginCount;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptService;
import ar.edu.utn.frc.tup.p4.services.ContentComposer;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Reparto equitativo contra PostgreSQL real: lo que se prueba es el bloqueo.
 *
 * <p>La apertura toma el contenido y el desafio en modo compartido, que no ordena a dos aperturas: sin un
 * bloqueo propio, dos entradas simultaneas leen el mismo conteo y reciben la misma pregunta. Las reglas
 * equitativas bloquean sus filas antes de contar; las reglas al azar no bloquean nada nuevo.</p>
 */
@EnabledIfDockerAvailable
@SpringBootTest
// Cierra su pool al terminar: si no, sus conexiones quedan tomadas y los tests de Postgres que siguen se quedan sin lugar.
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class BalancedDrawConcurrencyPostgresTest {

    private static final Instant NOW = Instant.parse("2026-11-10T12:00:00Z");
    private static final String TEACHER = "prof-reparto";
    private static final BigDecimal HUNDRED = new BigDecimal("100.00");
    private static final int THREADS = 6;
    private static final int ENTRIES = 20;
    private static final long WAIT_SECONDS = 60;
    private static final long BLOCKED_MILLIS = 700;

    @Autowired private ContentComposer composer;
    @Autowired private AttemptService attempts;
    @Autowired private AttemptDrawnItemRepository drawnItems;
    @Autowired private ItemRepository items;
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
        // Una conexion por hilo de aperturas, mas la del test.
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> String.valueOf(THREADS + 2));
    }

    @AfterEach
    void cleanup() throws SQLException {
        try (Connection owner = MigratedPostgres.asOwner();
             Statement statement = owner.createStatement()) {
            statement.execute("DELETE FROM teoricos.attempt_drawn_items");
            statement.execute("DELETE FROM teoricos.calculated_item_draw");
            statement.execute("DELETE FROM teoricos.draft_attempt");
            statement.execute("DELETE FROM teoricos.outbox_event");
            statement.execute("DELETE FROM teoricos.content_items");
            statement.execute("DELETE FROM teoricos.content_draw_rules");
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
    @DisplayName("Reparto equitativo: 20 entradas simultaneas a una regla de 2 preguntas dan 10/10")
    void twentySimultaneousEntries_splitTenAndTen() throws Exception {
        final UUID challenge = composeTwoQuestions(DistributionMode.BALANCED);
        final CountDownLatch start = new CountDownLatch(1);
        final ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        try {
            final List<Future<?>> entries = new ArrayList<>();
            for (int entry = 0; entry < ENTRIES; entry++) {
                entries.add(pool.submit(() -> {
                    await(start);
                    return attempts.start(startOf(challenge));
                }));
            }
            start.countDown();
            for (final Future<?> entry : entries) {
                entry.get(WAIT_SECONDS, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(drawnItems.countReceivedByOrigin(challenge)).extracting(OriginCount::received)
                .containsExactly(10L, 10L);
    }

    @Test
    @DisplayName("Reparto equitativo: con una entrada en curso, la siguiente a una regla equitativa espera")
    void aBalancedEntry_waitsForTheOneInProgress() throws Exception {
        assertThat(secondEntryWaits(composeTwoQuestions(DistributionMode.BALANCED))).isTrue();
    }

    @Test
    @DisplayName("Reparto equitativo: una regla al azar no bloquea, la siguiente entrada no espera")
    void aRandomEntry_doesNotWait() throws Exception {
        assertThat(secondEntryWaits(composeTwoQuestions(DistributionMode.RANDOM))).isFalse();
    }

    /**
     * Abre una entrada y deja su transaccion abierta; despues abre otra y mira si espera.
     *
     * @param challenge el desafio
     * @return si la segunda entrada tuvo que esperar a la primera
     */
    private boolean secondEntryWaits(final UUID challenge) throws Exception {
        final CountDownLatch opened = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            final Future<?> first = pool.submit(() -> transactions.execute(status -> {
                attempts.start(startOf(challenge));
                opened.countDown();
                await(release);
                return null;
            }));
            assertTrue(opened.await(WAIT_SECONDS, TimeUnit.SECONDS));

            final Future<?> second = pool.submit(() -> attempts.start(startOf(challenge)));
            boolean waited = false;
            try {
                second.get(BLOCKED_MILLIS, TimeUnit.MILLISECONDS);
            } catch (TimeoutException ex) {
                waited = true;
            }
            release.countDown();
            first.get(WAIT_SECONDS, TimeUnit.SECONDS);
            second.get(WAIT_SECONDS, TimeUnit.SECONDS);
            return waited;
        } finally {
            pool.shutdownNow();
        }
    }

    private UUID composeTwoQuestions(final DistributionMode mode) {
        final UUID challenge = UUID.randomUUID();
        composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(challenge, List.of(
                        new ContentItemRequest(question("A"), 1, HUNDRED, 1),
                        new ContentItemRequest(question("B"), 2, HUNDRED, 1)),
                null, null, null, null, null, null, null, List.of(new DrawRuleRequest(1, 1, mode)), null));
        return challenge;
    }

    private static StartAttemptRequest startOf(final UUID challenge) {
        return new StartAttemptRequest(UUID.randomUUID(), challenge, UUID.randomUUID().toString(), null, 72);
    }

    private long question(final String statement) {
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, NOW);
        item.addVersion("Pregunta " + statement + " " + UUID.randomUUID(), ItemType.TRUE_FALSE, "{}",
                "{\"correct_value\":true}", NOW);
        return items.saveAndFlush(item).getVersions().getFirst().getId();
    }

    private static void await(final CountDownLatch latch) {
        try {
            latch.await(WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        }
    }
}
