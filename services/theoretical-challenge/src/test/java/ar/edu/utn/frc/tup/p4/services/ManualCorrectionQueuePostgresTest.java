package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.corrections.PendingCorrectionResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.SettledCorrectionResponse;
import ar.edu.utn.frc.tup.p4.dtos.hu16.ClosureDispatchRequest;
import ar.edu.utn.frc.tup.p4.dtos.hu16.ContentBindingDto;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.CorrectionHistoryEntity;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.dtos.corrections.AdjustedTotalGradeResponse;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.GradeRectificationEntity;
import ar.edu.utn.frc.tup.p4.models.CorrectionReasons;
import ar.edu.utn.frc.tup.p4.models.RectificationOrigin;
import ar.edu.utn.frc.tup.p4.repositories.GradeRectificationRepository;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.IntegrityFlagEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.IntegrityFlagCode;
import ar.edu.utn.frc.tup.p4.models.IntegrityFlagStatus;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.CorrectionHistoryRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.IntegrityFlagRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;
import tools.jackson.databind.json.JsonMapper;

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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * HU36 y HU56 contra el esquema real migrado por Flyway en PostgreSQL: el cierre de una entrega
 * diferida encola sus preguntas abiertas, la cola de cada profesor trae solo lo suyo sin ningun dato
 * del alumno, y corregir la ultima abierta calcula la nota del desafio y escribe el evento, una sola vez
 * aun con dos correcciones simultaneas.
 */
@EnabledIfDockerAvailable
@SpringBootTest
class ManualCorrectionQueuePostgresTest {

    /** Índice en la lista sembrada de la pregunta objetiva, distinta de la pregunta abierta. */
    private static final int SECOND_QUESTION_INDEX = 1;
    /** Alertas activas esperadas para una pregunta. */
    private static final long EXPECTED_ACTIVE_QUESTION_FLAGS = 2L;
    private static final Instant NOW = Instant.parse("2026-10-03T12:00:00Z");

    /** Las diez respuestas del escenario 1 de HU56. */
    private static final int TEN = 10;

    /** Los pendientes con los que HU36 pide medir el listado. */
    private static final int PERFORMANCE_PENDING = 200;

    /** El limite del p95 que pide HU36, en milisegundos. */
    private static final long P95_LIMIT_MILLIS = 500;

    /** Pedidos que no se miden, para que la primera consulta no pague la preparacion. */
    private static final int PERFORMANCE_WARMUP = 5;

    /** Pedidos medidos para sacar el p95. */
    private static final int PERFORMANCE_SAMPLES = 40;

    @Autowired private EvaluationService closure;
    @Autowired private ManualCorrectionService queue;
    @Autowired private GradedCorrectionQueue graded;
    @Autowired private ContentRepository contents;
    @Autowired private ItemRepository items;
    @Autowired private DraftAttemptRepository drafts;
    @Autowired private EvaluationRepository evaluations;
    @Autowired private IntegrityFlagRepository integrityFlags;
    @Autowired private EvaluationItemRepository evaluationItems;
    @Autowired private CorrectionHistoryRepository historyRepository;
    @Autowired private OutboxEventRepository outbox;
    @Autowired private JsonMapper mapper;
    @Autowired private ManualGradingService manualGrading;
    @Autowired private TotalGradeAdjustmentService totalAdjustments;
    @Autowired private GradeRectificationRepository rectifications;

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
            statement.execute("DELETE FROM teoricos.correction_history");
            statement.execute("DELETE FROM teoricos.manual_correction");
            statement.execute("DELETE FROM teoricos.outbox_event");
            statement.execute("DELETE FROM teoricos.grade_rectification");
            statement.execute("DELETE FROM teoricos.integrity_flag");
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
    @DisplayName("CA1 / Escenario 1 - cada profesor ve solo lo de sus contenidos, de la mas antigua a la mas nueva")
    void eachTeacherSeesOnlyOwnContentOldestFirst() {
        final Seeded first = seed("prof-1", "primera");
        final Seeded second = seed("prof-1", "segunda");
        final Seeded other = seed("prof-2", "ajena");

        close(first);
        close(other);
        close(second);

        final List<PendingCorrectionResponse> mine = queue.pending(TestOrganizations.PRIMARY, "prof-1");
        assertThat(mine).extracting(PendingCorrectionResponse::answer).containsExactly("primera", "segunda");
        assertThat(mine).extracting(PendingCorrectionResponse::contentId)
                .containsExactly(first.contentId(), second.contentId());
        assertThat(mine).allSatisfy(item -> {
            assertThat(item.statement()).isEqualTo("Explique la herencia");
            assertThat(item.points()).isEqualByComparingTo("50.00");
        });
        assertThat(queue.pending(TestOrganizations.PRIMARY, "prof-2")).extracting(PendingCorrectionResponse::answer).containsExactly("ajena");
        assertThat(queue.pending(TestOrganizations.PRIMARY, "prof-3")).isEmpty();
    }

