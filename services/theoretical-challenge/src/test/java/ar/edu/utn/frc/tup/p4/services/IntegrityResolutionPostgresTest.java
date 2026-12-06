package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.hu16.ClosureDispatchRequest;
import ar.edu.utn.frc.tup.p4.dtos.hu16.ContentBindingDto;
import ar.edu.utn.frc.tup.p4.dtos.integrity.resolution.IntegrityResolutionRequest;
import ar.edu.utn.frc.tup.p4.dtos.integrity.resolution.IntegrityResolutionResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.AdjustedTotalGradeResponse;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.IntegrityAnnulmentLiftEntity;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.IntegrityFlagEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.IntegrityFlagCode;
import ar.edu.utn.frc.tup.p4.models.IntegrityFlagStatus;
import ar.edu.utn.frc.tup.p4.models.IntegrityResolutionAction;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.RectificationOrigin;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradeRectificationRepository;
import ar.edu.utn.frc.tup.p4.repositories.IntegrityFlagRepository;
import ar.edu.utn.frc.tup.p4.repositories.IntegrityFlagResolutionRepository;
import ar.edu.utn.frc.tup.p4.repositories.IntegrityAnnulmentLiftRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import ar.edu.utn.frc.tup.p4.services.impl.TeacherAttemptService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.mockito.stubbing.Answer;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.ArgumentMatchers.anyBoolean;
import ar.edu.utn.frc.tup.p4.events.ContentPointsChanged;
import org.springframework.data.domain.PageRequest;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRevisionRepository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

/**
 * HU116 contra el esquema migrado por Flyway: el profesor resuelve alertas de integridad de una entrega
 * con nota del motor. La nota, la rectificacion, el asiento y la outbox se confirman juntos o no se confirma nada.
 *
 * <p>La entrega tiene tres preguntas: una abierta de 50 puntos (corregida en 30), y dos de verdadero o falso de
 * 20 y 30 puntos, ambas bien respondidas. La nota es 80.</p>
 */
