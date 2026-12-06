package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustment;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentOrigin;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingSelection;
import ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingSelectionPolicy.AiPermission;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceRequest;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferencePort;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingPublicationSafetyPort;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingScoreCalculator.CriterionScore;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingInferenceEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanRunEntity;
import jakarta.persistence.LockModeType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import ar.edu.utn.frc.tup.p4.dtos.LlmGradingPromptApprovalRequest;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ExecutionEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanAttemptPinEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.TeacherCorrectionEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ExecutionStatus;
import ar.edu.utn.frc.tup.p4.enums.ExecutionType;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.GradingPlanConflictException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanRunJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.support.TestRequestIdentity;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.boot.test.context.TestConfiguration;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Real storage and transactions; synthetic pins are fixtures, not productive activation. */
@SpringBootTest(properties = {"springdoc.show-actuator=false", "eureka.client.enabled=false",
        "app.engine.grading.recovery.enabled=false", "app.llm.motor.enabled=false",
        "app.grading-plan.dispatch-initial-delay-ms=3600000", "app.grading-plan.component-dispatch-initial-delay-ms=3600000",
        "app.grading-plan.external-recovery-initial-delay-ms=86400000"})
@Import(GradingPlanRunIntegrationTest.SafetyConfiguration.class)
@org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
class GradingPlanRunIntegrationTest {
    private static final UUID TEST_ORGANIZATION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");
    private static final String SHA = "a".repeat(40);
    private static final List<SourceFile> DEFAULT_SOURCES = List.of(SourceFile.builder().path("Main.java")
            .content("class Main { }").build());
    private static final String EMPTY_MAIN = "package ar.edu.utn; public class Main { public static void main(String[] args) "
            + "{ /* comments only */ } }";
    private static final String PRINTING_MAIN = "public final class Main { private Main() {} "
            + "public static void main(String[] a){ System.out.println(\"x\"); } }";
    private static final String INTERFACE_ONLY = "package ar.edu.utn; public interface Shape { double area(); }";
    /** What the frozen delivery reads back; each test sets the sources it needs. */
    private static volatile List<SourceFile> frozenSources = DEFAULT_SOURCES;
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();
    /** The grade revision needs PostgreSQL advisory locks; this suite runs on H2 and checks only what surrounds it. */
    @org.springframework.test.context.bean.override.mockito.MockitoBean private GradingPlanRectificationService rectification;
    @Autowired private GradingPlanRunService coordinator;
    @Autowired private GradingPlanRunRecovery recovery;
    @Autowired private GradingPlanExternalRecovery externalRecovery;
    @Autowired private GradingPlanDeterministicDispatch dispatch;
    @Autowired private GradingPlanComponentDispatch components;
    @Autowired private GradingPlanInferenceAdmission admission;
    @Autowired private GradingPlanPublicationDispatch publicationDispatch;
    @Autowired private LlmGradingRecoveryService recoveryService;
    @Autowired private DefaultGradingRecoveryHandler recoveryHandler;
    @Autowired private TestPermission permission;
    @Autowired private TestPeer peer;
    @Autowired private Clock clock;
    @Autowired private ObjectMapper httpMapper;

    @Test
    void theDispatcherNeverInventsAScoreWhenTheFrozenEvidenceCannotBeReproduced() {
        var fixture = fixture(false, false);
        UUID run = coordinator.start(fixture.attempt(), fixture.execution(), fixture.now());

        dispatch.dispatch(fixture.now(), 50);

        assertThat(runs.findById(run).orElseThrow().getState())
                .isEqualTo(GradingPlanRunEntity.State.REVIEW_REQUIRED);
        assertThat(coordinator.calculated(run)).isEmpty();
        assertThat(jdbc.queryForObject("select count(*) from grading_plan_run_items where run_id=? and score is not null",
                Integer.class, run)).isZero();
        assertThat(jdbc.queryForObject("select reason from grading_plan_run_items where run_id=? and item_id='tests'",
                String.class, run)).isEqualTo("EVIDENCE_UNAVAILABLE");
    }
    @Autowired private GradingPlanAuthoringService authoring;
    @Autowired private GradingPlanRunJpaRepository runs;
    @Autowired private PracticalChallengeCatalog catalog;
    @Autowired private PracticalChallengeJpaRepository challenges;
    @Autowired private AttemptJpaRepository attempts;
    @Autowired private PlatformTransactionManager transactions;
    @Autowired private EntityManager em;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private GradingPlanPromptService prompts;
    @Autowired private LlmGradingVersionService rubrics;
    @Autowired private LlmGradingInferenceStore ledger;
    @Autowired private GradingPlanLlmAcceptanceService acceptance;
    @Autowired private GradingFeedbackPreparationService preparation;
    @Autowired private TestSafety safety;
    @Autowired private GradingPlanPublicationService publisher;
    @Autowired private LlmGradingFeedbackService feedback;
    @Autowired private CorrectionQueryService correctionQueries;
    @Autowired private TestMotorContract motorContract;
    @Autowired private ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure.AttemptGradeAdjustmentRepository adjustments;
    @Autowired private ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository corrections;
    @Autowired private ar.edu.utn.frc.tup.p4.repositories.EvaluationProfileJpaRepository profiles;
    @Autowired private EngineProfileSeeder profileSeeder;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
    private ar.edu.utn.frc.tup.p4.engine.motor.MotorCorrectionPublisher motor;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
    private GradingPlanDeterministicEvaluator evaluator;
    private TestRequestIdentity requestIdentity;

    @BeforeEach
    void resetSafety() {
        requestIdentity = TestRequestIdentity.inheritableService(TEST_ORGANIZATION_ID);
        frozenSources = DEFAULT_SOURCES;
        peer.score = 80;
        peer.posted.clear();
        safety.approve = true;
        safety.failure = null;
        safety.comments = java.util.Set.of();
        safety.after = null;
        safety.calls.set(0);
        motorContract.approved = false;
        permission.value = AiPermission.ENABLED;
    }

    @org.junit.jupiter.api.AfterEach
    void clearsRequestIdentity() {
        requestIdentity.close();
    }

    @Test
    void aLostCaptureAllocatesTheRunOnceFromTheFrozenDelivery() {
        var fixture = fixture(false, false);
        committedEvidence(fixture, ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus.COMPLETED);

        recovery.reconcile(50);

        var run = runs.findByAttemptId(fixture.attempt()).orElseThrow();
        assertThat(run.getExecutionId()).isEqualTo(fixture.execution());
        assertThat(run.getSubmittedSha()).isEqualTo(SHA);
        assertThat(run.getState()).isEqualTo(GradingPlanRunEntity.State.WAITING);
        assertThat(recovery.reconcile(50)).as("an allocated run is never replaced").isZero();
        assertThat(runs.findByAttemptId(fixture.attempt()).orElseThrow().getId()).isEqualTo(run.getId());
    }

    @Test
    void aLostCompilationCallbackClosesThePlanWithoutAllocatingARun() {
        var fixture = fixture(false, false);
        committedEvidence(fixture, ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus.NO_COMPILE);

        assertThat(recovery.reconcile(50)).as("a compilation failure is not a graded delivery").isZero();

        assertThat(jdbc.queryForObject("select count(*) from grading_plan_runs where attempt_id=?",
                Integer.class, fixture.attempt())).isZero();
        assertThat(jdbc.queryForMap("select status, quality from attempt_published_grades where attempt_id=?",
                fixture.attempt()).get("status")).isEqualTo("NO_COMPILE");
        assertThat(jdbc.queryForObject("select count(*) from platform_event_outbox where message_key=?",
                Integer.class, fixture.attempt())).as("exactly one NO_COMPILE announcement").isEqualTo(1);

        assertThat(recovery.reconcile(50)).as("the closure replay is never a new allocation").isZero();
        assertThat(jdbc.queryForObject("select count(*) from grading_plan_runs where attempt_id=?",
                Integer.class, fixture.attempt())).isZero();
        assertThat(jdbc.queryForObject("select count(*) from platform_event_outbox where message_key=?",
                Integer.class, fixture.attempt())).isEqualTo(1);
    }

    @Test
    void aDeliveryWithoutCommittedEvidenceIsLeftForALaterPass() {
        var fixture = fixture(false, false);

        assertThat(recovery.reconcile(50)).isZero();

        assertThat(runs.findByAttemptId(fixture.attempt())).isEmpty();
        assertThat(jdbc.queryForObject("select count(*) from platform_event_outbox where message_key=?",
                Integer.class, fixture.attempt())).isZero();
    }

    @Test
    void aMixedPlanReachesItsModelTierThroughTheScheduledComponentPath() {
        var fixture = mixedEvidenceFixture();

        new GradingPlanDeterministicWorker(dispatch, 50, clock).dispatchDue();
        UUID run = runs.findByAttemptId(fixture.attempt()).orElseThrow().getId();
        assertThat(jdbc.queryForObject("select score from grading_plan_run_items where run_id=? and item_id='tests'",
                BigDecimal.class, run)).isEqualByComparingTo("100");

        new GradingPlanComponentWorker(components, 50, clock).dispatchDue();

        assertThat(jdbc.queryForObject("select count(*) from llm_grading_inferences where attempt_id=?"
                + " and plan_operation_id=inference_id", Integer.class, fixture.attempt())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select recovery_action_at from llm_grading_inferences where attempt_id=?",
                java.time.Instant.class, fixture.attempt())).as("the reservation schedules its own dispatch").isNotNull();
        assertThat(jdbc.queryForObject("select count(*) from llm_grading_inferences where attempt_id=?"
                + " and plan_operation_id=inference_id and recovery_action='RETRY_DISPATCH'",
                Integer.class, fixture.attempt())).isEqualTo(1);

        var due = recoveryService.claimDue(clock.instant().plusSeconds(1), 50);
        var operation = jdbc.queryForObject("select inference_id from llm_grading_inferences where attempt_id=?",
                UUID.class, fixture.attempt());
        var claimed = due.stream().filter(claim -> claim.inferenceId().equals(operation)).findFirst();
        assertThat(claimed).as("the reservation left a due recovery action").isPresent();
        recoveryHandler.handle(claimed.orElseThrow());

