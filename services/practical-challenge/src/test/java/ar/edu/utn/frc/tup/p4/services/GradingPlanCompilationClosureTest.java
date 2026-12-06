package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationProfileEntity;
import ar.edu.utn.frc.tup.p4.entities.ExecutionEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanAttemptPinEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.CorrectionReason;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.enums.ExecutionStatus;
import ar.edu.utn.frc.tup.p4.enums.ExecutionType;
import ar.edu.utn.frc.tup.p4.enums.GradingEvaluator;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.GradingPlanConflictException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.support.TestRequestIdentity;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Real storage and transactions; the pin and the correction are fixtures, not productive activation. */
@SpringBootTest(properties = {"springdoc.show-actuator=false", "eureka.client.enabled=false",
        "app.engine.grading.recovery.enabled=false",
        "app.llm.motor.enabled=false",
        "app.grading-plan.external-recovery-initial-delay-ms=86400000"})
class GradingPlanCompilationClosureTest {

    private static final UUID TEST_ORGANIZATION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");
    private static final String SHA = "c".repeat(40);
    private static final String DIAGNOSTIC = "Main.java:14:9: error: ';' expected";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired private GradingPlanCompilationClosure closure;
    @Autowired private GradingPlanAuthoringService authoring;
    @Autowired private PracticalChallengeCatalog catalog;
    @Autowired private PracticalChallengeJpaRepository challenges;
    @Autowired private AttemptJpaRepository attempts;
    @Autowired private EngineCorrectionJpaRepository corrections;
    @Autowired private EvaluationProfileJpaRepository profiles;
    @Autowired private EngineProfileSeeder seeder;
    @Autowired private CorrectionQueryService queries;
    @Autowired private PlatformTransactionManager transactions;
    @Autowired private EntityManager em;
    @Autowired private JdbcTemplate jdbc;

    private EvaluationProfileEntity profile;
    private TestRequestIdentity requestIdentity;

    @BeforeEach
    void loadsTheProfile() {
        requestIdentity = TestRequestIdentity.service(TEST_ORGANIZATION_ID);
        seeder.seed();
        profile = profiles.findFirstByNameAndActiveTrueOrderByVersionDesc("introductory").orElseThrow();
    }

    @org.junit.jupiter.api.AfterEach
    void clearsRequestIdentity() {
        requestIdentity.close();
    }

    @Test
    void thePlanClosesWithZeroAndWithoutEvaluatingAnyCriterion() {
        var fixture = fixture();

        assertThat(closure.close(fixture.attempt(), fixture.execution())).isTrue();

        var published = jdbc.queryForMap("select status, quality, correction_id from attempt_published_grades"
                + " where attempt_id=?", fixture.attempt());
        assertThat(published.get("status")).isEqualTo("NO_COMPILE");
        assertThat((BigDecimal) published.get("quality")).isEqualByComparingTo("0");
        assertThat(published.get("correction_id")).isEqualTo(fixture.correction());
        assertThat(jdbc.queryForObject("select count(*) from grading_plan_runs where attempt_id=?",
                Integer.class, fixture.attempt())).isZero();
        assertThat(jdbc.queryForObject("select count(*) from grading_plan_run_items where item_id is not null",
                Integer.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from correction_dimensions d join engine_corrections c"
                + " on c.engine_correction_id = d.engine_correction_id where c.attempt_id=?",
                Integer.class, fixture.attempt())).isZero();
    }

    @Test
    void theAnnouncedFactOmitsTheMinimumConstraintBecauseNothingWasMeasured() {
        var fixture = fixture();

        closure.close(fixture.attempt(), fixture.execution());

        JsonNode payload = correctedPayload(fixture.attempt());
        assertThat(payload.get("status").asString()).isEqualTo("NO_COMPILE");
        assertThat(payload.get("quality").isNull()).isTrue();
        assertThat(payload.has("required_minimums_met")).isFalse();
        assertThat(payload.get("correction_id").asString()).isEqualTo(fixture.correction().toString());
    }

    @Test
    void aReplayReturnsTheSameClosureWithoutAnnouncingTwice() {
        var fixture = fixture();

        assertThat(closure.close(fixture.attempt(), fixture.execution())).isTrue();
        assertThat(closure.close(fixture.attempt(), fixture.execution())).isFalse();

        assertThat(jdbc.queryForObject("select count(*) from platform_event_outbox where message_key=?",
                Integer.class, fixture.attempt())).isEqualTo(1);
    }

