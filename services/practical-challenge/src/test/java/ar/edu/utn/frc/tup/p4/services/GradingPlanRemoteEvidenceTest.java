package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxGradingJobPayload;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResultAdapter;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingSourceReader;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ExecutionEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanAttemptPinEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanRunEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ExecutionStatus;
import ar.edu.utn.frc.tup.p4.enums.ExecutionType;
import ar.edu.utn.frc.tup.p4.enums.GradingEvaluator;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanRunJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.support.TestRequestIdentity;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The deterministic dispatch reads the retained outcome a real Sandbox grading-job answer produced.
 *
 * <p>The run advances on remote evidence, so a completed Sandbox run is never parked in review just
 * because its weighted score, its suites and its disabled performance flag are the ones the adapter
 * writes. Real storage and transactions; the pin, the execution and the frozen sources are fixtures.
 */
@SpringBootTest(properties = {"springdoc.show-actuator=false", "eureka.client.enabled=false",
        "app.engine.grading.recovery.enabled=false",
        "app.llm.motor.enabled=false"})
@Import(GradingPlanRemoteEvidenceTest.FrozenSources.class)
class GradingPlanRemoteEvidenceTest {

    private static final UUID TEST_ORGANIZATION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");
    private static final String SHA = "b".repeat(40);
    private static final String SANDBOX_EXECUTION_ID = "550e8400-e29b-41d4-a716-446655440000";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired private GradingPlanDeterministicDispatch dispatch;
    @Autowired private GradingPlanRunService runs;
    @Autowired private GradingPlanRunJpaRepository runRows;
    @Autowired private GradingPlanAuthoringService authoring;
    @Autowired private PracticalChallengeCatalog catalog;
    @Autowired private PracticalChallengeJpaRepository challenges;
    @Autowired private AttemptJpaRepository attempts;
    @Autowired private PlatformTransactionManager transactions;
    @Autowired private EntityManager em;
    @Autowired private JdbcTemplate jdbc;
    private TestRequestIdentity requestIdentity;

    @BeforeEach
    void bindsTeacherIdentity() {
        requestIdentity = TestRequestIdentity.service(TEST_ORGANIZATION_ID);
    }

    @AfterEach
    void clearsRequestIdentity() {
        requestIdentity.close();
    }

    @Test
    void aCompletedGradingJobRunAdvancesTheWholePlan() {
        var fixture = fixture();

        dispatch.dispatch(fixture.now(), 50);

        assertThat(runRows.findById(fixture.run()).orElseThrow().getState())
                .isEqualTo(GradingPlanRunEntity.State.READY_TO_PUBLISH);
        assertThat(jdbc.queryForObject("select score from grading_plan_run_items where run_id=?",
                BigDecimal.class, fixture.run())).isEqualByComparingTo("87.50");
        assertThat(runs.calculated(fixture.run()).orElseThrow().automaticGrade()).isEqualByComparingTo("87.50");
    }

    @Test
    void theRetainedRemoteScoreAndSuitesSurviveTheRoundTrip() {
        var fixture = fixture();

        var stored = StoredRunnerResult
                .read(em.find(ExecutionEntity.class, fixture.execution()).getRunnerResult()).orElseThrow();
        var restored = stored.toRunnerResult().orElseThrow();

        assertThat(restored.getCorrectnessScore()).isEqualByComparingTo("87.50");
        assertThat(restored.getSuites()).hasSize(2);
        assertThat(restored.isPerformanceApplicable()).isFalse();
    }