    @Test
    @DisplayName("HU112 CA3: la cola y su conteo de otra organizacion no muestran lo del mismo id de profesor en la organizacion primaria")
    void theQueueOfAnotherOrganizationIsEmptyForTheSameTeacherId() {
        close(seed("prof-1", "in the primary organization"));

        assertThat(queue.pending(TestOrganizations.PRIMARY, "prof-1")).hasSize(1);
        assertThat(queue.pending(TestOrganizations.OTHER, "prof-1")).isEmpty();
        assertThat(queue.pendingByContent(TestOrganizations.PRIMARY, "prof-1")).hasSize(1);
        assertThat(queue.pendingByContent(TestOrganizations.OTHER, "prof-1")).isEmpty();
    }

    @Test
    @DisplayName("HU123 - con include_graded la cola trae tambien las ya corregidas, en su lugar, con su nota y su devolucion")
    void theQueueWithGradedKeepsTheGradedAnswersInTheirPlace() {
        final Seeded seeded = seedTwoOpen("prof-1");
        close(seeded);
        // Las dos entran a la cola en el mismo instante: el orden lo da el desempate por id, no la siembra.
        final List<UUID> order = queue.pending(TestOrganizations.PRIMARY, "prof-1").stream().map(PendingCorrectionResponse::correctionId).toList();
        queue.settle("prof-1", order.get(0), new BigDecimal("30"), null, "Bien explicado");

        assertThat(queue.pending(TestOrganizations.PRIMARY, "prof-1")).extracting(PendingCorrectionResponse::correctionId)
                .containsExactly(order.get(1));
        final List<PendingCorrectionResponse> withGraded = graded.pendingWithGraded(TestOrganizations.PRIMARY, "prof-1");
        assertThat(withGraded).extracting(PendingCorrectionResponse::correctionId).containsExactlyElementsOf(order);
        // La pregunta vale 50 en el contenido: la nota viaja en esa unidad, como points y el POST, no como porcentaje.
        assertThat(withGraded.get(0).currentScore()).isEqualByComparingTo("30.00");
        assertThat(withGraded.get(0).teacherFeedback()).isEqualTo("Bien explicado");
        assertThat(withGraded.get(1).currentScore()).isNull();
        assertThat(withGraded.get(1).teacherFeedback()).isNull();
    }

    @Test
    @DisplayName("HU123 - una vez corregido todo el contenido, sus corregidas ya no vuelven: la cola es de lo pendiente")
    void aFullyGradedContentLeavesTheQueueWithGraded() {
        final Seeded seeded = seed("prof-1", "unica");
        close(seeded);
        queue.settle("prof-1", queue.pending(TestOrganizations.PRIMARY, "prof-1").getFirst().correctionId(), new BigDecimal("40"));

        assertThat(graded.pendingWithGraded(TestOrganizations.PRIMARY, "prof-1")).isEmpty();
    }

    @Test
    @DisplayName("HU123 / HU56 - las corregidas de otro profesor no aparecen")
    void theGradedOnesOfAnotherTeacherDoNotShow() {
        final Seeded seeded = seedTwoOpen("prof-2");
        close(seeded);
        queue.settle("prof-2", queue.pending(TestOrganizations.PRIMARY, "prof-2").getFirst().correctionId(), new BigDecimal("30"));

        assertThat(graded.pendingWithGraded(TestOrganizations.PRIMARY, "prof-1")).isEmpty();
        assertThat(graded.pendingWithGraded(TestOrganizations.PRIMARY, "prof-2")).hasSize(2);
    }

    @Test
    @DisplayName("HU123 - la cola y el conteo traen el desafio de cada contenido, para agruparla por su nombre")
    void theQueueAndTheCountCarryTheChallengeOfEachContent() {
        final Seeded seeded = seed("prof-1", "primera");
        close(seeded);
        final UUID challengeId = contents.findById(seeded.contentId()).orElseThrow().getChallengeId();

        assertThat(queue.pending(TestOrganizations.PRIMARY, "prof-1")).singleElement()
                .satisfies(item -> assertThat(item.challengeId()).isEqualTo(challengeId));
        assertThat(queue.pendingByContent(TestOrganizations.PRIMARY, "prof-1")).singleElement()
                .satisfies(count -> assertThat(count.challengeId()).isEqualTo(challengeId));
    }

