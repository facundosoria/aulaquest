package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationProfileEntity;
import ar.edu.utn.frc.tup.p4.entities.ExecutionEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanAttemptPinEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanSelectionEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.CorrectionReason;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.enums.ExecutionStatus;
import ar.edu.utn.frc.tup.p4.enums.ExecutionType;
import ar.edu.utn.frc.tup.p4.enums.GradingEvaluator;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanAttemptPinJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The recovery scan against the Flyway-migrated PostgreSQL schema.
 *
 * <p>A published {@code NO_COMPILE} closure never gets a plan run. The scan used to exclude only
 * attempts with a run, so closed attempts stayed candidates forever and a batch of one was consumed
 * by them. This test pins the exact regression: the lower attempt id is the closed one, so a batch of
 * one would always pick it again if the query were not fixed.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "springdoc.show-actuator=false",
        "eureka.client.enabled=false",
        "app.engine.grading.recovery.enabled=false",
        "app.llm.motor.enabled=false",
        "app.grading-plan.recovery-initial-delay-ms=86400000",
        "app.grading-plan.publication-initial-delay-ms=86400000",
        "app.grading-plan.dispatch-initial-delay-ms=86400000",
        "app.grading-plan.component-dispatch-initial-delay-ms=86400000",
        "app.grading-plan.external-recovery-initial-delay-ms=86400000",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true",
        "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect",
        "spring.jpa.show-sql=false",
        "spring.sql.init.mode=never",
        "spring.jpa.defer-datasource-initialization=false",
        "spring.datasource.driver-class-name=org.postgresql.Driver"
})
@SuppressWarnings("PMD.CommentSize")
class GradingPlanRunRecoveryPostgresTest {

    /** Catalog identifier of the repository programming type the plans grade. */
    private static final String CHALLENGE_TYPE_ID = "java-algorithms-auto-tests-v1";

    /** Lower attempt id: the closed compilation failure, always first in the stable scan order. */
    private static final String CLOSED_ATTEMPT = "00000000-0000-0000-0000-000000000001";

    /** Higher attempt id: the later delivery that must still be recovered. */
    private static final String LATER_ATTEMPT = "00000000-0000-0000-0000-000000000002";

    private static final String SHA = "a".repeat(40);

    private static final UUID TEST_ORGANIZATION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Strictly deterministic plan of a repository programming challenge. */
    private static final String PLAN_DOCUMENT = "{\"schema_version\":1,\"language\":\"JAVA\",\"passing_threshold\":70,"
            + "\"items\":[{\"item_id\":\"tests\",\"source\":\"DETERMINISTIC\",\"ref_type\":\"DIMENSION\","
            + "\"ref_id\":\"CORRECTNESS\",\"weight\":100,\"priority\":100,\"configuration\":{\"params\":{}}}],"
            + "\"instruction_sections\":[]}";

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(GradingPlanRunRecoveryPostgresTest.class);

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private GradingPlanRunRecovery recovery;

    @Autowired
    private GradingPlanAttemptPinJpaRepository pins;

    @Autowired
    private PracticalChallengeJpaRepository challenges;

    @Autowired
    private EngineCorrectionJpaRepository corrections;

    @Autowired
    private EvaluationProfileJpaRepository profiles;

    @Autowired
    private EngineProfileSeeder seeder;

    @Autowired
    private PlatformTransactionManager transactions;

    @Autowired
    private EntityManager em;

    @Autowired
    private JdbcTemplate jdbc;

    private EvaluationProfileEntity profile;

    @BeforeEach
    void loadsTheProfile() {
        seeder.seed();
        profile = profiles.findFirstByNameAndActiveTrueOrderByVersionDesc("introductory").orElseThrow();
    }

