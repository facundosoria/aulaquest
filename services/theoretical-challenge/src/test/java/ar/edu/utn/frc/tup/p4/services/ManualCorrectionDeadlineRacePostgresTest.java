package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.DockerClientFactory;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HU82 (#7977, #7978) contra PostgreSQL: el profesor que corrige y el barrido que vence toman
 * el mismo bloqueo de la evaluacion, asi que no se cruzan. Si el profesor tiene el bloqueo
 * cuando el barrido llega, el barrido espera, ve la nota final y no la vence.
 *
 * <p><strong>Necesita Docker.</strong> H2 no reproduce el {@code SELECT ... FOR UPDATE} de
 * PostgreSQL; sin Docker JUnit lo saltea.</p>
 *
 * <p>El reloj propio hace que este contexto no se comparta con los demas tests de PostgreSQL.
 * Para no sumar un pool abierto al contenedor compartido, que tiene un tope de conexiones, el
 * pool es chico y el contexto se cierra al terminar la clase.</p>
 */
@EnabledIf("postgresAvailable")
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ManualCorrectionDeadlineRacePostgresTest {

    static boolean postgresAvailable() {
        return DockerClientFactory.instance().isDockerAvailable();
    }

    private static final String TEACHER = "profesor-hu82-carrera";
    private static final Instant DELIVERED = Instant.parse("2026-10-09T18:00:00Z");
    private static final BigDecimal HALF = new BigDecimal("50.00");

    @Autowired private EvaluationService evaluationService;
    @Autowired private ManualGradingService manual;
    @Autowired private CorrectionExpirationSweep sweep;
    @Autowired private ContentRepository contents;
    @Autowired private ItemRepository items;
    @Autowired private DraftAttemptRepository drafts;
    @Autowired private EvaluationRepository evaluations;
    @Autowired private EvaluationItemRepository details;
    @Autowired private TransactionTemplate transactions;
    @Autowired private MovableClock clock;

    private final UUID attemptId = UUID.randomUUID();
    private UUID contentId;

    /** Reloj que el test mueve a mano; se lee desde los dos hilos. */
    static final class MovableClock extends Clock {
        private volatile Instant now = DELIVERED;

        void set(final Instant instant) {
            now = instant;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(final ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    @TestConfiguration
    static class Clocks {
        @Bean
        @Primary
        MovableClock movableClock() {
            return new MovableClock();
        }
    }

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
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "4");
        registry.add("spring.datasource.hikari.minimum-idle", () -> "1");
    }

    @AfterEach
    void cleanUp() throws SQLException {
        // El usuario de aplicacion no puede borrar (HU20): limpia el dueno, solo lo de este test.
        try (Connection owner = MigratedPostgres.asOwner()) {
            delete(owner, "DELETE FROM teoricos.outbox_event WHERE kafka_key = ?", attemptId.toString());
            delete(owner, "DELETE FROM teoricos.manual_correction WHERE evaluation_item_id IN (SELECT ei.id FROM "
                    + "teoricos.evaluation_item ei JOIN teoricos.evaluation e ON e.id = ei.evaluation_id "
                    + "WHERE e.delivery_id = ?)", attemptId);
            delete(owner, "DELETE FROM teoricos.evaluation_item WHERE evaluation_id IN "
                    + "(SELECT id FROM teoricos.evaluation WHERE delivery_id = ?)", attemptId);
            delete(owner, "DELETE FROM teoricos.evaluation WHERE delivery_id = ?", attemptId);
            delete(owner, "DELETE FROM teoricos.draft_attempt WHERE delivery_id = ?", attemptId);
            delete(owner, "DELETE FROM teoricos.content_items WHERE content_id = ?", contentId);
            delete(owner, "DELETE FROM teoricos.contents WHERE id = ?", contentId);
            delete(owner, "DELETE FROM teoricos.item_audit WHERE item_id IN "
                    + "(SELECT id FROM teoricos.items WHERE author_id = ?)", TEACHER);
            delete(owner, "DELETE FROM teoricos.item_versions WHERE item_id IN "
                    + "(SELECT id FROM teoricos.items WHERE author_id = ?)", TEACHER);
            delete(owner, "DELETE FROM teoricos.items WHERE author_id = ?", TEACHER);
        }
    }

    @Test
    @DisplayName("HU82 #7977 #7978: el barrido espera al profesor que tiene el bloqueo y no vence lo que el corrigio")
    void theSweepWaitsForTheTeacherAndDoesNotExpireWhatWasGraded() throws Exception {
        final EvaluationEntity delivered = aPendingDelivery();
        final Long openItem = details.findByEvaluationId(delivered.getId()).stream()
                .filter(item -> item.getPointsObtained() == null)
                .map(EvaluationItemEntity::getContentItemId).findFirst().orElseThrow();
        final CountDownLatch teacherHoldsTheLock = new CountDownLatch(1);
        final CountDownLatch sweepStarted = new CountDownLatch(1);

        // El profesor corrige un instante antes de su corte (HU96: finalize_at) y se queda con la transaccion abierta.
        clock.set(delivered.getFinalizeAt().minusSeconds(1));
        final CompletableFuture<Void> teacher = CompletableFuture.runAsync(() -> transactions.executeWithoutResult(status -> {
            manual.recordScore(delivered.getId(), openItem, new BigDecimal("25.00"));
            teacherHoldsTheLock.countDown();
            await(sweepStarted);
            pause();
        }));
        assertThat(teacherHoldsTheLock.await(10, TimeUnit.SECONDS)).isTrue();

        // Ya vencida, el barrido la encuentra PENDING en la busqueda, pero tiene que esperar el bloqueo.
        clock.set(delivered.getCorrectionDueAt());
        final CompletableFuture<Integer> expired = CompletableFuture.supplyAsync(() -> {
            sweepStarted.countDown();
            return sweep.expireDue();
        });

        teacher.get(10, TimeUnit.SECONDS);
        expired.get(10, TimeUnit.SECONDS);
        final EvaluationEntity after = evaluations.findByDeliveryId(attemptId).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(EvaluationStatus.FINAL);
        assertThat(after.getGrade()).isEqualByComparingTo("75.00");
    }

    /** Un cuestionario diferido con una verdadero o falso bien respondida y una abierta, entregado. */
    private EvaluationEntity aPendingDelivery() {
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), TEACHER, DELIVERED);
        content.setChallengeId(UUID.randomUUID());
        content.setCorrection(CorrectionMode.DEFERRED);
        content.setTotalPoints(new BigDecimal("100.00"));
        final ItemEntity closed = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, DELIVERED);
        closed.addVersion("HTTP usa el puerto 80", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", DELIVERED);
        final ItemEntity open = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, DELIVERED);
        open.addVersion("Explica que es un puerto", ItemType.OPEN_ANSWER, "{\"instructions\":\"Explica\"}", "{}",
                DELIVERED);
        final ItemVersionEntity closedVersion = items.saveAndFlush(closed).getLatestVersion();
        final ItemVersionEntity openVersion = items.saveAndFlush(open).getLatestVersion();
        content.addItem(closedVersion, 1, HALF);
        content.addItem(openVersion, 2, HALF);
        contentId = contents.saveAndFlush(content).getId();
        final String answers = "[{\"item_version_id\":" + closedVersion.getId() + ",\"response\":{\"value\":true}},"
                + "{\"item_version_id\":" + openVersion.getId() + ",\"response\":{\"answer\":\"Un numero\"}}]";
        drafts.saveAndFlush(DraftAttemptEntity.builder().correctionDeadlineHours(72).deliveryId(attemptId).contentId(contentId)
                .studentId("alumna-hu82").answers(answers).closed(false).createdAt(DELIVERED).updatedAt(DELIVERED)
                .build());
        evaluationService.submit("alumna-hu82", attemptId);
        final EvaluationEntity delivered = evaluations.findByDeliveryId(attemptId).orElseThrow();
        assertThat(delivered.getStatus()).isEqualTo(EvaluationStatus.PENDING);
        return delivered;
    }

    private static void await(final CountDownLatch latch) {
        try {
            assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        }
    }

    // Le da tiempo al barrido de llegar al bloqueo antes de que el profesor confirme.
    private static void pause() {
        try {
            TimeUnit.MILLISECONDS.sleep(500);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        }
    }

    private static void delete(final Connection owner, final String sql, final Object id) throws SQLException {
        try (PreparedStatement statement = owner.prepareStatement(sql)) {
            statement.setObject(1, id);
            statement.executeUpdate();
        }
    }
}