    @Test
    @DisplayName("HU115 CA cola: PostgreSQL cuenta solo OPEN y CONTACTED de la pregunta pendiente")
    void queueCountsOnlyActiveFlagsForThatQuestionInPostgres() {
        final Seeded seeded = seed("prof-1", "respuesta con alertas");
        close(seeded);
        final UUID evaluationId = evaluations.findByDeliveryId(seeded.deliveryId()).orElseThrow().getId();
        final Long openQuestion = seeded.versions().getFirst();
        final Long otherQuestion = seeded.versions().get(SECOND_QUESTION_INDEX);
        final IntegrityFlagEntity openFlag = integrityFlag(seeded.deliveryId(), evaluationId, openQuestion,
                IntegrityFlagCode.EXTERNAL_PASTE);
        final IntegrityFlagEntity contactedFlag = integrityFlag(seeded.deliveryId(), evaluationId, openQuestion,
                IntegrityFlagCode.INSERTION_BURST);
        contactedFlag.setStatus(IntegrityFlagStatus.CONTACTED);
        final IntegrityFlagEntity dismissedFlag = integrityFlag(seeded.deliveryId(), evaluationId, openQuestion,
                IntegrityFlagCode.LEFT_EXAM);
        dismissedFlag.setStatus(IntegrityFlagStatus.DISMISSED);
        final IntegrityFlagEntity otherQuestionFlag = integrityFlag(seeded.deliveryId(), evaluationId, otherQuestion,
                IntegrityFlagCode.ANSWER_AFTER_LEAVING);
        integrityFlags.saveAllAndFlush(List.of(openFlag, contactedFlag, dismissedFlag, otherQuestionFlag));

        assertThat(queue.pending(TestOrganizations.PRIMARY, "prof-1")).singleElement()
                .extracting(PendingCorrectionResponse::integrityFlags)
                .isEqualTo(EXPECTED_ACTIVE_QUESTION_FLAGS);
    }

    /** Construye una alerta persistible para ejercitar el conteo de la consulta de la cola. */
    private static IntegrityFlagEntity integrityFlag(final UUID deliveryId, final UUID evaluationId,
                                                      final Long versionId, final IntegrityFlagCode code) {
        return new IntegrityFlagEntity(UUID.randomUUID(), deliveryId, evaluationId, versionId, code, "{}", NOW);
    }

    @Test
    @DisplayName("D25 - la cola lleva el student_id de la entrega, pero nunca el intento ni el id de la entrega")
    void theQueueJsonCarriesTheStudentButNeverTheAttempt() throws Exception {
        final Seeded seeded = seed("prof-1", "secreta");
        close(seeded);

        final String json = mapper.writeValueAsString(queue.pending(TestOrganizations.PRIMARY, "prof-1"))
                + mapper.writeValueAsString(queue.pendingByContent(TestOrganizations.PRIMARY, "prof-1"));

        assertThat(json).contains("secreta")
                .contains("\"student_id\":\"student-secreta\"")
                .doesNotContain(seeded.deliveryId().toString())
                .doesNotContainIgnoringCase("attemptId").doesNotContainIgnoringCase("attempt_id");
    }

    @Test
    @DisplayName("D25 - diez respuestas pendientes llegan a la cola cada una con el student_id de su entrega, sin el id de la entrega")
    void tenPendingAnswersArriveWithTheirOwnStudent() throws Exception {
        final Seeded content = seed("prof-1", "respuesta-0");
        close(content);
        final List<UUID> deliveries = new ArrayList<>(List.of(content.deliveryId()));
        for (int i = 1; i < TEN; i++) {
            final UUID delivery = draft(content, "student-" + i, "respuesta-" + i);
            closeDelivery(content.contentId(), delivery);
            deliveries.add(delivery);
        }

        final List<PendingCorrectionResponse> pending = queue.pending(TestOrganizations.PRIMARY, "prof-1");
        final String json = mapper.writeValueAsString(pending);

        assertThat(pending).hasSize(TEN);
        assertThat(pending).extracting(PendingCorrectionResponse::studentId)
                .containsExactlyInAnyOrder("student-respuesta-0", "student-1", "student-2", "student-3", "student-4",
                        "student-5", "student-6", "student-7", "student-8", "student-9");
        for (final UUID delivery : deliveries) {
            assertThat(json).doesNotContain(delivery.toString());
        }
    }

    @Test
    @DisplayName("CA1 / HU20 - lo de un contenido o una evaluacion dados de baja no aparece en la cola ni en el conteo")
    void loggedOutContentAndEvaluationLeaveTheQueue() throws SQLException {
        final Seeded kept = seed("prof-1", "vigente");
        final Seeded withoutContent = seed("prof-1", "contenido-de-baja");
        final Seeded withoutEvaluation = seed("prof-1", "evaluacion-de-baja");
        close(kept);
        close(withoutContent);
        close(withoutEvaluation);

        try (Connection owner = MigratedPostgres.asOwner();
             Statement statement = owner.createStatement()) {
            statement.execute("UPDATE teoricos.contents SET deleted_at = now() WHERE id = '"
                    + withoutContent.contentId() + "'");
            statement.execute("UPDATE teoricos.evaluation SET deleted_at = now() WHERE delivery_id = '"
                    + withoutEvaluation.deliveryId() + "'");
        }

        assertThat(queue.pending(TestOrganizations.PRIMARY, "prof-1")).extracting(PendingCorrectionResponse::answer).containsExactly("vigente");
        assertThat(queue.pendingByContent(TestOrganizations.PRIMARY, "prof-1")).singleElement()
                .satisfies(count -> assertThat(count.contentId()).isEqualTo(kept.contentId()));
    }