    @Test
    void aClosedCompilationFailureLeavesTheBatchSoTheLaterDeliveryIsStillRecovered() {
        Fixture fixture = lostHandoffs();

        assertThat(recovery.reconcile(1)).as("a compilation failure closes without allocating a run").isZero();

        assertThat(jdbc.queryForObject("SELECT count(*) FROM grading_plan_runs WHERE attempt_id = ?",
                Integer.class, CLOSED_ATTEMPT)).isZero();
        assertThat(jdbc.queryForObject("SELECT status FROM attempt_published_grades WHERE attempt_id = ?",
                String.class, CLOSED_ATTEMPT)).isEqualTo("NO_COMPILE");
        assertThat(announcements(CLOSED_ATTEMPT)).as("exactly one NO_COMPILE announcement").isEqualTo(1);
        assertThat(pins.findFrozenAttemptsWithoutRun(PageRequest.of(0, 1)))
                .as("a durably closed attempt is no longer a recovery candidate").containsExactly(LATER_ATTEMPT);

        assertThat(recovery.reconcile(1)).as("the later delivery is recovered in a later pass").isEqualTo(1);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM grading_plan_runs WHERE attempt_id = ?",
                Integer.class, LATER_ATTEMPT)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT execution_id FROM grading_plan_runs WHERE attempt_id = ?",
                UUID.class, LATER_ATTEMPT)).isEqualTo(fixture.laterExecution());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM grading_plan_runs WHERE attempt_id = ?",
                Integer.class, CLOSED_ATTEMPT)).isZero();
        assertThat(announcements(CLOSED_ATTEMPT)).as("the closure replay never announces twice").isEqualTo(1);
    }

    private Fixture lostHandoffs() {
        return new TransactionTemplate(transactions).execute(transaction -> {
            PracticalChallengeEntity challenge = challenges.saveAndFlush(PracticalChallengeEntity.builder()
                    .id(UUID.randomUUID().toString()).organizationId(TEST_ORGANIZATION_ID).challengeType(catalogType())
                    .userCreatorId("teacher").statement("Solve the exercise.")
                    .repositoryUrl("local://plan-recovery-postgres").versionCommitSha(SHA)
                    .creationDatetime(Instant.now()).version(1).build());
            UUID planVersion = UUID.randomUUID();
            em.persist(new GradingPlanVersionEntity(planVersion, challenge.getId(), 1, PLAN_DOCUMENT,
                    "a".repeat(64), "teacher", "grading-plan-adapters-v1"));
            em.persist(new GradingPlanSelectionEntity(challenge.getId(), planVersion));
            em.flush();
            jdbc.update("INSERT INTO grading_plan_items (id, plan_version_id, item_id, source, weight, priority)"
                    + " VALUES (?, ?, 'tests', 'DETERMINISTIC', 100, 100)", UUID.randomUUID(), planVersion);
            jdbc.update("UPDATE grading_plan_selections SET active_version_id = ? WHERE challenge_id = ?",
                    planVersion, challenge.getId());

            ExecutionEntity closedExecution = execution(frozenAttempt(challenge, CLOSED_ATTEMPT), false);
            ExecutionEntity laterExecution = execution(frozenAttempt(challenge, LATER_ATTEMPT), true);
            em.persist(new GradingPlanAttemptPinEntity(CLOSED_ATTEMPT, challenge.getId(), planVersion));
            em.persist(new GradingPlanAttemptPinEntity(LATER_ATTEMPT, challenge.getId(), planVersion));
            correction(closedExecution.getAttempt(), closedExecution, EngineCorrectionStatus.NO_COMPILE);
            correction(laterExecution.getAttempt(), laterExecution, EngineCorrectionStatus.COMPLETED);
            em.flush();
            return new Fixture(laterExecution.getId());
        });
    }

    private AttemptEntity frozenAttempt(PracticalChallengeEntity challenge, String attemptId) {
        AttemptEntity attempt = AttemptEntity.builder().id(attemptId).organizationId(TEST_ORGANIZATION_ID)
                .practicalChallenge(challenge)
                .repositoryUrl("local://plan-recovery-attempt").studentId("student").courseCohortId("cohort")
                .gradingEvaluator(GradingEvaluator.LLM).planOwned(true).creationDatetime(Instant.now()).build();
        attempt.freezeRequirements("Solve the exercise.", "JAVA");
        attempt.recordSubmission(SHA);
        em.persist(attempt);
        return attempt;
    }

    private ExecutionEntity execution(AttemptEntity attempt, boolean compiled) {
        ExecutionEntity execution = ExecutionEntity.builder().attempt(attempt)
                .sandboxExecutionId(UUID.randomUUID().toString()).creationDatetime(Instant.now())
                .type(ExecutionType.SUBMIT).status(ExecutionStatus.DONE).build();
        execution.recordRunnerResult(JSON.writeValueAsString(compiled
                ? RunnerResult.of(null, List.of())
                : RunnerResult.of("Main.java:14:9: error: ';' expected", List.of())));
        em.persist(execution);
        return execution;
    }

    private void correction(AttemptEntity attempt, ExecutionEntity execution, EngineCorrectionStatus status) {
        boolean compiled = status == EngineCorrectionStatus.COMPLETED;
        EngineCorrectionEntity correction = corrections.save(EngineCorrectionEntity.builder()
                .attempt(attempt).execution(execution).evaluationProfile(profile)
                .profileVersion(profile.getVersion()).engineVersion("1").status(status)
                .quality(compiled ? BigDecimal.valueOf(80) : null).suggestedVerdict("NOT_PASSED")
                .reason(compiled ? null : CorrectionReason.STUDENT_NO_COMPILE)
                .creationDatetime(Instant.now()).build());
        if (compiled) {
            correction.markEvidenceOnly();
        } else {
            correction.exposeCompilationFailure();
        }
        corrections.saveAndFlush(correction);
    }

    /**
     * Reuses the catalog rows other tests of this schema may already have written.
     * @return repository programming type whose language is JAVA
     */
    private ChallengeTypeEntity catalogType() {
        ChallengeTypeEntity existing = em.find(ChallengeTypeEntity.class, CHALLENGE_TYPE_ID);
        if (existing != null) {
            return existing;
        }
        LanguageEntity language = LanguageEntity.builder().id(UUID.randomUUID().toString()).name("JAVA").build();
        em.persist(language);
        ProfileEntity profileEntity = ProfileEntity.builder().id(UUID.randomUUID().toString()).name("plan-recovery")
                .language(language).version(1).active(true).build();
        em.persist(profileEntity);
        ChallengeTypeEntity type = ChallengeTypeEntity.builder().id(CHALLENGE_TYPE_ID).profile(profileEntity)
                .active(true).version(1).modificationDatetime(Instant.now()).build();
        em.persist(type);
        return type;
    }

    private int announcements(String attemptId) {
        return jdbc.queryForObject("SELECT count(*) FROM platform_event_outbox WHERE message_key = ?",
                Integer.class, attemptId);
    }

    /** Attempt identities of one lost-handoff scenario. */
    private record Fixture(UUID laterExecution) { }
}