    private Fixture fixture() {
        return new TransactionTemplate(transactions).execute(status -> {
            var type = catalog.resolveType(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.JAVA);
            var challenge = challenges.saveAndFlush(PracticalChallengeEntity.builder().id(UUID.randomUUID().toString())
                    .challengeType(type).organizationId(TEST_ORGANIZATION_ID).userCreatorId("teacher")
                    .statement("Solve the exercise.")
                    .repositoryUrl("local://plan-remote-evidence-fixture").versionCommitSha(SHA)
                    .creationDatetime(Instant.now()).version(1).build());
            var selected = authoring.save(challenge.getId(), "teacher",
                    new GradingPlanViews.WriteRequest(null, document())).candidate();
            var attempt = AttemptEntity.builder().id(UUID.randomUUID().toString()).practicalChallenge(challenge)
                    .organizationId(TEST_ORGANIZATION_ID).repositoryUrl("local://plan-remote-evidence-attempt")
                    .studentId("student").courseCohortId("cohort")
                    .gradingEvaluator(GradingEvaluator.LLM).creationDatetime(Instant.now()).build();
            attempt.freezeRequirements("Solve the exercise.", "JAVA");
            attempt.recordSubmission(SHA);
            attempts.saveAndFlush(attempt);
            em.persist(new GradingPlanAttemptPinEntity(attempt.getId(), challenge.getId(), selected.planVersionId()));
            var execution = ExecutionEntity.builder().attempt(attempt).sandboxExecutionId(SANDBOX_EXECUTION_ID)
                    .creationDatetime(Instant.now()).type(ExecutionType.SUBMIT).status(ExecutionStatus.DONE).build();
            execution.recordRunnerResult(JSON.writeValueAsString(gradingJobResult()));
            em.persist(execution);
            em.flush();
            var now = Instant.now();
            return new Fixture(execution.getId(), runs.start(attempt.getId(), execution.getId(), now), now);
        });
    }

    /** The grading-job answer of the Sandbox, as the adapter really builds it. */
    private static ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult gradingJobResult() {        var body = SandboxGradingJobPayload.builder()
                .executionId(SANDBOX_EXECUTION_ID)
                .status("COMPLETED")
                .score(new SandboxGradingJobPayload.ScorePayload(new BigDecimal("87.5"), BigDecimal.valueOf(100)))
                .suites(List.of(
                        SandboxGradingJobPayload.SuitePayload.builder().id("basicos").status("COMPLETED")
                                .passedTests(1).totalTests(1)
                                .score(new SandboxGradingJobPayload.ScorePayload(BigDecimal.ONE, BigDecimal.ONE))
                                .build(),
                        SandboxGradingJobPayload.SuitePayload.builder().id("bordes").status("COMPLETED")
                                .passedTests(1).totalTests(2).build()))
                .tests(List.of(
                        SandboxGradingJobPayload.TestPayload.builder().suite("basicos").className("ej4.BasicTest")
                                .methodName("sumaPositivos").status("PASSED").build(),
                        SandboxGradingJobPayload.TestPayload.builder().suite("bordes").className("ej4.BasicTest")
                                .methodName("sumaNegativos").status("FAILED").build()))
                .build();
        return new SandboxResultAdapter().toResultGradingJob(SANDBOX_EXECUTION_ID, body).getRunnerResult();
    }

    private static GradingPlanDocument document() {
        var config = new GradingPlanDocument.Configuration(null, null, Map.of());
        return new GradingPlanDocument(1, ProgrammingLanguage.JAVA, BigDecimal.valueOf(70), List.of(
                new GradingPlanDocument.Item("tests", GradingPlan.Source.DETERMINISTIC,
                        GradingPlanDocument.ReferenceType.DIMENSION, "CORRECTNESS", BigDecimal.valueOf(100),
                        100, BigDecimal.valueOf(60), config)), List.of());
    }

    /** Bounded frozen sources; the production reader needs a workspace this test does not provision. */
    @TestConfiguration
    static class FrozenSources {
        /** Reads the same source the fixture delivered. */
        @Bean
        @Primary
        GradingSourceReader frozenSourceReader() {
            return (attemptId, submittedSha) -> List.of(SourceFile.builder().path("Main.java")
                    .content("public class Main { }").build());
        }
    }

    private record Fixture(UUID execution, UUID run, Instant now) { }
}