    @Test
    @DisplayName("CA1 / Performance - con 200 pendientes el p95 del listado queda por debajo de 500 ms")
    void theP95OfTheQueueWithTwoHundredPendingIsUnderTheLimit() {
        final Seeded content = seed("prof-perf", "respuesta-0");
        close(content);
        for (int i = 1; i < PERFORMANCE_PENDING; i++) {
            closeDelivery(content.contentId(), draft(content, "student-" + i, "respuesta-" + i));
        }
        assertThat(queue.pending(TestOrganizations.PRIMARY, "prof-perf")).hasSize(PERFORMANCE_PENDING);

        for (int i = 0; i < PERFORMANCE_WARMUP; i++) {
            queue.pending(TestOrganizations.PRIMARY, "prof-perf");
        }
        final List<Long> millis = new ArrayList<>();
        for (int i = 0; i < PERFORMANCE_SAMPLES; i++) {
            final long start = System.nanoTime();
            queue.pending(TestOrganizations.PRIMARY, "prof-perf");
            millis.add(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
        }
        millis.sort(Long::compare);
        final long p95 = millis.get((int) Math.ceil(PERFORMANCE_SAMPLES * 0.95) - 1);

        assertThat(p95).as("p95 en ms").isLessThan(P95_LIMIT_MILLIS);
    }

    @Test
    @DisplayName("CA2 / Escenario 2 / HU56-CA2 - corregir con el id de la cola consolida la nota del desafio y escribe el evento")
    void settlingTheOnlyOpenAnswerGradesTheChallenge() {
        final Seeded seeded = seed("prof-1", "respuesta");
        close(seeded);
        final UUID correction = queue.pending(TestOrganizations.PRIMARY, "prof-1").getFirst().correctionId();

        final SettledCorrectionResponse response = queue.settle("prof-1", correction, new BigDecimal("17.5"));

        assertThat(response.challengeGraded()).isTrue();
        final EvaluationEntity evaluation = evaluations.findByDeliveryId(seeded.deliveryId()).orElseThrow();
        // 50 de la objetiva bien contestada + 17,50 que puso el profesor.
        assertThat(evaluation.getGrade()).isEqualByComparingTo("67.50");
        assertThat(evaluationItems.findByEvaluationId(evaluation.getId())).hasSize(2);
        assertThat(outbox.findByAggregateTypeAndAggregateId(CorrectionEventWriter.AGGREGATE_TYPE,
                evaluation.getId().toString())).hasSize(1);
        assertThat(queue.pending(TestOrganizations.PRIMARY, "prof-1")).isEmpty();
        assertThat(queue.pendingByContent(TestOrganizations.PRIMARY, "prof-1")).isEmpty();
    }

    @Test
    @DisplayName("Con dos abiertas, la nota del desafio se calcula recien al corregir la ultima")
    void theChallengeIsGradedOnlyWhenTheLastOpenAnswerIsSettled() {
        final Seeded seeded = seedTwoOpen("prof-1");
        close(seeded);
        final List<PendingCorrectionResponse> pending = queue.pending(TestOrganizations.PRIMARY, "prof-1");
        assertThat(pending).hasSize(2);
        assertThat(queue.pendingByContent(TestOrganizations.PRIMARY, "prof-1")).singleElement()
                .satisfies(count -> assertThat(count.pending()).isEqualTo(2));

        assertThat(queue.settle("prof-1", pending.get(0).correctionId(), new BigDecimal("40")).challengeGraded())
                .isFalse();
        assertThat(evaluations.findByDeliveryId(seeded.deliveryId()).orElseThrow().getGrade()).isNull();
        assertThat(queue.pending(TestOrganizations.PRIMARY, "prof-1")).hasSize(1);

        assertThat(queue.settle("prof-1", pending.get(1).correctionId(), new BigDecimal("10")).challengeGraded())
                .isTrue();
        // 20 de la objetiva + 40 + 10.
        assertThat(evaluations.findByDeliveryId(seeded.deliveryId()).orElseThrow().getGrade())
                .isEqualByComparingTo("70.00");
    }

    @Test
    @DisplayName("CA3 / Escenario 3 - un profesor ajeno recibe 404 y la base no cambia")
    void aForeignTeacherCannotSettleAndNothingChanges() {
        final Seeded seeded = seed("prof-1", "respuesta");
        close(seeded);
        final UUID correction = queue.pending(TestOrganizations.PRIMARY, "prof-1").getFirst().correctionId();

        assertThatThrownBy(() -> queue.settle("prof-2", correction, new BigDecimal("10")))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));