    @Test
    void theStudentReadsWhereAndWhatFailedAsATerminalZero() {
        var fixture = fixture();

        closure.close(fixture.attempt(), fixture.execution());

        var response = queries.findLatest(fixture.attempt(), "student", true, false);
        assertThat(response.getStatus()).isEqualTo(EngineResultStatus.NO_COMPILE);
        assertThat(response.getVerdict()).isEqualTo("NOT_PASSED");
        assertThat(response.getReason()).isEqualTo(CorrectionReason.STUDENT_NO_COMPILE);
        assertThat(response.getQuality()).isNull();
        assertThat(response.getRequiredMinimumsMet()).isNull();
        assertThat(response.getFeedbackItems()).singleElement().satisfies(item -> {
            assertThat(item.file()).isEqualTo("Main.java");
            assertThat(item.line()).isEqualTo(14);
            assertThat(item.column()).isEqualTo(9);
            assertThat(item.message()).contains("Main.java");
        });
        assertThat(queries.findById(fixture.attempt(), fixture.correction(), "student", true, false)
                .getStatus()).isEqualTo(EngineResultStatus.NO_COMPILE);

        var recovered = queries.findLatest(fixture.attempt(), "motor", false, true);
        assertThat(recovered.getFinalQuality()).isEqualByComparingTo("0");
        assertThat(recovered.getRequiredMinimumsMet()).isNull();
    }

    @Test
    void aDeliveryThatCompiledNeverClosesAsACompilationFailure() {
        var fixture = fixture(EngineCorrectionStatus.COMPLETED);

        assertThatThrownBy(() -> closure.close(fixture.attempt(), fixture.execution()))
                .isInstanceOf(GradingPlanConflictException.class);
    }

    private JsonNode correctedPayload(String attemptId) {
        String body = jdbc.queryForObject("select event_body from platform_event_outbox where message_key=?",
                String.class, attemptId);
        return JSON.readTree(body).get("payload");
    }

    private Fixture fixture() {
        return fixture(EngineCorrectionStatus.NO_COMPILE);
    }

    private Fixture fixture(EngineCorrectionStatus status) {
        return new TransactionTemplate(transactions).execute(tx -> {
            var type = catalog.resolveType(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.JAVA);
            var challenge = challenges.saveAndFlush(PracticalChallengeEntity.builder().id(UUID.randomUUID().toString())
                    .challengeType(type).organizationId(TEST_ORGANIZATION_ID).userCreatorId("teacher").statement("Solve the exercise.")
                    .repositoryUrl("local://plan-compile-fixture").versionCommitSha(SHA).creationDatetime(Instant.now())
                    .version(1).build());
            var selected = authoring.save(challenge.getId(), "teacher",
                    new GradingPlanViews.WriteRequest(null, document())).candidate();
            var attempt = AttemptEntity.builder().id(UUID.randomUUID().toString()).practicalChallenge(challenge)
                    .organizationId(TEST_ORGANIZATION_ID)
                    .repositoryUrl("local://plan-compile-attempt").studentId("student").courseCohortId("cohort")
                    .gradingEvaluator(GradingEvaluator.LLM).creationDatetime(Instant.now()).build();
            attempt.freezeRequirements("Solve the exercise.", "JAVA");
            attempt.recordSubmission(SHA);
            attempts.saveAndFlush(attempt);
            em.persist(new GradingPlanAttemptPinEntity(attempt.getId(), challenge.getId(), selected.planVersionId()));
            var execution = ExecutionEntity.builder().attempt(attempt).sandboxExecutionId(UUID.randomUUID().toString())
                    .creationDatetime(Instant.now()).type(ExecutionType.SUBMIT).status(ExecutionStatus.DONE).build();
            execution.recordRunnerResult(JSON.writeValueAsString(RunnerResult.of(DIAGNOSTIC, List.of())));
            em.persist(execution);
            var correction = corrections.save(EngineCorrectionEntity.builder().attempt(attempt)
                    .execution(execution).evaluationProfile(profile).profileVersion(profile.getVersion())
                    .engineVersion("1").status(status)
                    .quality(status == EngineCorrectionStatus.COMPLETED ? BigDecimal.valueOf(80) : null)
                    .suggestedVerdict("NOT_PASSED")
                    .reason(status == EngineCorrectionStatus.NO_COMPILE ? CorrectionReason.STUDENT_NO_COMPILE : null)
                    .creationDatetime(Instant.now()).build());
            if (status == EngineCorrectionStatus.NO_COMPILE) {
                correction.exposeCompilationFailure();
            } else {
                correction.markEvidenceOnly();
            }
            corrections.saveAndFlush(correction);
            em.flush();
            return new Fixture(attempt.getId(), execution.getId(), correction.getId());
        });
    }

    private static GradingPlanDocument document() {
        var config = new GradingPlanDocument.Configuration(null, null, Map.of());
        return new GradingPlanDocument(1, ProgrammingLanguage.JAVA, BigDecimal.valueOf(70), List.of(
                new GradingPlanDocument.Item("tests", GradingPlan.Source.DETERMINISTIC,
                        GradingPlanDocument.ReferenceType.DIMENSION, "CORRECTNESS", BigDecimal.valueOf(100),
                        100, BigDecimal.valueOf(60), config)), List.of());
    }

    private record Fixture(String attempt, UUID execution, UUID correction) { }
}