@EnabledIfDockerAvailable
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class IntegrityResolutionPostgresTest {

    private static final Instant NOW = Instant.parse("2026-10-22T12:00:00Z");
    private static final String TEACHER = "prof-1";
    private static final String OTHER_TEACHER = "prof-2";
    private static final String ADMIN = "admin-1";
    private static final String STUDENT = "student-1";
    private static final String RECTIFIED = "CHALLENGE_GRADE_RECTIFIED";
    private static final String REASON = "El alumno pego el enunciado completo";
    private static final int MIN_ANNUL_REASON = 10;
    private static final int TOO_LONG_REASON = 501;
    private static final BigDecimal EIGHTY = new BigDecimal("80.00");
    private static final BigDecimal SIXTY = new BigDecimal("60.00");
    private static final BigDecimal TWENTY = new BigDecimal("20.00");

    @Autowired private ContentRepository contents;
    @Autowired private ItemRepository items;
    @Autowired private DraftAttemptRepository drafts;
    @Autowired private EvaluationRepository evaluations;
    @Autowired private EvaluationItemRepository evaluationItems;
    @Autowired private IntegrityFlagRepository flags;
    @Autowired private IntegrityFlagResolutionRepository resolutions;
    @Autowired private GradeRectificationRepository rectifications;
    @Autowired private OutboxEventRepository outbox;
    @Autowired private IntegrityResolutionService service;
    @Autowired private EvaluationService evaluationService;
    @Autowired private ManualCorrectionService queue;
    @Autowired private TeacherAttemptReviewService expandedReviews;
    @Autowired private TeacherAttemptService teacherAttempts;
    @Autowired private JdbcTemplate jdbc;
    @MockitoSpyBean private AttemptReviewService reviewProjection;
    @Autowired private RecalculationRecorder recalculationRecorder;
    @Autowired private RecalculationProcessor recalculationProcessor;
    @Autowired private EvaluationRevisionRepository preparations;
    @Autowired private PlatformTransactionManager transactions;
    @Autowired private TotalGradeAdjustmentService totalAdjustments;
    @Autowired private ManualGradingService manualGrading;
    @Autowired private IntegrityAnnulmentLiftRepository lifts;

    @MockitoSpyBean private CorrectionEventWriter eventWriter;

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
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "2");
    }

    @AfterEach
    void cleanup() throws SQLException {
        try (Connection owner = MigratedPostgres.asOwner(); Statement statement = owner.createStatement()) {
            statement.execute("DELETE FROM teoricos.integrity_annulment_lift");
            statement.execute("DELETE FROM teoricos.integrity_flag_resolution");
            statement.execute("DELETE FROM teoricos.integrity_flag");
            statement.execute("DELETE FROM teoricos.correction_history");
            statement.execute("DELETE FROM teoricos.manual_correction");
            statement.execute("DELETE FROM teoricos.outbox_event");
            statement.execute("DELETE FROM teoricos.grade_rectification");
            statement.execute("DELETE FROM teoricos.evaluation_revision");
            statement.execute("DELETE FROM teoricos.recalculation");
            statement.execute("DELETE FROM teoricos.evaluation_item");
            statement.execute("DELETE FROM teoricos.evaluation");
            statement.execute("DELETE FROM teoricos.draft_attempt");
            statement.execute("DELETE FROM teoricos.content_items");
            statement.execute("DELETE FROM teoricos.contents");
            statement.execute("DELETE FROM teoricos.item_audit");
            statement.execute("DELETE FROM teoricos.item_versions");
            statement.execute("DELETE FROM teoricos.items");
        }
    }



    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("DOC-04 / D22: la revision docente conserva nota y detalle del mismo snapshot ante una rectificacion")
    void teacherReviewsUseOneSnapshot(final boolean expanded) throws Exception {
        final Delivery delivery = gradedDelivery();
        final CountDownLatch read = new CountDownLatch(1);
        final CountDownLatch changed = new CountDownLatch(1);
        final Answer<Object> pause = call -> {
            read.countDown();
            assertThat(changed.await(10, TimeUnit.SECONDS)).isTrue();
            return call.callRealMethod();
        };
        if (expanded) {
            doAnswer(pause).when(reviewProjection).teacherProjection(any(), any(), any(), anyBoolean());
        } else {
            doAnswer(pause).when(reviewProjection).reviewForTeacher(any(), any());
        }
        try (var executor = Executors.newSingleThreadExecutor()) {
            final var reading = executor.submit(() -> {
                if (expanded) {
                    final var response = expandedReviews.teacherReview(TestOrganizations.PRIMARY, TEACHER, delivery.deliveryId());
                    assertThat(response.effectiveGrade()).isEqualByComparingTo(EIGHTY);
                    assertThat(response.questions().stream().map(q -> q.pointsObtained()).reduce(BigDecimal.ZERO, BigDecimal::add))
                            .isEqualByComparingTo(EIGHTY);
                } else {
                    final var response = teacherAttempts.review(TestOrganizations.PRIMARY, TEACHER,
                            evaluation(delivery).getContentId(), delivery.deliveryId());
                    assertThat(response.grade()).isEqualByComparingTo(EIGHTY);
                    assertThat(response.questions().stream().map(q -> q.pointsObtained()).reduce(BigDecimal.ZERO, BigDecimal::add))
                            .isEqualByComparingTo(EIGHTY);
                }
            });
            try {
                assertThat(read.await(10, TimeUnit.SECONDS)).isTrue();
                new TransactionTemplate(transactions).executeWithoutResult(status -> {
                    jdbc.update("UPDATE teoricos.evaluation SET grade = 90, grade_revision = 2 WHERE id = ?", delivery.evaluationId());
                    jdbc.update("UPDATE teoricos.evaluation_item SET points_obtained = 40 WHERE evaluation_id = ? "
                            + "AND content_item_id IN (SELECT id FROM teoricos.content_items WHERE item_version_id = ?)",
                            delivery.evaluationId(), delivery.openVersion());
                });
            } finally {
                changed.countDown();
            }
            reading.get(10, TimeUnit.SECONDS);
        }
    }

    @ParameterizedTest
    @EnumSource(value = IntegrityResolutionAction.class, names = {"ANNUL_ITEM", "ANNUL_ATTEMPT"})
    @DisplayName("ITG-02 / HU116: recalcular una pregunta automatica anulada conserva el cero docente")
    void recalculationPreservesAnnulledAutomaticScores(final IntegrityResolutionAction action) {
        final Delivery delivery = gradedDelivery();
        final IntegrityFlagEntity flag = flag(delivery, delivery.lowVersion(), IntegrityFlagCode.EXTERNAL_PASTE);
        resolve(delivery, flag, action, REASON, TEACHER);
        new TransactionTemplate(transactions).executeWithoutResult(status -> recalculationRecorder.record(
                new ContentPointsChanged(evaluation(delivery).getContentId(), TEACHER, NOW)));
        final var pending = preparations.findPending(TestOrganizations.PRIMARY,
                PageRequest.of(0, 100));
        assertThat(pending).isNotEmpty();
        for (final UUID id : pending) {
            recalculationProcessor.process(id);
            recalculationProcessor.process(id);
        }
        assertThat(pointsOf(delivery, delivery.lowVersion())).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(evaluation(delivery).getGrade()).isEqualByComparingTo(
                action == IntegrityResolutionAction.ANNUL_ATTEMPT ? BigDecimal.ZERO : SIXTY);
    }

    @Test
    @DisplayName("HU116 CA2: descartar una alerta la marca DISMISSED, deja la nota igual y no emite evento")
    void dismissLeavesTheGradeAlone() {
        final Delivery delivery = gradedDelivery();
        final IntegrityFlagEntity flag = flag(delivery, delivery.openVersion(), IntegrityFlagCode.EXTERNAL_PASTE);
        final long eventsBefore = outbox.count();

        final IntegrityResolutionResponse response = resolve(delivery, flag, IntegrityResolutionAction.DISMISS, null, TEACHER);

        assertThat(response.status()).isEqualTo(IntegrityFlagStatus.DISMISSED);
        assertThat(response.gradeBefore()).isEqualByComparingTo(EIGHTY);
        assertThat(response.gradeAfter()).isEqualByComparingTo(EIGHTY);
        assertThat(response.resolvedFlags()).containsExactly(flag.getId());
        assertThat(flags.findById(flag.getId()).orElseThrow().getStatus()).isEqualTo(IntegrityFlagStatus.DISMISSED);
        assertThat(evaluation(delivery).getGrade()).isEqualByComparingTo(EIGHTY);
        assertThat(evaluation(delivery).getGradeRevision()).isEqualTo(1);
        assertThat(rectifications.findByEvaluationIdOrderByGradeRevisionAsc(delivery.evaluationId())).isEmpty();
        assertThat(outbox.count()).isEqualTo(eventsBefore);
        assertThat(resolutions.findByFlagIdAndDeletedAtIsNull(flag.getId())).singleElement().satisfies(row -> {
            assertThat(row.getAction()).isEqualTo(IntegrityResolutionAction.DISMISS);
            assertThat(row.getActorId()).isEqualTo(TEACHER);
            assertThat(row.getGradeBefore()).isEqualByComparingTo(EIGHTY);
            assertThat(row.getGradeAfter()).isEqualByComparingTo(EIGHTY);
        });
    }

    @Test
    @DisplayName("HU116 CA3: anular una pregunta baja la nota de 80 a 60, rectifica con origen INTEGRITY y emite el evento")
    void annulItemRectifiesTheGradeWithIntegrityOrigin() {
        final Delivery delivery = gradedDelivery();
        final IntegrityFlagEntity flag = flag(delivery, delivery.lowVersion(), IntegrityFlagCode.EXTERNAL_PASTE);

        final IntegrityResolutionResponse response = resolve(delivery, flag, IntegrityResolutionAction.ANNUL_ITEM,
                REASON, TEACHER);

        assertThat(response.status()).isEqualTo(IntegrityFlagStatus.CONFIRMED);
        assertThat(response.gradeBefore()).isEqualByComparingTo(EIGHTY);
        assertThat(response.gradeAfter()).isEqualByComparingTo(SIXTY);
        assertThat(response.resolvedFlags()).containsExactly(flag.getId());
        assertThat(flags.findById(flag.getId()).orElseThrow().getStatus()).isEqualTo(IntegrityFlagStatus.CONFIRMED);
        assertThat(pointsOf(delivery, delivery.lowVersion())).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(evaluation(delivery).getGrade()).isEqualByComparingTo(SIXTY);
        assertThat(evaluation(delivery).getGradeRevision()).isEqualTo(2);
        assertThat(rectifications.findByEvaluationIdOrderByGradeRevisionAsc(delivery.evaluationId())).singleElement()
                .satisfies(rectification -> {
                    assertThat(rectification.getOrigin()).isEqualTo(RectificationOrigin.INTEGRITY);
                    assertThat(rectification.getPreviousGrade()).isEqualByComparingTo(EIGHTY);
                    assertThat(rectification.getNewGrade()).isEqualByComparingTo(SIXTY);
                    assertThat(rectification.getReason()).isEqualTo(REASON);
                    assertThat(rectification.getActorId()).isEqualTo(TEACHER);
                });
        assertThat(rectifiedEvents(delivery)).hasSize(1);
        assertThat(rectifiedEvents(delivery).getFirst().getPayload()).contains(SIXTY.toPlainString());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.integrity_annulment_lift", Integer.class)).isZero();
        assertThat(resolutions.findByFlagIdAndDeletedAtIsNull(flag.getId())).singleElement().satisfies(row -> {
            assertThat(row.getAction()).isEqualTo(IntegrityResolutionAction.ANNUL_ITEM);
            assertThat(row.getReason()).isEqualTo(REASON);
            assertThat(row.getGradeBefore()).isEqualByComparingTo(EIGHTY);
            assertThat(row.getGradeAfter()).isEqualByComparingTo(SIXTY);
        });
    }

    @Test
    @DisplayName("HU116 CA3 (AGENTS §6.4): una pregunta dada de baja del contenido despues de la entrega se puede anular")
    void annulItemReachesAQuestionRemovedFromTheContentAfterTheDelivery() throws SQLException {
        final Delivery delivery = gradedDelivery();
        final IntegrityFlagEntity flag = flag(delivery, delivery.lowVersion(), IntegrityFlagCode.EXTERNAL_PASTE);
        try (Connection owner = MigratedPostgres.asOwner(); Statement statement = owner.createStatement()) {
            statement.execute("UPDATE teoricos.content_items SET deleted_at = now() WHERE item_version_id = "
                    + delivery.lowVersion());
        }

        final IntegrityResolutionResponse response = resolve(delivery, flag, IntegrityResolutionAction.ANNUL_ITEM,
                REASON, TEACHER);

        assertThat(response.status()).isEqualTo(IntegrityFlagStatus.CONFIRMED);
        assertThat(pointsOf(delivery, delivery.lowVersion())).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("HU116 CA3: anular una pregunta confirma todas sus alertas abiertas, con una sola rectificacion")
    void annulItemConfirmsEveryOpenFlagOfThatQuestion() {
        final Delivery delivery = gradedDelivery();
        final IntegrityFlagEntity first = flag(delivery, delivery.lowVersion(), IntegrityFlagCode.EXTERNAL_PASTE);
        final IntegrityFlagEntity second = flag(delivery, delivery.lowVersion(), IntegrityFlagCode.INSERTION_BURST);
        final IntegrityFlagEntity other = flag(delivery, delivery.highVersion(), IntegrityFlagCode.LEFT_EXAM);

        final IntegrityResolutionResponse response = resolve(delivery, first, IntegrityResolutionAction.ANNUL_ITEM,
                REASON, TEACHER);

        assertThat(response.resolvedFlags()).containsExactlyInAnyOrder(first.getId(), second.getId());
        assertThat(flags.findById(second.getId()).orElseThrow().getStatus()).isEqualTo(IntegrityFlagStatus.CONFIRMED);
        assertThat(flags.findById(other.getId()).orElseThrow().getStatus()).isEqualTo(IntegrityFlagStatus.OPEN);
        assertThat(rectifications.findByEvaluationIdOrderByGradeRevisionAsc(delivery.evaluationId())).hasSize(1);
    }

    @Test
    @DisplayName("HU116 CA4: anular el intento deja la nota en 0, confirma todas las alertas y rectifica una sola vez")
    void annulAttemptZeroesEverythingAndRectifiesOnce() {
        final Delivery delivery = gradedDelivery();
        final IntegrityFlagEntity open = flag(delivery, delivery.openVersion(), IntegrityFlagCode.EXTERNAL_PASTE);
        final IntegrityFlagEntity low = flag(delivery, delivery.lowVersion(), IntegrityFlagCode.STATEMENT_COPIED);
        final IntegrityFlagEntity high = flag(delivery, delivery.highVersion(), IntegrityFlagCode.LEFT_EXAM);
        contact(low);

        final IntegrityResolutionResponse response = resolve(delivery, open, IntegrityResolutionAction.ANNUL_ATTEMPT,
                REASON, TEACHER);

        assertThat(response.gradeAfter()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(response.resolvedFlags()).containsExactlyInAnyOrder(open.getId(), low.getId(), high.getId());
        for (final IntegrityFlagEntity flag : List.of(open, low, high)) {
            assertThat(flags.findById(flag.getId()).orElseThrow().getStatus()).isEqualTo(IntegrityFlagStatus.CONFIRMED);
        }
        assertThat(pointsOf(delivery, delivery.openVersion())).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(pointsOf(delivery, delivery.lowVersion())).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(pointsOf(delivery, delivery.highVersion())).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(evaluation(delivery).getGrade()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(rectifications.findByEvaluationIdOrderByGradeRevisionAsc(delivery.evaluationId())).singleElement()
                .satisfies(rectification -> {
                    assertThat(rectification.getOrigin()).isEqualTo(RectificationOrigin.INTEGRITY);
                    assertThat(rectification.getGradeRevision()).isEqualTo(2);
                    assertThat(rectification.getNewGrade()).isEqualByComparingTo(BigDecimal.ZERO);
                });
        assertThat(rectifiedEvents(delivery)).hasSize(1);
    }

    @ParameterizedTest
    @EnumSource(value = IntegrityResolutionAction.class, names = {"ANNUL_ITEM", "ANNUL_ATTEMPT"})
    @DisplayName("HU116 levantamiento (D26): ajustar la nota a mano levanta la anulacion vigente, deja los ceros y guarda quien y cuando")
    void aManualTotalAdjustmentLiftsTheAnnulment(final IntegrityResolutionAction action) {
        final Delivery delivery = gradedDelivery();
        final IntegrityFlagEntity flag = flag(delivery, delivery.lowVersion(), IntegrityFlagCode.EXTERNAL_PASTE);
        resolve(delivery, flag, action, REASON, TEACHER);
        final UUID resolution = resolutions.findByFlagIdAndDeletedAtIsNull(flag.getId()).getFirst().getId();
        assertThat(teacherAttempts.review(TestOrganizations.PRIMARY, TEACHER, evaluation(delivery).getContentId(), delivery.deliveryId()).annulled())
                .isEqualTo(action == IntegrityResolutionAction.ANNUL_ATTEMPT);

        final AdjustedTotalGradeResponse response = totalAdjustments.adjustForAttempt(TestOrganizations.PRIMARY,
                TEACHER, delivery.deliveryId(), new BigDecimal("75"), "El alumno cito la fuente");

        assertThat(response.changed()).isTrue();
        assertThat(evaluation(delivery).getGrade()).isEqualByComparingTo("75.00");
        assertThat(pointsOf(delivery, delivery.lowVersion())).isEqualByComparingTo(BigDecimal.ZERO);
        final IntegrityAnnulmentLiftEntity lift = lifts.findByResolutionIdAndDeletedAtIsNull(resolution).orElseThrow();
        assertThat(lift.getLiftedBy()).isEqualTo(TEACHER);
        assertThat(lift.getLiftedAt()).isNotNull();
        assertThat(lift.getRectificationId()).isEqualTo(response.auditId());
        assertThat(teacherAttempts.review(TestOrganizations.PRIMARY, TEACHER, evaluation(delivery).getContentId(), delivery.deliveryId()).annulled())
                .isFalse();
        assertThat(flags.findById(flag.getId()).orElseThrow().getStatus()).isEqualTo(IntegrityFlagStatus.CONFIRMED);
        assertThat(resolutions.findByFlagIdAndDeletedAtIsNull(flag.getId())).singleElement()
                .satisfies(row -> assertThat(row.getAction()).isEqualTo(action));
    }

    @Test
    @DisplayName("HU116 levantamiento (D26): un ajuste a mano sin anulacion vigente no escribe levantamientos")
    void aManualAdjustmentWithoutAnnulmentWritesNoLift() {
        final Delivery delivery = gradedDelivery();

        totalAdjustments.adjustForAttempt(TestOrganizations.PRIMARY, TEACHER, delivery.deliveryId(),
                new BigDecimal("75"), "Ajuste sin anulacion");

        assertThat(evaluation(delivery).getGrade()).isEqualByComparingTo("75.00");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.integrity_annulment_lift", Integer.class)).isZero();
    }

    @Test
    @DisplayName("HU116 levantamiento (D26): corregir a mano la pregunta anulada levanta su anulacion por pregunta")
    void aManualCorrectionOfTheAnnulledQuestionLiftsItsAnnulment() {
        final Delivery delivery = gradedDelivery();
        final IntegrityFlagEntity flag = flag(delivery, delivery.lowVersion(), IntegrityFlagCode.EXTERNAL_PASTE);
        resolve(delivery, flag, IntegrityResolutionAction.ANNUL_ITEM, REASON, TEACHER);
        final UUID resolution = resolutions.findByFlagIdAndDeletedAtIsNull(flag.getId()).getFirst().getId();
        final Long lowContentItem = evaluationItems.findByEvaluationIdAndItemVersionId(delivery.evaluationId(),
                delivery.lowVersion()).getFirst().getContentItemId();

        manualGrading.updateFullScore(delivery.evaluationId(), lowContentItem, "Reconsidero la pregunta anulada", TEACHER);

        assertThat(pointsOf(delivery, delivery.lowVersion())).isNotEqualByComparingTo(BigDecimal.ZERO);
        assertThat(lifts.findByResolutionIdAndDeletedAtIsNull(resolution)).isPresent()
                .get().satisfies(lift -> assertThat(lift.getLiftedBy()).isEqualTo(TEACHER));
    }

    @Test
    @DisplayName("HU116 levantamiento (D26): corregir a mano otra pregunta no levanta la anulacion de la anulada")
    void aManualCorrectionOfAnotherQuestionDoesNotLiftTheItemAnnulment() {
        final Delivery delivery = gradedDelivery();
        final IntegrityFlagEntity flag = flag(delivery, delivery.lowVersion(), IntegrityFlagCode.EXTERNAL_PASTE);
        resolve(delivery, flag, IntegrityResolutionAction.ANNUL_ITEM, REASON, TEACHER);
        final UUID resolution = resolutions.findByFlagIdAndDeletedAtIsNull(flag.getId()).getFirst().getId();
        final Long openContentItem = evaluationItems.findByEvaluationIdAndItemVersionId(delivery.evaluationId(),
                delivery.openVersion()).getFirst().getContentItemId();

        manualGrading.updateScore(delivery.evaluationId(), openContentItem, new BigDecimal("40.00"),
                "Reconsidero la abierta", TEACHER);

        assertThat(evaluation(delivery).getGrade()).isEqualByComparingTo("70.00");
        assertThat(pointsOf(delivery, delivery.lowVersion())).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(lifts.findByResolutionIdAndDeletedAtIsNull(resolution)).isEmpty();
    }

    @Test
    @DisplayName("HU116 levantamiento (D26): corregir a mano una pregunta no levanta una anulacion del intento entero")
    void aManualCorrectionDoesNotLiftAWholeAttemptAnnulment() {
        final Delivery delivery = gradedDelivery();
        final IntegrityFlagEntity flag = flag(delivery, delivery.lowVersion(), IntegrityFlagCode.EXTERNAL_PASTE);
        resolve(delivery, flag, IntegrityResolutionAction.ANNUL_ATTEMPT, REASON, TEACHER);
        final UUID resolution = resolutions.findByFlagIdAndDeletedAtIsNull(flag.getId()).getFirst().getId();
        final Long openContentItem = evaluationItems.findByEvaluationIdAndItemVersionId(delivery.evaluationId(),
                delivery.openVersion()).getFirst().getContentItemId();

        manualGrading.updateScore(delivery.evaluationId(), openContentItem, new BigDecimal("40.00"),
                "Reconsidero la abierta", TEACHER);

        assertThat(lifts.findByResolutionIdAndDeletedAtIsNull(resolution)).isEmpty();
        assertThat(teacherAttempts.review(TestOrganizations.PRIMARY, TEACHER, evaluation(delivery).getContentId(),
                delivery.deliveryId()).annulled()).isTrue();
    }

    @Test
    @DisplayName("anular el intento con la abierta sin corregir da 409 con su codigo propio y no cambia nada")
    void annulAttemptWaitsForTheOpenAnswerCorrection() {
        final Delivery delivery = deliver(false);
        final IntegrityFlagEntity flag = flag(delivery, delivery.lowVersion(), IntegrityFlagCode.EXTERNAL_PASTE);

        assertThatThrownBy(() -> resolve(delivery, flag, IntegrityResolutionAction.ANNUL_ATTEMPT, REASON, TEACHER))
                .isInstanceOfSatisfying(TheoryException.class, error -> {
                    assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(error.code()).isEqualTo(TheoryErrorCode.THEORY_INTEGRITY_ANNUL_NEEDS_CORRECTION);
                    assertThat(error.getReason()).isEqualTo(IntegrityResolutionService.ITEM_NOT_CORRECTED);
                });
        assertThat(flags.findById(flag.getId()).orElseThrow().getStatus()).isEqualTo(IntegrityFlagStatus.OPEN);
        assertThat(rectifications.findByEvaluationIdOrderByGradeRevisionAsc(delivery.evaluationId())).isEmpty();
        assertThat(resolutions.findByFlagIdAndDeletedAtIsNull(flag.getId())).isEmpty();
    }

    @Test
    @DisplayName("HU116 CA6: una alerta ya descartada o confirmada da 409 y no cambia nada")
    void aResolvedFlagGivesConflict() {
        final Delivery delivery = gradedDelivery();
        final IntegrityFlagEntity flag = flag(delivery, delivery.lowVersion(), IntegrityFlagCode.EXTERNAL_PASTE);
        resolve(delivery, flag, IntegrityResolutionAction.DISMISS, null, TEACHER);

        assertThatThrownBy(() -> resolve(delivery, flag, IntegrityResolutionAction.ANNUL_ITEM, REASON, TEACHER))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode())
                        .isEqualTo(HttpStatus.CONFLICT));
        assertThat(evaluation(delivery).getGrade()).isEqualByComparingTo(EIGHTY);
        assertThat(rectifications.findByEvaluationIdOrderByGradeRevisionAsc(delivery.evaluationId())).isEmpty();
    }

    @Test
    @DisplayName("HU116 CA6: anular sin motivo, con motivo corto o demasiado largo, o sin decision da 400")
    void annulNeedsAValidReason() {
        final Delivery delivery = gradedDelivery();
        final IntegrityFlagEntity flag = flag(delivery, delivery.lowVersion(), IntegrityFlagCode.EXTERNAL_PASTE);

        assertBadRequest(() -> resolve(delivery, flag, IntegrityResolutionAction.ANNUL_ITEM, null, TEACHER),
                "reason: integrity.reason.required");
        assertBadRequest(() -> resolve(delivery, flag, IntegrityResolutionAction.ANNUL_ITEM,
                "x".repeat(MIN_ANNUL_REASON - 1), TEACHER), "reason: integrity.reason.required");
        assertBadRequest(() -> resolve(delivery, flag, IntegrityResolutionAction.ANNUL_ATTEMPT,
                "x".repeat(TOO_LONG_REASON), TEACHER), "reason: integrity.reason.too_long");
        assertBadRequest(() -> resolve(delivery, flag, null, REASON, TEACHER), "action: integrity.action.required");
        assertThat(flags.findById(flag.getId()).orElseThrow().getStatus()).isEqualTo(IntegrityFlagStatus.OPEN);
        assertThat(evaluation(delivery).getGrade()).isEqualByComparingTo(EIGHTY);
    }

    @Test
    @DisplayName("A7 / HU116 CA6: quien no es del curso recibe 404, como ante una evaluacion inexistente")
    void onlyCourseCorrectorCanResolve() {
        final Delivery delivery = gradedDelivery();
        final IntegrityFlagEntity flag = flag(delivery, delivery.lowVersion(), IntegrityFlagCode.EXTERNAL_PASTE);

        assertThatThrownBy(() -> resolve(delivery, flag, IntegrityResolutionAction.DISMISS, null, OTHER_TEACHER))
                .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode())
                        .isEqualTo(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> service.resolve(TestOrganizations.PRIMARY, UUID.randomUUID(), flag.getId(), TEACHER,
                new IntegrityResolutionRequest(IntegrityResolutionAction.DISMISS, null)))
                .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode())
                        .isEqualTo(HttpStatus.NOT_FOUND));
        assertThat(flags.findById(flag.getId()).orElseThrow().getStatus()).isEqualTo(IntegrityFlagStatus.OPEN);

        assertThatThrownBy(() -> service.resolve(TestOrganizations.PRIMARY, delivery.evaluationId(), flag.getId(), ADMIN,
                new IntegrityResolutionRequest(IntegrityResolutionAction.DISMISS, null)))
                .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode())
                        .isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    @DisplayName("HU116 CA3 (atomicidad): si falla la rectificacion no queda alerta resuelta, pregunta anulada ni asiento")
    void aFailedRectificationLeavesNothingBehind() {
        final Delivery delivery = gradedDelivery();
        final IntegrityFlagEntity flag = flag(delivery, delivery.lowVersion(), IntegrityFlagCode.EXTERNAL_PASTE);
        doThrow(new IllegalStateException("falla de la outbox")).when(eventWriter).writeGradeRectified(any(), any());

        assertThatThrownBy(() -> resolve(delivery, flag, IntegrityResolutionAction.ANNUL_ITEM, REASON, TEACHER))
                .isInstanceOf(IllegalStateException.class);

        assertThat(flags.findById(flag.getId()).orElseThrow().getStatus()).isEqualTo(IntegrityFlagStatus.OPEN);
        assertThat(pointsOf(delivery, delivery.lowVersion())).isEqualByComparingTo(TWENTY);
        assertThat(evaluation(delivery).getGrade()).isEqualByComparingTo(EIGHTY);
        assertThat(evaluation(delivery).getGradeRevision()).isEqualTo(1);
        assertThat(rectifications.findByEvaluationIdOrderByGradeRevisionAsc(delivery.evaluationId())).isEmpty();
        assertThat(resolutions.findByFlagIdAndDeletedAtIsNull(flag.getId())).isEmpty();
    }

    private void assertBadRequest(final Runnable call, final String reason) {
        assertThatThrownBy(call::run).isInstanceOf(ResponseStatusException.class).satisfies(error -> {
            final ResponseStatusException status = (ResponseStatusException) error;
            assertThat(status.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(status.getReason()).isEqualTo(reason);
        });
    }

    private IntegrityResolutionResponse resolve(final Delivery delivery, final IntegrityFlagEntity flag,
                                                final IntegrityResolutionAction action, final String reason,
                                                final String actor) {
        return service.resolve(TestOrganizations.PRIMARY, delivery.evaluationId(), flag.getId(), actor,
                new IntegrityResolutionRequest(action, reason));
    }

    private IntegrityFlagEntity flag(final Delivery delivery, final Long versionId, final IntegrityFlagCode code) {
        return flags.saveAndFlush(new IntegrityFlagEntity(UUID.randomUUID(), delivery.deliveryId(),
                delivery.evaluationId(), versionId, code, "{}", NOW));
    }

    private void contact(final IntegrityFlagEntity flag) {
        final IntegrityFlagEntity stored = flags.findById(flag.getId()).orElseThrow();
        stored.setStatus(IntegrityFlagStatus.CONTACTED);
        flags.saveAndFlush(stored);
    }

    private EvaluationEntity evaluation(final Delivery delivery) {
        return evaluations.findById(delivery.evaluationId()).orElseThrow();
    }

    private BigDecimal pointsOf(final Delivery delivery, final Long versionId) {
        final List<EvaluationItemEntity> detail = evaluationItems.findByEvaluationIdAndItemVersionId(
                delivery.evaluationId(), versionId);
        assertThat(detail).hasSize(1);
        return detail.getFirst().getPointsObtained();
    }

    private List<OutboxEventEntity> rectifiedEvents(final Delivery delivery) {
        return outbox.findByAggregateTypeAndAggregateId("EVALUATION", delivery.evaluationId().toString()).stream()
                .filter(event -> RECTIFIED.equals(event.getEventType())).toList();
    }

    // Una entrega diferida ya calificada: la abierta corregida en 30 y dos verdadero o falso (20 y 30) bien respondidas.
    private Delivery gradedDelivery() {
        return deliver(true);
    }

    /** Una entrega con la abierta corregida (correctOpen) o todavia pendiente de un profesor. */
    private Delivery deliver(final boolean correctOpen) {
        final ItemVersionEntity open = version(ItemType.OPEN_ANSWER, "{\"instructions\":\"Maximo 10 lineas\"}", "{}");
        final ItemVersionEntity low = version(ItemType.TRUE_FALSE, "{}", "{\"correct_value\":false}");
        final ItemVersionEntity high = version(ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}");
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), TEACHER, NOW);
        content.setCorrection(CorrectionMode.DEFERRED);
        content.setTotalPoints(new BigDecimal("100.00"));
        content.addItem(open, 1, new BigDecimal("50.00"));
        content.addItem(low, 2, new BigDecimal("20.00"));
        content.addItem(high, 3, new BigDecimal("30.00"));
        final UUID contentId = contents.saveAndFlush(content).getId();

        final UUID deliveryId = UUID.randomUUID();
        drafts.saveAndFlush(DraftAttemptEntity.builder().correctionDeadlineHours(72)
                .deliveryId(deliveryId)
                .contentId(contentId)
                .studentId(STUDENT)
                .presentedVersions(List.of(open.getId(), low.getId(), high.getId()).toString())
                .answers("[{\"item_version_id\":" + open.getId() + ",\"response\":{\"answer\":\"herencia\"}},"
                        + "{\"item_version_id\":" + low.getId() + ",\"response\":{\"value\":false}},"
                        + "{\"item_version_id\":" + high.getId() + ",\"response\":{\"value\":true}}]")
                .closed(false)
                .createdAt(NOW)
                .updatedAt(NOW)
                .build());
        evaluationService.dispatch(new ClosureDispatchRequest(deliveryId, null, new ContentBindingDto(contentId, 1)));
        if (correctOpen) {
            queue.settle(TEACHER, correctionOf(deliveryId), new BigDecimal("30.00"), "primera nota");
        }
        final UUID evaluationId = evaluations.findByDeliveryId(deliveryId).orElseThrow().getId();
        return new Delivery(deliveryId, evaluationId, open.getId(), low.getId(), high.getId());
    }

    // El id anonimo de la respuesta abierta: corregida ya no esta en la cola, asi que se busca en la base.
    private UUID correctionOf(final UUID deliveryId) {
        try (Connection owner = MigratedPostgres.asOwner();
             Statement statement = owner.createStatement();
             ResultSet row = statement.executeQuery("SELECT mc.id FROM teoricos.manual_correction mc "
                     + "JOIN teoricos.evaluation_item ei ON ei.id = mc.evaluation_item_id "
                     + "JOIN teoricos.evaluation e ON e.id = ei.evaluation_id "
                     + "WHERE e.delivery_id = '" + deliveryId + "'")) {
            assertThat(row.next()).isTrue();
            return UUID.fromString(row.getString(1));
        } catch (SQLException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private ItemVersionEntity version(final ItemType type, final String payload, final String criterion) {
        final ItemEntity entity = new ItemEntity(TestOrganizations.PRIMARY, "teacher", NOW);
        entity.addVersion("Pregunta de integridad", type, payload, criterion, NOW);
        return items.saveAndFlush(entity).getVersions().getFirst();
    }

    /**
     * La entrega de la prueba.
     *
     * @param deliveryId   el intento del motor
     * @param evaluationId la evaluacion
     * @param openVersion  la pregunta abierta (50 puntos)
     * @param lowVersion   el verdadero o falso de 20 puntos
     * @param highVersion  el verdadero o falso de 30 puntos
     */
    private record Delivery(UUID deliveryId, UUID evaluationId, Long openVersion, Long lowVersion, Long highVersion) {
    }
}