        assertThat(peer.posted).as("the existing dispatcher sent the retained bytes once").hasSize(1);
        assertThat(runs.findById(run).orElseThrow().getState()).isEqualTo(GradingPlanRunEntity.State.READY_TO_PUBLISH);
        assertThat(jdbc.queryForObject("select count(*) from grading_plan_llm_results where operation_id=?",
                Integer.class, operation)).isEqualTo(1);
        assertThat(coordinator.calculated(run).orElseThrow().automaticGrade()).isEqualByComparingTo("90");
        assertNoAcademicEffects(fixture);
    }

    @Test
    void failedMinimumStillRunsTheLowerTierAndProducesOneGlobalArithmeticResultWithoutPublication() {
        var fixture = fixture(false, false);
        UUID run = coordinator.start(fixture.attempt(), fixture.execution(), fixture.now());
        assertThat(coordinator.start(fixture.attempt(), fixture.execution(), fixture.now())).isEqualTo(run);
        var tests = coordinator.claimNext(run, fixture.now()).orElseThrow();
        assertThat(tests.itemId()).isEqualTo("tests");
        assertThat(coordinator.claimNext(run, fixture.now())).isEmpty();
        coordinator.completeDeterministic(tests, BigDecimal.valueOf(40), fixture.now().plusSeconds(1));
        assertThat(coordinator.calculated(run)).isEmpty();
        var next = coordinator.claimNext(run, fixture.now().plusSeconds(1)).orElseThrow();
        assertThat(next.itemId()).isEqualTo("quality");
        coordinator.completeDeterministic(next, BigDecimal.valueOf(100), fixture.now().plusSeconds(2));

        var grade = coordinator.calculated(run).orElseThrow();
        assertThat(grade.automaticGrade()).isEqualByComparingTo("70");
        assertThat(grade.suggestedPass()).isFalse();
        assertThat(grade.failedMinimumItemIds()).containsExactly("tests");
        assertThat(runs.findById(run).orElseThrow().getState().name()).isEqualTo("READY_TO_PUBLISH");
        assertThat(jdbc.queryForObject("select count(*) from llm_grading_feedback where attempt_id=?",
                Integer.class, fixture.attempt())).isZero();
        assertThat(jdbc.queryForObject("select count(*) from llm_grading_inferences where attempt_id=?",
                Integer.class, fixture.attempt())).isZero();
    }

    @Test
    void twoWorkersClaimDistinctSameTierItemsWithoutGatingEachOther() throws Exception {
        var fixture = fixture(true, false);
        UUID run = coordinator.start(fixture.attempt(), fixture.execution(), fixture.now());
        var start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> { start.await(); return coordinator.claimNext(run, fixture.now()).orElseThrow(); });
            var second = workers.submit(() -> { start.await(); return coordinator.claimNext(run, fixture.now()).orElseThrow(); });
            start.countDown();
            assertThat(List.of(first.get(20, TimeUnit.SECONDS).itemId(), second.get(20, TimeUnit.SECONDS).itemId()))
                    .containsExactlyInAnyOrder("tests", "quality");
        }
        assertThat(coordinator.claimNext(run, fixture.now())).isEmpty();
    }

    @Test
    void lostHandoffIsScannedAndReclaimedWithTheSameOperationButANewFencingToken() {
        var fixture = fixture(false, false);
        UUID run = coordinator.start(fixture.attempt(), fixture.execution(), fixture.now());
        var first = coordinator.claimNext(run, fixture.now()).orElseThrow();
        assertThat(coordinator.due(fixture.now().plusSeconds(29), 100)).doesNotContain(run);
        assertThat(coordinator.due(fixture.now().plusSeconds(31), 100)).contains(run);
        var recovered = coordinator.claimNext(run, fixture.now().plusSeconds(31)).orElseThrow();
        assertThat(recovered.operationId()).isEqualTo(first.operationId());
        assertThat(recovered.token()).isNotEqualTo(first.token());
        assertThatThrownBy(() -> coordinator.completeDeterministic(first, BigDecimal.TEN, fixture.now().plusSeconds(32)))
                .isInstanceOf(GradingPlanConflictException.class);
        assertThat(coordinator.completeDeterministic(recovered, BigDecimal.valueOf(80), fixture.now().plusSeconds(32))).isTrue();
    }

    @Test
    void technicalRetryKeepsScoreNullAndDoesNotAdvanceToALowerTier() {
        var fixture = fixture(false, false);
        UUID run = coordinator.start(fixture.attempt(), fixture.execution(), fixture.now());
        var claim = coordinator.claimNext(run, fixture.now()).orElseThrow();
        coordinator.retryDeterministic(claim, fixture.now().plusSeconds(10), fixture.now().plusSeconds(1));
        assertThat(coordinator.claimNext(run, fixture.now().plusSeconds(9))).isEmpty();
        assertThat(coordinator.calculated(run)).isEmpty();
        assertThat(jdbc.queryForObject("select score from grading_plan_run_items where operation_id=?",
                BigDecimal.class, claim.operationId())).isNull();
        var retry = coordinator.claimNext(run, fixture.now().plusSeconds(10)).orElseThrow();
        assertThat(retry.operationId()).isEqualTo(claim.operationId());
        assertThat(retry.itemId()).isEqualTo("tests");
    }

    @Test
    void unexpectedNonApplicabilityRequiresReviewRatherThanZeroOrRenormalization() {
        var fixture = fixture(false, false);
        UUID run = coordinator.start(fixture.attempt(), fixture.execution(), fixture.now());
        var claim = coordinator.claimNext(run, fixture.now()).orElseThrow();
        coordinator.requireReview(claim, GradingPlanRunService.ReviewReason.UNEXPECTED_NOT_APPLICABLE, fixture.now().plusSeconds(1));
        assertThat(coordinator.claimNext(run, fixture.now().plusSeconds(2))).isEmpty();
        assertThat(coordinator.calculated(run)).isEmpty();
        assertThat(runs.findById(run).orElseThrow().getState().name()).isEqualTo("REVIEW_REQUIRED");
    }

    @Test
    void aRunWhoseItemsAreAllNotApplicableGoesToReviewInsteadOfReadyToPublish() {
        var fixture = fixture(false, false);
        UUID run = coordinator.start(fixture.attempt(), fixture.execution(), fixture.now());
        jdbc.update("update grading_plan_run_items set state='NOT_APPLICABLE', score=null, next_action_at=null where run_id=?", run);

        assertThat(coordinator.claimNext(run, fixture.now().plusSeconds(1))).isEmpty();

        assertThat(runs.findById(run).orElseThrow().getState()).isEqualTo(GradingPlanRunEntity.State.REVIEW_REQUIRED);
        assertThat(jdbc.queryForObject("select review_reason from grading_plan_runs where run_id=?", String.class, run))
                .isEqualTo("ALL_NOT_APPLICABLE");
        assertThat(coordinator.calculated(run)).as("nothing is published or scored as zero").isEmpty();
    }

    @Test
    void aPlanWithOnlyAiItemsKeepsRetryingWithoutPublishing() {
        var fixture = fixture(false, true);
        UUID run = coordinator.start(fixture.attempt(), fixture.execution(), fixture.now());
        jdbc.update("update grading_plan_run_items set state='AI_PENDING', score=null, next_action_at=? where run_id=?",
                java.sql.Timestamp.from(fixture.now().plusSeconds(3600)), run);

        assertThat(coordinator.claimNext(run, fixture.now().plusSeconds(1))).isEmpty();

        assertThat(runs.findById(run).orElseThrow().getState()).as("it neither publishes nor asks for review")
                .isEqualTo(GradingPlanRunEntity.State.RUNNING);
        assertThat(jdbc.queryForObject("select review_reason from grading_plan_runs where run_id=?", String.class, run))
                .isNull();
    }

    @Test
    void aFailedMandatoryGateCannotBeRestoredByThePerfectScoresOfTheOtherCriteria() {
        frozenSources = List.of(SourceFile.builder().path("Main.java").content(PRINTING_MAIN).build());
        peer.score = 100;
        var fixture = evidenceFixture(deadCodeDocument(), "quality");
        new GradingPlanDeterministicWorker(dispatch, 50, clock).dispatchDue();
        UUID run = runs.findByAttemptId(fixture.attempt()).orElseThrow().getId();
        runModelTier(fixture);
        assertThat(coordinator.calculated(run).orElseThrow().automaticGrade())
                .as("the weighted criteria alone would approve").isGreaterThanOrEqualTo(new BigDecimal("90"));
        jdbc.update("update engine_corrections set type_gate_met = false where attempt_id = ?", fixture.attempt());

        motorContract.approved = true;
        assertThat(publisher.publish(run)).contains(run);

        JsonNode payload = JSON.readTree(jdbc.queryForObject(
                "select event_body from platform_event_outbox where message_key=?", String.class, fixture.attempt()))
                .path("payload");
        assertThat(payload.path("quality").decimalValue()).isEqualByComparingTo("0");
        assertThat(payload.path("required_minimums_met").booleanValue()).as("approval is vetoed").isFalse();
        payload.path("criteria").forEach(criterion ->
                assertThat(criterion.path("score").decimalValue()).isEqualByComparingTo("0"));
        assertThat(payload.path("criteria").size()).isGreaterThan(0);
        var published = feedback.publishedForAttempt(fixture.attempt()).orElseThrow().gradingPlan();
        assertThat(published.typeGateMet()).isFalse();
        assertThat(published.suggestedPass()).as("a pass cannot be suggested after a failed gate").isFalse();
        assertThat(correctionQueries.findById(fixture.attempt(), run, "student", true, false).getRequiredMinimumsMet())
                .as("approval stays vetoed in the read model too").isFalse();
        assertThat(published.automaticGrade()).as("the weighted explanation is kept").isGreaterThanOrEqualTo(new BigDecimal("90"));
        assertThat(correctionQueries.findById(fixture.attempt(), run, "student", true, false).getQuality())
                .isEqualByComparingTo("0");
        assertThat(publisher.publish(run)).as("a duplicate callback finds the same publication").contains(run);
        assertThat(jdbc.queryForObject("select count(*) from platform_event_outbox where message_key=?",
                Integer.class, fixture.attempt())).as("and announces nothing twice").isEqualTo(1);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {EMPTY_MAIN, PRINTING_MAIN})
    void aCriterionWithNothingToMeasureLeavesTheGradeAndTheRunStillReachesTheModelTierAndPublishes(String source,
            org.springframework.boot.test.system.CapturedOutput output) {
        frozenSources = List.of(SourceFile.builder().path("Main.java").content(source).build());
        peer.score = 60;
        var fixture = evidenceFixture(deadCodeDocument(), "quality");

        new GradingPlanDeterministicWorker(dispatch, 50, clock).dispatchDue();
        UUID run = runs.findByAttemptId(fixture.attempt()).orElseThrow().getId();

        assertThat(runs.findById(run).orElseThrow().getState()).isEqualTo(GradingPlanRunEntity.State.RUNNING);
        var dead = jdbc.queryForMap("select state, score, reason, claim_token, next_action_at from grading_plan_run_items"
                + " where run_id=? and item_id='dead_code'", run);
        assertThat(dead).containsEntry("STATE", "NOT_APPLICABLE").containsEntry("SCORE", null)
                .containsEntry("REASON", "NOTHING_TO_MEASURE").containsEntry("CLAIM_TOKEN", null)
                .containsEntry("NEXT_ACTION_AT", null);
        // The decision is logged at INFO (silent under the default WARN root); the row above is its durable record.
        assertThat(output.getAll()).doesNotContain(source);

        runModelTier(fixture);

        assertThat(runs.findById(run).orElseThrow().getState()).isEqualTo(GradingPlanRunEntity.State.READY_TO_PUBLISH);
        var calculated = coordinator.calculated(run).orElseThrow();
        // (100 * 50 + 60 * 30) / (50 + 30) = 85: the 20 points of the criterion without a measurement are redistributed.
        assertThat(calculated.automaticGrade()).isEqualByComparingTo("85");
        assertThat(calculated.items().stream().map(value -> value.effectiveWeight()).toList())
                .usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                .containsExactly(new BigDecimal("62.5"), BigDecimal.ZERO, new BigDecimal("37.5"));

        motorContract.approved = true;
        assertThat(publisher.publish(run)).contains(run);

        JsonNode payload = JSON.readTree(jdbc.queryForObject("select event_body from platform_event_outbox where message_key=?",
                String.class, fixture.attempt())).path("payload");
        assertThat(payload.path("quality").decimalValue()).isEqualByComparingTo("85");
        assertThat(payload.path("required_minimums_met").booleanValue()).isTrue();
        var criteria = payload.path("criteria");
        assertThat(criteria.size()).as("the criterion without a measurement is not announced").isEqualTo(2);
        assertThat(criteria.get(0).path("criterion_id").asText()).isEqualTo("tests");
        assertThat(criteria.get(0).path("weight").decimalValue()).isEqualByComparingTo("62.5");
        assertThat(criteria.get(0).path("score").decimalValue()).isEqualByComparingTo("100");
        assertThat(criteria.get(1).path("criterion_id").asText()).isEqualTo("quality");
        assertThat(criteria.get(1).path("weight").decimalValue()).isEqualByComparingTo("37.5");
        assertThat(criteria.get(1).path("score").decimalValue()).isEqualByComparingTo("60");

        var published = feedback.publishedForAttempt(fixture.attempt()).orElseThrow().gradingPlan();
        assertThat(published.automaticGrade()).isEqualByComparingTo("85");
        var notApplicable = published.items().stream().filter(item -> item.itemId().equals("dead_code")).findFirst().orElseThrow();
        assertThat(notApplicable.notApplicable()).isTrue();
        assertThat(notApplicable.score()).isNull();
        assertThat(notApplicable.effectiveWeight()).isEqualByComparingTo("0");
        assertThat(notApplicable.weight()).isEqualByComparingTo("20");
        var read = correctionQueries.findById(fixture.attempt(), run, "student", true, false);
        assertThat(read.getQuality()).isEqualByComparingTo("85");
        assertThat(read.getGradingPlan().items()).extracting(item -> item.notApplicable())
                .containsExactly(false, true, false);
    }

    @Test
    void aRetestRunScoresTheAiCriterionAgainThroughTheSameLedgerAndIsNeverPublished() {
        peer.score = 60;
        var fixture = mixedEvidenceFixture();
        new GradingPlanDeterministicWorker(dispatch, 50, clock).dispatchDue();
        UUID original = runs.findByAttemptId(fixture.attempt()).orElseThrow().getId();
        runModelTier(fixture);
        motorContract.approved = true;
        assertThat(publisher.publish(original)).contains(original);
        UUID regrade = UUID.randomUUID();
        jdbc.update("insert into attempt_regrade_plan_evidence (regrade_id, item_results, recorded_at,"
                + " sandbox_execution_id, tests_total, tests_passed, tests_timed_out)"
                + " values (?, '{}', ?, 'sandbox-retest', 5, 3, 0)", regrade, java.sql.Timestamp.from(Instant.now()));
        var seeds = List.of(
                new GradingPlanRunService.RetestSeed("tests", ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult
                        .State.EVALUATED, new BigDecimal("100")),
                new GradingPlanRunService.RetestSeed("quality", ar.edu.utn.frc.tup.p4.engine.rubric.plan
                        .GradingPlanItemResult.State.WAITING_TIER, null));

        UUID retest = coordinator.startRetest(original, regrade, seeds, clock.instant());

        assertThat(coordinator.startRetest(original, regrade, seeds, clock.instant()))
                .as("asking twice for the same re-correction is the same run").isEqualTo(retest);
        var retestRun = runs.findById(retest).orElseThrow();
        assertThat(retestRun.isRetest()).isTrue();
        assertThat(retestRun.getCorrectsRunId()).isEqualTo(original);
        assertThat(retestRun.getState()).isEqualTo(GradingPlanRunEntity.State.RUNNING);
        assertThat(retestRun.getExecutionId()).isEqualTo(runs.findById(original).orElseThrow().getExecutionId());
        assertThat(runs.findByAttemptId(fixture.attempt()).orElseThrow().getId())
                .as("the original run of the attempt is still the original one").isEqualTo(original);
        assertThat(runs.findRetestRegradeId(retest)).contains(regrade);
        assertThat(runs.findReadyToPublish(org.springframework.data.domain.PageRequest.of(0, 10))).doesNotContain(retest);

        peer.score = 90;
        new GradingPlanComponentWorker(components, 50, clock).dispatchDue();
        var operation = jdbc.queryForObject("select inference_id from llm_grading_inferences where plan_run_id=?",
                UUID.class, retest);
        var shown = ledger.find(operation).request().execution();
        assertThat(shown.sandboxExecutionId()).as("the AI evaluator is shown the facts of the retest")
                .isEqualTo("sandbox-retest");
        assertThat(shown.testsTotal()).isEqualTo(5);
        assertThat(shown.caseOutcomesPassed()).isEqualTo(3);
        var due = recoveryService.claimDue(clock.instant().plusSeconds(1), 50);
        recoveryHandler.handle(due.stream().filter(claim -> claim.inferenceId().equals(operation)).findFirst()
                .orElseThrow());

        var progress = coordinator.retestProgress(retest);
        assertThat(progress.state()).isEqualTo(GradingPlanRunEntity.State.READY_TO_PUBLISH);
        // (100 * 50 + 90 * 50) / 100: the deterministic score of the retest and the new AI score.
        assertThat(progress.grade()).hasValueSatisfying(grade -> assertThat(grade).isEqualByComparingTo("95"));
        assertThatThrownBy(() -> publisher.publish(retest)).isInstanceOf(GradingPlanConflictException.class);
        assertThat(jdbc.queryForObject("select count(*) from grading_plan_publications where attempt_id=?",
                Integer.class, fixture.attempt())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from llm_grading_inferences where attempt_id=?",
                Integer.class, fixture.attempt())).as("the original inference is kept for audit").isEqualTo(2);
    }

    @Test
    void aRetestRunCannotStartFromARunThatWasNotPublishedOrWithSeedsThatMissACriterion() {
        var fixture = fixture(false, true);
        UUID unpublished = coordinator.start(fixture.attempt(), fixture.execution(), fixture.now());
        var seeds = List.of(new GradingPlanRunService.RetestSeed("tests", ar.edu.utn.frc.tup.p4.engine.rubric.plan
                .GradingPlanItemResult.State.EVALUATED, BigDecimal.TEN));

        assertThatThrownBy(() -> coordinator.startRetest(unpublished, UUID.randomUUID(), seeds, clock.instant()))
                .isInstanceOf(GradingPlanConflictException.class);
        assertThat(jdbc.queryForObject("select count(*) from grading_plan_runs where attempt_id=? and kind='RETEST'",
                Integer.class, fixture.attempt())).isZero();
    }

    @Test
    void aPlanWhoseDeterministicItemsAreAllNotApplicableIsGradedByTheModelAlone() {
        frozenSources = List.of(SourceFile.builder().path("Shape.java").content(INTERFACE_ONLY).build());
        peer.score = 70;
        var config = new GradingPlanDocument.Configuration(null, null, Map.of());
        var fixture = evidenceFixture(new GradingPlanDocument(1, ProgrammingLanguage.JAVA, BigDecimal.valueOf(70), List.of(
                new GradingPlanDocument.Item("dead_code", GradingPlan.Source.DETERMINISTIC,
                        GradingPlanDocument.ReferenceType.CATALOG_CRITERION, "no_dead_code", BigDecimal.valueOf(30), 100,
                        BigDecimal.valueOf(50), config),
                new GradingPlanDocument.Item("responsibility", GradingPlan.Source.DETERMINISTIC,
                        GradingPlanDocument.ReferenceType.CATALOG_CRITERION, "single_responsibility", BigDecimal.valueOf(30),
                        100, null, config),
                new GradingPlanDocument.Item("quality", GradingPlan.Source.NON_DETERMINISTIC,
                        GradingPlanDocument.ReferenceType.LLM_CRITERION, "quality", BigDecimal.valueOf(40), 50, null,
                        new GradingPlanDocument.Configuration("Quality", "Assess design.", Map.of()))), List.of()), "quality");

        new GradingPlanDeterministicWorker(dispatch, 50, clock).dispatchDue();
        UUID run = runs.findByAttemptId(fixture.attempt()).orElseThrow().getId();
        assertThat(jdbc.queryForList("select item_id from grading_plan_run_items where run_id=? and state='NOT_APPLICABLE'"
                + " order by item_id", String.class, run)).containsExactly("dead_code", "responsibility");
        runModelTier(fixture);

        var calculated = coordinator.calculated(run).orElseThrow();
        assertThat(calculated.automaticGrade()).isEqualByComparingTo("70");
        assertThat(calculated.suggestedPass()).as("a not applicable minimum is not enforced").isTrue();
        assertThat(calculated.items().getLast().effectiveWeight()).isEqualByComparingTo("100");
        motorContract.approved = true;
        assertThat(publisher.publish(run)).contains(run);
        var criteria = JSON.readTree(jdbc.queryForObject("select event_body from platform_event_outbox where message_key=?",
                String.class, fixture.attempt())).path("payload").path("criteria");
        assertThat(criteria.size()).isEqualTo(1);
        assertThat(criteria.get(0).path("criterion_id").asText()).isEqualTo("quality");
        assertThat(criteria.get(0).path("weight").decimalValue()).isEqualByComparingTo("100");
    }

    @Test
    void aRunWhoseEveryCriterionHasNothingToMeasureGoesToReviewWithoutAGradeAndSaysWhy(
            org.springframework.boot.test.system.CapturedOutput output) {
        frozenSources = List.of(SourceFile.builder().path("Shape.java").content(INTERFACE_ONLY).build());
        var config = new GradingPlanDocument.Configuration(null, null, Map.of());
        var fixture = evidenceFixture(new GradingPlanDocument(1, ProgrammingLanguage.JAVA, BigDecimal.valueOf(70), List.of(
                new GradingPlanDocument.Item("dead_code", GradingPlan.Source.DETERMINISTIC,
                        GradingPlanDocument.ReferenceType.CATALOG_CRITERION, "no_dead_code", BigDecimal.valueOf(50), 100,
                        null, config),
                new GradingPlanDocument.Item("responsibility", GradingPlan.Source.DETERMINISTIC,
                        GradingPlanDocument.ReferenceType.CATALOG_CRITERION, "single_responsibility", BigDecimal.valueOf(50),
                        100, null, config)), List.of()), null);

        new GradingPlanDeterministicWorker(dispatch, 50, clock).dispatchDue();
        UUID run = runs.findByAttemptId(fixture.attempt()).orElseThrow().getId();

        assertThat(runs.findById(run).orElseThrow().getState()).isEqualTo(GradingPlanRunEntity.State.REVIEW_REQUIRED);
        assertThat(coordinator.calculated(run)).isEmpty();
        assertThat(output.getAll()).contains("GRADING_PLAN_RUN_REVIEW_REQUIRED runId=" + run + " reason=ALL_NOT_APPLICABLE");
        assertThat(jdbc.queryForObject("select review_reason from grading_plan_runs where run_id=?", String.class, run))
                .isEqualTo("ALL_NOT_APPLICABLE");
        assertThat(publicationDispatch.dispatch(clock.instant(), 10)).isZero();
        motorContract.approved = true;
        assertThatThrownBy(() -> publisher.publish(run)).isInstanceOf(GradingPlanConflictException.class);
        assertNoAcademicEffects(fixture);
        assertThat(jdbc.queryForObject("select count(*) from platform_event_outbox where message_key=?",
                Integer.class, fixture.attempt())).isZero();
    }

    @Test
    void aGradeNoWeightsCanReproduceSendsTheRunToADurableReviewInsteadOfRetryingForever(
            org.springframework.boot.test.system.CapturedOutput output) {
        var fixture = fixture(false, false);
        UUID run = completeDeterministicRun(fixture, 80, 100);
        motorContract.approved = true;
        org.mockito.Mockito.doReturn(false).when(motor).canAnnouncePlan(org.mockito.ArgumentMatchers.any());

        assertThat(publicationDispatch.dispatch(clock.instant(), 10)).as("nothing was published").isZero();

        assertThat(runs.findById(run).orElseThrow().getState()).isEqualTo(GradingPlanRunEntity.State.REVIEW_REQUIRED);
        assertThat(jdbc.queryForObject("select review_reason from grading_plan_runs where run_id=?", String.class, run))
                .isEqualTo("GRADE_NOT_REPRESENTABLE");
        assertThat(output.getAll()).contains("GRADING_PLAN_RUN_REVIEW_REQUIRED runId=" + run
                + " reason=GRADE_NOT_REPRESENTABLE").doesNotContain("GRADING_PLAN_PUBLICATION_FAILED");
        // Other tests leave ready runs in the shared database, so the second pass is compared with a clean count.
        org.mockito.Mockito.clearInvocations(motor);
        assertThat(publicationDispatch.dispatch(clock.instant(), 10)).isZero();
        org.mockito.Mockito.verify(motor, org.mockito.Mockito.never()).canAnnouncePlan(org.mockito.ArgumentMatchers.any());
        org.mockito.Mockito.verify(motor, org.mockito.Mockito.never()).publishPlan(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyBoolean());
        assertThat(jdbc.queryForObject("select count(*) from platform_event_outbox where message_key=?",
                Integer.class, fixture.attempt())).isZero();
        assertNoAcademicEffects(fixture);
        assertThat(jdbc.queryForObject("select count(*) from grading_plan_publications where run_id=?",
                Integer.class, run)).isZero();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(GradingPlanDeterministicEvaluator.Reason.class)
    void everyUnresolvedMeasurementKeepsItsOwnReasonInTheRowAndInTheLogWithoutContent(
            GradingPlanDeterministicEvaluator.Reason reason, org.springframework.boot.test.system.CapturedOutput output) {
        var fixture = evidenceFixture(document(false, false, 50, 50), null);
        org.mockito.Mockito.doReturn(new GradingPlanDeterministicEvaluator.Unavailable(reason)).when(evaluator)
                .evaluate(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());

        new GradingPlanDeterministicWorker(dispatch, 50, clock).dispatchDue();
        UUID run = runs.findByAttemptId(fixture.attempt()).orElseThrow().getId();

        assertThat(runs.findById(run).orElseThrow().getState()).isEqualTo(GradingPlanRunEntity.State.REVIEW_REQUIRED);
        var row = jdbc.queryForMap("select state, score, reason from grading_plan_run_items where run_id=? and item_id='tests'", run);
        assertThat(row).containsEntry("STATE", "REVIEW_REQUIRED").containsEntry("SCORE", null)
                .containsEntry("REASON", reason.name());
        assertThat(output.getAll()).contains("GRADING_PLAN_ITEM_REVIEW_REQUIRED runId=" + run + " itemId=tests reason="
                + reason.name()).doesNotContain("class Main");
        assertThat(coordinator.calculated(run)).isEmpty();
    }

    @Test
    void anUnreadableFrozenDeliveryIsReviewedAsMissingSourcesNotAsAMissingAdapter() {
        frozenSources = List.of();
        var fixture = evidenceFixture(document(false, false, 50, 50), null);

        new GradingPlanDeterministicWorker(dispatch, 50, clock).dispatchDue();
        UUID run = runs.findByAttemptId(fixture.attempt()).orElseThrow().getId();

        assertThat(jdbc.queryForObject("select reason from grading_plan_run_items where run_id=? and item_id='tests'",
                String.class, run)).isEqualTo("SOURCES_UNAVAILABLE");
        assertThat(runs.findById(run).orElseThrow().getState()).isEqualTo(GradingPlanRunEntity.State.REVIEW_REQUIRED);
    }

    @Test
    void aNotApplicableMarkIsFencedLimitedToDeterministicWorkAndAdvancesTheTier() {
        var fixture = fixture(false, true);
        UUID run = coordinator.start(fixture.attempt(), fixture.execution(), fixture.now());
        var tests = coordinator.claimNext(run, fixture.now()).orElseThrow();
        var cause = GradingPlanDeterministicEvaluator.NotApplicable.Cause.NOTHING_TO_MEASURE;

        assertThat(coordinator.markNotApplicable(tests, cause, fixture.now().plusSeconds(1))).isTrue();

        var row = jdbc.queryForMap("select state, score, reason, claim_token from grading_plan_run_items where operation_id=?",
                tests.operationId());
        assertThat(row).containsEntry("STATE", "NOT_APPLICABLE").containsEntry("SCORE", null)
                .containsEntry("REASON", "NOTHING_TO_MEASURE").containsEntry("CLAIM_TOKEN", null);
        assertThatThrownBy(() -> coordinator.markNotApplicable(tests, cause, fixture.now().plusSeconds(2)))
                .as("a spent claim cannot be reused").isInstanceOf(GradingPlanConflictException.class);
        var llm = coordinator.claimNext(run, fixture.now().plusSeconds(2)).orElseThrow();
        assertThat(llm.itemId()).isEqualTo("quality");
        assertThatThrownBy(() -> coordinator.markNotApplicable(llm, cause, fixture.now().plusSeconds(3)))
                .as("an AI criterion has its own boundary").isInstanceOf(GradingPlanConflictException.class);
    }

    @Test
    void teacherTakeoverBeforeANotApplicableMarkKeepsTheRunWithTheTeacher() {
        var fixture = fixture(false, false);
        UUID run = coordinator.start(fixture.attempt(), fixture.execution(), fixture.now());
        var claim = coordinator.claimNext(run, fixture.now()).orElseThrow();
        new TransactionTemplate(transactions).executeWithoutResult(status -> em.persist(TeacherCorrectionEntity.builder()
                .attempt(attempts.findByIdWithChallengeForUpdate(fixture.attempt()).orElseThrow())
                .version(1).userId("teacher").manualScore(90.0).creationDatetime(Instant.now()).build()));

        assertThat(coordinator.markNotApplicable(claim,
                GradingPlanDeterministicEvaluator.NotApplicable.Cause.NOTHING_TO_MEASURE, fixture.now().plusSeconds(1))).isFalse();

        assertThat(runs.findById(run).orElseThrow().getState().name()).isEqualTo("SUPERSEDED_BY_TEACHER");
    }

    @Test
    void teacherTakeoverDuringWorkRejectsLateAcceptanceAndPersistsTheAuthorityTransition() {
        var fixture = fixture(false, false);
        UUID run = coordinator.start(fixture.attempt(), fixture.execution(), fixture.now());
        var claim = coordinator.claimNext(run, fixture.now()).orElseThrow();
        new TransactionTemplate(transactions).executeWithoutResult(status -> em.persist(TeacherCorrectionEntity.builder()
                .attempt(attempts.findByIdWithChallengeForUpdate(fixture.attempt()).orElseThrow())
                .version(1).userId("teacher").manualScore(90.0).creationDatetime(Instant.now()).build()));
        assertThat(coordinator.completeDeterministic(claim, BigDecimal.ZERO, fixture.now().plusSeconds(1))).isFalse();
        assertThat(runs.findById(run).orElseThrow().getState().name()).isEqualTo("SUPERSEDED_BY_TEACHER");
        assertThat(coordinator.calculated(run)).isEmpty();
    }

    @Test
    void laterAuthoringEditsNeverChangeThePinnedRunPolicy() {
        var fixture = fixture(false, false);
        UUID run = coordinator.start(fixture.attempt(), fixture.execution(), fixture.now());
        var original = authoring.read(fixture.challenge(), "teacher").candidate();
        var changed = document(false, false, 20, 80);
        authoring.save(fixture.challenge(), "teacher", new GradingPlanViews.WriteRequest(original.planVersionId(), changed));
        var first = coordinator.claimNext(run, fixture.now()).orElseThrow();
        coordinator.completeDeterministic(first, BigDecimal.valueOf(40), fixture.now().plusSeconds(1));
        var second = coordinator.claimNext(run, fixture.now().plusSeconds(1)).orElseThrow();
        coordinator.completeDeterministic(second, BigDecimal.valueOf(100), fixture.now().plusSeconds(2));
        assertThat(coordinator.calculated(run).orElseThrow().automaticGrade()).isEqualByComparingTo("70");
    }

    @Test
    void foreignExecutionCannotCreateARunAndLlmCannotBypassItsPrivateSafetyBoundary() {
        var fixture = fixture(false, true);
        var foreign = fixture(false, false);
        assertThatThrownBy(() -> coordinator.start(fixture.attempt(), foreign.execution(), fixture.now()))
                .isInstanceOf(GradingPlanConflictException.class);
        UUID run = coordinator.start(fixture.attempt(), fixture.execution(), fixture.now());
        var first = coordinator.claimNext(run, fixture.now()).orElseThrow();
        coordinator.completeDeterministic(first, BigDecimal.valueOf(80), fixture.now().plusSeconds(1));
        var llm = coordinator.claimNext(run, fixture.now().plusSeconds(1)).orElseThrow();
        assertThatThrownBy(() -> coordinator.completeDeterministic(llm, BigDecimal.valueOf(90), fixture.now().plusSeconds(2)))
                .isInstanceOf(GradingPlanConflictException.class);
        assertThatThrownBy(() -> coordinator.retryDeterministic(llm, fixture.now().plusSeconds(10), fixture.now().plusSeconds(2)))
                .isInstanceOf(GradingPlanConflictException.class);
        assertThat(coordinator.calculated(run)).isEmpty();
    }

    @Test
    void independentLlmItemsKeepGenerationOneAndOriginalBytesWithoutAcademicPublicationOrDispatch() {
        var fixture = twoLlmFixture();
        UUID run = coordinator.start(fixture.attempt(), fixture.execution(), fixture.now());
        var tests = coordinator.claimNext(run, fixture.now()).orElseThrow();
        coordinator.completeDeterministic(tests, BigDecimal.valueOf(40), fixture.now().plusSeconds(1));
        var first = coordinator.claimNext(run, fixture.now().plusSeconds(1)).orElseThrow();
        var second = coordinator.claimNext(run, fixture.now().plusSeconds(1)).orElseThrow();
        var left = request(fixture, first, true);
        var right = request(fixture, second, true);

        assertThat(reserve(first, left, fixture.now().plusSeconds(2))).contains(first.operationId());
        assertThat(reserve(second, right, fixture.now().plusSeconds(2))).contains(second.operationId());
        String bytes = ledger.find(first.operationId()).prompt().inputJson();
        assertThat(reserve(first, left, fixture.now().plusSeconds(60))).contains(first.operationId());
        assertThat(ledger.find(first.operationId()).prompt().inputJson()).isEqualTo(bytes);
        assertThat(jdbc.queryForList("select generation from llm_grading_inferences where attempt_id=?", Integer.class, fixture.attempt()))
                .containsExactly(1, 1);
        assertThat(jdbc.queryForObject("select count(*) from llm_grading_inferences where attempt_id=? "
                + "and plan_operation_id=inference_id and recovery_action='RETRY_DISPATCH' and dispatch_count=0"
                + " and correction_finalized_at is null", Integer.class, fixture.attempt()))
                .as("every reservation schedules its own dispatch without sending it here").isEqualTo(2);
        assertThat(coordinator.calculated(run)).isEmpty();
        assertThat(coordinator.claimNext(run, fixture.now().plusSeconds(120))).isEmpty();
        assertThatThrownBy(() -> ledger.claim(first.operationId())).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> ledger.reserve(left)).isInstanceOf(IllegalStateException.class);
        for (String table : List.of("llm_grading_feedback", "attempt_published_grades")) {
            assertThat(jdbc.queryForObject("select count(*) from " + table + " where attempt_id=?", Integer.class, fixture.attempt())).isZero();
        }
    }

    @Test
    void unapprovedProjectionAndChangedOriginalInputsCannotReserveOrOverwriteAnOperation() {
        var fixture = fixture(false, true);
        UUID run = coordinator.start(fixture.attempt(), fixture.execution(), fixture.now());
        coordinator.completeDeterministic(coordinator.claimNext(run, fixture.now()).orElseThrow(), BigDecimal.valueOf(80), fixture.now());
        var claim = coordinator.claimNext(run, fixture.now()).orElseThrow();
        var unapproved = request(fixture, claim, false);
        assertThatThrownBy(() -> reserve(claim, unapproved, fixture.now())).isInstanceOf(GradingPlanConflictException.class);
        var accepted = request(fixture, claim, true);
        var wrongSha = new GradingInferenceRequest(accepted.inferenceId(), accepted.selection(),
                new GradingInferenceRequest.Submission(fixture.attempt(), fixture.challenge(), "cohort", "b".repeat(40),
                        ProgrammingLanguage.JAVA, "Solve the exercise.", accepted.submission().files()), accepted.execution());
        assertThatThrownBy(() -> reserve(claim, wrongSha, fixture.now())).isInstanceOf(GradingPlanConflictException.class);
        jdbc.update("update executions set status='WAITING' where execution_id=?", fixture.execution());
        assertThatThrownBy(() -> reserve(claim, accepted, fixture.now())).isInstanceOf(GradingPlanConflictException.class);
        jdbc.update("update executions set status='DONE' where execution_id=?", fixture.execution());
        assertThat(jdbc.queryForObject("select count(*) from llm_grading_inferences where attempt_id=?", Integer.class, fixture.attempt())).isZero();
        reserve(claim, accepted, fixture.now());
        var changed = new GradingInferenceRequest(accepted.inferenceId(), accepted.selection(),
                new GradingInferenceRequest.Submission(fixture.attempt(), fixture.challenge(), "cohort", SHA, ProgrammingLanguage.JAVA,
                        "Solve the exercise.", List.of(SourceFile.builder().path("Main.java").content("class Changed {}").build())), accepted.execution());
        assertThatThrownBy(() -> reserve(claim, changed, fixture.now())).isInstanceOf(GradingPlanConflictException.class);
        assertThat(ledger.find(claim.operationId()).request()).isEqualTo(accepted);
    }

    @Test
    void rollbackRemovesPrivateReservationAndHandoffTogetherAndStaleLeaseCannotAllocateIt() {
        var fixture = fixture(false, true);
        UUID run = coordinator.start(fixture.attempt(), fixture.execution(), fixture.now());
        coordinator.completeDeterministic(coordinator.claimNext(run, fixture.now()).orElseThrow(), BigDecimal.valueOf(80), fixture.now());
        var first = coordinator.claimNext(run, fixture.now()).orElseThrow();
        var request = request(fixture, first, true);
        var recovered = coordinator.claimNext(run, fixture.now().plusSeconds(31)).orElseThrow();
        assertThatThrownBy(() -> reserve(first, request, fixture.now().plusSeconds(32)))
                .isInstanceOf(GradingPlanConflictException.class);
        assertThatThrownBy(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
            reserve(recovered, request, fixture.now().plusSeconds(32));
            throw new IllegalStateException("Synthetic rollback");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("select count(*) from llm_grading_inferences where attempt_id=?", Integer.class, fixture.attempt())).isZero();
        assertThat(jdbc.queryForObject("select state from grading_plan_run_items where operation_id=?", String.class, first.operationId()))
                .isEqualTo("RUNNING");
        assertThat(reserve(recovered, request, fixture.now().plusSeconds(32))).contains(first.operationId());
    }

    @Test
    void concurrentReservationReplayKeepsOneOriginalLedgerRow() throws Exception {
        var fixture = fixture(false, true);
        UUID run = coordinator.start(fixture.attempt(), fixture.execution(), fixture.now());
        coordinator.completeDeterministic(coordinator.claimNext(run, fixture.now()).orElseThrow(), BigDecimal.valueOf(80), fixture.now());
        var claim = coordinator.claimNext(run, fixture.now()).orElseThrow();
        var request = request(fixture, claim, true);
        var start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var a = workers.submit(() -> { start.await(); return reserve(claim, request, fixture.now()).orElseThrow(); });
            var b = workers.submit(() -> { start.await(); return reserve(claim, request, fixture.now()).orElseThrow(); });
            start.countDown();
            assertThat(a.get(20, TimeUnit.SECONDS)).isEqualTo(b.get(20, TimeUnit.SECONDS)).isEqualTo(claim.operationId());
        }
        assertThat(jdbc.queryForObject("select count(*) from llm_grading_inferences where attempt_id=?", Integer.class, fixture.attempt())).isEqualTo(1);
    }

    @Test
    void aDisabledMasterPermissionSendsTheOperationToReviewWithoutAnyLedgerRow() {
        var fixture = twoLlmFixture();
        UUID run = coordinator.start(fixture.attempt(), fixture.execution(), fixture.now());
        coordinator.completeDeterministic(coordinator.claimNext(run, fixture.now()).orElseThrow(),
                BigDecimal.valueOf(40), fixture.now());
        var claim = coordinator.claimNext(run, fixture.now().plusSeconds(1)).orElseThrow();
        var request = request(fixture, claim, true);
        permission.value = AiPermission.DISABLED;

        assertThat(admission.reserve(claim, request, fixture.now().plusSeconds(2))).isEmpty();

        assertThat(jdbc.queryForObject("select count(*) from llm_grading_inferences where attempt_id=?",
                Integer.class, fixture.attempt())).isZero();
        assertThat(runs.findById(run).orElseThrow().getState())
                .isEqualTo(GradingPlanRunEntity.State.REVIEW_REQUIRED);
        assertThat(jdbc.queryForObject("select reason from grading_plan_run_items where operation_id=?",
                String.class, claim.operationId())).isEqualTo("PERMISSION_DISABLED");
    }

    @Test
    void anUnavailableMasterPermissionWaitsWithoutAssumingItIsGrantedAndSpendsNothing() {
        var fixture = twoLlmFixture();
        UUID run = coordinator.start(fixture.attempt(), fixture.execution(), fixture.now());
        coordinator.completeDeterministic(coordinator.claimNext(run, fixture.now()).orElseThrow(),
                BigDecimal.valueOf(40), fixture.now());
        var claim = coordinator.claimNext(run, fixture.now().plusSeconds(1)).orElseThrow();
        var request = request(fixture, claim, true);
        permission.value = AiPermission.UNAVAILABLE;

        assertThat(admission.reserve(claim, request, fixture.now().plusSeconds(2))).isEmpty();

        assertThat(jdbc.queryForObject("select count(*) from llm_grading_inferences where attempt_id=?",
                Integer.class, fixture.attempt())).isZero();
        assertThat(runs.findById(run).orElseThrow().getState()).isEqualTo(GradingPlanRunEntity.State.RUNNING);
        assertThat(jdbc.queryForObject("select state from grading_plan_run_items where operation_id=?",
                String.class, claim.operationId())).isEqualTo("RUNNING");
    }

    @Test
    void aSwitchedOffPracticalAttemptGoesToReviewWithoutReserving() {
        var fixture = twoLlmFixture();
        UUID run = coordinator.start(fixture.attempt(), fixture.execution(), fixture.now());
        coordinator.completeDeterministic(coordinator.claimNext(run, fixture.now()).orElseThrow(),
                BigDecimal.valueOf(40), fixture.now());
        var claim = coordinator.claimNext(run, fixture.now().plusSeconds(1)).orElseThrow();
        var request = request(fixture, claim, true);
        jdbc.update("update attempts set llm_allowed=false where attempt_id=?", fixture.attempt());

        assertThat(admission.reserve(claim, request, fixture.now().plusSeconds(2))).isEmpty();

        assertThat(jdbc.queryForObject("select count(*) from llm_grading_inferences where attempt_id=?",
                Integer.class, fixture.attempt())).isZero();
        assertThat(runs.findById(run).orElseThrow().getState())
                .isEqualTo(GradingPlanRunEntity.State.REVIEW_REQUIRED);
        assertThat(jdbc.queryForObject("select reason from grading_plan_run_items where operation_id=?",
                String.class, claim.operationId())).isEqualTo("PRACTICAL_SWITCH_DISABLED");
    }

    @Test
    void aRepeatedOperationStaysTheSameAllocationAfterThePermissionIsRevoked() {
        var fixture = twoLlmFixture();
        UUID run = coordinator.start(fixture.attempt(), fixture.execution(), fixture.now());
        coordinator.completeDeterministic(coordinator.claimNext(run, fixture.now()).orElseThrow(),
                BigDecimal.valueOf(40), fixture.now());
        var claim = coordinator.claimNext(run, fixture.now().plusSeconds(1)).orElseThrow();
        var request = request(fixture, claim, true);
        assertThat(admission.reserve(claim, request, fixture.now().plusSeconds(2))).contains(claim.operationId());
        permission.value = AiPermission.DISABLED;

        assertThat(admission.reserve(claim, request, fixture.now().plusSeconds(60))).contains(claim.operationId());

        assertThat(jdbc.queryForObject("select count(*) from llm_grading_inferences where plan_run_id=?",
                Integer.class, run)).isEqualTo(1);
    }

    @Test
    void thePinnedPlanNeverReservesMoreOperationsThanItsLlmCriteria() {
        var fixture = twoLlmFixture();
        UUID run = coordinator.start(fixture.attempt(), fixture.execution(), fixture.now());
        coordinator.completeDeterministic(coordinator.claimNext(run, fixture.now()).orElseThrow(),
                BigDecimal.valueOf(40), fixture.now());
        var first = coordinator.claimNext(run, fixture.now().plusSeconds(1)).orElseThrow();
        var second = coordinator.claimNext(run, fixture.now().plusSeconds(1)).orElseThrow();
        assertThat(admission.reserve(first, request(fixture, first, true), fixture.now().plusSeconds(2)))
                .contains(first.operationId());
        assertThat(admission.reserve(second, request(fixture, second, true), fixture.now().plusSeconds(2)))
                .contains(second.operationId());

        assertThat(jdbc.queryForObject("select count(*) from llm_grading_inferences where plan_run_id=?",
                Integer.class, run)).isEqualTo(2);
        assertThat(coordinator.claimNext(run, fixture.now().plusSeconds(120))).isEmpty();
    }

    @Test
    void teacherTakeoverBeforeReservationPersistsSupersessionWithoutCreatingAnyInference() {        var fixture = fixture(false, true);
        UUID run = coordinator.start(fixture.attempt(), fixture.execution(), fixture.now());
        coordinator.completeDeterministic(coordinator.claimNext(run, fixture.now()).orElseThrow(), BigDecimal.valueOf(80), fixture.now());
        var claim = coordinator.claimNext(run, fixture.now()).orElseThrow();
        var request = request(fixture, claim, true);
        new TransactionTemplate(transactions).executeWithoutResult(status -> em.persist(TeacherCorrectionEntity.builder()
                .attempt(attempts.findByIdWithChallengeForUpdate(fixture.attempt()).orElseThrow())
                .version(1).userId("teacher").manualScore(90.0).creationDatetime(Instant.now()).build()));
        assertThat(reserve(claim, request, fixture.now())).isEmpty();
        assertThat(runs.findById(run).orElseThrow().getState().name()).isEqualTo("SUPERSEDED_BY_TEACHER");
        assertThat(jdbc.queryForObject("select count(*) from llm_grading_inferences where attempt_id=?", Integer.class, fixture.attempt())).isZero();
    }

    @Test
    void futureTierAndDeterministicOwnershipCannotBeForgedIntoAnLlmReservation() {
        var fixture = fixture(false, true);
        UUID run = coordinator.start(fixture.attempt(), fixture.execution(), fixture.now());
        var tests = coordinator.claimNext(run, fixture.now()).orElseThrow();
        UUID futureOperation = jdbc.queryForObject("select operation_id from grading_plan_run_items where run_id=? and item_id='quality'",
                UUID.class, run);
        var future = new GradingPlanRunService.Claim(run, tests.planVersionId(), "quality", futureOperation, UUID.randomUUID(),
                fixture.execution(), SHA, GradingPlan.Source.NON_DETERMINISTIC);
        var prepared = request(fixture, future, true);
        assertThatThrownBy(() -> reserve(future, prepared, fixture.now())).isInstanceOf(GradingPlanConflictException.class);
        var spoofed = new GradingPlanRunService.Claim(run, tests.planVersionId(), tests.itemId(), tests.operationId(), tests.token(),
                fixture.execution(), SHA, GradingPlan.Source.NON_DETERMINISTIC);
        assertThatThrownBy(() -> reserve(spoofed, prepared, fixture.now())).isInstanceOf(GradingPlanConflictException.class);
        assertThat(jdbc.queryForObject("select count(*) from llm_grading_inferences where attempt_id=?", Integer.class, fixture.attempt())).isZero();
    }

    @Test
    void safeComponentsAdvancePrivatelyAndReplayDoesNotRepeatReviewOrFinalizeAnAcademicGrade() {
        var fixture = twoLlmFixture();
        UUID run = coordinator.start(fixture.attempt(), fixture.execution(), fixture.now());
        coordinator.completeDeterministic(coordinator.claimNext(run, fixture.now()).orElseThrow(), BigDecimal.valueOf(40), fixture.now());
        var a = coordinator.claimNext(run, fixture.now()).orElseThrow();
        var b = coordinator.claimNext(run, fixture.now()).orElseThrow();
        var left = request(fixture, a, true);
        var right = request(fixture, b, true);
        reserve(a, left, fixture.now());
        reserve(b, right, fixture.now());
        completeProvider(left, 90);
        assertThat(acceptance.accept(a.operationId())).isTrue();
        assertThat(coordinator.calculated(run)).isEmpty();
        assertThat(acceptance.accept(a.operationId())).isTrue();
        assertThat(safety.calls).hasValue(1);
        completeProvider(right, 80);
        assertThat(acceptance.accept(b.operationId())).isTrue();
        assertThat(coordinator.calculated(run).orElseThrow().automaticGrade()).isEqualByComparingTo("62.50");
        assertThat(coordinator.calculated(run).orElseThrow().suggestedPass()).isFalse();
        assertNoAcademicEffects(fixture);
        assertThat(jdbc.queryForObject("select count(*) from grading_plan_llm_results where operation_id in (?,?)",
                Integer.class, a.operationId(), b.operationId())).isEqualTo(2);
    }

    @Test
    void pendingUnsafeAndForeignResultsCannotProduceAnAcceptedComponent() {
        var fixture = fixture(false, true);
        var claim = reservedLlm(fixture);
        var request = ledger.find(claim.operationId()).request();
        assertThatThrownBy(() -> acceptance.accept(UUID.randomUUID())).isInstanceOf(GradingPlanConflictException.class);
        assertThatThrownBy(() -> acceptance.accept(claim.operationId())).isInstanceOf(
                GradingPlanConflictException.class);
        assertThat(safety.calls).hasValue(0);
        completeProvider(request, 90);
        safety.approve = false;
        assertThatThrownBy(() -> acceptance.accept(claim.operationId())).isInstanceOf(
                ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeReviewConflictException.class);
        assertThat(jdbc.queryForObject("select score from grading_plan_run_items where operation_id=?", BigDecimal.class, claim.operationId())).isNull();
        assertNoAcademicEffects(fixture);
    }

    @Test
    void teacherWinningDuringIndependentReviewPreventsPrivateAcceptanceAndPersistsSupersession() {
        var fixture = fixture(false, true);
        var claim = reservedLlm(fixture);
        completeProvider(ledger.find(claim.operationId()).request(), 90);
        safety.after = () -> new TransactionTemplate(transactions).executeWithoutResult(status -> em.persist(TeacherCorrectionEntity.builder()
                .attempt(attempts.findByIdWithChallengeForUpdate(fixture.attempt()).orElseThrow())
                .version(1).userId("teacher").manualScore(90.0).creationDatetime(Instant.now()).build()));
        assertThat(acceptance.accept(claim.operationId())).isFalse();
        assertThat(runs.findById(claim.runId()).orElseThrow().getState().name()).isEqualTo("SUPERSEDED_BY_TEACHER");
        assertThat(jdbc.queryForObject("select count(*) from grading_plan_llm_results where operation_id=?", Integer.class, claim.operationId())).isZero();
        assertNoAcademicEffects(fixture);
    }

    @Test
    void privateAcceptanceRollbackRestoresItemAndReviewCannotTransferToAnotherOperation() {
        var fixture = fixture(false, true);
        var claim = reservedLlm(fixture);
        completeProvider(ledger.find(claim.operationId()).request(), 90);
        var reviewed = preparation.prepare(ledger.find(claim.operationId()));
        var other = fixture(false, true);
        var foreign = reservedLlm(other);
        completeProvider(ledger.find(foreign.operationId()).request(), 90);
        assertThatThrownBy(() -> coordinator.completeLlm(foreign.operationId(), reviewed, Instant.now()))
                .isInstanceOf(GradingPlanConflictException.class);
        assertThatThrownBy(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
            coordinator.completeLlm(claim.operationId(), reviewed, Instant.now());
            em.flush();
            throw new IllegalStateException("Synthetic private acceptance rollback");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("select count(*) from grading_plan_llm_results where operation_id=?", Integer.class, claim.operationId())).isZero();
        assertThat(jdbc.queryForObject("select state from grading_plan_run_items where operation_id=?", String.class, claim.operationId()))
                .isEqualTo("WAITING_EXTERNAL");
        assertThat(acceptance.accept(claim.operationId())).isTrue();
        assertNoAcademicEffects(fixture);
    }

    @Test
    void existingRetentionHoldStopsReviewAndAHoldTakenDuringReviewStopsAcceptance() {
        var fixture = fixture(false, true);
        var claim = reservedLlm(fixture);
        completeProvider(ledger.find(claim.operationId()).request(), 90);
        new TransactionTemplate(transactions).executeWithoutResult(status ->
                em.find(LlmGradingInferenceEntity.class, claim.operationId()).recordRetentionBoundary(null, true, Instant.now()));
        assertThatThrownBy(() -> acceptance.accept(claim.operationId())).isInstanceOf(GradingPlanConflictException.class);
        assertThat(safety.calls).hasValue(0);
        new TransactionTemplate(transactions).executeWithoutResult(status ->
                em.find(LlmGradingInferenceEntity.class, claim.operationId()).recordRetentionBoundary(null, false, Instant.now()));
        safety.after = () -> new TransactionTemplate(transactions).executeWithoutResult(status ->
                em.find(LlmGradingInferenceEntity.class, claim.operationId()).recordRetentionBoundary(null, true, Instant.now()));
        assertThatThrownBy(() -> acceptance.accept(claim.operationId())).isInstanceOf(GradingPlanConflictException.class);
        assertThat(safety.calls).hasValue(1);
        assertThat(jdbc.queryForObject("select count(*) from grading_plan_llm_results where operation_id=?", Integer.class, claim.operationId())).isZero();
        assertNoAcademicEffects(fixture);
    }

    @Test
    void concurrentSafeAcceptanceInsertsOnePrivateResultAndNeverPublishes() throws Exception {
        var fixture = fixture(false, true);
        var claim = reservedLlm(fixture);
        completeProvider(ledger.find(claim.operationId()).request(), 90);
        var start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var a = workers.submit(() -> { start.await(); return acceptance.accept(claim.operationId()); });
            var b = workers.submit(() -> { start.await(); return acceptance.accept(claim.operationId()); });
            start.countDown();
            assertThat(a.get(20, TimeUnit.SECONDS)).isTrue();
            assertThat(b.get(20, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(jdbc.queryForObject("select count(*) from grading_plan_llm_results where operation_id=?", Integer.class, claim.operationId())).isEqualTo(1);
        assertNoAcademicEffects(fixture);
    }

    @Test
    void globalPublicationReusesFeedbackDraftsAndOneOutboxGradeWithoutInventingAnInference() {
        var fixture = fixture(false, false);
        UUID run = completeDeterministicRun(fixture, 80, 100);
        assertThatThrownBy(() -> publisher.publish(run)).isInstanceOf(GradingPlanConflictException.class);
        assertNoAcademicEffects(fixture);
        motorContract.approved = true;
        assertThat(publisher.publish(run)).contains(run);
        var original = feedback.publishedForAttempt(fixture.attempt()).orElseThrow();
        assertThat(original.feedbackId()).isEqualTo(run);
        assertThat(original.grade()).isEqualByComparingTo("90");
        assertThat(original.gradingPlan().automaticGrade()).isEqualByComparingTo("90");
        assertThat(publisher.publish(run)).contains(run);
        assertThat(jdbc.queryForObject("select count(*) from platform_event_outbox where message_key=?", Integer.class, fixture.attempt())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select quality from attempt_published_grades where attempt_id=?", BigDecimal.class, fixture.attempt())).isEqualByComparingTo("90");
        assertThat(jdbc.queryForObject("select count(*) from llm_grading_inferences where attempt_id=?", Integer.class, fixture.attempt())).isZero();
        feedback.openDraft(fixture.attempt(), "teacher");
        feedback.editDraft(fixture.attempt(), "teacher", new LlmGradingFeedbackService.Edits("Private teacher amendment", null, null, null));
        assertThat(feedback.publishedForAttempt(fixture.attempt()).orElseThrow().content().summary()).doesNotContain("Private teacher amendment");
        var amended = feedback.publishDraft(fixture.attempt(), "teacher");
        assertThat(amended.feedbackId()).isEqualTo(run);
        assertThat(amended.revision()).isEqualTo(2);
        assertThat(amended.content().summary()).isEqualTo("Private teacher amendment");
        assertThat(amended.gradingPlan().automaticGrade()).isEqualByComparingTo("90");
        assertThat(publisher.publish(run)).contains(run);
        assertThat(feedback.publishedForAttempt(fixture.attempt()).orElseThrow()).isEqualTo(amended);
        var read = correctionQueries.findById(fixture.attempt(), run, "student", true, false);
        assertThat(read.getCorrectionId()).isEqualTo(run);
        assertThat(read.getQuality()).isEqualByComparingTo("90");
        assertThat(read.getGradingPlan().automaticGrade()).isEqualByComparingTo("90");
        new TransactionTemplate(transactions).executeWithoutResult(status -> em.persist(TeacherCorrectionEntity.builder()
                .attempt(attempts.findByIdWithChallengeForUpdate(fixture.attempt()).orElseThrow())
                .version(1).userId("teacher").manualScore(95.0).creationDatetime(Instant.now()).build()));
        assertThat(publisher.publish(run)).contains(run);
        var effective = feedback.publishedForAttempt(fixture.attempt()).orElseThrow();
        assertThat(effective.grade()).isEqualByComparingTo("95");
        assertThat(effective.gradingPlan().automaticGrade()).isEqualByComparingTo("90");
        assertThat(jdbc.queryForObject("select quality from attempt_published_grades where attempt_id=?", BigDecimal.class, fixture.attempt()))
                .isEqualByComparingTo("90");
        // Seed a confirmed adjustment; PostgreSQL tests exercise the actual advisory-locked writer.
        adjustments.insert(new ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustment(UUID.randomUUID(), fixture.attempt(),
                2, new BigDecimal("90.00"), new BigDecimal("87.00"), "Confirmed fixture rectification", "teacher", Instant.now(), run,
                null, GradeAdjustmentOrigin.MANUAL, null, false));
        var rectified = correctionQueries.findLatest(fixture.attempt(), "student", true, false);
        assertThat(rectified.getQuality()).isEqualByComparingTo("87");
        assertThat(rectified.getGradingFeedback().grade()).isEqualByComparingTo("87");
        assertThat(rectified.getGradingPlan().automaticGrade()).isEqualByComparingTo("90");
        var recovered = correctionQueries.findLatest(fixture.attempt(), "motor", false, true);
        assertThat(recovered.getQuality()).isEqualByComparingTo("90");
        assertThat(recovered.getFinalQuality()).isEqualByComparingTo("87");
        assertThat(recovered.getGradeRevision()).isEqualTo(2);
    }

    @ParameterizedTest
    @CsvSource({"70, 90, 65, true, 82.50", "10, 49, 100, false, 94.90",
            "70, 90.125123456789, 65, true, 82.59"})
    void aHybridPublicationCarriesEveryOriginalCriterionWithItsGlobalWeight(int testsWeight,
            BigDecimal testsScore, int qualityScore, boolean minimumsMet, String expectedQuality) {
        var fixture = fixture(document(false, true, testsWeight, 100 - testsWeight));
        UUID run = coordinator.start(fixture.attempt(), fixture.execution(), fixture.now());
        coordinator.completeDeterministic(coordinator.claimNext(run, fixture.now()).orElseThrow(),
                testsScore, fixture.now());
        motorContract.approved = true;
        assertThatThrownBy(() -> publisher.publish(run)).isInstanceOf(GradingPlanConflictException.class);
        assertNoAcademicEffects(fixture);
        var claim = coordinator.claimNext(run, fixture.now()).orElseThrow();
        reserve(claim, request(fixture, claim, true), fixture.now());
        completeProvider(ledger.find(claim.operationId()).request(), qualityScore);
        assertThat(acceptance.accept(claim.operationId())).isTrue();

        assertThat(publisher.publish(run)).contains(run);

        String body = jdbc.queryForObject("select event_body from platform_event_outbox where message_key=?",
                String.class, fixture.attempt());
        JsonNode payload = JSON.readTree(body).path("payload");
        assertThat(payload.path("quality").decimalValue()).isEqualByComparingTo(expectedQuality);
        assertThat(payload.path("correction_id").asText()).isEqualTo(run.toString());
        assertThat(payload.path("required_minimums_met").booleanValue()).isEqualTo(minimumsMet);
        var criteria = payload.path("criteria");
        assertThat(criteria.isArray()).isTrue();
        assertThat(criteria.size()).isEqualTo(2);
        assertThat(criteria.get(0).path("criterion_id").asText()).isEqualTo("tests");
        assertThat(criteria.get(0).path("label").asText()).isEqualTo("Correctitud funcional");
        assertThat(criteria.get(0).path("weight").decimalValue()).isEqualByComparingTo(BigDecimal.valueOf(testsWeight));
        assertThat(criteria.get(0).path("score").decimalValue()).isEqualByComparingTo(testsScore);
        assertThat(criteria.get(1).path("criterion_id").asText()).isEqualTo("quality");
        assertThat(criteria.get(1).path("weight").decimalValue()).isEqualByComparingTo(BigDecimal.valueOf(100 - testsWeight));
        assertThat(criteria.get(1).path("score").decimalValue()).isEqualByComparingTo(BigDecimal.valueOf(qualityScore));
        assertThat(publisher.publish(run)).contains(run);
        assertThat(jdbc.queryForObject("select event_body from platform_event_outbox where message_key=?",
                String.class, fixture.attempt())).isEqualTo(body);

        var recovered = correctionQueries.findLatest(fixture.attempt(), "motor", false, true);
        String httpBody = httpMapper.writeValueAsString(recovered);
        JsonNode wire = JSON.readTree(httpBody);
        assertThat(wire.path("correction_id").asText()).isEqualTo(run.toString());
        assertThat(wire.path("quality").decimalValue()).isEqualByComparingTo(expectedQuality);
        assertThat(wire.path("required_minimums_met").booleanValue()).isEqualTo(minimumsMet);
        assertThat(wire.at("/grading_plan/automatic_grade").decimalValue()).isEqualByComparingTo(expectedQuality);
        var items = wire.at("/grading_plan/items");
        assertThat(items.size()).isEqualTo(2);
        for (int index = 0; index < items.size(); index++) {
            assertThat(items.get(index).path("item_id")).isEqualTo(criteria.get(index).path("criterion_id"));
            assertThat(items.get(index).path("weight").decimalValue())
                    .isEqualByComparingTo(criteria.get(index).path("weight").decimalValue());
            assertThat(items.get(index).path("score").decimalValue())
                    .isEqualByComparingTo(criteria.get(index).path("score").decimalValue());
        }

        adjustments.insert(new GradeAdjustment(UUID.randomUUID(),
                fixture.attempt(), 2, new BigDecimal(expectedQuality), new BigDecimal("99.00"), "Confirmed rectification",
                "teacher", Instant.now(), run, null, GradeAdjustmentOrigin.MANUAL, null, false));
        var rectified = correctionQueries.findLatest(fixture.attempt(), "motor", false, true);
        assertThat(rectified.getCorrectionId()).isEqualTo(run);
        assertThat(rectified.getQuality()).isEqualByComparingTo(expectedQuality);
        assertThat(rectified.getFinalQuality()).isEqualByComparingTo("99");
        assertThat(rectified.getGradeRevision()).isEqualTo(2);
        assertThat(rectified.getRequiredMinimumsMet()).isEqualTo(minimumsMet);
        assertThat(rectified.getGradingPlan()).isEqualTo(recovered.getGradingPlan());
        var byId = correctionQueries.findById(fixture.attempt(), run, "motor", false, true);
        assertThat(byId.getCorrectionId()).isEqualTo(run);
        assertThat(byId.getGradingPlan()).isEqualTo(recovered.getGradingPlan());
        assertThat(byId.getRequiredMinimumsMet()).isEqualTo(minimumsMet);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"MANUAL", "MIXED"})
    void aPinnedPlanCannotPublishWithoutAnExplicitAutomaticGradingMode(String mode) {
        var fixture = fixture(document(false, false, 50, 50), mode);
        UUID run = completeDeterministicRun(fixture, 80, 100);
        motorContract.approved = true;

        assertThatThrownBy(() -> publisher.publish(run)).isInstanceOf(GradingPlanConflictException.class)
                .hasMessageContaining("AUTOMATIC");

        assertNoAcademicEffects(fixture);
        assertThat(jdbc.queryForObject("select count(*) from platform_event_outbox where message_key=?",
                Integer.class, fixture.attempt())).isZero();
        assertThat(runs.findById(run).orElseThrow().getState()).isEqualTo(GradingPlanRunEntity.State.READY_TO_PUBLISH);
    }

    @Test
    void globalOutboxFailureRollsBackPublicationFeedbackAuditFinalityFirstGradeAndRunState() {
        var fixture = fixture(false, true);
        var claim = reservedLlm(fixture);
        completeProvider(ledger.find(claim.operationId()).request(), 90);
        acceptance.accept(claim.operationId());
        motorContract.approved = true;
        org.mockito.Mockito.doAnswer(invocation -> {
            invocation.callRealMethod();
            throw new IllegalStateException("Synthetic failure after durable Motor handoff");
        }).when(motor).publishPlan(org.mockito.ArgumentMatchers.eq(fixture.attempt()),
                org.mockito.ArgumentMatchers.eq(claim.runId()), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyBoolean());
        assertThatThrownBy(() -> publisher.publish(claim.runId())).isInstanceOf(IllegalStateException.class);
        assertNoAcademicEffects(fixture);
        assertThat(jdbc.queryForObject("select count(*) from grading_plan_publications where run_id=?", Integer.class, claim.runId())).isZero();
        assertThat(jdbc.queryForObject("select count(*) from platform_event_outbox where message_key=?", Integer.class, fixture.attempt())).isZero();
        assertThat(runs.findById(claim.runId()).orElseThrow().getState().name()).isEqualTo("READY_TO_PUBLISH");
        org.mockito.Mockito.reset(motor);
        assertThat(publisher.publish(claim.runId())).contains(claim.runId());
        assertThat(jdbc.queryForObject("select count(correction_finalized_at) from llm_grading_inferences where attempt_id=?",
                Integer.class, fixture.attempt())).isEqualTo(1);
        feedback.openDraft(fixture.attempt(), "teacher");
        assertThat(jdbc.queryForObject("select feedback_draft_open from llm_grading_inferences where inference_id=?",
                Boolean.class, claim.operationId())).isTrue();
        feedback.discardDraft(fixture.attempt(), "teacher");
        assertThat(jdbc.queryForObject("select feedback_draft_open from llm_grading_inferences where inference_id=?",
                Boolean.class, claim.operationId())).isFalse();
    }

    @Test
    void anUnmetOriginalMinimumIsAnnouncedAsAFactWithoutLoweringTheGrade() throws Exception {
        var fixture = fixture(false, false);
        UUID run = completeDeterministicRun(fixture, 40, 100);
        motorContract.approved = true;
        assertThat(publisher.publish(run)).contains(run);

        String body = jdbc.queryForObject("select event_body from platform_event_outbox where message_key=?",
                String.class, fixture.attempt());
        JsonNode announced = new JsonMapper().readTree(body).get("payload");
        assertThat(announced.get("quality").decimalValue()).isEqualByComparingTo("70");
        assertThat(announced.get("required_minimums_met").isBoolean()).isTrue();
        assertThat(announced.get("required_minimums_met").booleanValue()).isFalse();

        var recovered = correctionQueries.findLatest(fixture.attempt(), "motor", false, true);
        assertThat(recovered.getQuality()).isEqualByComparingTo("70");
        assertThat(recovered.getFinalQuality()).isEqualByComparingTo("70");
        assertThat(recovered.getRequiredMinimumsMet()).isFalse();
        assertThat(recovered.getGradingPlan().automaticGrade()).isEqualByComparingTo("70");
        assertThat(recovered.getGradingPlan().failedMinimumItemIds()).containsExactly("tests");
    }

    @Test
    void aMetMinimumIsAnnouncedExplicitlyAndAGradeOnlyAdjustmentKeepsIt() {
        var fixture = fixture(false, false);
        UUID run = completeDeterministicRun(fixture, 80, 100);
        motorContract.approved = true;
        assertThat(publisher.publish(run)).contains(run);
        String body = jdbc.queryForObject("select event_body from platform_event_outbox where message_key=?",
                String.class, fixture.attempt());
        assertThat(new JsonMapper().readTree(body).at("/payload/required_minimums_met").booleanValue()).isTrue();
        assertThat(correctionQueries.findLatest(fixture.attempt(), "motor", false, true).getRequiredMinimumsMet())
                .isTrue();

        adjustments.insert(new ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustment(UUID.randomUUID(),
                fixture.attempt(), 2, new BigDecimal("90.00"), new BigDecimal("84.00"), "Confirmed rectification",
                "teacher", Instant.now(), run, null, GradeAdjustmentOrigin.MANUAL, null, false));
        var recovered = correctionQueries.findLatest(fixture.attempt(), "motor", false, true);
        assertThat(recovered.getQuality()).as("the recovery read keeps the announced first grade")
                .isEqualByComparingTo("90");
        assertThat(recovered.getFinalQuality()).isEqualByComparingTo("84");
        assertThat(recovered.getGradeRevision()).isEqualTo(2);
        assertThat(recovered.getRequiredMinimumsMet()).isTrue();
        var rectified = correctionQueries.findLatest(fixture.attempt(), "student", true, false);
        assertThat(rectified.getQuality()).isEqualByComparingTo("84");
        assertThat(rectified.getRequiredMinimumsMet()).as("a grade-only change never rewrites the minimum fact")
                .isTrue();
    }

    @Test
    void theScheduledPublisherPublishesAreadyRunOnceAndDeliversTheMotorFact() {
        var fixture = fixture(false, false);
        UUID run = completeDeterministicRun(fixture, 80, 100);
        motorContract.approved = true;

        publicationDispatch.dispatch(fixture.now(), 50);
        publicationDispatch.dispatch(fixture.now(), 50);

        assertThat(runs.findById(run).orElseThrow().getState()).isEqualTo(GradingPlanRunEntity.State.PUBLISHED);
        assertThat(jdbc.queryForObject("select count(*) from llm_grading_feedback where attempt_id=?",
                Integer.class, fixture.attempt())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from platform_event_outbox where message_key=?",
                Integer.class, fixture.attempt())).isEqualTo(1);
    }

    @Test
    void theCorrectnessFeedbackNamesTheVisibleFailedTestsAndNeverTheHiddenOnes() {
        var fixture = fixture(false, false);
        UUID run = completeDeterministicRun(fixture, 33, 100);
        seedCorrectnessEvidence(fixture, new ar.edu.utn.frc.tup.p4.dtos.DimensionEvidence(List.of(), List.of(), 1, 3,
                List.of("sumsNegatives", "secretEdgeCase"), null, null, 0, List.of("secretEdgeCase"), null, null, null,
                null, null, null));
        motorContract.approved = true;

        publicationDispatch.dispatch(fixture.now(), 50);

        assertThat(runs.findById(run).orElseThrow().getState()).isEqualTo(GradingPlanRunEntity.State.PUBLISHED);
        String published = jdbc.queryForObject("select published_content from llm_grading_feedback where attempt_id=?",
                String.class, fixture.attempt());
        assertThat(published).contains("Pasaste 1 de 3 tests.").contains("sumsNegatives")
                .doesNotContain("secretEdgeCase");
    }

    private void seedCorrectnessEvidence(Fixture fixture, ar.edu.utn.frc.tup.p4.dtos.DimensionEvidence evidence) {
        profileSeeder.seed();
        var profile = profiles.findFirstByNameAndActiveTrueOrderByVersionDesc("introductory").orElseThrow();
        new TransactionTemplate(transactions).executeWithoutResult(transaction -> {
            var execution = em.find(ExecutionEntity.class, fixture.execution());
            var correction = corrections.save(ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity.builder()
                    .attempt(attempts.findById(fixture.attempt()).orElseThrow()).execution(execution)
                    .evaluationProfile(profile).profileVersion(profile.getVersion()).engineVersion("1")
                    .status(ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus.COMPLETED)
                    .quality(BigDecimal.valueOf(33)).suggestedVerdict("NOT_PASSED")
                    .creationDatetime(Instant.now()).build());
            correction.markEvidenceOnly();
            corrections.saveAndFlush(correction);
            em.persist(ar.edu.utn.frc.tup.p4.entities.CorrectionDimensionEntity.builder()
                    .engineCorrection(correction).dimension("CORRECTNESS").subScore(33.0).weight(1.0)
                    .contribution(33.0).source(ar.edu.utn.frc.tup.p4.enums.CorrectionSource.SANDBOX)
                    .evidence(JSON.writeValueAsString(evidence)).build());
        });
    }

    @Test
    void anUnapprovedMotorContractNeverPublishesEvenWhenTheRunIsReady() {
        var fixture = fixture(false, false);
        UUID run = completeDeterministicRun(fixture, 80, 100);

        publicationDispatch.dispatch(fixture.now(), 50);

        assertThat(runs.findById(run).orElseThrow().getState()).isEqualTo(GradingPlanRunEntity.State.READY_TO_PUBLISH);
        assertNoAcademicEffects(fixture);
        assertThat(jdbc.queryForObject("select count(*) from platform_event_outbox where message_key=?",
                Integer.class, fixture.attempt())).isZero();
    }

    @Test
    void concurrentGlobalPublishersKeepOneInitialGradeAndInternalComponentsRemainPendingBeforePublication() throws Exception {
        var fixture = fixture(false, false);
        UUID run = completeDeterministicRun(fixture, 40, 100);
        assertThat(correctionQueries.findLatest(fixture.attempt(), "student", true, false).getStatus().name()).isEqualTo("PARTIAL_PENDING");
        motorContract.approved = true;
        var start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var a = workers.submit(() -> { start.await(); return publisher.publish(run).orElseThrow(); });
            var b = workers.submit(() -> { start.await(); return publisher.publish(run).orElseThrow(); });
            start.countDown();
            assertThat(a.get(20, TimeUnit.SECONDS)).isEqualTo(b.get(20, TimeUnit.SECONDS)).isEqualTo(run);
        }
        var result = feedback.publishedForAttempt(fixture.attempt()).orElseThrow();
        assertThat(result.gradingPlan().suggestedPass()).isFalse();
        assertThat(result.gradingPlan().failedMinimumItemIds()).containsExactly("tests");
        assertThat(result.grade()).isEqualByComparingTo("70");
        assertThat(jdbc.queryForObject("select count(*) from platform_event_outbox where message_key=?", Integer.class, fixture.attempt())).isEqualTo(1);
    }

    @Test
    void globalPublicationFinalizesEveryRealComponentAndDraftsPreserveIndependentHolds() {
        var fixture = twoLlmFixture();
        var first = reservedLlm(fixture);
        var second = coordinator.claimNext(first.runId(), fixture.now()).orElseThrow();
        reserve(second, request(fixture, second, true), fixture.now());
        completeProvider(ledger.find(first.operationId()).request(), 90);
        completeProvider(ledger.find(second.operationId()).request(), 70);
        assertThat(acceptance.accept(first.operationId())).isTrue();
        motorContract.approved = true;
        assertThatThrownBy(() -> publisher.publish(first.runId())).isInstanceOf(GradingPlanConflictException.class);
        assertNoAcademicEffects(fixture);
        assertThat(acceptance.accept(second.operationId())).isTrue();
        publisher.publish(first.runId());
        assertThat(feedback.publishedForAttempt(fixture.attempt()).orElseThrow().grade()).isEqualByComparingTo("80");
        assertThat(jdbc.queryForObject("select count(correction_finalized_at) from llm_grading_inferences where attempt_id=?",
                Integer.class, fixture.attempt())).isEqualTo(2);
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            var row = em.find(LlmGradingInferenceEntity.class, first.operationId());
            row.recordRetentionBoundary(row.getCorrectionFinalizedAt(), true, Instant.now());
        });
        feedback.openDraft(fixture.attempt(), "teacher-a");
        feedback.openDraft(fixture.attempt(), "teacher-b");
        feedback.publishDraft(fixture.attempt(), "teacher-a");
        assertThat(jdbc.queryForObject("select count(*) from llm_grading_inferences where attempt_id=? and feedback_draft_open",
                Integer.class, fixture.attempt())).isEqualTo(2);
        assertThatThrownBy(() -> feedback.publishDraft(fixture.attempt(), "teacher-b"))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeReviewConflictException.class);
        feedback.discardDraft(fixture.attempt(), "teacher-b");
        assertThat(jdbc.queryForObject("select count(*) from llm_grading_inferences where attempt_id=? and feedback_draft_open",
                Integer.class, fixture.attempt())).isZero();
        assertThat(jdbc.queryForObject("select retention_hold from llm_grading_inferences where inference_id=?",
                Boolean.class, first.operationId())).isTrue();
    }

    @Test
    void aHoldAfterPrivateAcceptanceBlocksAllGlobalAcademicEffects() {
        var fixture = fixture(false, true);
        var claim = reservedLlm(fixture);
        completeProvider(ledger.find(claim.operationId()).request(), 90);
        acceptance.accept(claim.operationId());
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            em.find(LlmGradingInferenceEntity.class, claim.operationId()).recordRetentionBoundary(null, true, Instant.now());
        });
        motorContract.approved = true;
        assertThatThrownBy(() -> publisher.publish(claim.runId())).isInstanceOf(GradingPlanConflictException.class);
        assertNoAcademicEffects(fixture);
    }

    @Test
    void teacherAuthorityAfterAllMeasurementsPreventsTheInitialGlobalPublication() {
        var fixture = fixture(false, false);
        UUID run = completeDeterministicRun(fixture, 80, 100);
        new TransactionTemplate(transactions).executeWithoutResult(status -> em.persist(TeacherCorrectionEntity.builder()
                .attempt(attempts.findByIdWithChallengeForUpdate(fixture.attempt()).orElseThrow())
                .version(1).userId("teacher").manualScore(90.0).creationDatetime(Instant.now()).build()));
        motorContract.approved = true;
        assertThat(publisher.publish(run)).isEmpty();
        assertThat(runs.findById(run).orElseThrow().getState().name()).isEqualTo("SUPERSEDED_BY_TEACHER");
        assertNoAcademicEffects(fixture);
    }

    /** Existing cases reserve under a live-enabled deployment; the gate itself is exercised through the admission boundary. */
    private java.util.Optional<UUID> reserve(GradingPlanRunService.Claim claim, GradingInferenceRequest request, Instant now) {
        return coordinator.reserveLlm(claim, request, true, AiPermission.ENABLED, now);
    }

    /**
     * Stores the committed correction the internal pipeline writes before the handoff it fires.
     * A compiled delivery is evidence-only and carries the stored correctness facts; a compilation
     * failure is exposed as the student outcome.
     * @param fixture frozen delivery
     * @param status committed correction status
     */
    private void committedEvidence(Fixture fixture, ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus status) {
        profileSeeder.seed();
        var profile = profiles.findFirstByNameAndActiveTrueOrderByVersionDesc("introductory").orElseThrow();
        new TransactionTemplate(transactions).executeWithoutResult(transaction -> {
            var execution = em.find(ExecutionEntity.class, fixture.execution());
            boolean compiled = status == ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus.COMPLETED;
            execution.recordRunnerResult(JSON.writeValueAsString(compiled
                    ? ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult.of(null, List.of(
                            ar.edu.utn.frc.tup.p4.engine.runner.CaseResult.builder().caseId("sumaPositivos")
                                    .passed(true).executionTimeMs(10).build(),
                            ar.edu.utn.frc.tup.p4.engine.runner.CaseResult.builder().caseId("sumaNegativos")
                                    .passed(true).executionTimeMs(12).build()))
                    : ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult.of("Main.java:14:9: error: ';' expected",
                            List.of())));
            var correction = corrections.save(ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity.builder()
                    .attempt(attempts.findById(fixture.attempt()).orElseThrow()).execution(execution)
                    .evaluationProfile(profile).profileVersion(profile.getVersion()).engineVersion("1").status(status)
                    .quality(compiled ? BigDecimal.valueOf(80) : null).suggestedVerdict("NOT_PASSED")
                    .reason(compiled ? null : ar.edu.utn.frc.tup.p4.enums.CorrectionReason.STUDENT_NO_COMPILE)
                    .creationDatetime(Instant.now()).build());
            if (compiled) {
                correction.markEvidenceOnly();
            } else {
                correction.exposeCompilationFailure();
            }
            corrections.saveAndFlush(correction);
            if (compiled) {
                em.persist(ar.edu.utn.frc.tup.p4.entities.CorrectionDimensionEntity.builder()
                        .engineCorrection(correction).dimension("CORRECTNESS").subScore(100.0).weight(1.0)
                        .contribution(100.0).source(ar.edu.utn.frc.tup.p4.enums.CorrectionSource.SANDBOX)
                        .evidence(JSON.writeValueAsString(new ar.edu.utn.frc.tup.p4.dtos.DimensionEvidence(
                                List.of(), List.of(), 2, 2, List.of(), null, null, 0, null, null, null, null,
                                null, null, null)))
                        .build());
            }
        });
    }

    private UUID completeDeterministicRun(Fixture fixture, int tests, int quality) {        UUID run = coordinator.start(fixture.attempt(), fixture.execution(), fixture.now());
        coordinator.completeDeterministic(coordinator.claimNext(run, fixture.now()).orElseThrow(), BigDecimal.valueOf(tests), fixture.now());
        coordinator.completeDeterministic(coordinator.claimNext(run, fixture.now()).orElseThrow(), BigDecimal.valueOf(quality), fixture.now());
        return run;
    }

    @Test
    void aRejectedProviderOutcomeClosesThePendingItemInReviewInsteadOfWaitingForever() {
        var fixture = fixture(false, true);
        var claim = reservedLlm(fixture);
        failProvider(ledger.find(claim.operationId()).request(), "PROVIDER_ERROR");

        assertThat(coordinator.rejectLlm(claim.operationId(), GradingPlanRunService.ReviewReason.INFERENCE_FAILED))
                .isTrue();

        assertThat(runState(claim.runId())).isEqualTo("REVIEW_REQUIRED");
        assertThat(jdbc.queryForObject("select review_reason from grading_plan_runs where run_id=?",
                String.class, claim.runId())).isEqualTo("INFERENCE_FAILED");
        assertThat(jdbc.queryForObject("select state from grading_plan_run_items where operation_id=?",
                String.class, claim.operationId())).isEqualTo("REVIEW_REQUIRED");
        assertThat(coordinator.rejectLlm(claim.operationId(), GradingPlanRunService.ReviewReason.INFERENCE_FAILED))
                .as("a replay keeps the first cause instead of failing").isTrue();
        assertNoAcademicEffects(fixture);
    }

    @Test
    void aRunSentToReviewByItsClaimKeepsTheDurableReason() {
        var fixture = fixture(false, true);
        UUID run = coordinator.start(fixture.attempt(), fixture.execution(), fixture.now());
        coordinator.completeDeterministic(coordinator.claimNext(run, fixture.now()).orElseThrow(),
                BigDecimal.valueOf(80), fixture.now());
        var claim = coordinator.claimNext(run, fixture.now()).orElseThrow();

        coordinator.requireReview(claim, GradingPlanRunService.ReviewReason.TECHNICAL_FAILURE, fixture.now());

        assertThat(runState(run)).isEqualTo("REVIEW_REQUIRED");
        assertThat(jdbc.queryForObject("select review_reason from grading_plan_runs where run_id=?", String.class, run))
                .isEqualTo("TECHNICAL_FAILURE");
    }

    @Test
    void aRejectedAnswerThatCanChangeIsPreparedForAnotherAttemptInsteadOfGoingToReview() {
        var fixture = fixture(false, true);
        var claim = reservedLlm(fixture);
        failProvider(ledger.find(claim.operationId()).request(), "INVALID_RESPONSE");

        externalRecovery.reconcile(50, Duration.ZERO, Duration.ofMinutes(30));

        assertThat(runState(claim.runId())).isEqualTo("RUNNING");
        assertThat(jdbc.queryForObject("select state from grading_plan_run_items where operation_id=?",
                String.class, claim.operationId())).isEqualTo("WAITING_EXTERNAL");
        var row = jdbc.queryForMap("select state, attempt_no, dispatch_count, outcome_code, wire_request_body,"
                + " recovery_action from llm_grading_inferences where inference_id=?", claim.operationId());
        assertThat(row).containsEntry("state", "PREPARED").containsEntry("attempt_no", 2)
                .containsEntry("dispatch_count", 0).containsEntry("recovery_action", "RETRY_DISPATCH");
        assertThat(row.get("outcome_code")).isNull();
        assertThat(row.get("wire_request_body")).isNull();
        assertNoAcademicEffects(fixture);
    }

    @Test
    void theRetryBudgetParksTheItemInTheBackgroundAfterTheFifthRejectedAttempt() {
        var fixture = fixture(false, true);
        var claim = reservedLlm(fixture);
        var request = ledger.find(claim.operationId()).request();
        for (int attempt = 1; attempt < 5; attempt++) {
            failProvider(request, "PROVIDER_ERROR");
            externalRecovery.reconcile(50, Duration.ZERO, Duration.ofMinutes(30));
            assertThat(runState(claim.runId())).isEqualTo("RUNNING");
            assertThat(jdbc.queryForObject("select attempt_no from llm_grading_inferences where inference_id=?",
                    Integer.class, claim.operationId())).isEqualTo(attempt + 1);
        }

        failProvider(request, "PROVIDER_ERROR");
        externalRecovery.reconcile(50, Duration.ZERO, Duration.ofMinutes(30));

        assertThat(runState(claim.runId())).isEqualTo("READY_TO_PUBLISH");
        assertThat(jdbc.queryForObject("select state from grading_plan_run_items where operation_id=?",
                String.class, claim.operationId())).isEqualTo("AI_PENDING");
        assertThat(jdbc.queryForObject("select attempt_no from llm_grading_inferences where inference_id=?",
                Integer.class, claim.operationId())).isEqualTo(5);
        assertNoAcademicEffects(fixture);
    }

    @Test
    void theExternalRecoveryClosesAFailedOperationWhoseCallbackNeverArrived() {
        var fixture = fixture(false, true);
        var claim = reservedLlm(fixture);
        failProvider(ledger.find(claim.operationId()).request(), "PEER_CANCELLED");

        assertThat(externalRecovery.reconcile(50, Duration.ZERO, Duration.ofMinutes(30))).isPositive();

        assertThat(runState(claim.runId())).isEqualTo("REVIEW_REQUIRED");
        assertThat(jdbc.queryForObject("select reason from grading_plan_run_items where operation_id=?",
                String.class, claim.operationId())).isEqualTo("INFERENCE_FAILED");
        assertNoAcademicEffects(fixture);
    }

    @Test
    void theExternalRecoveryLeavesAYoungInFlightOperationAlone() {
        var fixture = fixture(false, true);
        var claim = reservedLlm(fixture);

        externalRecovery.reconcile(50, Duration.ofMinutes(2), Duration.ofMinutes(30));

        assertThat(runState(claim.runId())).isEqualTo("RUNNING");
        assertThat(jdbc.queryForObject("select state from grading_plan_run_items where operation_id=?",
                String.class, claim.operationId())).isEqualTo("WAITING_EXTERNAL");
    }

    @Test
    void aYoungInFlightOperationNeverOccupiesTheBoundedPage() {
        var young = fixture(false, true);
        var youngClaim = reservedLlm(young);
        var resolvable = fixture(false, true);
        var resolvableClaim = reservedLlm(resolvable);
        failProvider(ledger.find(resolvableClaim.operationId()).request(), "PEER_CANCELLED");
        jdbc.update("update llm_grading_inferences set created_at=? where inference_id=?",
                Instant.now().minus(Duration.ofMinutes(5)), resolvableClaim.operationId());

        var candidates = runs.findWaitingExternal(Instant.now(), Instant.now().minus(Duration.ofMinutes(2)),
                PageRequest.of(0, 10_000));

        assertThat(candidates).as("an operation inside its grace window is not a candidate at all")
                .contains(resolvableClaim.runId()).doesNotContain(youngClaim.runId());
        assertThat(externalRecovery.reconcile(10_000, Duration.ofMinutes(2), Duration.ofMinutes(30))).isPositive();
        assertThat(runState(resolvableClaim.runId())).isEqualTo("REVIEW_REQUIRED");
        assertThat(runState(youngClaim.runId())).as("its provider call may still answer").isEqualTo("RUNNING");
    }

    @Test
    void theExternalRecoveryParksAnOperationThatNeverReachesATerminalStateAsAProvisionalGrade() {
        var fixture = fixture(false, true);
        var claim = reservedLlm(fixture);
        jdbc.update("update llm_grading_inferences set created_at=? where inference_id=?",
                Instant.now().minus(Duration.ofHours(1)), claim.operationId());

        assertThat(externalRecovery.reconcile(50, Duration.ofMinutes(2), Duration.ofMinutes(30))).isPositive();

        assertThat(runState(claim.runId())).isEqualTo("READY_TO_PUBLISH");
        assertThat(jdbc.queryForObject("select state from grading_plan_run_items where operation_id=?",
                String.class, claim.operationId())).isEqualTo("AI_PENDING");
        assertNoAcademicEffects(fixture);
    }

    @Test
    void aLateAcceptedInferenceStartsItsRetention() {
        var fixture = fixture(false, true);
        var claim = reservedLlm(fixture);
        jdbc.update("update llm_grading_inferences set created_at=? where inference_id=?",
                Instant.now().minus(Duration.ofHours(1)), claim.operationId());
        assertThat(externalRecovery.reconcile(50, Duration.ofMinutes(2), Duration.ofMinutes(30))).isPositive();
        motorContract.approved = true;
        publisher.publish(claim.runId());
        assertThat(jdbc.queryForObject("select correction_finalized_at from llm_grading_inferences where inference_id=?",
                Instant.class, claim.operationId())).as("a pending item keeps its input at publication").isNull();

        completeProvider(ledger.find(claim.operationId()).request(), 90);
        assertThat(acceptance.accept(claim.operationId())).isTrue();

        assertThat(jdbc.queryForObject("select correction_finalized_at from llm_grading_inferences where inference_id=?",
                java.sql.Timestamp.class, claim.operationId())).as("the late answer starts its retention").isNotNull();
        assertThat(jdbc.queryForObject("select state from grading_plan_run_items where operation_id=?",
                String.class, claim.operationId())).isEqualTo("EVALUATED");
    }

    @Test
    void aSafetyRejectionSendsTheGradingBackToTheModelWithoutWaitingForTheWindow() {
        var fixture = fixture(false, true);
        var claim = reservedLlm(fixture);
        completeProvider(ledger.find(claim.operationId()).request(), 90);
        safety.approve = false;

        assertThat(externalRecovery.reconcile(50, Duration.ZERO, Duration.ofMinutes(30))).isZero();

        assertThat(runState(claim.runId())).isEqualTo("RUNNING");
        assertThat(jdbc.queryForObject("select attempt_no from llm_grading_inferences where inference_id=?",
                Integer.class, claim.operationId())).isEqualTo(2);
        assertThat(jdbc.queryForObject("select state from grading_plan_run_items where operation_id=?",
                String.class, claim.operationId())).isEqualTo("WAITING_EXTERNAL");
        assertNoAcademicEffects(fixture);
    }

    @Test
    void anApprovedCommentOutsideTheOutputIsSentBackToTheModelToo() {
        var fixture = fixture(false, true);
        var claim = reservedLlm(fixture);
        completeProvider(ledger.find(claim.operationId()).request(), 90);
        safety.comments = java.util.Set.of(99);

        assertThat(externalRecovery.reconcile(50, Duration.ZERO, Duration.ofMinutes(30))).isZero();

        assertThat(runState(claim.runId())).isEqualTo("RUNNING");
        assertThat(jdbc.queryForObject("select attempt_no from llm_grading_inferences where inference_id=?",
                Integer.class, claim.operationId())).isEqualTo(2);
    }

    @Test
    void anUnavailableSafetyReviewStaysDeferredUntilTheWindowAndThenEndsInTechnicalReview() {
        var fixture = fixture(false, true);
        var claim = reservedLlm(fixture);
        completeProvider(ledger.find(claim.operationId()).request(), 90);
        safety.failure = new IllegalStateException("reviewer down");

        assertThat(externalRecovery.reconcile(50, Duration.ZERO, Duration.ofMinutes(30))).isZero();
        assertThat(runState(claim.runId())).isEqualTo("RUNNING");

        jdbc.update("update llm_grading_inferences set created_at=? where inference_id=?",
                Instant.now().minus(Duration.ofHours(1)), claim.operationId());
        assertThat(externalRecovery.reconcile(50, Duration.ZERO, Duration.ofMinutes(30))).isPositive();
        assertThat(runState(claim.runId())).isEqualTo("REVIEW_REQUIRED");
        assertThat(jdbc.queryForObject("select review_reason from grading_plan_runs where run_id=?",
                String.class, claim.runId())).isEqualTo("TECHNICAL_FAILURE");
    }

    @Test
    void theExternalRecoveryEndsAMissingOperationInReview() {
        var fixture = fixture(false, true);
        var claim = reservedLlm(fixture);
        jdbc.update("delete from llm_grading_inferences where inference_id=?", claim.operationId());

        assertThat(externalRecovery.reconcile(50, Duration.ZERO, Duration.ofMinutes(30))).isPositive();

        assertThat(runState(claim.runId())).isEqualTo("REVIEW_REQUIRED");
        assertThat(jdbc.queryForObject("select reason from grading_plan_run_items where operation_id=?",
                String.class, claim.operationId())).isEqualTo("INFERENCE_UNAVAILABLE");
    }

    private String runState(UUID runId) {
        return jdbc.queryForObject("select state from grading_plan_runs where run_id=?", String.class, runId);
    }

    private void failProvider(GradingInferenceRequest request, String reason) {
        // A fenced peer receipt that reports a permanent failure, without any network.
        UUID token = new TransactionTemplate(transactions).execute(status -> {
            var row = em.find(LlmGradingInferenceEntity.class, request.inferenceId(), LockModeType.PESSIMISTIC_WRITE);
            assertThat(row.claim(Instant.now())).isTrue();
            return row.getDispatchToken();
        });
        ledger.record(request.inferenceId(), token, new GradingInferencePort.Failed(reason));
    }

    private GradingPlanRunService.Claim reservedLlm(Fixture fixture) {
        UUID run = coordinator.start(fixture.attempt(), fixture.execution(), fixture.now());
        coordinator.completeDeterministic(coordinator.claimNext(run, fixture.now()).orElseThrow(), BigDecimal.valueOf(80), fixture.now());
        var claim = coordinator.claimNext(run, fixture.now()).orElseThrow();
        reserve(claim, request(fixture, claim, true), fixture.now());
        return claim;
    }

    private void completeProvider(GradingInferenceRequest request, int score) {
        // Simulate a fenced peer receipt only in this test; production plan dispatch remains closed.
        UUID token = new TransactionTemplate(transactions).execute(status -> {
            var row = em.find(LlmGradingInferenceEntity.class, request.inferenceId(), LockModeType.PESSIMISTIC_WRITE);
            assertThat(row.claim(Instant.now())).isTrue();
            return row.getDispatchToken();
        });
        ledger.record(request.inferenceId(), token, new GradingInferencePort.Completed(request.inferenceId(), request.payloadHash(),
                List.of(new CriterionScore(request.selection().rubric().rubric().criteria().getFirst().id(), BigDecimal.valueOf(score),
                        "Grounded criterion feedback.")), "Grounded component summary."));
    }

    private void assertNoAcademicEffects(Fixture fixture) {
        for (String table : List.of("llm_grading_feedback", "attempt_published_grades")) {
            assertThat(jdbc.queryForObject("select count(*) from " + table + " where attempt_id=?", Integer.class, fixture.attempt())).isZero();
        }
        assertThat(jdbc.queryForObject("select count(correction_finalized_at) from llm_grading_inferences where attempt_id=?",
                Integer.class, fixture.attempt())).isZero();
    }

    @TestConfiguration
    static class SafetyConfiguration {
        @Bean @Primary
        TestSafety testSafety() { return new TestSafety(); }
        @Bean @Primary
        TestMotorContract testMotorContract() { return new TestMotorContract(); }
        @Bean
        TestPermission testPermission() { return new TestPermission(); }
        @Bean @Primary
        TestPeer testPeer() { return new TestPeer(); }
        /** Frozen sources of the fixture; the production reader needs a workspace this test does not provision. */
        @Bean @Primary
        ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingSourceReader testSourceReader() {
            return (attemptId, submittedSha) -> frozenSources;
        }
    }

    /**
     * Synthetic peer boundary: it answers the exact retained bytes with a completed receipt for the
     * criterion under test, so the scheduled dispatcher runs without a network.
     */
    static class TestPeer implements ar.edu.utn.frc.tup.p4.engine.rubric.inference.LlmInferenceTransport {
        final java.util.List<String> posted = new java.util.ArrayList<>();
        int score = 80;
        String criterionId = "quality";

        @Override
        public Response post(String courseCohortId, UUID inferenceId, String entityBody) {
            posted.add(entityBody);
            var body = JSON.createObjectNode();
            body.put("contract_version", 1);
            body.put("inference_id", inferenceId.toString());
            body.put("request_sha256", ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingWireRequest.sha256(entityBody));
            body.put("status", "COMPLETED");
            var output = body.putObject("output");
            output.put("schema_valid", true);
            output.put("raw_text", "{\"criteria\":[{\"criterion_id\":\"" + criterionId + "\",\"score\":" + score
                    + ",\"feedback\":\"Clear separation of concerns.\",\"scoring_guidance\":\"Keep the responsibilities apart.\"}],"
                    + "\"summary\":\"Reviewed the delivery.\",\"comments\":[]}");
            return new Response(200, body.toString(), null);
        }

        @Override
        public Response get(String courseCohortId, UUID inferenceId) {
            return new Response(404, "{}", null);
        }

        @Override
        public Response cancel(String courseCohortId, UUID inferenceId) {
            return new Response(200, "{}", null);
        }
    }

    /** Synthetic live permission; absent in production, where the boundary waits instead of assuming it. */
    static class TestPermission implements ar.edu.utn.frc.tup.p4.engine.rubric.CourseAiPermissionProvider {
        AiPermission value = AiPermission.UNAVAILABLE;
        @Override public AiPermission resolve(String courseCohortId) { return value; }
    }

    static class TestMotorContract implements ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanMotorContract {
        boolean approved;
        @Override public void requireCompatible(String attempt, UUID correction,
                ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanCalculator.CalculatedGrade grade) {
            if (!approved) { throw new GradingPlanConflictException("Synthetic unapproved Motor contract"); }
        }
    }

    static class TestSafety implements GradingPublicationSafetyPort {
        boolean approve = true;
        RuntimeException failure;
        java.util.Set<Integer> comments = java.util.Set.of();
        Runnable after;
        final java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        @Override public Assessment assess(GradingInferenceRequest input, GradingInferencePort.Completed output) {
            assertThat(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            calls.incrementAndGet();
            if (after != null) { after.run(); }
            if (failure != null) { throw failure; }
            return new Assessment(approve, comments);
        }
    }

    private GradingInferenceRequest request(Fixture fixture, GradingPlanRunService.Claim claim, boolean approve) {
        var preview = prompts.previews(fixture.challenge(), "teacher", claim.planVersionId()).stream()
                .filter(value -> value.itemId().equals(claim.itemId())).findFirst().orElseThrow().prompt();
        if (approve) {
            prompts.approve(fixture.challenge(), "teacher", claim.planVersionId(), claim.itemId(),
                    new LlmGradingPromptApprovalRequest(preview.rubricVersionId(), preview.previewSha256()));
        }
        return new GradingInferenceRequest(claim.operationId(), new RepositoryGradingSelection(fixture.attempt(), fixture.challenge(),
                RepositoryGradingSelection.Mode.LLM, rubrics.find(preview.rubricVersionId())),
                new GradingInferenceRequest.Submission(fixture.attempt(), fixture.challenge(), "cohort", SHA, ProgrammingLanguage.JAVA,
                        "Solve the exercise.", List.of(SourceFile.builder().path("Main.java").content("class Main {}").build())),
                new GradingInferenceRequest.ExecutionEvidence(jdbc.queryForObject("select sandbox_execution_id from executions where execution_id=?",
                        String.class, fixture.execution()), 2, 2, 1, 0));
    }

    /**
     * A mixed plan whose committed evidence, approved projection and allocated run are already in
     * place, so only the scheduled workers are needed to advance it.
     * @return frozen delivery of the mixed plan
     */
    private Fixture mixedEvidenceFixture() {
        var fixture = fixture(mixedDocument());
        committedEvidence(fixture, ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus.COMPLETED);
        approveProjection(fixture, "quality");
        recovery.reconcile(50);
        return fixture;
    }

    /**
     * A plan whose committed evidence and allocated run are in place; the item, when given, has its
     * projection approved so the model tier can be reserved.
     * @param document original plan
     * @param approvedLlmItem the AI criterion to approve, or null
     * @return frozen delivery of the plan
     */
    private Fixture evidenceFixture(GradingPlanDocument document, String approvedLlmItem) {
        var fixture = fixture(document);
        committedEvidence(fixture, ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus.COMPLETED);
        if (approvedLlmItem != null) {
            approveProjection(fixture, approvedLlmItem);
        }
        recovery.reconcile(50);
        return fixture;
    }

    /** Reserves the model tier through the scheduled path and answers it through the existing recovery dispatcher. */
    private void runModelTier(Fixture fixture) {
        new GradingPlanComponentWorker(components, 50, clock).dispatchDue();
        var operation = jdbc.queryForObject("select inference_id from llm_grading_inferences where attempt_id=?",
                UUID.class, fixture.attempt());
        var due = recoveryService.claimDue(clock.instant().plusSeconds(1), 50);
        recoveryHandler.handle(due.stream().filter(claim -> claim.inferenceId().equals(operation)).findFirst().orElseThrow());
    }

    /** Tests (50, correctness), a dead code criterion (20) and an AI criterion (30), in three tiers. */
    private static GradingPlanDocument deadCodeDocument() {
        var config = new GradingPlanDocument.Configuration(null, null, Map.of());
        return new GradingPlanDocument(1, ProgrammingLanguage.JAVA, BigDecimal.valueOf(70), List.of(
                new GradingPlanDocument.Item("tests", GradingPlan.Source.DETERMINISTIC,
                        GradingPlanDocument.ReferenceType.DIMENSION, "CORRECTNESS", BigDecimal.valueOf(50), 100, null, config),
                new GradingPlanDocument.Item("dead_code", GradingPlan.Source.DETERMINISTIC,
                        GradingPlanDocument.ReferenceType.CATALOG_CRITERION, "no_dead_code", BigDecimal.valueOf(20), 50, null,
                        config),
                new GradingPlanDocument.Item("quality", GradingPlan.Source.NON_DETERMINISTIC,
                        GradingPlanDocument.ReferenceType.LLM_CRITERION, "quality", BigDecimal.valueOf(30), 10, null,
                        new GradingPlanDocument.Configuration("Quality", "Assess design.", Map.of()))), List.of());
    }

    private void approveProjection(Fixture fixture, String itemId) {
        var preview = prompts.previews(fixture.challenge(), "teacher", fixture.planVersion()).stream()
                .filter(value -> value.itemId().equals(itemId)).findFirst().orElseThrow().prompt();
        prompts.approve(fixture.challenge(), "teacher", fixture.planVersion(), itemId,
                new LlmGradingPromptApprovalRequest(preview.rubricVersionId(), preview.previewSha256()));
    }

    private static GradingPlanDocument mixedDocument() {
        var config = new GradingPlanDocument.Configuration(null, null, Map.of());
        return new GradingPlanDocument(1, ProgrammingLanguage.JAVA, BigDecimal.valueOf(70), List.of(
                new GradingPlanDocument.Item("tests", GradingPlan.Source.DETERMINISTIC,
                        GradingPlanDocument.ReferenceType.DIMENSION, "CORRECTNESS", BigDecimal.valueOf(50), 100,
                        BigDecimal.valueOf(60), config),
                new GradingPlanDocument.Item("quality", GradingPlan.Source.NON_DETERMINISTIC,
                        GradingPlanDocument.ReferenceType.LLM_CRITERION, "quality", BigDecimal.valueOf(50), 50, null,
                        new GradingPlanDocument.Configuration("Quality", "Assess design.", Map.of()))), List.of());
    }

    private Fixture twoLlmFixture() {        var original = document(false, true, 50, 50);
        return fixture(new GradingPlanDocument(1, ProgrammingLanguage.JAVA, BigDecimal.valueOf(70), List.of(original.items().getFirst(),
                new GradingPlanDocument.Item("quality", GradingPlan.Source.NON_DETERMINISTIC, GradingPlanDocument.ReferenceType.LLM_CRITERION,
                        "quality", BigDecimal.valueOf(25), 50, null, new GradingPlanDocument.Configuration("Quality", "Assess design.", Map.of())),
                new GradingPlanDocument.Item("clarity", GradingPlan.Source.NON_DETERMINISTIC, GradingPlanDocument.ReferenceType.LLM_CRITERION,
                        "clarity", BigDecimal.valueOf(25), 50, null, new GradingPlanDocument.Configuration("Clarity", "Assess naming.", Map.of()))), List.of()));
    }

    private Fixture fixture(boolean tied, boolean llm) {
        return fixture(document(tied, llm, 50, 50));
    }

    private Fixture fixture(GradingPlanDocument document) {
        return fixture(document, "AUTOMATIC");
    }

    private Fixture fixture(GradingPlanDocument document, String gradingMode) {
        return new TransactionTemplate(transactions).execute(status -> {
            var type = catalog.resolveType(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.JAVA);
            var challenge = challenges.saveAndFlush(PracticalChallengeEntity.builder().id(UUID.randomUUID().toString())
                    .challengeType(type).organizationId(TEST_ORGANIZATION_ID).userCreatorId("teacher").statement("Solve the exercise.")
                    .repositoryUrl("local://plan-run-fixture").versionCommitSha(SHA).creationDatetime(Instant.now()).version(1).build());
            var selected = authoring.save(challenge.getId(), "teacher", new GradingPlanViews.WriteRequest(null,
                    document)).candidate();
            var attempt = AttemptEntity.builder().id(UUID.randomUUID().toString()).practicalChallenge(challenge)
                    .organizationId(TEST_ORGANIZATION_ID)
                    .repositoryUrl("local://plan-run-attempt").studentId("student").courseCohortId("cohort")
                    .gradingEvaluator(ar.edu.utn.frc.tup.p4.enums.GradingEvaluator.LLM).gradingMode(gradingMode)
                    .creationDatetime(Instant.now()).build();
            attempt.freezeRequirements("Solve the exercise.", "JAVA");
            attempt.recordSubmission(SHA);
            attempts.saveAndFlush(attempt);
            em.persist(new GradingPlanAttemptPinEntity(attempt.getId(), challenge.getId(), selected.planVersionId()));
            var execution = ExecutionEntity.builder().attempt(attempt).sandboxExecutionId(UUID.randomUUID().toString())
                    .creationDatetime(Instant.now()).type(ExecutionType.SUBMIT).status(ExecutionStatus.DONE).build();
            em.persist(execution);
            em.flush();
            return new Fixture(challenge.getId(), attempt.getId(), execution.getId(), selected.planVersionId(),
                    Instant.now());
        });
    }

    private static GradingPlanDocument document(boolean tied, boolean llm, int tests, int quality) {
        var config = new GradingPlanDocument.Configuration(null, null, Map.of());
        var second = llm ? new GradingPlanDocument.Item("quality", GradingPlan.Source.NON_DETERMINISTIC,
                GradingPlanDocument.ReferenceType.LLM_CRITERION, "quality", BigDecimal.valueOf(quality), 50, null,
                new GradingPlanDocument.Configuration("Quality", "Assess design.", Map.of()))
                : new GradingPlanDocument.Item("quality", GradingPlan.Source.DETERMINISTIC,
                GradingPlanDocument.ReferenceType.CATALOG_CRITERION, "short_functions", BigDecimal.valueOf(quality),
                tied ? 100 : 50, null, config);
        return new GradingPlanDocument(1, ProgrammingLanguage.JAVA, BigDecimal.valueOf(70), List.of(
                new GradingPlanDocument.Item("tests", GradingPlan.Source.DETERMINISTIC,
                        GradingPlanDocument.ReferenceType.DIMENSION, "CORRECTNESS", BigDecimal.valueOf(tests),
                        100, BigDecimal.valueOf(60), config), second), List.of());
    }

    private record Fixture(String challenge, String attempt, UUID execution, UUID planVersion, Instant now) { }
}
