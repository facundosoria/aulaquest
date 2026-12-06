package ar.edu.utn.frc.tup.p4.assessment.adjustment.application;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.AdjustCommand;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.CriteriaCommand;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.CriterionScoreEdit;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.DimensionScoreEdit;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustment;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentCriterion;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentKind;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentStaleException;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionState;
import ar.edu.utn.frc.tup.p4.engine.motor.PublishedGradeStore;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanCalculator;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.CorrectionDimensionEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationProfileEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanAttemptPinEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanPublicationEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanRunEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileDimensionWeightEntity;
import ar.edu.utn.frc.tup.p4.enums.CorrectionSource;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.events.kafka.PlatformEventBusKafkaConfiguration;
import ar.edu.utn.frc.tup.p4.events.kafka.PlatformEventOutboxDispatcher;
import ar.edu.utn.frc.tup.p4.events.kafka.PlatformEventOutboxEntity;
import ar.edu.utn.frc.tup.p4.events.kafka.PlatformEventOutboxRepository;
import ar.edu.utn.frc.tup.p4.repositories.CorrectionDimensionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanAttemptPinJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanPublicationJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanRunJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileDimensionWeightJpaRepository;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.Testcontainers;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * End-to-end PostgreSQL integration tests for criterion/dimension grade adjustments with the REAL
 * {@link AttemptGradeAdjustmentService}, {@link GradeAdjustmentBaselineProvider},
 * {@link ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher},
 * {@link ar.edu.utn.frc.tup.p4.events.kafka.PlatformEventOutboxService}, and
 * {@link PlatformEventOutboxDispatcher}.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "app.events.kafka.enabled=true",
        "app.events.kafka.outbox-initial-backoff=0ms",
        "app.events.kafka.outbox-interval=600s",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true",
        "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect",
        "spring.sql.init.mode=never",
        "spring.jpa.defer-datasource-initialization=false",
        "spring.datasource.driver-class-name=org.postgresql.Driver"
})
@SuppressWarnings("PMD.CommentSize")
class AttemptGradeAdjustmentOutboxPostgresTest {

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(AttemptGradeAdjustmentOutboxPostgresTest.class);

    private static final String PROFESSOR = "professor-1";
    private static final String REASON = "Re-evaluated frozen criteria.";
    private static final String SHA = "a".repeat(40);
    private static final Instant NOW = Instant.parse("2026-11-18T12:00:00Z");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final long WAIT_SECONDS = 30;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private ApplicationContext context;
    @Autowired
    private AttemptGradeAdjustmentService service;
    @Autowired
    private PlatformEventOutboxDispatcher dispatcher;
    @Autowired
    private PlatformEventOutboxRepository outboxRepository;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private GradingPlanAttemptPinJpaRepository pinRepository;
    @Autowired
    private GradingPlanVersionJpaRepository versionRepository;
    @Autowired
    private GradingPlanRunJpaRepository runRepository;
    @Autowired
    private GradingPlanPublicationJpaRepository publicationRepository;
    @Autowired
    private EvaluationProfileJpaRepository profileRepository;
    @Autowired
    private ProfileDimensionWeightJpaRepository weightRepository;
    @Autowired
    private EngineCorrectionJpaRepository correctionRepository;
    @Autowired
    private CorrectionDimensionJpaRepository dimensionRepository;

    @MockitoBean(name = PlatformEventBusKafkaConfiguration.TEMPLATE_BEAN_NAME)
    private KafkaTemplate<String, String> kafkaTemplate;

