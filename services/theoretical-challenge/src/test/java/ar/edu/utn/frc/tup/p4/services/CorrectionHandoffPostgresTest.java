package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.ManualCorrectionEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.SuggestionStatus;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.CorrectionHistoryRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.DockerClientFactory;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * HU96 contra PostgreSQL: la migracion, las consultas del barrido, las marcas por respuesta, los avisos en
 * {@code notifications.events} y el cierre con las sugerencias de la IA, de punta a punta.
 *
 * <p><strong>Necesita Docker.</strong> Sin Docker JUnit lo saltea. Como el test de la HU82, usa su propio reloj y
 * cierra el contexto al terminar, con un pool chico.</p>
 */
@EnabledIf("postgresAvailable")
@SpringBootTest(properties = {"app.correction.handoff.notifications-enabled=true",
        // Lotes de a uno: prueba que el cierre sigue por clave y no se queda en la primera (review del PR #108).
        "app.correction.handoff.batch-size=1"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class CorrectionHandoffPostgresTest {

    static boolean postgresAvailable() {
        return DockerClientFactory.instance().isDockerAvailable();
    }

    /** El autor tiene que ser un UUID: Notificaciones lo lee como {@code recipient_user_id}. */
    private static final String TEACHER = "5d0c6f0a-9a96-4f96-9696-000000000096";
    private static final Instant DELIVERED = Instant.parse("2026-10-20T12:00:00Z");
    private static final BigDecimal HALF = new BigDecimal("50.00");

    @Autowired private EvaluationService evaluationService;
    @Autowired private ManualCorrectionService manualCorrections;
    @Autowired private CorrectionHandoffSweep handoff;
    @Autowired private CorrectionExpirationSweep expiration;
    @Autowired private ContentRepository contents;
    @Autowired private ItemRepository items;
    @Autowired private DraftAttemptRepository drafts;
    @Autowired private EvaluationRepository evaluations;
    @Autowired private EvaluationItemRepository details;
    @Autowired private ManualCorrectionRepository corrections;
    @Autowired private CorrectionHistoryRepository history;
    @Autowired private OutboxEventRepository outbox;
    @Autowired private TransactionTemplate transactions;
    @Autowired private MovableClock clock;

    /** La primera entrega de cada test; las demas se suman con {@link #anotherDelivery()}. */
    private final UUID attemptId = UUID.randomUUID();
    private final List<UUID> attempts = new ArrayList<>(List.of(attemptId));
    private UUID contentId;
    private ItemVersionEntity closedVersion;
    private ItemVersionEntity openVersion;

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
            final String ofThisDelivery = "(SELECT mc.id FROM teoricos.manual_correction mc JOIN teoricos.evaluation_item ei "
                    + "ON ei.id = mc.evaluation_item_id JOIN teoricos.evaluation e ON e.id = ei.evaluation_id "
                    + "WHERE e.delivery_id = ?)";
            delete(owner, "DELETE FROM teoricos.outbox_event WHERE kafka_key = ?", TEACHER);
            for (final UUID attempt : attempts) {
                delete(owner, "DELETE FROM teoricos.correction_history WHERE manual_correction_id IN " + ofThisDelivery,
                        attempt);
                delete(owner, "DELETE FROM teoricos.outbox_event WHERE kafka_key = ?", attempt.toString());
                delete(owner, "DELETE FROM teoricos.manual_correction WHERE id IN " + ofThisDelivery, attempt);
                delete(owner, "DELETE FROM teoricos.evaluation_item WHERE evaluation_id IN "
                        + "(SELECT id FROM teoricos.evaluation WHERE delivery_id = ?)", attempt);
                delete(owner, "DELETE FROM teoricos.evaluation WHERE delivery_id = ?", attempt);
                delete(owner, "DELETE FROM teoricos.draft_attempt WHERE delivery_id = ?", attempt);
            }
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
    @DisplayName("HU96 CA1 CA2 CA4 escenarios 1 y 2 - preaviso, traspaso y cierre con la sugerencia de la IA")
    void preNoticeHandoffAndFinalizeWithTheSuggestion() {
        final EvaluationEntity delivered = aPendingDelivery();
        assertThat(delivered.getTeacherDueAt()).isEqualTo(DELIVERED.plus(Duration.ofHours(48)));
        assertThat(delivered.getPreNoticeAt()).isEqualTo(DELIVERED.plus(Duration.ofHours(24)));
        assertThat(delivered.getFinalizeAt()).isEqualTo(DELIVERED.plus(Duration.ofHours(71)).minus(Duration.ofMinutes(10)));
        assertThat(delivered.getEngineDueAt()).isEqualTo(DELIVERED.plus(Duration.ofHours(72)));
        final ManualCorrectionEntity entry = theOpenAnswer(delivered);
        suggest(entry.getId(), true, "JUDGED_CONFIDENT");

        clock.set(delivered.getPreNoticeAt());
        handoff.run();
        handoff.run();
        assertThat(notices(CorrectionNoticeWriter.DUE_SOON)).hasSize(1);
        assertThat(corrections.findById(entry.getId()).orElseThrow().getPreNoticeEventId())
                .isEqualTo(notices(CorrectionNoticeWriter.DUE_SOON).getFirst().getEventId());

        clock.set(delivered.getTeacherDueAt());
        handoff.run();
        assertThat(notices(CorrectionNoticeWriter.HANDED_TO_AI)).hasSize(1);
        assertThat(notices(CorrectionNoticeWriter.WITHOUT_SUGGESTION)).isEmpty();
        assertThat(corrections.findById(entry.getId()).orElseThrow().getHandedToAiAt()).isEqualTo(delivered.getTeacherDueAt());
        assertThat(manualCorrections.pending(TestOrganizations.PRIMARY, TEACHER)).singleElement()
                .satisfies(row -> assertThat(row.handedToAi()).isTrue());
        assertThat(manualCorrections.pendingByContent(TestOrganizations.PRIMARY, TEACHER)).singleElement().satisfies(count -> {
            assertThat(count.nextTeacherDueAt()).isEqualTo(delivered.getTeacherDueAt());
            assertThat(count.nextEditableUntil()).isEqualTo(delivered.getFinalizeAt());
        });

        clock.set(delivered.getFinalizeAt());
        assertThat(manualCorrections.pending(TestOrganizations.PRIMARY, TEACHER)).isEmpty();
        assertThatThrownBy(() -> manualCorrections.settle(TEACHER, entry.getId(), new BigDecimal("10.00")))
                .isInstanceOf(ResponseStatusException.class);
        handoff.run();

        final EvaluationEntity after = evaluations.findByDeliveryId(attemptId).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(EvaluationStatus.FINAL);
        assertThat(after.getGrade()).isEqualByComparingTo("100.00");
        assertThat(outbox.findByAggregateTypeAndAggregateId(CorrectionEventWriter.AGGREGATE_TYPE, after.getId().toString())
                .stream().filter(event -> "CHALLENGE_CORRECTED".equals(event.getEventType())).toList()).hasSize(1);
        assertThat(history.findByManualCorrectionIdOrderByCreatedAtAscIdAsc(entry.getId()))
                .singleElement().satisfies(row -> {
                    assertThat(row.getTeacherId()).isEqualTo(ManualCorrectionService.SYSTEM_ACTOR);
                    assertThat(row.getSuggestedPoints()).isEqualByComparingTo(HALF);
                });
    }

    @Test
    @DisplayName("HU96 CA2 - sin sugerencia usable se avisa por separado y la HU82 la vence sin nota")
    void withoutSuggestionItExpires() {
        final EvaluationEntity delivered = aPendingDelivery();

        clock.set(delivered.getTeacherDueAt());
        handoff.run();
        assertThat(notices(CorrectionNoticeWriter.WITHOUT_SUGGESTION)).hasSize(1);
        assertThat(notices(CorrectionNoticeWriter.HANDED_TO_AI)).isEmpty();

        clock.set(delivered.getCorrectionDueAt());
        handoff.run();
        expiration.expireDue();
        assertThat(evaluations.findByDeliveryId(attemptId).orElseThrow().getStatus()).isEqualTo(EvaluationStatus.EXPIRED);
    }

    @Test
    @DisplayName("HU96 R1 - pasada la HU82, con el motor abierto, el vencimiento publica con la IA en lugar de vencer")
    void expirationRecoversAPromotableDelivery() {
        final EvaluationEntity delivered = aPendingDelivery();
        suggest(theOpenAnswer(delivered).getId(), false, "JUDGED_CONFIDENT");

        clock.set(delivered.getCorrectionDueAt().plus(Duration.ofMinutes(5)));
        expiration.expireDue();

        final EvaluationEntity after = evaluations.findByDeliveryId(attemptId).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(EvaluationStatus.FINAL);
        assertThat(after.getGrade()).isEqualByComparingTo("50.00");
    }

    @Test
    @DisplayName("HU96 R2 - una entidad vieja de la HU91 no borra las marcas de la HU96 (@DynamicUpdate)")
    void staleSuggestionWriterKeepsTheMarks() throws Exception {
        final EvaluationEntity delivered = aPendingDelivery();
        final UUID entryId = theOpenAnswer(delivered).getId();
        final CountDownLatch loaded = new CountDownLatch(1);
        final CountDownLatch marked = new CountDownLatch(1);

        // Como CorrectionSuggestionService.recordFailedAttempt: carga la entrada sin bloquear la evaluacion.
        final CompletableFuture<Void> suggestionWriter = CompletableFuture.runAsync(() ->
                transactions.executeWithoutResult(status -> {
                    final ManualCorrectionEntity stale = corrections.findById(entryId).orElseThrow();
                    loaded.countDown();
                    await(marked);
                    stale.recordAttempt(delivered.getTeacherDueAt());
                }));
        await(loaded);
        clock.set(delivered.getTeacherDueAt());
        handoff.run();
        marked.countDown();
        suggestionWriter.get(10, TimeUnit.SECONDS);

        final ManualCorrectionEntity after = corrections.findById(entryId).orElseThrow();
        assertThat(after.getHandedToAiAt()).isEqualTo(delivered.getTeacherDueAt());
        assertThat(after.getHandoffNoticeSentAt()).isEqualTo(delivered.getTeacherDueAt());
        assertThat(after.getSuggestionAttemptedAt()).isEqualTo(delivered.getTeacherDueAt());
    }

    @Test
    @DisplayName("HU96 review PR #108 R1 - el cierre sigue por clave: un JUDGED_CONFIDENT sin juez no tapa al siguiente")
    void rejectedCandidatesDoNotStarveTheFinalizer() {
        final EvaluationEntity first = aPendingDelivery();
        suggest(theOpenAnswer(first).getId(), true, "JUDGED_CONFIDENT", HandoffTestSettings.NO_AI_DETAIL);
        clock.set(DELIVERED.plusSeconds(60));
        final EvaluationEntity second = anotherDelivery();
        suggest(theOpenAnswer(second).getId(), true, "JUDGED_CONFIDENT");

        assertThat(first.getFinalizeAt()).isBefore(second.getFinalizeAt());
        assertThat(handoff.finalizeDue(second.getFinalizeAt())).isEqualTo(1);

        assertThat(evaluations.findByDeliveryId(attemptId).orElseThrow().getStatus()).isEqualTo(EvaluationStatus.PENDING);
        assertThat(evaluations.findById(second.getId()).orElseThrow().getStatus()).isEqualTo(EvaluationStatus.FINAL);
    }

    @Test
    @DisplayName("HU96 review PR #108 - entregas mezcladas: sin IA y con revision quedan para el profesor; solo se publica la del juez")
    void mixedDeliveriesOnlyPublishTheJudge() {
        final EvaluationEntity withoutAi = aPendingDelivery();
        suggest(theOpenAnswer(withoutAi).getId(), true, "FULL_COVERAGE", HandoffTestSettings.NO_AI_DETAIL);
        clock.set(DELIVERED.plusSeconds(60));
        final EvaluationEntity needsReview = anotherDelivery();
        suggest(theOpenAnswer(needsReview).getId(), true, "SEMANTIC_MATCH", "{\"correction_path\":\"AI\",\"needs_review\":true}");
        clock.set(DELIVERED.plusSeconds(120));
        final EvaluationEntity judged = anotherDelivery();
        suggest(theOpenAnswer(judged).getId(), true, "JUDGED_CONFIDENT");

        clock.set(judged.getTeacherDueAt());
        for (int round = 0; round < 3; round++) {
            handoff.run();
        }
        assertThat(notices(CorrectionNoticeWriter.HANDED_TO_AI)).hasSize(1);
        assertThat(notices(CorrectionNoticeWriter.WITHOUT_SUGGESTION)).hasSize(2);

        clock.set(judged.getFinalizeAt());
        handoff.run();
        assertThat(evaluations.findById(judged.getId()).orElseThrow().getStatus()).isEqualTo(EvaluationStatus.FINAL);
        assertThat(evaluations.findById(withoutAi.getId()).orElseThrow().getStatus()).isEqualTo(EvaluationStatus.PENDING);
        assertThat(evaluations.findById(needsReview.getId()).orElseThrow().getStatus()).isEqualTo(EvaluationStatus.PENDING);
    }

    @Test
    @DisplayName("HU96 - los CHECK de la migracion rechazan un event_id de aviso sin su marca")
    void migrationChecksRejectAnEventIdWithoutItsMark() throws SQLException {
        final UUID entryId = theOpenAnswer(aPendingDelivery()).getId();
        try (Connection owner = MigratedPostgres.asOwner()) {
            for (final String column : List.of("pre_notice_event_id", "handoff_notice_event_id")) {
                try (PreparedStatement statement = owner.prepareStatement(
                        "UPDATE teoricos.manual_correction SET " + column + " = ? WHERE id = ?")) {
                    statement.setObject(1, UUID.randomUUID());
                    statement.setObject(2, entryId);
                    assertThatThrownBy(statement::executeUpdate).as(column).isInstanceOf(SQLException.class)
                            .hasMessageContaining("ck_manual_correction_");
                }
            }
        }
    }

    @Test
    @DisplayName("HU96 R02 - una pregunta del contenido dada de baja no recibe avisos ni se asienta")
    void deletedContentItemGetsNothing() throws SQLException {
        final EvaluationEntity delivered = aPendingDelivery();
        final ManualCorrectionEntity entry = theOpenAnswer(delivered);
        suggest(entry.getId(), true, "JUDGED_CONFIDENT");
        try (Connection owner = MigratedPostgres.asOwner();
             PreparedStatement statement = owner.prepareStatement(
                     "UPDATE teoricos.content_items SET deleted_at = ? WHERE content_id = ? AND item_order = 2")) {
            statement.setObject(1, Timestamp.from(DELIVERED));
            statement.setObject(2, contentId);
            statement.executeUpdate();
        }

        clock.set(delivered.getTeacherDueAt());
        handoff.run();
        clock.set(delivered.getFinalizeAt());
        handoff.run();

        assertThat(notices(CorrectionNoticeWriter.HANDED_TO_AI)).isEmpty();
        assertThat(corrections.findById(entry.getId()).orElseThrow().getHandedToAiAt()).isNull();
        assertThat(evaluations.findByDeliveryId(attemptId).orElseThrow().getStatus()).isEqualTo(EvaluationStatus.PENDING);
    }

    @Test
    @DisplayName("HU96 R03 - con entregas anteriores a la HU96, next_editable_until es el corte mas proximo real")
    void editableUntilMixesLegacyAndHu96Deliveries() throws SQLException {
        final EvaluationEntity legacy = aPendingDelivery();
        clock.set(DELIVERED.plusSeconds(60));
        final EvaluationEntity hu96 = anotherDelivery();
        try (Connection owner = MigratedPostgres.asOwner();
             PreparedStatement statement = owner.prepareStatement(
                     "UPDATE teoricos.evaluation SET finalize_at = NULL, teacher_due_at = NULL, pre_notice_at = NULL, "
                             + "engine_due_at = NULL WHERE id = ?")) {
            statement.setObject(1, legacy.getId());
            statement.executeUpdate();
        }

        assertThat(manualCorrections.pendingByContent(TestOrganizations.PRIMARY, TEACHER)).singleElement()
                .satisfies(count -> assertThat(count.nextEditableUntil()).isEqualTo(hu96.getFinalizeAt()));

        clock.set(hu96.getFinalizeAt().plusSeconds(1));
        assertThat(manualCorrections.pendingByContent(TestOrganizations.PRIMARY, TEACHER)).singleElement()
                .satisfies(count -> assertThat(count.nextEditableUntil()).isEqualTo(legacy.getCorrectionDueAt()));
    }

    /** Un cuestionario diferido con una verdadero o falso bien respondida y una abierta, entregado. */
    private EvaluationEntity aPendingDelivery() {
        return deliver(attemptId);
    }

    /** Otra entrega del mismo cuestionario, en el instante actual del reloj. */
    private EvaluationEntity anotherDelivery() {
        final UUID attempt = UUID.randomUUID();
        attempts.add(attempt);
        return deliver(attempt);
    }

    private EvaluationEntity deliver(final UUID attempt) {
        if (contentId == null) {
            clock.set(DELIVERED);
            final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), TEACHER, DELIVERED);
            content.setChallengeId(UUID.randomUUID());
            content.setCorrection(CorrectionMode.DEFERRED);
            content.setTotalPoints(new BigDecimal("100.00"));
            final ItemEntity closed = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, DELIVERED);
            closed.addVersion("HTTP usa el puerto 80", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", DELIVERED);
            final ItemEntity open = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, DELIVERED);
            open.addVersion("Explica que es un puerto", ItemType.OPEN_ANSWER, "{\"instructions\":\"Explica\"}", "{}",
                    DELIVERED);
            closedVersion = items.saveAndFlush(closed).getLatestVersion();
            openVersion = items.saveAndFlush(open).getLatestVersion();
            content.addItem(closedVersion, 1, HALF);
            content.addItem(openVersion, 2, HALF);
            contentId = contents.saveAndFlush(content).getId();
        }
        final String answers = "[{\"item_version_id\":" + closedVersion.getId() + ",\"response\":{\"value\":true}},"
                + "{\"item_version_id\":" + openVersion.getId() + ",\"response\":{\"answer\":\"Un numero\"}}]";
        final Instant now = clock.instant();
        drafts.saveAndFlush(DraftAttemptEntity.builder().correctionDeadlineHours(72).deliveryId(attempt).contentId(contentId)
                .studentId("alumna-hu96").answers(answers).closed(false).createdAt(now).updatedAt(now)
                .build());
        evaluationService.submit("alumna-hu96", attempt);
        final EvaluationEntity delivered = evaluations.findByDeliveryId(attempt).orElseThrow();
        assertThat(delivered.getStatus()).isEqualTo(EvaluationStatus.PENDING);
        return delivered;
    }

    private ManualCorrectionEntity theOpenAnswer(final EvaluationEntity delivered) {
        final List<Long> pending = details.findByEvaluationId(delivered.getId()).stream()
                .filter(item -> item.getPointsObtained() == null).map(EvaluationItemEntity::getId).toList();
        return corrections.findByEvaluationItemIdInAndDeletedAtIsNull(pending).getFirst();
    }

    // La pregunta no viene del generador (NO_ORIGIN): para probar la HU96 se le pone la sugerencia a mano,
    // como la guardaria la HU91 al responder el Tema 07.
    private void suggest(final UUID entryId, final boolean correct, final String reason) {
        suggest(entryId, correct, reason, HandoffTestSettings.JUDGE_DETAIL);
    }

    private void suggest(final UUID entryId, final boolean correct, final String reason, final String detail) {
        transactions.executeWithoutResult(status -> {
            final ManualCorrectionEntity entry = corrections.findById(entryId).orElseThrow();
            entry.requestSuggestion(DELIVERED);
            entry.recordSuggestion(correct, reason, false, detail, DELIVERED);
        });
    }

    private List<OutboxEventEntity> notices(final String type) {
        return outbox.findByAggregateTypeAndAggregateId(CorrectionNoticeWriter.AGGREGATE_TYPE, contentId.toString())
                .stream().filter(event -> type.equals(event.getEventType()))
                .filter(event -> "notifications.events".equals(event.getDestinationTopic())
                        && TEACHER.equals(event.getKafkaKey()))
                .toList();
    }

    private static void await(final CountDownLatch latch) {
        try {
            assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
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
