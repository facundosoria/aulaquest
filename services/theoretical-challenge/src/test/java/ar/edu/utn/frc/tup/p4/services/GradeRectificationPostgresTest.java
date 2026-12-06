package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.attempts.AttemptCorrectionResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.GradeRectificationResponse;
import ar.edu.utn.frc.tup.p4.dtos.hu16.ClosureDispatchRequest;
import ar.edu.utn.frc.tup.p4.dtos.hu16.ContentBindingDto;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.CorrectionReasons;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.RectificationOrigin;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradeRectificationRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.security.OwnershipDeniedException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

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

/**
 * HU54 contra el esquema real migrado por Flyway (contrato G04-Motor v0.4): un profesor cambia una
 * pregunta abierta de una entrega cuya nota ya tiene el motor. La nota, la revision, el asiento y
 * {@code CHALLENGE_GRADE_RECTIFIED} se confirman juntos o no se confirma nada.
 */
@EnabledIfDockerAvailable
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class GradeRectificationPostgresTest {

    private static final Instant NOW = Instant.parse("2026-10-19T12:00:00Z");
    private static final String TEACHER = "prof-1";
    private static final String STUDENT = "student-1";
    private static final String RECTIFIED = "CHALLENGE_GRADE_RECTIFIED";

    @Autowired private EvaluationService evaluationService;
    @Autowired private ManualCorrectionService queue;
    @Autowired private GradeRevisionService revisions;
    @Autowired private ContentRepository contents;
    @Autowired private ItemRepository items;
    @Autowired private DraftAttemptRepository drafts;
    @Autowired private EvaluationRepository evaluations;
    @Autowired private GradeRectificationRepository rectifications;
    @Autowired private OutboxEventRepository outbox;
    @Autowired private PlatformTransactionManager transactions;
    @Autowired private JsonMapper mapper;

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
        // Contexto propio y sin concurrencia: pocas conexiones, para no agotar las del contenedor compartido.
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "2");
    }

    @AfterEach
    void cleanup() throws SQLException {
        try (Connection owner = MigratedPostgres.asOwner();
             Statement statement = owner.createStatement()) {
            statement.execute("DELETE FROM teoricos.correction_history");
            statement.execute("DELETE FROM teoricos.manual_correction");
            statement.execute("DELETE FROM teoricos.outbox_event");
            statement.execute("DELETE FROM teoricos.grade_rectification");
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

    @Test
    @DisplayName("HU54 CA2 (contrato v0.4 §4.3): el profesor cambia una nota final y se rectifica de punta a punta")
    void aTeacherChangeRectifiesTheGradeEndToEnd() {
        final UUID deliveryId = gradedDelivery("30.00");
        final UUID correctionId = correctionOf(deliveryId);

        queue.settle(TEACHER, correctionId, new BigDecimal("45.00"), "Se contemplo el punto 3");

        final EvaluationEntity evaluation = evaluations.findByDeliveryId(deliveryId).orElseThrow();
        assertThat(evaluation.getGrade()).isEqualByComparingTo("95.00");
        assertThat(evaluation.getGradeRevision()).isEqualTo(2);

        final JsonNode payload = rectifiedEvent(evaluation).path("payload");
        assertThat(payload.path("attempt_id").asText()).isEqualTo(deliveryId.toString());
        assertThat(payload.path("grade_revision").asInt()).isEqualTo(2);
        assertThat(payload.path("previous_quality").decimalValue()).isEqualByComparingTo("80.00");
        assertThat(payload.path("quality").decimalValue()).isEqualByComparingTo("95.00");
        assertThat(payload.path("reason").asText()).isEqualTo("Se contemplo el punto 3");
        assertThat(payload.path("performed_by_user_id").asText()).isEqualTo(TEACHER);

        final AttemptCorrectionResponse snapshot = evaluationService.correction(deliveryId);
        assertThat(snapshot.quality()).isEqualByComparingTo("95.00");
        assertThat(snapshot.gradeRevision()).isEqualTo(2);
        assertThat(snapshot.auditId().toString()).isEqualTo(payload.path("audit_id").asText());
        assertThat(snapshot.reason()).isEqualTo("Se contemplo el punto 3");
        assertThat(snapshot.performedByUserId()).isEqualTo(TEACHER);
        assertThat(snapshot.rectifiedAt()).isNotNull();

        assertThat(evaluationService.result(STUDENT, deliveryId).rectifiedAt()).isEqualTo(snapshot.rectifiedAt());

        final List<GradeRectificationResponse> history = queue.rectifications(TEACHER, false, correctionId);
        assertThat(history).singleElement().satisfies(row -> {
            assertThat(row.auditId()).isEqualTo(snapshot.auditId());
            assertThat(row.origin()).isEqualTo(RectificationOrigin.MANUAL_UPDATE);
            assertThat(row.previousGrade()).isEqualByComparingTo("80.00");
            assertThat(row.newGrade()).isEqualByComparingTo("95.00");
        });
    }

    @Test
    @DisplayName("D-J: cambiar una nota final sin motivo usa el texto estandar en rectificacion y evento")
    void aManualFinalGradeChangeWithoutReasonUsesTheStandardReason() throws SQLException {
        final UUID deliveryId = gradedDelivery("30.00");
        final UUID correctionId = correctionOf(deliveryId);

        queue.settle(TEACHER, correctionId, new BigDecimal("45.00"), null);

        final EvaluationEntity evaluation = evaluations.findByDeliveryId(deliveryId).orElseThrow();
        final JsonNode payload = rectifiedEvent(evaluation).path("payload");
        final UUID evaluationId = evaluation.getId();
        assertThat(rectifications.findByEvaluationIdOrderByGradeRevisionAsc(evaluationId))
                .singleElement().satisfies(row -> assertThat(row.getReason())
                        .isEqualTo(CorrectionReasons.DEFAULT_MANUAL_REASON));
        assertThat(payload.path("reason").asText())
                .isEqualTo(CorrectionReasons.DEFAULT_MANUAL_REASON);

        try (Connection owner = MigratedPostgres.asOwner();
             Statement statement = owner.createStatement();
             ResultSet row = statement.executeQuery("SELECT reason FROM teoricos.correction_history "
                     + "WHERE manual_correction_id = '" + correctionId + "' ORDER BY created_at DESC LIMIT 1")) {
            assertThat(row.next()).isTrue();
            assertThat(row.getString(1)).isNull();
        }
    }

    @Test
    @DisplayName("HU54 (contrato v0.4 §5.3): sin rectificaciones el snapshot es la revision 1, sin datos de auditoria")
    void theFirstGradeIsRevisionOne() {
        final UUID deliveryId = gradedDelivery("30.00");

        final AttemptCorrectionResponse snapshot = evaluationService.correction(deliveryId);

        assertThat(snapshot.gradeRevision()).isEqualTo(1);
        assertThat(snapshot.auditId()).isNull();
        assertThat(snapshot.rectifiedAt()).isNull();
        assertThat(snapshot.reason()).isNull();
        assertThat(snapshot.performedByUserId()).isNull();
        assertThat(evaluationService.result(STUDENT, deliveryId).rectifiedAt()).isNull();
    }

    @Test
    @DisplayName("HU54 / HU34: el historial de rectificaciones lo ve el profesor del contenido o un ADMIN, nadie mas")
    void onlyTheContentTeacherOrAnAdminSeesTheRectifications() {
        final UUID deliveryId = gradedDelivery("30.00");
        final UUID correctionId = correctionOf(deliveryId);
        queue.settle(TEACHER, correctionId, new BigDecimal("45.00"), "Se contemplo el punto 3");

        assertThat(queue.rectifications("admin-1", true, correctionId)).hasSize(1);
        assertThatThrownBy(() -> queue.rectifications("prof-2", false, correctionId))
                .isInstanceOf(OwnershipDeniedException.class);
    }

    @Test
    @DisplayName("HU54 (contrato v0.4 §4.2): un rollback no deja nota, asiento ni evento sueltos")
    void aRollbackLeavesNothingBehind() {
        final UUID deliveryId = gradedDelivery("30.00");
        final UUID evaluationId = evaluations.findByDeliveryId(deliveryId).orElseThrow().getId();
        final long eventsBefore = outbox.count();

        assertThatThrownBy(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
            final EvaluationEntity locked = evaluations.lockById(evaluationId).orElseThrow();
            revisions.confirm(locked, new GradeRevisionService.GradeChange(new BigDecimal("10.00"),
                    RectificationOrigin.RECALCULATION, "Cambio de criterio", TEACHER, UUID.randomUUID()));
            throw new IllegalStateException("falla despues de confirmar");
        })).isInstanceOf(IllegalStateException.class);

        final EvaluationEntity evaluation = evaluations.findById(evaluationId).orElseThrow();
        assertThat(evaluation.getGrade()).isEqualByComparingTo("80.00");
        assertThat(evaluation.getGradeRevision()).isEqualTo(1);
        assertThat(rectifications.findByEvaluationIdOrderByGradeRevisionAsc(evaluationId)).isEmpty();
        assertThat(outbox.count()).isEqualTo(eventsBefore);
    }

    @Test
    @DisplayName("HU54: confirmar fuera de la transaccion del llamador falla, para no separar nota y detalle")
    void confirmRequiresTheCallerTransaction() {
        final UUID deliveryId = gradedDelivery("30.00");
        final EvaluationEntity evaluation = evaluations.findByDeliveryId(deliveryId).orElseThrow();

        assertThatThrownBy(() -> revisions.confirm(evaluation, new GradeRevisionService.GradeChange(
                new BigDecimal("10.00"), RectificationOrigin.RECALCULATION, "Cambio de criterio", TEACHER, null)))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    @DisplayName("HU54: la base no admite dos asientos con la misma revision de una evaluacion")
    void theDatabaseRejectsTwoRowsForTheSameRevision() throws SQLException {
        final UUID deliveryId = gradedDelivery("30.00");
        queue.settle(TEACHER, correctionOf(deliveryId), new BigDecimal("45.00"), "Se contemplo el punto 3");
        final UUID evaluationId = evaluations.findByDeliveryId(deliveryId).orElseThrow().getId();

        try (Connection owner = MigratedPostgres.asOwner();
             Statement statement = owner.createStatement()) {
            assertThatThrownBy(() -> statement.execute("INSERT INTO teoricos.grade_rectification (id, evaluation_id, "
                    + "grade_revision, previous_grade, new_grade, origin, reason, actor_id, items_snapshot, rectified_at) "
                    + "VALUES ('" + UUID.randomUUID() + "', '" + evaluationId + "', 2, 80, 70, 'MANUAL_UPDATE', "
                    + "'duplicado', 'prof-1', '[]', now())"))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("uq_grade_rectification_revision");
        }
    }

    // Una entrega diferida corregida: la abierta con estos puntos y la objetiva correcta (50).
    private UUID gradedDelivery(final String openPoints) {
        final ItemVersionEntity open = version(ItemType.OPEN_ANSWER, "{\"instructions\":\"Maximo 10 lineas\"}", "{}");
        final ItemVersionEntity objective = version(ItemType.TRUE_FALSE, "{}", "{\"correct_value\":false}");
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), TEACHER, NOW);
        content.setCorrection(CorrectionMode.DEFERRED);
        content.setTotalPoints(new BigDecimal("100.00"));
        content.addItem(open, 1, new BigDecimal("50.00"));
        content.addItem(objective, 2, new BigDecimal("50.00"));
        final UUID contentId = contents.saveAndFlush(content).getId();

        final UUID deliveryId = UUID.randomUUID();
        drafts.saveAndFlush(DraftAttemptEntity.builder().correctionDeadlineHours(72)
                .deliveryId(deliveryId)
                .contentId(contentId)
                .studentId(STUDENT)
                .presentedVersions(List.of(open.getId(), objective.getId()).toString())
                .answers("[{\"item_version_id\":" + open.getId() + ",\"response\":{\"answer\":\"herencia\"}},"
                        + "{\"item_version_id\":" + objective.getId() + ",\"response\":{\"value\":false}}]")
                .closed(false)
                .createdAt(NOW)
                .updatedAt(NOW)
                .build());
        evaluationService.dispatch(new ClosureDispatchRequest(deliveryId, null, new ContentBindingDto(contentId, 1)));
        queue.settle(TEACHER, correctionOf(deliveryId), new BigDecimal(openPoints), "primera nota");
        return deliveryId;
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

    private JsonNode rectifiedEvent(final EvaluationEntity evaluation) {
        final OutboxEventEntity row = outbox.findByAggregateTypeAndAggregateId("EVALUATION", evaluation.getId().toString())
                .stream().filter(event -> RECTIFIED.equals(event.getEventType())).findFirst().orElseThrow();
        assertThat(row.getStatus()).isEqualTo(OutboxEventEntity.STATUS_PENDING);
        return mapper.readTree(row.getPayload());
    }

    private ItemVersionEntity version(final ItemType type, final String payload, final String criterion) {
        final ItemEntity entity = new ItemEntity(TestOrganizations.PRIMARY, "teacher", NOW);
        entity.addVersion("Explique la herencia", type, payload, criterion, NOW);
        return items.saveAndFlush(entity).getVersions().getFirst();
    }
}
