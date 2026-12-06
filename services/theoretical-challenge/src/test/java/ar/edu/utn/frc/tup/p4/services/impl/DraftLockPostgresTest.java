package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.contents.SaveDraftRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.StudentContentResponse;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;
import tools.jackson.databind.json.JsonMapper;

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

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU61: el autoguardado bloquea la fila del intento, no la del contenido. Contra PostgreSQL real,
 * porque lo que se prueba es quien espera a quien bajo transacciones concurrentes.
 */
@EnabledIfDockerAvailable
@SpringBootTest
class DraftLockPostgresTest {

    private static final Instant NOW = Instant.parse("2026-09-27T12:00:00Z");

    @Autowired private DraftService service;
    @Autowired private DraftAttemptRepository drafts;
    @Autowired private ContentRepository contents;
    @Autowired private ItemRepository items;
    @Autowired private TransactionTemplate transactions;
    @Autowired private JsonMapper mapper;

    private UUID contentId;
    private Long versionId;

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
        // El mismo mecanismo que prod (application-prod.properties), con una espera corta.
        registry.add("spring.datasource.hikari.connection-init-sql", () -> "SET lock_timeout = '300ms'");
    }

    @BeforeEach
    void setUp() {
        ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, "teacher-lock", NOW);
        item.addVersion("Pregunta", ItemType.OPEN_ANSWER, "{}", "{\"correct_value\":true}", NOW);
        item = items.saveAndFlush(item);
        versionId = item.getLatestVersion().getId();
        contentId = UUID.randomUUID();
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, contentId, "teacher-lock", NOW);
        content.setCorrection(CorrectionMode.IMMEDIATE);
        content.setTotalPoints(new BigDecimal("100.00"));
        content.addItem(item.getLatestVersion(), 1, new BigDecimal("100.00"));
        contents.saveAndFlush(content);
    }

    @AfterEach
    void cleanup() throws SQLException {
        try (Connection owner = MigratedPostgres.asOwner();
             Statement statement = owner.createStatement()) {
            statement.execute("DELETE FROM teoricos.draft_attempt");
            statement.execute("DELETE FROM teoricos.content_items");
            statement.execute("DELETE FROM teoricos.contents");
            // HU50: las copias apuntan a la pregunta y a la version del banco.
            statement.execute("UPDATE teoricos.items SET source_item_id = NULL, source_item_version_id = NULL");
            statement.execute("DELETE FROM teoricos.item_versions");
            statement.execute("DELETE FROM teoricos.items");
        }
    }

    @Test
    @DisplayName("Con el intento de un alumno bloqueado, otro alumno del mismo cuestionario guarda sin esperar")
    void anotherStudentOfTheSameContentDoesNotWait() throws Exception {
        final UUID busy = presentedAttempt("student-a");
        final UUID free = presentedAttempt("student-b");

        final Future<?> saved = whileLocked(busy, () -> service.save("student-b", free, answer("libre")));

        saved.get(5, TimeUnit.SECONDS);
        assertThat(drafts.findByDeliveryId(free).orElseThrow().getAnswers()).contains("libre");
    }

    @Test
    @DisplayName("Sobre el mismo intento, la espera corta por lock_timeout en vez de colgarse")
    void theSameAttemptTimesOutInsteadOfHanging() throws Exception {
        final UUID busy = presentedAttempt("student-a");

        final Future<?> saved = whileLocked(busy, () -> service.save("student-a", busy, answer("tarde")));

        final var failure = assertThrows(java.util.concurrent.ExecutionException.class,
                () -> saved.get(5, TimeUnit.SECONDS));
        assertTrue(failure.getCause() instanceof PessimisticLockingFailureException,
                "se esperaba un fallo de bloqueo y fue " + failure.getCause());
    }

    /**
     * Ejecuta {@code work} en otro hilo mientras este hilo tiene bloqueada la fila del intento, y
     * espera a que termine (o falle) antes de soltar el bloqueo.
     */
    private Future<?> whileLocked(final UUID attemptId, final Runnable work) throws Exception {
        final ExecutorService executor = Executors.newSingleThreadExecutor();
        final ExecutorService holderExecutor = Executors.newSingleThreadExecutor();
        try {
            final CountDownLatch locked = new CountDownLatch(1);
            final CountDownLatch done = new CountDownLatch(1);
            final Future<?> holder = holderExecutor.submit(() -> transactions.executeWithoutResult(status -> {
                drafts.lockByDeliveryId(attemptId).orElseThrow();
                locked.countDown();
                try {
                    done.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }));
            assertTrue(locked.await(5, TimeUnit.SECONDS), "no se tomo el bloqueo");
            final Future<?> result = executor.submit(work);
            try {
                result.get(3, TimeUnit.SECONDS);
            } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException ignored) {
                // El resultado lo evalua cada test.
            }
            done.countDown();
            holder.get(5, TimeUnit.SECONDS);
            return result;
        } finally {
            executor.shutdown();
            holderExecutor.shutdown();
        }
    }

    private UUID presentedAttempt(final String studentId) {
        final UUID attemptId = UUID.randomUUID();
        final DraftAttemptEntity draft = DraftAttemptEntity.builder().correctionDeadlineHours(72).deliveryId(attemptId).contentId(contentId)
                .studentId(studentId).createdAt(NOW).updatedAt(NOW).build();
        draft.present("[" + versionId + "]");
        drafts.saveAndFlush(draft);
        return attemptId;
    }

    private SaveDraftRequest answer(final String value) {
        return new SaveDraftRequest(List.of(new StudentContentResponse.Answer(versionId, mapper.valueToTree(value))));
    }
}