    @Test
    void criterionAdjustmentWritesParentRowsAndOutboxInSingleTransactionAndRollsBackOnEnqueueFailure()
            throws Exception {
        PlanFixture plan = createPlanAttempt(false);

        GradeAdjustment rev2 = service.adjustCriteria(plan.attemptId(), PROFESSOR, new CriteriaCommand(
                null, List.of(new CriterionScoreEdit("crit_a", new BigDecimal("90"))), null, REASON, null, false, 1));

        assertThat(count("SELECT COUNT(*) FROM attempt_grade_adjustments WHERE attempt_id = ?", plan.attemptId()))
                .isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM attempt_grade_adjustment_criteria c "
                + "JOIN attempt_grade_adjustments a ON a.id = c.adjustment_id WHERE a.attempt_id = ?",
                plan.attemptId())).isEqualTo(3);

        List<PlatformEventOutboxEntity> outboxRows = outboxRowsFor(plan.attemptId());
        assertThat(outboxRows).hasSize(1);
        PlatformEventOutboxEntity outbox = outboxRows.get(0);
        assertThat(outbox.getPublishedAt()).isNull();

        JsonNode envelope = JSON.readTree(outbox.getEventBody());
        assertThat(envelope.get("event_type").asText()).isEqualTo("CHALLENGE_GRADE_RECTIFIED");
        JsonNode payload = envelope.get("payload");
        assertThat(payload.get("audit_id").asText()).isEqualTo(rev2.adjustmentId().toString());
        assertThat(payload.get("grade_revision").asInt()).isEqualTo(2);
        assertThat(payload.get("required_minimums_met").asBoolean()).isTrue();
        assertThat(payload.get("criteria")).hasSize(2);
        assertThat(payload.get("criteria").get(0).get("criterion_id").asText()).isEqualTo("crit_a");
        assertThat(payload.get("criteria").get(0).get("kind").asText()).isEqualTo("CRITERION");
        assertThat(payload.get("criteria").get(0).get("effective_weight").decimalValue())
                .isEqualByComparingTo("83.333333333334");

        // Trigger real enqueue failure after insert: mismatched attempt vs challenge organization_id
        PlanFixture brokenOrg = createPlanAttempt(false);
        jdbc.update("UPDATE attempts SET organization_id = ? WHERE attempt_id = ?",
                UUID.randomUUID(), brokenOrg.attemptId());

        assertThatThrownBy(() -> service.adjustCriteria(brokenOrg.attemptId(), PROFESSOR, new CriteriaCommand(
                null, List.of(new CriterionScoreEdit("crit_a", new BigDecimal("90"))), null, REASON, null, false, 1)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("different organizations");

        assertThat(count("SELECT COUNT(*) FROM attempt_grade_adjustments WHERE attempt_id = ?",
                brokenOrg.attemptId())).isZero();
        assertThat(count("SELECT COUNT(*) FROM attempt_grade_adjustment_criteria c "
                + "JOIN attempt_grade_adjustments a ON a.id = c.adjustment_id WHERE a.attempt_id = ?",
                brokenOrg.attemptId())).isZero();
        assertThat(outboxRowsFor(brokenOrg.attemptId())).isEmpty();
    }

    @Test
    @SuppressWarnings("unchecked")
    void dispatcherRetriesExactStoredOutboxBodyAfterBrokerFailure() throws Exception {
        PlanFixture plan = createPlanAttempt(false);
        GradeAdjustment rev2 = service.adjustCriteria(plan.attemptId(), PROFESSOR, new CriteriaCommand(
                null, List.of(new CriterionScoreEdit("crit_a", new BigDecimal("85"))), null, REASON, null, false, 1));

        PlatformEventOutboxEntity pendingBefore = outboxRowsFor(plan.attemptId()).get(0);
        byte[] storedBytes = pendingBefore.getEventBody().getBytes(StandardCharsets.UTF_8);

        java.util.concurrent.atomic.AtomicInteger attemptSendCount = new java.util.concurrent.atomic.AtomicInteger(0);
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenAnswer(invocation -> {
            ProducerRecord<String, String> record = invocation.getArgument(0);
            if (plan.attemptId().equals(record.key()) && attemptSendCount.incrementAndGet() == 1) {
                return CompletableFuture.failedFuture(new IllegalStateException("broker down"));
            }
            return CompletableFuture.completedFuture(null);
        });

        dispatcher.dispatch();
        PlatformEventOutboxEntity afterFirstFailure = outboxRowsFor(plan.attemptId()).get(0);
        assertThat(afterFirstFailure.getPublishedAt()).isNull();
        assertThat(afterFirstFailure.getAttempts()).isEqualTo(1);

        dispatcher.dispatch();
        PlatformEventOutboxEntity afterSuccess = outboxRowsFor(plan.attemptId()).get(0);
        assertThat(afterSuccess.getPublishedAt()).isNotNull();

        ArgumentCaptor<ProducerRecord<String, String>> sent = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate, org.mockito.Mockito.atLeast(2)).send(sent.capture());
        List<ProducerRecord<String, String>> attemptRecords = sent.getAllValues().stream()
                .filter(record -> plan.attemptId().equals(record.key()))
                .toList();
        assertThat(attemptRecords).hasSize(2);
        String firstBody = attemptRecords.get(0).value();
        String secondBody = attemptRecords.get(1).value();
        assertThat(firstBody).isEqualTo(secondBody);
        assertThat(secondBody.getBytes(StandardCharsets.UTF_8)).isEqualTo(storedBytes);

        JsonNode delivered = JSON.readTree(secondBody);
        assertThat(delivered.get("event_id").asText()).isNotBlank();
        assertThat(delivered.get("payload").get("audit_id").asText()).isEqualTo(rev2.adjustmentId().toString());
        assertThat(delivered.get("payload").get("grade_revision").asInt()).isEqualTo(2);
        assertThat(delivered.get("payload").get("criteria")).hasSize(2);
    }

    @Test
    void concurrentCriteriaAdjustmentsOnSameRevisionProduceSingleAdjustmentAndSingleOutboxEvent() throws Exception {
        PlanFixture plan = createPlanAttempt(false);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<GradeAdjustment>> writes = IntStream.range(0, 2).mapToObj(index -> pool.submit(() -> {
                start.await();
                return service.adjustIfCurrent(plan.attemptId(), PROFESSOR, new CriteriaCommand(
                        null, List.of(new CriterionScoreEdit("crit_a", new BigDecimal("8" + index))), null,
                        REASON, null, false, 1), 1);
            })).toList();
            start.countDown();
            int stored = 0;
            int stale = 0;
            for (Future<GradeAdjustment> write : writes) {
                try {
                    assertThat(write.get(WAIT_SECONDS, TimeUnit.SECONDS)).isNotNull();
                    stored++;
                } catch (java.util.concurrent.ExecutionException failure) {
                    assertThat(failure.getCause()).isInstanceOfSatisfying(GradeAdjustmentStaleException.class,
                            ex -> assertThat(ex.currentRevision()).isEqualTo(2));
                    stale++;
                }
            }
            assertThat(stored).isEqualTo(1);
            assertThat(stale).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }

        assertThat(count("SELECT COUNT(*) FROM attempt_grade_adjustments WHERE attempt_id = ?", plan.attemptId()))
                .isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM attempt_grade_adjustment_criteria c "
                + "JOIN attempt_grade_adjustments a ON a.id = c.adjustment_id WHERE a.attempt_id = ?",
                plan.attemptId())).isEqualTo(3);
        assertThat(outboxRowsFor(plan.attemptId())).hasSize(1);
    }

    @Test
    void partialGlobalPartialAndDimensionCapUncapReadRealSnapshotsAndPreserveWeightsAndSum() throws Exception {
        PlanFixture plan = createPlanAttempt(false);

        GradeAdjustment rev2 = service.adjustCriteria(plan.attemptId(), PROFESSOR, new CriteriaCommand(
                null, List.of(new CriterionScoreEdit("crit_a", new BigDecimal("80"))), null, "Rev 2", null, false, 1));
        assertThat(rev2.criteria().get(0).edited()).isTrue();
        assertThat(rev2.criteria().get(1).edited()).isFalse();

        service.adjust(plan.attemptId(), PROFESSOR, new AdjustCommand(new BigDecimal("72.00"), "Rev 3 global", null, false));

        GradeAdjustment rev4 = service.adjustCriteria(plan.attemptId(), PROFESSOR, new CriteriaCommand(
                null, List.of(new CriterionScoreEdit("crit_b", new BigDecimal("60"))), null, "Rev 4", null, false, 3));
        assertThat(rev4.gradeRevision()).isEqualTo(4);
        assertThat(rev4.criteria().get(0).score()).isEqualByComparingTo("80");
        assertThat(rev4.criteria().get(0).edited()).isFalse();
        assertThat(rev4.criteria().get(0).effectiveWeight()).isEqualByComparingTo("83.333333333334");
        assertThat(rev4.criteria().get(0).minimum()).isEqualByComparingTo("50");
        assertThat(rev4.criteria().get(1).score()).isEqualByComparingTo("60");
        assertThat(rev4.criteria().get(1).edited()).isTrue();
        assertThat(rev4.criteria().get(1).effectiveWeight()).isEqualByComparingTo("16.666666666666");

        // Dimension history: cap -> edit STYLE while capped -> uncap
        String dimAttempt = createDimensionAttempt();
        GradeAdjustment capped = service.adjustCriteria(dimAttempt, PROFESSOR, new CriteriaCommand(
                null, null, List.of(new DimensionScoreEdit("CORRECTNESS", new BigDecimal("49"))),
                "Below threshold", null, false, 1));
        assertThat(capped.quality()).isEqualByComparingTo("39.20");
        assertThat(capped.criteria().get(1).capped()).isTrue();

        GradeAdjustment styleEdited = service.adjustCriteria(dimAttempt, PROFESSOR, new CriteriaCommand(
                null, null, List.of(new DimensionScoreEdit("STYLE", new BigDecimal("90"))),
                "Style updated while capped", null, false, 2));
        assertThat(styleEdited.quality()).isEqualByComparingTo("39.20");
        assertThat(styleEdited.criteria().get(1).edited()).isTrue();
        assertThat(styleEdited.criteria().get(1).score()).isEqualByComparingTo("90");
        assertThat(styleEdited.criteria().get(1).capped()).isTrue();

        GradeAdjustment uncapped = service.adjustCriteria(dimAttempt, PROFESSOR, new CriteriaCommand(
                null, null, List.of(new DimensionScoreEdit("CORRECTNESS", new BigDecimal("60"))),
                "Uncapped", null, false, 3));
        assertThat(uncapped.quality()).isEqualByComparingTo("66.00");
        assertThat(uncapped.criteria().get(1).score()).isEqualByComparingTo("90");
        assertThat(uncapped.criteria().get(1).capped()).isFalse();

        List<PlatformEventOutboxEntity> dimEvents = outboxRowsFor(dimAttempt);
        assertThat(dimEvents).hasSize(3);
        JsonNode lastPayload = JSON.readTree(dimEvents.get(2).getEventBody()).get("payload");
        BigDecimal sum = BigDecimal.ZERO;
        for (JsonNode row : lastPayload.get("criteria")) {
            sum = sum.add(row.get("contribution").decimalValue());
        }
        assertThat(sum).isEqualByComparingTo(lastPayload.get("quality").decimalValue());
    }

    private PlanFixture createPlanAttempt(boolean gateMetOrNull) throws Exception {
        AttemptEntity attempt = new AttemptFixture(context).createAttempt("student-1");
        String attemptId = attempt.getId();
        String challengeId = attempt.getPracticalChallenge().getId();
        GradingPlan plan = new GradingPlan(new BigDecimal("60"), List.of(
                new GradingPlan.Item("crit_a", GradingPlan.Source.DETERMINISTIC,
                        new BigDecimal("5"), 1, new BigDecimal("50")),
                new GradingPlan.Item("crit_b", GradingPlan.Source.NON_DETERMINISTIC,
                        new BigDecimal("1"), 1, null),
                new GradingPlan.Item("crit_c", GradingPlan.Source.DETERMINISTIC,
                        new BigDecimal("94"), 1, new BigDecimal("80"))));
        var calculated = new GradingPlanCalculator().calculate(plan, List.of(
                new GradingPlanItemResult("crit_a", GradingPlanItemResult.State.EVALUATED, new BigDecimal("99.99")),
                new GradingPlanItemResult("crit_b", GradingPlanItemResult.State.EVALUATED, BigDecimal.ZERO),
                new GradingPlanItemResult("crit_c", GradingPlanItemResult.State.NOT_APPLICABLE, null))).orElseThrow();

        UUID planVersionId = UUID.randomUUID();
        String contentHash = (planVersionId.toString().replace("-", "") + "0".repeat(32));
        versionRepository.save(new GradingPlanVersionEntity(
                planVersionId, challengeId, 1, "{}", contentHash, PROFESSOR, "test"));
        UUID executionId = UUID.randomUUID();
        jdbc.update("INSERT INTO executions (execution_id,attempt_id,type,status,creation_datetime,cheating_suspected) "
                + "VALUES (?,?,'SUBMIT','DONE',now(),false)", executionId, attemptId);
        GradingPlanAttemptPinEntity pin = pinRepository.save(
                new GradingPlanAttemptPinEntity(attemptId, challengeId, planVersionId));
        GradingPlanRunEntity run = runRepository.save(
                new GradingPlanRunEntity(pin, executionId, SHA, NOW));
        GradingPlanViews.Result resultView = GradingPlanViews.Result.from(
                planVersionId, calculated, gateMetOrNull ? Boolean.TRUE : null);
        publicationRepository.save(new GradingPlanPublicationEntity(
                run, calculated.automaticGrade(), JSON.writeValueAsString(resultView), NOW));
        jdbc.update("INSERT INTO llm_grading_feedback (feedback_id,attempt_id,grade,grade_details,"
                + "published_content,revision,published_at,plan_run_id) VALUES (?,?,?, '[]','{}',1,now(),?)",
                run.getId(), attemptId, calculated.automaticGrade(), run.getId());
        new PublishedGradeStore(jdbc).recordFirst(
                attemptId, EngineCorrectionStatus.COMPLETED, calculated.automaticGrade(), run.getId(), Boolean.TRUE);
        return new PlanFixture(attemptId, run.getId());
    }

    private String createDimensionAttempt() {
        AttemptEntity attempt = new AttemptFixture(context).createAttempt("student-dim");
        EvaluationProfileEntity profile = profileRepository.save(EvaluationProfileEntity.builder()
                .name("dim-prof-" + UUID.randomUUID())
                .version(1)
                .active(true)
                .correctnessThreshold(50.0)
                .language(ProgrammingLanguage.JAVA)
                .sandboxImageId("java-21")
                .build());
        weightRepository.save(ProfileDimensionWeightEntity.builder()
                .evaluationProfile(profile).dimension("CORRECTNESS").weight(80).build());
        weightRepository.save(ProfileDimensionWeightEntity.builder()
                .evaluationProfile(profile).dimension("STYLE").weight(20).build());
        EngineCorrectionEntity correction = correctionRepository.save(EngineCorrectionEntity.builder()
                .attempt(attempt)
                .evaluationProfile(profile)
                .profileVersion(1)
                .status(EngineCorrectionStatus.COMPLETED)
                .quality(new BigDecimal("76.00"))
                .creationDatetime(NOW)
                .evidenceOnly(false)
                .build());
        dimensionRepository.save(CorrectionDimensionEntity.builder()
                .engineCorrection(correction)
                .dimension("CORRECTNESS")
                .subScore(70.0)
                .weight(80.0)
                .contribution(56.0)
                .source(CorrectionSource.SANDBOX)
                .state(DimensionState.COMPLETED.name())
                .build());
        dimensionRepository.save(CorrectionDimensionEntity.builder()
                .engineCorrection(correction)
                .dimension("STYLE")
                .subScore(100.0)
                .weight(20.0)
                .contribution(20.0)
                .source(CorrectionSource.STATIC)
                .state(DimensionState.COMPLETED.name())
                .build());
        new PublishedGradeStore(jdbc).recordFirst(
                attempt.getId(), EngineCorrectionStatus.COMPLETED, new BigDecimal("76.00"), correction.getId(), null);
        return attempt.getId();
    }

    private List<PlatformEventOutboxEntity> outboxRowsFor(String attemptId) {
        return outboxRepository.findAll().stream()
                .filter(row -> attemptId.equals(row.getMessageKey()))
                .sorted(Comparator
                        .comparingInt(this::extractGradeRevision)
                        .thenComparing(PlatformEventOutboxEntity::getCreatedAt,
                                Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(PlatformEventOutboxEntity::getId,
                                Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }

    private int extractGradeRevision(PlatformEventOutboxEntity row) {
        JsonNode payload = JSON.readTree(row.getEventBody()).path("payload");
        return payload.hasNonNull("grade_revision") ? payload.get("grade_revision").asInt() : Integer.MAX_VALUE;
    }

    private long count(String sql, Object... args) {
        Long value = jdbc.queryForObject(sql, Long.class, args);
        return value == null ? 0 : value;
    }

    private record PlanFixture(String attemptId, UUID runId) {
    }
}