        assertThat(queue.pending(TestOrganizations.PRIMARY, "prof-1")).hasSize(1);
        assertThat(evaluations.findByDeliveryId(seeded.deliveryId()).orElseThrow().getGrade()).isNull();
        assertThat(outbox.findByAggregateTypeAndAggregateId(CorrectionEventWriter.AGGREGATE_TYPE,
                evaluations.findByDeliveryId(seeded.deliveryId()).orElseThrow().getId().toString())).isEmpty();
    }

    @Test
    @DisplayName("Escenario 4 - una nota fuera de rango da 400, y una respuesta asentada puede modificarse")
    void outOfRangeIsRejectedAndASettledAnswerCanBeModified() {
        final Seeded seeded = seed("prof-1", "respuesta");
        close(seeded);
        final UUID correction = queue.pending(TestOrganizations.PRIMARY, "prof-1").getFirst().correctionId();

        assertThatThrownBy(() -> queue.settle("prof-1", correction, new BigDecimal("50.01")))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        assertThat(queue.pending(TestOrganizations.PRIMARY, "prof-1")).hasSize(1);

        queue.settle("prof-1", correction, new BigDecimal("50"));
        assertThat(evaluations.findByDeliveryId(seeded.deliveryId()).orElseThrow().getGrade())
                .isEqualByComparingTo("100.00");
        // D-J: corregir de nuevo una respuesta ya asentada es una modificacion y ya no exige motivo.
        queue.settle("prof-1", correction, new BigDecimal("10"));
        assertThat(historyRepository.findByManualCorrectionIdOrderByCreatedAtAscIdAsc(correction)).hasSize(2);
    }

    @Test
    @DisplayName("Dos correcciones simultaneas de las dos abiertas calculan la nota una sola vez y escriben un solo evento")
    void twoConcurrentSettlementsGradeExactlyOnce() throws Exception {
        final Seeded seeded = seedTwoOpen("prof-1");
        close(seeded);
        final List<PendingCorrectionResponse> pending = queue.pending(TestOrganizations.PRIMARY, "prof-1");
        final CountDownLatch start = new CountDownLatch(1);
        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            final List<Future<SettledCorrectionResponse>> results = new ArrayList<>();
            for (final PendingCorrectionResponse item : pending) {
                results.add(pool.submit(() -> {
                    start.await();
                    return queue.settle("prof-1", item.correctionId(), new BigDecimal("20"));
                }));
            }
            start.countDown();
            int graded = 0;
            for (final Future<SettledCorrectionResponse> result : results) {
                graded += result.get(30, TimeUnit.SECONDS).challengeGraded() ? 1 : 0;
            }
            assertThat(graded).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }

        final EvaluationEntity evaluation = evaluations.findByDeliveryId(seeded.deliveryId()).orElseThrow();
        // 20 de la objetiva + 20 + 20.
        assertThat(evaluation.getGrade()).isEqualByComparingTo("60.00");
        assertThat(outbox.findByAggregateTypeAndAggregateId(CorrectionEventWriter.AGGREGATE_TYPE,
                evaluation.getId().toString())).hasSize(1);
        assertThat(evaluationItems.findByEvaluationId(evaluation.getId())).hasSize(3);
    }

    // versions: las versiones de las preguntas en el orden del contenido, para sembrar otra entrega igual.
    private record Seeded(UUID contentId, UUID deliveryId, List<Long> versions) {
    }

    // Dos abiertas de 40 y una objetiva de 20, para probar que la nota espera a la ultima.
    private Seeded seedTwoOpen(final String teacher) {
        final ItemVersionEntity first = version(ItemType.OPEN_ANSWER, "{\"instructions\":\"Primera\"}", "{}");
        final ItemVersionEntity second = version(ItemType.OPEN_ANSWER, "{\"instructions\":\"Segunda\"}", "{}");
        final ItemVersionEntity objective = version(ItemType.TRUE_FALSE, "{}", "{\"correct_value\":false}");
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), teacher, NOW);
        content.setCorrection(CorrectionMode.DEFERRED);
        content.setTotalPoints(new BigDecimal("100.00"));
        content.addItem(first, 1, new BigDecimal("40.00"));
        content.addItem(second, 2, new BigDecimal("40.00"));
        content.addItem(objective, 3, new BigDecimal("20.00"));
        final UUID contentId = contents.saveAndFlush(content).getId();

        final UUID deliveryId = UUID.randomUUID();
        drafts.saveAndFlush(DraftAttemptEntity.builder().correctionDeadlineHours(72)
                .deliveryId(deliveryId)
                .contentId(contentId)
                .studentId("student-dos")
                .presentedVersions(List.of(first.getId(), second.getId(), objective.getId()).toString())
                .answers("[{\"item_version_id\":" + first.getId() + ",\"response\":{\"answer\":\"uno\"}},"
                        + "{\"item_version_id\":" + second.getId() + ",\"response\":{\"answer\":\"dos\"}},"
                        + "{\"item_version_id\":" + objective.getId() + ",\"response\":{\"value\":false}}]")
                .closed(false)
                .createdAt(NOW)
                .updatedAt(NOW)
                .build());
        return new Seeded(contentId, deliveryId, List.of(first.getId(), second.getId(), objective.getId()));
    }

    private Seeded seed(final String teacher, final String answer) {
        final ItemVersionEntity open = version(ItemType.OPEN_ANSWER, "{\"instructions\":\"Maximo 10 lineas\"}", "{}");
        final ItemVersionEntity objective = version(ItemType.TRUE_FALSE, "{}", "{\"correct_value\":false}");
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), teacher, NOW);
        content.setChallengeId(UUID.randomUUID());
        content.setCorrection(CorrectionMode.DEFERRED);
        content.setTotalPoints(new BigDecimal("100.00"));
        content.addItem(open, 1, new BigDecimal("50.00"));
        content.addItem(objective, 2, new BigDecimal("50.00"));
        final UUID contentId = contents.saveAndFlush(content).getId();

        final UUID deliveryId = UUID.randomUUID();
        drafts.saveAndFlush(DraftAttemptEntity.builder().correctionDeadlineHours(72)
                .deliveryId(deliveryId)
                .contentId(contentId)
                .studentId("student-" + answer)
                .presentedVersions(List.of(open.getId(), objective.getId()).toString())
                .answers("[{\"item_version_id\":" + open.getId() + ",\"response\":{\"answer\":\"" + answer + "\"}},"
                        + "{\"item_version_id\":" + objective.getId() + ",\"response\":{\"value\":false}}]")
                .closed(false)
                .createdAt(NOW)
                .updatedAt(NOW)
                .build());
        return new Seeded(contentId, deliveryId, List.of(open.getId(), objective.getId()));
    }

    private ItemVersionEntity version(final ItemType type, final String payload, final String criterion) {
        final ItemEntity entity = new ItemEntity(TestOrganizations.PRIMARY, "teacher", NOW);
        entity.addVersion("Explique la herencia", type, payload, criterion, NOW);
        return items.saveAndFlush(entity).getVersions().getFirst();
    }

    // Otra entrega sobre un contenido ya sembrado, con las mismas preguntas.
    private UUID draft(final Seeded seeded, final String student, final String answer) {
        final Long open = seeded.versions().get(0);
        final Long objective = seeded.versions().get(1);
        final UUID deliveryId = UUID.randomUUID();
        drafts.saveAndFlush(DraftAttemptEntity.builder().correctionDeadlineHours(72)
                .deliveryId(deliveryId)
                .contentId(seeded.contentId())
                .studentId(student)
                .presentedVersions(List.of(open, objective).toString())
                .answers("[{\"item_version_id\":" + open + ",\"response\":{\"answer\":\"" + answer + "\"}},"
                        + "{\"item_version_id\":" + objective + ",\"response\":{\"value\":false}}]")
                .closed(false)
                .createdAt(NOW)
                .updatedAt(NOW)
                .build());
        return deliveryId;
    }

    private void closeDelivery(final UUID contentId, final UUID deliveryId) {
        closure.dispatch(new ClosureDispatchRequest(deliveryId, null, new ContentBindingDto(contentId, 1)));
    }

    private void close(final Seeded seeded) {
        closure.dispatch(new ClosureDispatchRequest(seeded.deliveryId(), null,
                new ContentBindingDto(seeded.contentId(), 1)));
    }

    @Test
    @DisplayName("HU34-CA1 / Escenario 1 - en PostgreSQL el cambio de nota asienta las dos filas en correction_history")
    void settle_modifyScoreWithReason_persistsBothHistoryRowsInPostgres() {
        final Seeded seeded = seed("prof-1", "respuesta alumno");
        close(seeded);

        final PendingCorrectionResponse pending = queue.pending(TestOrganizations.PRIMARY, "prof-1").getFirst();
        queue.settle("prof-1", pending.correctionId(), new BigDecimal("30.00"), "primera nota");
        queue.settle("prof-1", pending.correctionId(), new BigDecimal("45.00"), "se contemplo el punto 3");

        final List<CorrectionHistoryEntity> history = historyRepository
                .findByManualCorrectionIdOrderByCreatedAtAscIdAsc(pending.correctionId());
        assertThat(history).hasSize(2);
        assertThat(history.get(0).getPreviousPoints()).isNull();
        assertThat(history.get(0).getNewPoints()).isEqualByComparingTo("30.00");
        assertThat(history.get(1).getPreviousPoints()).isEqualByComparingTo("30.00");
        assertThat(history.get(1).getNewPoints()).isEqualByComparingTo("45.00");
        assertThat(history.get(1).getReason()).isEqualTo("se contemplo el punto 3");
    }

    @Test
    @DisplayName("D-J - en PostgreSQL modificar la nota sin motivo se acepta y queda en el historial")
    void settle_modifyScoreWithoutReason_isAcceptedInPostgres() {
        final Seeded seeded = seed("prof-1", "respuesta alumno");
        close(seeded);

        final PendingCorrectionResponse pending = queue.pending(TestOrganizations.PRIMARY, "prof-1").getFirst();
        queue.settle("prof-1", pending.correctionId(), new BigDecimal("30.00"), "primera nota");

        queue.settle("prof-1", pending.correctionId(), new BigDecimal("45.00"), "");

        final List<CorrectionHistoryEntity> history = historyRepository
                .findByManualCorrectionIdOrderByCreatedAtAscIdAsc(pending.correctionId());
        assertThat(history).hasSize(2);
        assertThat(history.get(1).getPreviousPoints()).isEqualByComparingTo("30.00");
        assertThat(history.get(1).getNewPoints()).isEqualByComparingTo("45.00");
    }

    @Test
    @DisplayName("D-H - en PostgreSQL fijar la nota total deja un asiento TOTAL_ADJUSTMENT encadenado y sin tocar el desglose")
    void totalAdjustmentIsRecordedInPostgres() {
        final Seeded seeded = seed("prof-1", "respuesta alumno");
        close(seeded);
        final PendingCorrectionResponse pending = queue.pending(TestOrganizations.PRIMARY, "prof-1").getFirst();
        queue.settle("prof-1", pending.correctionId(), new BigDecimal("30.00"), "primera nota");
        final EvaluationEntity before = evaluations.findByDeliveryId(seeded.deliveryId()).orElseThrow();
        final UUID evaluationId = before.getId();
        final BigDecimal gradeBefore = before.getGrade();

        final AdjustedTotalGradeResponse response = totalAdjustments.adjustForAttempt(TestOrganizations.PRIMARY,
                "prof-1", seeded.deliveryId(), new BigDecimal("100"), null);

        assertThat(response.changed()).isTrue();
        final List<GradeRectificationEntity> rows =
                rectifications.findByEvaluationIdOrderByGradeRevisionAsc(evaluationId);
        final GradeRectificationEntity last = rows.getLast();
        assertThat(last.getOrigin()).isEqualTo(RectificationOrigin.TOTAL_ADJUSTMENT);
        assertThat(last.getPreviousGrade()).isEqualByComparingTo(gradeBefore);
        assertThat(last.getNewGrade()).isEqualByComparingTo("100");
        assertThat(last.getReason()).isEqualTo(CorrectionReasons.DEFAULT_MANUAL_REASON);
        assertThat(evaluationItems.findByEvaluationId(evaluationId))
                .anyMatch(item -> item.getPointsObtained() != null && item.getPointsObtained().compareTo(new BigDecimal("30.00")) == 0);
    }

    @Test
    @DisplayName("HU34 / Concurrencia - dos modificaciones simultaneas sobre la misma pregunta leen la nota previa bajo bloqueo")
    void twoConcurrentModificationsReadPreviousPointsUnderLock() throws Exception {
        final Seeded seeded = seed("prof-1", "respuesta alumno");
        close(seeded);

        final PendingCorrectionResponse pending = queue.pending(TestOrganizations.PRIMARY, "prof-1").getFirst();
        queue.settle("prof-1", pending.correctionId(), new BigDecimal("30.00"), "primera nota");

        final CountDownLatch start = new CountDownLatch(1);
        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            final Future<SettledCorrectionResponse> f1 = pool.submit(() -> {
                start.await();
                return queue.settle("prof-1", pending.correctionId(), new BigDecimal("40.00"), "sube a 40");
            });
            final Future<SettledCorrectionResponse> f2 = pool.submit(() -> {
                start.await();
                return queue.settle("prof-1", pending.correctionId(), new BigDecimal("45.00"), "sube a 45");
            });
            start.countDown();
            f1.get(30, TimeUnit.SECONDS);
            f2.get(30, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        final List<CorrectionHistoryEntity> history = historyRepository
                .findByManualCorrectionIdOrderByCreatedAtAscIdAsc(pending.correctionId());
        assertThat(history).hasSize(3);
        assertThat(history.get(0).getPreviousPoints()).isNull();
        assertThat(history.get(0).getNewPoints()).isEqualByComparingTo("30.00");

        final BigDecimal firstNew = history.get(1).getNewPoints();
        final BigDecimal secondPrev = history.get(2).getPreviousPoints();
        assertThat(history.get(1).getPreviousPoints()).isEqualByComparingTo("30.00");
        assertThat(secondPrev).as("La segunda modificacion concurrente debe tomar la nota previa modificada, no 30")
                .isEqualByComparingTo(firstNew);
    }

    @Test
    @DisplayName("O-6 / HU54 / Concurrencia - dos ajustes simultaneos de la nota total se encadenan bajo el bloqueo "
            + "de la evaluacion")
    void twoConcurrentTotalAdjustmentsChainUnderTheEvaluationLock() throws Exception {
        final Seeded seeded = seed("prof-1", "respuesta alumno");
        close(seeded);
        final PendingCorrectionResponse pending = queue.pending(TestOrganizations.PRIMARY, "prof-1").getFirst();
        queue.settle("prof-1", pending.correctionId(), new BigDecimal("30.00"), "primera nota");
        final UUID evaluationId = evaluations.findByDeliveryId(seeded.deliveryId()).orElseThrow().getId();

        final CountDownLatch start = new CountDownLatch(1);
        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            final Future<AdjustedTotalGradeResponse> first = pool.submit(() -> {
                start.await();
                return totalAdjustments.adjustForAttempt(TestOrganizations.PRIMARY, "prof-1", seeded.deliveryId(),
                        new BigDecimal("70"), "a 70");
            });
            final Future<AdjustedTotalGradeResponse> second = pool.submit(() -> {
                start.await();
                return totalAdjustments.adjustForAttempt(TestOrganizations.PRIMARY, "prof-1", seeded.deliveryId(),
                        new BigDecimal("90"), "a 90");
            });
            start.countDown();
            first.get(30, TimeUnit.SECONDS);
            second.get(30, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        final List<GradeRectificationEntity> rows = rectifications.findByEvaluationIdOrderByGradeRevisionAsc(evaluationId)
                .stream().filter(row -> row.getOrigin() == RectificationOrigin.TOTAL_ADJUSTMENT).toList();
        assertThat(rows).as("cada ajuste suma su propia revision, sin saltos ni repetidas").hasSize(2);
        assertThat(rows.get(1).getGradeRevision()).isEqualTo(rows.get(0).getGradeRevision() + 1);
        assertThat(rows.get(1).getPreviousGrade()).as("el segundo ajuste parte de la nota que dejo el primero")
                .isEqualByComparingTo(rows.get(0).getNewGrade());
        assertThat(evaluations.findByDeliveryId(seeded.deliveryId()).orElseThrow().getGrade())
                .isEqualByComparingTo(rows.get(1).getNewGrade());
    }

    @Test
    @DisplayName("HU34 / D5 / HU54 - una modificacion sobre una evaluacion ya FINAL no repite CHALLENGE_CORRECTED: "
            + "la informa como rectificacion")
    void modifyScoreOnFinalEvaluationDoesNotEmitSecondOutboxEvent() {
        final Seeded seeded = seed("prof-1", "respuesta alumno");
        close(seeded);

        final PendingCorrectionResponse pending = queue.pending(TestOrganizations.PRIMARY, "prof-1").getFirst();
        queue.settle("prof-1", pending.correctionId(), new BigDecimal("30.00"), "primera nota");
        final EvaluationEntity eval = evaluations.findByDeliveryId(seeded.deliveryId()).orElseThrow();
        assertThat(eval.getStatus()).isEqualTo(EvaluationStatus.FINAL);

        final int initialEvents = outbox.findByAggregateTypeAndAggregateId(
                CorrectionEventWriter.AGGREGATE_TYPE, eval.getId().toString()).size();
        assertThat(initialEvents).isEqualTo(1);

        queue.settle("prof-1", pending.correctionId(), new BigDecimal("45.00"), "reclamo de examen");

        final List<String> eventsAfter = outbox.findByAggregateTypeAndAggregateId(
                CorrectionEventWriter.AGGREGATE_TYPE, eval.getId().toString()).stream()
                .map(OutboxEventEntity::getEventType).toList();
        // HU31-D5 sigue: la primera nota sale una sola vez. HU54 agrega el cambio con su propio evento.
        assertThat(eventsAfter).as("HU54: un CHALLENGE_CORRECTED y una rectificacion")
                .containsExactlyInAnyOrder("CHALLENGE_CORRECTED", "CHALLENGE_GRADE_RECTIFIED");

        final EvaluationEntity updated = evaluations.findByDeliveryId(seeded.deliveryId()).orElseThrow();
        assertThat(updated.getGrade()).isEqualByComparingTo("95.00");
    }

    @Test
    @DisplayName("D-J: updateScore sin motivo cambia la nota de 40 a 30 bajo bloqueo (el motivo es opcional)")
    void updateScoreWithoutReasonChangesTheScore() {
        final Seeded seeded = seed("prof-1", "respuesta alumno");
        close(seeded);

        final PendingCorrectionResponse pending = queue.pending(TestOrganizations.PRIMARY, "prof-1").getFirst();
        queue.settle("prof-1", pending.correctionId(), new BigDecimal("40.00"), "primera nota");

        final EvaluationEntity eval = evaluations.findByDeliveryId(seeded.deliveryId()).orElseThrow();
        final EvaluationItemEntity item = evaluationItems.findByEvaluationId(eval.getId()).stream()
                .filter(i -> i.getPointsObtained() != null && new BigDecimal("40.00").compareTo(i.getPointsObtained()) == 0)
                .findFirst().orElseThrow();

        final ManualGradingService.ManualCorrectionUpdate update = manualGrading.updateScore(eval.getId(),
                item.getContentItemId(), new BigDecimal("30.00"), null, "professor-1");

        assertThat(update.modified()).isTrue();
        assertThat(update.previousPoints()).isEqualByComparingTo("40.00");
    }

    @Test
    @DisplayName("HU34 (CA2): updateScore con misma nota no exige motivo y no modifica bajo bloqueo")
    void updateScoreWithSameScoreWithoutReasonSucceedsWithoutModification() {
        final Seeded seeded = seed("prof-1", "respuesta alumno");
        close(seeded);

        final PendingCorrectionResponse pending = queue.pending(TestOrganizations.PRIMARY, "prof-1").getFirst();
        queue.settle("prof-1", pending.correctionId(), new BigDecimal("40.00"), "primera nota");

        final EvaluationEntity eval = evaluations.findByDeliveryId(seeded.deliveryId()).orElseThrow();
        final EvaluationItemEntity item = evaluationItems.findByEvaluationId(eval.getId()).stream()
                .filter(i -> i.getPointsObtained() != null && new BigDecimal("40.00").compareTo(i.getPointsObtained()) == 0)
                .findFirst().orElseThrow();

        final ManualGradingService.ManualCorrectionUpdate update = manualGrading.updateScore(
                eval.getId(), item.getContentItemId(), new BigDecimal("40.00"), null, "professor-1");

        assertThat(update.modified()).isFalse();
        assertThat(update.previousPoints()).isEqualByComparingTo("40.00");
    }
}
