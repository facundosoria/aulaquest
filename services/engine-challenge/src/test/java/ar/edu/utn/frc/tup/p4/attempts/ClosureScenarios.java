package ar.edu.utn.frc.tup.p4.attempts;

import static ar.edu.utn.frc.tup.p4.support.OutboxTestRows.businessEvents;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;

import ar.edu.utn.frc.tup.p4.attempts.service.AttemptAiEvaluationService;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptCompletionService;
import ar.edu.utn.frc.tup.p4.attempts.service.AiEvaluationStates;
import ar.edu.utn.frc.tup.p4.attempts.service.ManualGradingService;
import ar.edu.utn.frc.tup.p4.attempts.service.RewardSnapshotReader;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptExceptionalClosure;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AiEvaluationRequest;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.ResultadoCorreccionRequest;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeProgressEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ClosureReason;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeProgressStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.TimeLimitAction;
import ar.edu.utn.frc.tup.p4.shared.events.ClosurePerformer;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptAlreadyClosedException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptOwnershipException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptResultConflictException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalDeliveryNotSupportedException;
import ar.edu.utn.frc.tup.p4.shared.error.TheoreticalDeliveryNotSupportedException;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeProgressRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentMatchers;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Shared PostgreSQL scenarios for legacy and new attempt-closure implementations. */
abstract class ClosureScenarios {
    static final LocalDateTime BASE_TIME = LocalDateTime.of(2026, 9, 20, 20, 0);
    static final UUID STUDENT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    static final UUID COURSE_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    static final UUID AUTHOR_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");

    static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forName("closure_scenarios");

    @Autowired JdbcTemplate jdbc;
    @Autowired ChallengeRepository challenges;
    @Autowired ChallengeVersionRepository versions;
    @Autowired AttemptRepository attempts;
    @Autowired AttemptResultRepository results;
    @Autowired ChallengeProgressRepository projections;
    @Autowired OutboxEventRepository outbox;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired ManualGradingService manualGrading;
    @Autowired AttemptAiEvaluationService aiEvaluations;
    @MockitoSpyBean ChallengeProgressRepository progressRepository;
    @MockitoSpyBean RewardSnapshotReader rewardSnapshotReader;

    abstract boolean complete(UUID attemptId, ResultadoCorreccionRequest request);

    abstract boolean expire(UUID attemptId);

    abstract void annul(UUID challengeId, UUID attemptId, String reason, ClosurePerformer performer, UUID organizationId);

    abstract void rejectDelivery(UUID challengeId, UUID attemptId, UUID studentId);

    abstract void abandon(UUID attemptId);

    abstract void cancel(UUID attemptId, String reason, ClosurePerformer performer);

    abstract long expireOverdue();

    /**
     * Executes the active timeout sweep for attempts that exceeded their configured time limit.
     *
     * @return the number of attempts transitioned by the timeout sweep
     */
    abstract long processActiveTimeouts();

    abstract void makeEventAssemblyFail();

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", DATABASE::getJdbcUrl);
        properties.add("spring.datasource.username", DATABASE::getUsername);
        properties.add("spring.datasource.password", DATABASE::getPassword);
        properties.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        properties.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        properties.add("spring.flyway.enabled", () -> "true");
        properties.add("app.correction.expiration-enabled", () -> "true");
    }

    @BeforeEach
    void cleanDatabase() {
        jdbc.execute("TRUNCATE outbox_event, challenge_progress, attempt_result, attempt, "
                + "challenge_version, challenge CASCADE");
    }

    @Test
    void deliveryRejectsPracticalSubmissionAfterOwnerAndRouteChecksWithoutStateChanges() {
        UUID challengeId = UUID.randomUUID();
        challenge(challengeId, ChallengeType.PRACTICAL, 1);
        ChallengeVersionEntity version = version(
                challengeId, 1, 60, ChallengeDifficulty.BASIC, true, 2);
        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = submittedAttempt(attemptId, challengeId, version.getId());
        attempt.setStatus(AttemptStatus.STARTED);
        attempt.setSubmittedAt(null);
        attempts.saveAndFlush(attempt);

        assertThatThrownBy(() -> rejectDelivery(challengeId, attemptId, STUDENT_ID))
                .isInstanceOf(PracticalDeliveryNotSupportedException.class);
        assertThatThrownBy(() -> rejectDelivery(challengeId, attemptId, UUID.randomUUID()))
                .isInstanceOf(AttemptOwnershipException.class);
        assertThatThrownBy(() -> rejectDelivery(UUID.randomUUID(), attemptId, STUDENT_ID))
                .isInstanceOf(AttemptNotFoundException.class);

        assertThat(attempts.findById(attemptId).orElseThrow().getStatus()).isEqualTo(AttemptStatus.STARTED);
        assertThat(results.findByAttemptId(attemptId)).isEmpty();
        assertThat(businessEvents(outbox.findByAggregateId(attemptId))).isEmpty();
    }

    @Test
    void deliveryRejectsTheoreticalSubmissionWithItsTypeSpecificConflict() {
        UUID challengeId = UUID.randomUUID();
        challenge(challengeId, ChallengeType.THEORETICAL, 1);
        ChallengeVersionEntity version = version(
                challengeId, 1, 60, ChallengeDifficulty.BASIC, true, 2);
        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = submittedAttempt(attemptId, challengeId, version.getId());
        attempt.setStatus(AttemptStatus.STARTED);
        attempt.setSubmittedAt(null);
        attempts.saveAndFlush(attempt);

        assertThatThrownBy(() -> rejectDelivery(challengeId, attemptId, STUDENT_ID))
                .isInstanceOf(TheoreticalDeliveryNotSupportedException.class);
        assertThat(attempts.findById(attemptId).orElseThrow().getStatus()).isEqualTo(AttemptStatus.STARTED);
        assertThat(results.findByAttemptId(attemptId)).isEmpty();
        assertThat(businessEvents(outbox.findByAggregateId(attemptId))).isEmpty();
    }

    @Test
    void annulledPreliminaryApprovalDoesNotCompletePersistedProgress() {
        UUID challengeId = UUID.randomUUID();
        challenge(challengeId, ChallengeType.PRACTICAL, 1);
        ChallengeVersionEntity version = version(challengeId, 1, 60, ChallengeDifficulty.MEDIUM, false, 0);
        version.setGradingMode(GradingMode.MIXED);
        versions.saveAndFlush(version);
        UUID attemptId = UUID.randomUUID();
        attempts.saveAndFlush(submittedAttempt(attemptId, challengeId, version.getId()));
        complete(attemptId, request(new BigDecimal("90"), attemptId.toString()));
        assertThat(attempts.findById(attemptId).orElseThrow().getStatus()).isEqualTo(AttemptStatus.PENDING_MANUAL);

        annul(challengeId, attemptId, "Invalid submission", ClosurePerformer.staff(AUTHOR_ID, false),
                TestOrganizations.TEST_ORGANIZATION);

        assertThat(attempts.findById(attemptId).orElseThrow().getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(results.findByAttemptId(attemptId).orElseThrow().getStatus()).isEqualTo(AcademicResultStatus.PASSED);
        // The annulment returns the attempt to the student: it stops consuming the budget, so the
        // challenge is available again (NOT_STARTED) while the preliminary result stays as audit.
        assertThat(projections.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION, STUDENT_ID, challengeId, COURSE_ID)
                .orElseThrow().getStatus()).isEqualTo(ChallengeProgressStatus.NOT_STARTED);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {AiEvaluationStates.SCORE_NOT_EVALUATED, AiEvaluationStates.SCORE_DEFERRED})
    void manualGradeRetainsCallbackAiScoreAcrossTransactions(String aiEventType) {
        UUID challengeId = UUID.randomUUID();
        challenge(challengeId, ChallengeType.PRACTICAL, 1);
        ChallengeVersionEntity version = version(challengeId, 1, 60, ChallengeDifficulty.MEDIUM, false, 0);
        version.setGradingMode(GradingMode.MIXED);
        version.setXp(250);
        versions.saveAndFlush(version);
        UUID attemptId = UUID.randomUUID();
        attempts.saveAndFlush(submittedAttempt(attemptId, challengeId, version.getId()));
        if (aiEventType != null) {
            aiEvaluations.receive(attemptId, new AiEvaluationRequest(UUID.randomUUID(),
                    aiEventType, COURSE_ID, STUDENT_ID, null, null,
                    null, null, null, null));
        }
        complete(attemptId, new ResultadoCorreccionRequest(new BigDecimal("80"), new BigDecimal("63.25"),
                attemptId.toString(), null));
        AttemptEntity pendingManual = attempts.findById(attemptId).orElseThrow();
        assertThat(pendingManual.getStatus()).isEqualTo(AttemptStatus.PENDING_MANUAL);
        assertThat(pendingManual.getCorrectionAiUsageScore()).isEqualByComparingTo("63.25");

        manualGrading.grade(challengeId, attemptId, new BigDecimal("80"), AUTHOR_ID, true, TestOrganizations.TEST_ORGANIZATION);

        AttemptEntity closed = attempts.findById(attemptId).orElseThrow();
        assertThat(closed.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(closed.getExperience())
                .isEqualTo(AiEvaluationStates.SCORE_NOT_EVALUATED.equals(aiEventType) ? 200 : 211);
        assertThat(businessEvents(outbox.findByAggregateId(attemptId))).hasSize(1);
    }

    @Test
    void manualApprovalResumesPersistedAiWaitAndPublishesRewardsOnlyOnce() {
        UUID challengeId = UUID.randomUUID();
        challenge(challengeId, ChallengeType.PRACTICAL, 1);
        ChallengeVersionEntity version = version(challengeId, 1, 60, ChallengeDifficulty.MEDIUM, false, 0);
        version.setGradingMode(GradingMode.MIXED);
        version.setLlmComplexity("high");
        versions.saveAndFlush(version);
        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = submittedAttempt(attemptId, challengeId, version.getId());
        attempt.setCategory(ChallengeCategory.LLM);
        attempt.setAttemptNumber(null);
        attempts.saveAndFlush(attempt);
        aiEvaluations.receive(attemptId, new AiEvaluationRequest(UUID.randomUUID(), AiEvaluationStates.SCORE_DEFERRED,
                COURSE_ID, STUDENT_ID, null, null, null, null, null, null));
        complete(attemptId, new ResultadoCorreccionRequest(new BigDecimal("75"), null,
                attemptId.toString(), null, null, null, null, "low"));

        manualGrading.grade(challengeId, attemptId, new BigDecimal("80"), AUTHOR_ID, true, TestOrganizations.TEST_ORGANIZATION);

        AttemptEntity waiting = attempts.findById(attemptId).orElseThrow();
        assertThat(waiting.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(waiting.getAiEvaluationPending()).isTrue();
        assertThat(waiting.getCompletedAt()).isNull();
        assertThat(results.findByAttemptId(attemptId).orElseThrow().getScore()).isEqualByComparingTo("80");
        assertThat(businessEvents(outbox.findByAggregateId(attemptId))).isEmpty();
        AiEvaluationRequest terminal = new AiEvaluationRequest(UUID.randomUUID(), AiEvaluationStates.SCORE_CALCULATED,
                COURSE_ID, STUDENT_ID, 100, UUID.randomUUID(), null, null, null, null);

        assertThat(aiEvaluations.receive(attemptId, terminal)).isEqualTo(AttemptAiEvaluationService.Outcome.FINALIZED);
        assertThat(aiEvaluations.receive(attemptId, terminal)).isEqualTo(AttemptAiEvaluationService.Outcome.DUPLICATE);

        AttemptEntity closed = attempts.findById(attemptId).orElseThrow();
        assertThat(closed.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(closed.getAiEvaluationPending()).isFalse();
        // 30 * 80% * 1.20 = 28.8 -> 29 XP, below the non-perfect cap.
        assertThat(closed.getExperience()).isEqualTo(29);
        assertThat(closed.getCoins()).isEqualByComparingTo("0.00");
        assertThat(businessEvents(outbox.findByAggregateId(attemptId))).singleElement().satisfies(event ->
                assertThat(JsonPath.<Integer>read(event.getPayload(), "$.payload.resources.xp")).isEqualTo(29));
    }

    @Test
    void callbackUsesPinnedVersionAndFrozenXpAndWritesOneCompletedPayload() {
        UUID challengeId = UUID.randomUUID();
        ChallengeEntity challenge = challenge(challengeId, ChallengeType.PRACTICAL, 2);
        ChallengeVersionEntity pinned = version(challengeId, 1, 70, ChallengeDifficulty.MEDIUM, false, 0);
        version(challengeId, 2, 90, ChallengeDifficulty.ADVANCED, true, 2);
        UUID attemptId = UUID.randomUUID();
        String itemId = UUID.randomUUID().toString();
        AttemptEntity attempt = submittedAttempt(attemptId, challengeId, pinned.getId());
        attempt.setRewardParametersSnapshot(
                rewardSnapshot("{\"easy\":11,\"medium\":777,\"hard\":999}"));
        attempt.setUsedItems("[\"" + itemId + "\"]");
        attempts.saveAndFlush(attempt);

        assertThat(complete(attemptId, request(new BigDecimal("75.49"), attemptId.toString()))).isTrue();

        AttemptEntity closed = attempts.findById(attemptId).orElseThrow();
        AttemptResultEntity result = results.findByAttemptId(attemptId).orElseThrow();
        assertThat(closed.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(closed.getChallengeVersionId()).isEqualTo(pinned.getId());
        assertThat(closed.getCoins()).isEqualByComparingTo("50.00");
        // The frozen MEDIUM maximum (777) scales with the rounded 75% grade -> 583 XP
        assertThat(closed.getExperience()).isEqualTo(583);
        assertThat(closed.getUsedItems()).isEqualTo("[\"" + itemId + "\"]");
        assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.PASSED);
        assertThat(result.getScore()).isEqualByComparingTo("75");
        assertThat(result.getIdempotencyKey()).isEqualTo(attemptId.toString());
        assertThat(result.getCreatedBy()).isEqualTo(STUDENT_ID);
        assertThat(result.getEvaluatedAt()).isNotNull();
        assertThat(projections.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION,
                STUDENT_ID, challengeId, COURSE_ID)).get().satisfies(progress -> {
                    assertThat(progress.getAttemptsUsed()).isEqualTo(1);
                    // The pinned version froze zero retries even though a newer version allows two.
                    assertThat(progress.getAttemptsLeft()).isZero();
                });

        List<OutboxEventEntity> events = businessEvents(outbox.findByAggregateId(attemptId));
        assertThat(events).hasSize(1);
        OutboxEventEntity event = events.getFirst();
        assertThat(event.getEventType()).isEqualTo("CHALLENGE_COMPLETED");
        assertThat(event.getStatus()).isEqualTo(OutboxEventStatus.PENDING);
        assertThat(event.getMessageKey()).isEqualTo(STUDENT_ID.toString());
        assertThat(event.getCreatedBy()).isEqualTo(STUDENT_ID);
        assertThat(JsonPath.<Integer>read(event.getPayload(), "$.payload.challenge_version")).isEqualTo(1);
        assertThat(JsonPath.<String>read(event.getPayload(), "$.payload.difficulty")).isEqualTo("MEDIUM");
        assertThat(JsonPath.<Boolean>read(event.getPayload(), "$.payload.mandatory")).isFalse();
        assertThat(JsonPath.<String>read(event.getPayload(), "$.payload.result.status")).isEqualTo("APPROVED");
        assertThat(JsonPath.<Integer>read(event.getPayload(), "$.payload.result.score")).isEqualTo(75);
        assertThat(JsonPath.<Integer>read(event.getPayload(), "$.payload.resources.xp")).isEqualTo(583);
        assertThat(JsonPath.<String>read(event.getPayload(), "$.payload.resources.active_item[0]")).isEqualTo(itemId);
        assertThat(JsonPath.<String>read(event.getPayload(), "$.payload.result.started_at"))
                .isEqualTo(attempt.getStartedAt().toInstant(ZoneOffset.UTC).toString());
        assertThat(JsonPath.<String>read(event.getPayload(), "$.payload.result.submitted_at"))
                .isEqualTo(attempt.getSubmittedAt().toInstant(ZoneOffset.UTC).toString());
        Instant payloadCompletedAt = Instant.parse(
                JsonPath.read(event.getPayload(), "$.payload.result.completed_at"));
        Instant envelopeTimestamp = Instant.parse(JsonPath.read(event.getPayload(), "$.timestamp"));
        Instant persistedCompletedAt = closed.getCompletedAt().toInstant(ZoneOffset.UTC);
        assertThat(payloadCompletedAt).isEqualTo(envelopeTimestamp);
        assertThat(Duration.between(persistedCompletedAt, payloadCompletedAt).abs())
                .isLessThan(Duration.ofNanos(1_000));
        assertThat(JsonPath.<String>read(event.getPayload(), "$.event_type")).isEqualTo("CHALLENGE_COMPLETED");
        assertThat(JsonPath.<Integer>read(event.getPayload(), "$.event_version")).isEqualTo(1);
        assertThat(JsonPath.<String>read(event.getPayload(), "$.producer")).isEqualTo("tema-03-challenges-service");
        assertThat(JsonPath.<String>read(event.getPayload(), "$.event_id")).isEqualTo(event.getId().toString());
        assertThat(challenge.getCurrentVersion()).isEqualTo(2);
    }

    @Test
    void flatCallbackUsesPinnedCoinsAndFrozenDifficultyInsteadOfConfiguredXp() {
        UUID challengeId = UUID.randomUUID();
        challenge(challengeId, ChallengeType.PRACTICAL, 1);
        ChallengeVersionEntity pinned = versions.saveAndFlush(ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challengeId)
                .versionNumber(1)
                .title("Custom rewards version")
                .difficulty(ChallengeDifficulty.MEDIUM)
                .retries(2)
                .approvalThreshold(70)
                .mandatory(false)
                .coins(300)
                .xp(300)
                .createdBy(AUTHOR_ID)
                .createdAt(BASE_TIME.minusDays(1))
                .build());
        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = submittedAttempt(attemptId, challengeId, pinned.getId());
        attempt.setRewardParametersSnapshot(
                rewardSnapshot("{\"easy\":10,\"medium\":200,\"hard\":500}"));
        attempts.saveAndFlush(attempt);

        assertThat(complete(attemptId, request(new BigDecimal("80.00"), attemptId.toString()))).isTrue();

        AttemptEntity closed = attempts.findById(attemptId).orElseThrow();
        assertThat(closed.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(closed.getCoins()).isEqualByComparingTo("300.00");
        assertThat(closed.getExperience()).isEqualTo(160);
    }

    @Test
    void completionPreservesRecoveryAndLlmResourceRules() {
        UUID recoveryChallenge = UUID.randomUUID();
        challenge(recoveryChallenge, ChallengeType.PRACTICAL, 1);
        ChallengeVersionEntity recoveryVersion = version(
                recoveryChallenge, 1, 60, ChallengeDifficulty.ADVANCED, true, 2);
        UUID recoveryId = UUID.randomUUID();
        AttemptEntity recoveryAttempt = submittedAttempt(recoveryId, recoveryChallenge, recoveryVersion.getId());
        recoveryAttempt.setCategory(ChallengeCategory.RECOVERY);
        recoveryAttempt.setAttemptNumber(null);
        attempts.saveAndFlush(recoveryAttempt);

        complete(recoveryId, request(new BigDecimal("90.00"), recoveryId.toString()));

        AttemptEntity closedRecovery = attempts.findById(recoveryId).orElseThrow();
        assertThat(closedRecovery.getCoins()).isEqualByComparingTo("0.00");
        assertThat(closedRecovery.getExperience()).isZero();
        String recoveryPayload = businessEvents(outbox.findByAggregateId(recoveryId)).getFirst().getPayload();
        assertThat(JsonPath.<String>read(recoveryPayload, "$.payload.challenge_type")).isEqualTo("LIVES");
        assertThat(JsonPath.<Boolean>read(recoveryPayload, "$.payload.resources.add_live")).isTrue();
        assertThat(JsonPath.<Boolean>read(recoveryPayload, "$.payload.resources.subtract_live")).isFalse();

        UUID llmChallenge = UUID.randomUUID();
        challenge(llmChallenge, ChallengeType.THEORETICAL, 1);
        ChallengeVersionEntity llmVersion = version(
                llmChallenge, 1, 60, ChallengeDifficulty.ADVANCED, false, 2);
        UUID llmId = UUID.randomUUID();
        AttemptEntity llmAttempt = submittedAttempt(llmId, llmChallenge, llmVersion.getId());
        llmAttempt.setCategory(ChallengeCategory.LLM);
        llmAttempt.setAttemptNumber(null);
        attempts.saveAndFlush(llmAttempt);

        complete(llmId, request(new BigDecimal("80.00"), llmId.toString()));

        AttemptEntity closedLlm = attempts.findById(llmId).orElseThrow();
        assertThat(closedLlm.getCoins()).isEqualByComparingTo("0.00");
        assertThat(closedLlm.getExperience()).isEqualTo(24);
        String llmPayload = businessEvents(outbox.findByAggregateId(llmId)).getFirst().getPayload();
        assertThat(JsonPath.<String>read(llmPayload, "$.payload.challenge_type")).isEqualTo("LLM");
        assertThat(JsonPath.<Integer>read(llmPayload, "$.payload.resources.xp")).isEqualTo(24);
        assertThat(JsonPath.<Boolean>read(llmPayload, "$.payload.resources.add_live")).isFalse();
        assertThat(JsonPath.<Boolean>read(llmPayload, "$.payload.resources.subtract_live")).isFalse();
    }

    @Test
    void callbackUsesFrozenParametersAndMalformedSnapshotRollsBack() {
        UUID challengeId = UUID.randomUUID();
        challenge(challengeId, ChallengeType.PRACTICAL, 1);
        ChallengeVersionEntity version = version(
                challengeId, 1, 60, ChallengeDifficulty.ADVANCED, true, 2);
        UUID validId = UUID.randomUUID();
        attempts.saveAndFlush(submittedAttempt(validId, challengeId, version.getId()));

        assertThat(complete(validId, request(new BigDecimal("80.00"), validId.toString()))).isTrue();
        assertThat(attempts.findById(validId).orElseThrow().getExperience()).isEqualTo(400);
        LocalDateTime projectionUpdatedAt = projections.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION,
                STUDENT_ID, challengeId, COURSE_ID).orElseThrow().getUpdatedAt();

        UUID malformedId = UUID.randomUUID();
        AttemptEntity malformed = submittedAttempt(malformedId, challengeId, version.getId());
        malformed.setRewardParametersSnapshot("{");
        attempts.saveAndFlush(malformed);

        assertThatThrownBy(() -> complete(
                malformedId, request(new BigDecimal("90.00"), malformedId.toString())))
                .isInstanceOf(IllegalStateException.class);

        assertThat(attempts.findById(malformedId).orElseThrow().getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(results.findByAttemptId(malformedId)).isEmpty();
        assertThat(businessEvents(outbox.findByAggregateId(malformedId))).isEmpty();
        assertThat(projections.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION,
                STUDENT_ID, challengeId, COURSE_ID).orElseThrow().getUpdatedAt()).isEqualTo(projectionUpdatedAt);
    }

    @Test
    void callbackDuplicateKeepsThePassingGradeAtTheThreshold() {
        UUID challengeId = UUID.randomUUID();
        challenge(challengeId, ChallengeType.PRACTICAL, 1);
        ChallengeVersionEntity version = version(
                challengeId, 1, 60, ChallengeDifficulty.BASIC, true, 0);
        UUID attemptId = UUID.randomUUID();
        AttemptEntity lastAttempt = submittedAttempt(attemptId, challengeId, version.getId());
        lastAttempt.setLifeHoldId(UUID.randomUUID().toString());
        attempts.saveAndFlush(lastAttempt);

        assertThat(complete(attemptId, request(new BigDecimal("60.00"), attemptId.toString()))).isTrue();
        assertThat(complete(attemptId, request(new BigDecimal("99.00"), attemptId.toString()))).isFalse();

        AttemptEntity closed = attempts.findById(attemptId).orElseThrow();
        assertThat(closed.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(closed.getCoins()).isEqualByComparingTo("100.00");
        assertThat(closed.getExperience()).isPositive();
        assertThat(results.findByAttemptId(attemptId)).hasValueSatisfying(result -> {
            assertThat(result.getScore()).isEqualByComparingTo("60.00");
            assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.PASSED);
        });
        List<OutboxEventEntity> events = businessEvents(outbox.findByAggregateId(attemptId));
        assertThat(events).hasSize(1);
        String payload = events.getFirst().getPayload();
        assertThat(JsonPath.<String>read(payload, "$.payload.result.status")).isEqualTo("APPROVED");
        assertThat(JsonPath.<Boolean>read(payload, "$.payload.resources.subtract_live")).isFalse();

        ResultadoCorreccionRequest wrongKey = request(new BigDecimal("90.00"), UUID.randomUUID().toString());
        assertThatThrownBy(() -> complete(attemptId, wrongKey))
                .isInstanceOf(AttemptResultConflictException.class);
    }

    @Test
    void failingTheLastAttemptWithoutAReservedLifeSubtractsNoLife() {
        UUID challengeId = UUID.randomUUID();
        challenge(challengeId, ChallengeType.PRACTICAL, 1);
        ChallengeVersionEntity version = version(
                challengeId, 1, 60, ChallengeDifficulty.BASIC, true, 0);
        UUID attemptId = UUID.randomUUID();
        attempts.saveAndFlush(submittedAttempt(attemptId, challengeId, version.getId()));
        assertThat(attempts.findById(attemptId).orElseThrow().getLifeHoldId()).isNull();

        assertThat(complete(attemptId, request(new BigDecimal("30.00"), attemptId.toString()))).isTrue();

        assertThat(results.findByAttemptId(attemptId).orElseThrow().getStatus()).isEqualTo(AcademicResultStatus.FAILED);
        String payload = businessEvents(outbox.findByAggregateId(attemptId)).getFirst().getPayload();
        assertThat(JsonPath.<String>read(payload, "$.payload.result.status")).isEqualTo("DISAPPROVE");
        assertThat(JsonPath.<Boolean>read(payload, "$.payload.resources.subtract_live")).isFalse();
    }

    @Test
    void wrongCallbackKeyBeforeAnyResultLeavesCommittedStateUnchanged() {
        UUID challengeId = UUID.randomUUID();
        challenge(challengeId, ChallengeType.PRACTICAL, 1);
        ChallengeVersionEntity version = version(
                challengeId, 1, 60, ChallengeDifficulty.BASIC, true, 2);
        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = attempts.saveAndFlush(submittedAttempt(attemptId, challengeId, version.getId()));

        assertThatThrownBy(() -> complete(
                attemptId, request(new BigDecimal("75.00"), UUID.randomUUID().toString())))
                .isInstanceOf(AttemptResultConflictException.class)
                .hasMessageContaining("key does not match");

        assertCallbackRejectionUnchanged(attempt);
    }

    @Test
    void startedAttemptRejectsMatchingCallbackKeyWithoutSideEffects() {
        UUID challengeId = UUID.randomUUID();
        challenge(challengeId, ChallengeType.PRACTICAL, 1);
        ChallengeVersionEntity version = version(
                challengeId, 1, 60, ChallengeDifficulty.BASIC, true, 2);
        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = submittedAttempt(attemptId, challengeId, version.getId());
        attempt.setStatus(AttemptStatus.STARTED);
        attempt.setSubmittedAt(null);
        attempts.saveAndFlush(attempt);

        assertThatThrownBy(() -> complete(
                attemptId, request(new BigDecimal("75.00"), attemptId.toString())))
                .isInstanceOf(AttemptResultConflictException.class)
                .hasMessageContaining("not awaiting correction: STARTED");

        assertCallbackRejectionUnchanged(attempt);
    }

    @Test
    void callbackAfterExpirationRejectsWithoutASecondClosure() {
        UUID challengeId = UUID.randomUUID();
        challenge(challengeId, ChallengeType.PRACTICAL, 1);
        ChallengeVersionEntity version = version(
                challengeId, 1, 60, ChallengeDifficulty.BASIC, true, 2);
        UUID attemptId = UUID.randomUUID();
        attempts.saveAndFlush(submittedAttempt(attemptId, challengeId, version.getId()));

        expire(attemptId);
        assertThat(businessEvents(outbox.findByAggregateId(attemptId))).hasSize(1);

        assertThatThrownBy(() -> complete(
                attemptId, request(new BigDecimal("75.00"), attemptId.toString())))
                .isInstanceOf(AttemptResultConflictException.class)
                .hasMessageContaining("not awaiting correction: FAILED");

        AttemptEntity closed = attempts.findById(attemptId).orElseThrow();
        assertThat(closed.getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(closed.getClosureReason()).isEqualTo(ClosureReason.EXPIRED.name());
        assertThat(results.findByAttemptId(attemptId)).isEmpty();
        assertThat(businessEvents(outbox.findByAggregateId(attemptId))).hasSize(1);
        assertThat(businessEvents(outbox.findByAggregateId(attemptId)).getFirst().getEventType()).isEqualTo("CHALLENGE_ABORTED");
    }

    @Test
    void unknownAttemptCallbackWritesNothing() {
        UUID unknownId = UUID.randomUUID();

        assertThatThrownBy(() -> complete(
                unknownId, request(new BigDecimal("75.00"), unknownId.toString())))
                .isInstanceOf(AttemptNotFoundException.class);

        assertThat(results.count()).isZero();
        assertThat(outbox.count()).isZero();
        assertThat(projections.count()).isZero();
    }

    @Test
    void sameKeyChangedScoreDuplicateKeepsFirstCommittedOutcomeAndExactOutboxBytes() {
        UUID challengeId = UUID.randomUUID();
        challenge(challengeId, ChallengeType.PRACTICAL, 1);
        ChallengeVersionEntity version = version(
                challengeId, 1, 60, ChallengeDifficulty.BASIC, true, 2);
        UUID attemptId = UUID.randomUUID();
        attempts.saveAndFlush(submittedAttempt(attemptId, challengeId, version.getId()));

        assertThat(complete(attemptId, request(new BigDecimal("75.00"), attemptId.toString()))).isTrue();
        AttemptEntity first = attempts.findById(attemptId).orElseThrow();
        String firstPayload = businessEvents(outbox.findByAggregateId(attemptId)).getFirst().getPayload();

        assertThat(complete(attemptId, request(new BigDecimal("5.00"), attemptId.toString()))).isFalse();

        AttemptEntity after = attempts.findById(attemptId).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(after.getVersion()).isEqualTo(first.getVersion());
        assertThat(after.getCompletedAt()).isEqualTo(first.getCompletedAt());
        assertThat(after.getCoins()).isEqualByComparingTo(first.getCoins());
        assertThat(after.getExperience()).isEqualTo(first.getExperience());
        assertThat(results.findByAttemptId(attemptId).orElseThrow().getScore()).isEqualByComparingTo("75.00");
        assertThat(businessEvents(outbox.findByAggregateId(attemptId))).hasSize(1);
        assertThat(businessEvents(outbox.findByAggregateId(attemptId)).getFirst().getPayload()).isEqualTo(firstPayload);
    }

    @Test
    void callbackRejectionsEmitStructuredIncidents() {
        try (LogCapture logs = new LogCapture(AttemptCompletionService.class)) {
            UUID unknownId = UUID.randomUUID();
            assertThatThrownBy(() -> complete(
                    unknownId, request(new BigDecimal("75.00"), unknownId.toString())))
                    .isInstanceOf(AttemptNotFoundException.class);

            UUID challengeId = UUID.randomUUID();
            challenge(challengeId, ChallengeType.PRACTICAL, 1);
            ChallengeVersionEntity version = version(
                    challengeId, 1, 60, ChallengeDifficulty.BASIC, true, 2);
            UUID wrongKeyId = UUID.randomUUID();
            attempts.saveAndFlush(submittedAttempt(wrongKeyId, challengeId, version.getId()));
            assertThatThrownBy(() -> complete(
                    wrongKeyId, request(new BigDecimal("75.00"), UUID.randomUUID().toString())))
                    .isInstanceOf(AttemptResultConflictException.class);

            UUID startedId = UUID.randomUUID();
            AttemptEntity started = submittedAttempt(startedId, challengeId, version.getId());
            started.setStatus(AttemptStatus.STARTED);
            started.setSubmittedAt(null);
            attempts.saveAndFlush(started);
            assertThatThrownBy(() -> complete(
                    startedId, request(new BigDecimal("75.00"), startedId.toString())))
                    .isInstanceOf(AttemptResultConflictException.class);

            assertThat(logs.contains("CALLBACK_UNKNOWN_ATTEMPT intentoId=" + unknownId)).isTrue();
            assertThat(logs.contains("CALLBACK_INVALID_KEY intentoId=" + wrongKeyId)).isTrue();
            assertThat(logs.contains("CALLBACK_INVALID_STATUS intentoId=" + startedId + " status=STARTED")).isTrue();
        }
    }

    @Test
    void duplicateCallbackEmitsIncidentAndProcessedVerdict() {
        UUID challengeId = UUID.randomUUID();
        challenge(challengeId, ChallengeType.PRACTICAL, 1);
        ChallengeVersionEntity version = version(
                challengeId, 1, 60, ChallengeDifficulty.BASIC, true, 2);
        UUID attemptId = UUID.randomUUID();
        attempts.saveAndFlush(submittedAttempt(attemptId, challengeId, version.getId()));

        try (LogCapture logs = new LogCapture(AttemptCompletionService.class)) {
            complete(attemptId, request(new BigDecimal("75.00"), attemptId.toString()));
            complete(attemptId, request(new BigDecimal("5.00"), attemptId.toString()));

            assertThat(logs.contains("CALLBACK_CORRECTION_PROCESSED intentoId=" + attemptId)).isTrue();
            assertThat(logs.contains(
                    "CALLBACK_DUPLICATE intentoId=" + attemptId + " idempotencyKey=" + attemptId)).isTrue();
        }
    }

    @Test
    void exceptionalClosureEmitsSuccessfulAndAlreadyTerminalIncidents() {
        UUID practicalChallenge = UUID.randomUUID();
        challenge(practicalChallenge, ChallengeType.PRACTICAL, 1);
        ChallengeVersionEntity practicalVersion = version(
                practicalChallenge, 1, 60, ChallengeDifficulty.BASIC, true, 2);
        UUID expiredId = UUID.randomUUID();
        attempts.saveAndFlush(submittedAttempt(expiredId, practicalChallenge, practicalVersion.getId()));

        UUID abandonedId = UUID.randomUUID();
        AttemptEntity abandoned = submittedAttempt(abandonedId, practicalChallenge, practicalVersion.getId());
        abandoned.setStatus(AttemptStatus.STARTED);
        abandoned.setSubmittedAt(null);
        abandoned.setIsLate(true);
        abandoned.setUpdatedAt(BASE_TIME.minusHours(49));
        attempts.saveAndFlush(abandoned);

        UUID cancelledId = UUID.randomUUID();
        attempts.saveAndFlush(submittedAttempt(cancelledId, practicalChallenge, practicalVersion.getId()));

        ClosurePerformer professor = ClosurePerformer.staff(AUTHOR_ID, false);
        try (LogCapture logs = new LogCapture(AttemptExceptionalClosure.class)) {
            assertThat(expire(expiredId)).isTrue();
            assertThat(expire(expiredId)).isFalse();
            abandon(abandonedId);
            abandon(abandonedId);
            annul(practicalChallenge, cancelledId, "Roadmap node removed", professor, TestOrganizations.TEST_ORGANIZATION);
            cancel(cancelledId, "Second attempt", professor);

            assertThat(logs.contains("INTENTO_VENCIDO_CERRADO intentoId=" + expiredId)).isTrue();
            assertThat(logs.contains("INCIDENTE_INTENTO_YA_CERRADO_EXPIRACION intentoId=" + expiredId)).isTrue();
            assertThat(logs.contains("INTENTO_ABANDONADO_CERRADO intentoId=" + abandonedId)).isTrue();
            assertThat(logs.contains("INCIDENTE_INTENTO_YA_CERRADO_ABANDONO intentoId=" + abandonedId)).isTrue();
            assertThat(logs.contains("INTENTO_CANCELADO_CERRADO intentoId=" + cancelledId + " desafioId="
                    + practicalChallenge + " reason=Roadmap node removed")).isTrue();
            assertThat(logs.contains("INCIDENTE_INTENTO_YA_CERRADO_CANCELACION intentoId=" + cancelledId)).isTrue();
        }
    }

    /** Captures messages from one logger for the duration of a test. */
    private static final class LogCapture implements AutoCloseable {
        /** In-memory target-appender records. */
        private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
        /** Captured logger, restored on close. */
        private final Logger logger;
        /** Level configured before capture, possibly {@code null} to inherit. */
        private final Level previousLevel;

        private LogCapture(Class<?> type) {
            logger = (Logger) LoggerFactory.getLogger(type);
            previousLevel = logger.getLevel();
            appender.start();
            logger.setLevel(Level.INFO);
            logger.addAppender(appender);
        }

        private boolean contains(String text) {
            return appender.list.stream()
                    .map(ILoggingEvent::getFormattedMessage)
                    .anyMatch(message -> message.contains(text));
        }

        @Override
        public void close() {
            logger.detachAppender(appender);
            logger.setLevel(previousLevel);
            appender.stop();
        }
    }

    private void assertCallbackRejectionUnchanged(AttemptEntity before) {
        AttemptEntity after = attempts.findById(before.getId()).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(before.getStatus());
        assertThat(after.getVersion()).isEqualTo(before.getVersion());
        assertThat(after.getCompletedAt()).isEqualTo(before.getCompletedAt());
        assertThat(after.getUpdatedAt()).isEqualTo(before.getUpdatedAt());
        assertThat(results.findByAttemptId(before.getId())).isEmpty();
        assertThat(businessEvents(outbox.findByAggregateId(before.getId()))).isEmpty();
        assertThat(projections.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION,
                STUDENT_ID, before.getChallengeId(), COURSE_ID)).isEmpty();
    }

    @Test
    void progressFailureRollsBackResultAttemptAndClosure() {
        UUID challengeId = UUID.randomUUID();
        challenge(challengeId, ChallengeType.PRACTICAL, 1);
        ChallengeVersionEntity version = version(
                challengeId, 1, 60, ChallengeDifficulty.BASIC, true, 2);
        UUID attemptId = UUID.randomUUID();
        attempts.saveAndFlush(submittedAttempt(attemptId, challengeId, version.getId()));
        doThrow(new IllegalStateException("projection write failed"))
                .when(progressRepository).save(ArgumentMatchers.any(ChallengeProgressEntity.class));

        assertThatThrownBy(() -> complete(attemptId, request(
                new BigDecimal("80.00"), attemptId.toString())))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("projection write failed");

        assertThat(attempts.findById(attemptId).orElseThrow().getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(results.findByAttemptId(attemptId)).isEmpty();
        assertThat(businessEvents(outbox.findByAggregateId(attemptId))).isEmpty();
        assertThat(projections.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION,
                STUDENT_ID, challengeId, COURSE_ID)).isEmpty();
    }

    @Test
    void closureAssemblyFailureRollsBackResultAttemptAndProgress() {
        UUID challengeId = UUID.randomUUID();
        challenge(challengeId, ChallengeType.PRACTICAL, 1);
        ChallengeVersionEntity version = version(
                challengeId, 1, 60, ChallengeDifficulty.BASIC, true, 2);
        UUID attemptId = UUID.randomUUID();
        attempts.saveAndFlush(submittedAttempt(attemptId, challengeId, version.getId()));
        makeEventAssemblyFail();

        assertThatThrownBy(() -> complete(attemptId, request(
                new BigDecimal("80.00"), attemptId.toString())))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("event assembly failed");

        assertThat(attempts.findById(attemptId).orElseThrow().getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(results.findByAttemptId(attemptId)).isEmpty();
        assertThat(businessEvents(outbox.findByAggregateId(attemptId))).isEmpty();
        assertThat(projections.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION,
                STUDENT_ID, challengeId, COURSE_ID)).isEmpty();
    }

    @Test
    void postgresPartialUniqueIndexConflictRollsBackTheWholeCallback() {
        UUID challengeId = UUID.randomUUID();
        challenge(challengeId, ChallengeType.PRACTICAL, 1);
        ChallengeVersionEntity version = version(
                challengeId, 1, 60, ChallengeDifficulty.BASIC, true, 2);
        UUID attemptId = UUID.randomUUID();
        attempts.saveAndFlush(submittedAttempt(attemptId, challengeId, version.getId()));
        outbox.saveAndFlush(OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .aggregateType("Attempt")
                .aggregateId(attemptId)
                .eventType("EXISTING_CLOSURE")
                .payload("{}")
                .status(OutboxEventStatus.PENDING)
                .createdBy(STUDENT_ID)
                .createdAt(BASE_TIME)
                .build());

        assertThatThrownBy(() -> complete(attemptId, request(
                new BigDecimal("80.00"), attemptId.toString())))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uq_outbox_event_attempt_active");

        assertThat(attempts.findById(attemptId).orElseThrow().getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(results.findByAttemptId(attemptId)).isEmpty();
        assertThat(businessEvents(outbox.findByAggregateId(attemptId))).hasSize(1);
        assertThat(projections.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION,
                STUDENT_ID, challengeId, COURSE_ID)).isEmpty();
    }

    @Test
    void annulmentKeepsPreviouslyGrantedRewardsButAbortedPayloadHasNoResourceDeltas() {
        UUID challengeId = UUID.randomUUID();
        challenge(challengeId, ChallengeType.THEORETICAL, 1);
        ChallengeVersionEntity version = version(
                challengeId, 1, 60, ChallengeDifficulty.MEDIUM, true, 2);
        UUID attemptId = UUID.randomUUID();
        String itemId = UUID.randomUUID().toString();
        AttemptEntity attempt = submittedAttempt(attemptId, challengeId, version.getId());
        attempt.setCoins(new BigDecimal("12.50"));
        attempt.setExperience(30);
        attempt.setUsedItems("[\"" + itemId + "\"]");
        attempts.saveAndFlush(attempt);
        ClosurePerformer professor = ClosurePerformer.staff(AUTHOR_ID, false);

        annul(challengeId, attemptId, "  Incorrect work  ", professor, TestOrganizations.TEST_ORGANIZATION);

        AttemptEntity closed = attempts.findById(attemptId).orElseThrow();
        assertThat(closed.getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(closed.getClosureReason()).isEqualTo(ClosureReason.CANCELLED.name());
        assertThat(closed.getCoins()).isEqualByComparingTo("12.50");
        assertThat(closed.getExperience()).isEqualTo(30);
        assertThat(results.findByAttemptId(attemptId)).isEmpty();
        assertThat(businessEvents(outbox.findByAggregateId(attemptId))).hasSize(1);

        String payload = businessEvents(outbox.findByAggregateId(attemptId)).getFirst().getPayload();
        assertThat(JsonPath.<String>read(payload, "$.payload.performed_by_user_id")).isEqualTo(AUTHOR_ID.toString());
        assertThat(JsonPath.<String>read(payload, "$.payload.performed_by_role")).isEqualTo("PROFESSOR");
        assertThat(JsonPath.<String>read(payload, "$.payload.result.closure_reason")).isEqualTo("CANCELLED");
        assertThat(JsonPath.<String>read(payload, "$.payload.result.closure_detail")).isEqualTo("Incorrect work");
        Number coins = JsonPath.read(payload, "$.payload.resources.coins");
        assertThat(BigDecimal.valueOf(coins.doubleValue())).isEqualByComparingTo("0.00");
        assertThat(JsonPath.<Integer>read(payload, "$.payload.resources.xp")).isZero();
        assertThat(JsonPath.<Boolean>read(payload, "$.payload.resources.add_live")).isFalse();
        assertThat(JsonPath.<Boolean>read(payload, "$.payload.resources.subtract_live")).isFalse();
        assertThat(JsonPath.<String>read(payload, "$.payload.resources.active_item[0]")).isEqualTo(itemId);
    }

    @Test
    void abandonmentRemainsAvailableWithStudentPerformer() {
        UUID challengeId = UUID.randomUUID();
        challenge(challengeId, ChallengeType.PRACTICAL, 1);
        ChallengeVersionEntity version = version(
                challengeId, 1, 60, ChallengeDifficulty.BASIC, false, 2);
        UUID attemptId = UUID.randomUUID();
        AttemptEntity abandoned = submittedAttempt(attemptId, challengeId, version.getId());
        abandoned.setStatus(AttemptStatus.STARTED);
        abandoned.setSubmittedAt(null);
        abandoned.setIsLate(true);
        abandoned.setUpdatedAt(BASE_TIME.minusHours(49));
        attempts.saveAndFlush(abandoned);

        abandon(attemptId);

        assertThat(attempts.findById(attemptId).orElseThrow().getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(attempts.findById(attemptId).orElseThrow().getClosureReason())
                .isEqualTo(ClosureReason.ABANDONED.name());
        String payload = businessEvents(outbox.findByAggregateId(attemptId)).getFirst().getPayload();
        assertThat(JsonPath.<String>read(payload, "$.payload.performed_by_user_id")).isEqualTo(STUDENT_ID.toString());
        assertThat(JsonPath.<String>read(payload, "$.payload.performed_by_role")).isEqualTo("STUDENT");
    }

    @Test
    void expiryUsesNewTransactionWhileAnnulmentJoinsItsCallerTransaction() {
        UUID expiredChallenge = UUID.randomUUID();
        challenge(expiredChallenge, ChallengeType.PRACTICAL, 1);
        ChallengeVersionEntity expiredVersion = version(
                expiredChallenge, 1, 60, ChallengeDifficulty.BASIC, true, 2);
        UUID expiredId = UUID.randomUUID();
        attempts.saveAndFlush(submittedAttempt(expiredId, expiredChallenge, expiredVersion.getId()));
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            expire(expiredId);
            throw new IllegalStateException("rollback caller transaction");
        })).isInstanceOf(IllegalStateException.class).hasMessage("rollback caller transaction");

        assertThat(attempts.findById(expiredId).orElseThrow().getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(businessEvents(outbox.findByAggregateId(expiredId))).hasSize(1);
        String expiredPayload = businessEvents(outbox.findByAggregateId(expiredId)).getFirst().getPayload();
        assertThat(JsonPath.<String>read(expiredPayload, "$.payload.result.closure_reason")).isEqualTo("EXPIRED");
        assertThat(JsonPath.<String>read(expiredPayload, "$.payload.performed_by_role")).isEqualTo("SYSTEM");
        assertThat(JsonPath.<String>read(expiredPayload, "$.payload.result.status")).isNull();

        UUID cancelledChallenge = UUID.randomUUID();
        challenge(cancelledChallenge, ChallengeType.PRACTICAL, 1);
        ChallengeVersionEntity cancelledVersion = version(
                cancelledChallenge, 1, 60, ChallengeDifficulty.BASIC, true, 2);
        UUID cancelledId = UUID.randomUUID();
        attempts.saveAndFlush(submittedAttempt(cancelledId, cancelledChallenge, cancelledVersion.getId()));

        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            annul(cancelledChallenge, cancelledId, "Cancelled", ClosurePerformer.staff(AUTHOR_ID, false), TestOrganizations.TEST_ORGANIZATION);
            throw new IllegalStateException("rollback caller transaction");
        })).isInstanceOf(IllegalStateException.class).hasMessage("rollback caller transaction");

        assertThat(attempts.findById(cancelledId).orElseThrow().getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(businessEvents(outbox.findByAggregateId(cancelledId))).isEmpty();
        assertThat(projections.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION,
                STUDENT_ID, cancelledChallenge, COURSE_ID)).isEmpty();
    }

    @Test
    void overdueSweepExpiresPracticalAttemptsAndLeavesTheoreticalAttemptsPending() {
        UUID practicalChallenge = UUID.randomUUID();
        challenge(practicalChallenge, ChallengeType.PRACTICAL, 1);
        ChallengeVersionEntity practicalVersion = version(
                practicalChallenge, 1, 60, ChallengeDifficulty.BASIC, true, 2);
        UUID practicalId = UUID.randomUUID();
        AttemptEntity overduePractical = submittedAttempt(practicalId, practicalChallenge, practicalVersion.getId());
        overduePractical.setSubmittedAt(BASE_TIME.minusHours(25));
        attempts.saveAndFlush(overduePractical);

        UUID theoreticalChallenge = UUID.randomUUID();
        challenge(theoreticalChallenge, ChallengeType.THEORETICAL, 1);
        ChallengeVersionEntity theoreticalVersion = version(
                theoreticalChallenge, 1, 60, ChallengeDifficulty.BASIC, true, 2);
        UUID theoreticalId = UUID.randomUUID();
        AttemptEntity overdueTheoretical = submittedAttempt(
                theoreticalId, theoreticalChallenge, theoreticalVersion.getId());
        overdueTheoretical.setSubmittedAt(BASE_TIME.minusHours(25));
        attempts.saveAndFlush(overdueTheoretical);

        assertThat(expireOverdue()).isEqualTo(1);

        assertThat(attempts.findById(practicalId).orElseThrow().getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(attempts.findById(theoreticalId).orElseThrow().getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(businessEvents(outbox.findByAggregateId(practicalId))).hasSize(1);
        assertThat(businessEvents(outbox.findByAggregateId(theoreticalId))).isEmpty();
    }

    @Test
    void callbackAndExpirationSerializeToOneTerminalClosure() throws Exception {
        UUID challengeId = UUID.randomUUID();
        challenge(challengeId, ChallengeType.PRACTICAL, 1);
        ChallengeVersionEntity version = version(
                challengeId, 1, 60, ChallengeDifficulty.BASIC, true, 2);
        UUID attemptId = UUID.randomUUID();
        attempts.saveAndFlush(submittedAttempt(attemptId, challengeId, version.getId()));
        CountDownLatch rewardLookup = new CountDownLatch(1);
        CountDownLatch releaseCallback = new CountDownLatch(1);
        blockRewardSnapshotRead(rewardLookup, releaseCallback);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var callback = executor.submit(() -> complete(
                    attemptId, request(new BigDecimal("80.00"), attemptId.toString())));
            assertThat(rewardLookup.await(10, TimeUnit.SECONDS)).isTrue();
            var expiration = executor.submit(() -> expire(attemptId));
            releaseCallback.countDown();

            assertThat(callback.get(20, TimeUnit.SECONDS)).isTrue();
            expiration.get(20, TimeUnit.SECONDS);
        } finally {
            releaseCallback.countDown();
        }

        assertThat(attempts.findById(attemptId).orElseThrow().getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(results.findByAttemptId(attemptId)).isPresent();
        assertThat(businessEvents(outbox.findByAggregateId(attemptId))).hasSize(1);
        assertThat(businessEvents(outbox.findByAggregateId(attemptId)).getFirst().getEventType()).isEqualTo("CHALLENGE_COMPLETED");
    }

    @Test
    void callbackAndCancellationSerializeToOneTerminalClosure() throws Exception {
        UUID challengeId = UUID.randomUUID();
        challenge(challengeId, ChallengeType.PRACTICAL, 1);
        ChallengeVersionEntity version = version(
                challengeId, 1, 60, ChallengeDifficulty.BASIC, true, 2);
        UUID attemptId = UUID.randomUUID();
        attempts.saveAndFlush(submittedAttempt(attemptId, challengeId, version.getId()));
        CountDownLatch rewardLookup = new CountDownLatch(1);
        CountDownLatch releaseCallback = new CountDownLatch(1);
        blockRewardSnapshotRead(rewardLookup, releaseCallback);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var callback = executor.submit(() -> complete(
                    attemptId, request(new BigDecimal("80.00"), attemptId.toString())));
            assertThat(rewardLookup.await(10, TimeUnit.SECONDS)).isTrue();
            var cancellation = executor.submit(() -> {
                try {
                    annul(challengeId, attemptId, "Too late", ClosurePerformer.staff(AUTHOR_ID, false), TestOrganizations.TEST_ORGANIZATION);
                    return null;
                } catch (RuntimeException exception) {
                    return exception;
                }
            });
            releaseCallback.countDown();

            assertThat(callback.get(20, TimeUnit.SECONDS)).isTrue();
            assertThat(cancellation.get(20, TimeUnit.SECONDS)).isInstanceOf(AttemptAlreadyClosedException.class);
        } finally {
            releaseCallback.countDown();
        }

        assertThat(attempts.findById(attemptId).orElseThrow().getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(results.findByAttemptId(attemptId)).isPresent();
        assertThat(businessEvents(outbox.findByAggregateId(attemptId))).hasSize(1);
        assertThat(businessEvents(outbox.findByAggregateId(attemptId)).getFirst().getEventType()).isEqualTo("CHALLENGE_COMPLETED");
    }

    private void blockRewardSnapshotRead(CountDownLatch entered, CountDownLatch release) {
        doAnswer(invocation -> {
            entered.countDown();
            if (!release.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out waiting to release callback reward calculation");
            }
            return invocation.callRealMethod();
        }).when(rewardSnapshotReader).decode(ArgumentMatchers.anyString());
    }

    ChallengeEntity challenge(UUID id, ChallengeType type, int currentVersion) {
        return challenges.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(id)
                .authorId(AUTHOR_ID)
                .type(type)
                .status(ChallengeStatus.PUBLISHED)
                .currentVersion(currentVersion)
                .createdBy(AUTHOR_ID)
                .createdAt(BASE_TIME.minusDays(1))
                .build());
    }

    ChallengeVersionEntity version(
            UUID challengeId,
            int number,
            int threshold,
            ChallengeDifficulty difficulty,
            boolean mandatory,
            int retries) {
        return versions.saveAndFlush(ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challengeId)
                .versionNumber(number)
                .title("Closure scenario " + number)
                .difficulty(difficulty)
                .retries(retries)
                .approvalThreshold(threshold)
                .mandatory(mandatory)
                .createdBy(AUTHOR_ID)
                .createdAt(BASE_TIME.minusDays(1).plusMinutes(number))
                .build());
    }

    AttemptEntity submittedAttempt(UUID id, UUID challengeId, UUID versionId) {
        ChallengeVersionEntity version = versions.findById(versionId).orElseThrow();
        int number = Math.toIntExact(attempts.countByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndCategory(TestOrganizations.TEST_ORGANIZATION,
                STUDENT_ID, challengeId, COURSE_ID, ChallengeCategory.NORMAL) + 1);
        return AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(id)
                .studentId(STUDENT_ID)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .courseId(COURSE_ID)
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(number)
                .isMandatory(version.getMandatory())
                .effectiveRetries(retriesOf(version))
                .rewardParametersSnapshot(AttemptParameterFixtures.rewardSnapshot())
                .status(AttemptStatus.SUBMITTED)
                .authorizationRef("authorization-" + id)
                .correctionIdempotencyKey(id.toString())
                .startedAt(BASE_TIME.minusHours(2))
                .submittedAt(BASE_TIME.minusHours(1))
                .resolutionDurationSeconds(3600L)
                .createdBy(STUDENT_ID)
                .createdAt(BASE_TIME.minusHours(2))
                .build();
    }

    private static int retriesOf(ChallengeVersionEntity version) {
        return version.getRetries() == null ? 0 : version.getRetries();
    }

    private static String rewardSnapshot(String xpByDifficulty) {
        return """
                {"xpByDifficulty":%s,
                 "personalizedXpByComplexity":{"low":10,"medium":20,"high":30},
                 "qualityVariationPercent":15,
                 "aiBonusPenaltyPercent":20,
                 "versions":{"PAR-01":1,"PAR-02":1,"PAR-03":1,"PAR-04":1,"PAR-05":1,"PAR-13":1},
                 "coinsByRequirement":{"mandatory":100,"optional":50},
                 "maxRetries":3,
                 "configurationRevision":0}
                """.formatted(xpByDifficulty);
    }

    private ResultadoCorreccionRequest request(BigDecimal score, String key) {
        return new ResultadoCorreccionRequest(
                score,
                null,
                key,
                OffsetDateTime.ofInstant(Instant.parse("2020-01-01T00:00:00Z"), ZoneOffset.UTC),
                new BigDecimal("999.99"),
                999,
                "invented-item-id");
    }

    /**
     * Verifies that when an active attempt expires under a challenge version configured with
     * {@link TimeLimitAction#CLOSE}, the timeout sweep transitions the attempt to FAILED with
     * closure reason EXPIRED, sets completedAt, and creates no academic result.
     */
    @Test
    void timeoutWithCloseActionClosesAttemptAsExpiredWithoutVerdict() {
        // Arrange: persist a practical challenge version with CLOSE policy on time limit
        UUID challengeId = UUID.randomUUID();
        challenge(challengeId, ChallengeType.PRACTICAL, 1);
        ChallengeVersionEntity version = versions.saveAndFlush(ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challengeId)
                .versionNumber(1)
                .title("Timeout close scenario")
                .difficulty(ChallengeDifficulty.BASIC)
                .retries(2)
                .approvalThreshold(60)
                .mandatory(true)
                .timeLimitMinutes(60)
                .onTimeLimit(TimeLimitAction.CLOSE)
                .createdBy(AUTHOR_ID)
                .createdAt(BASE_TIME.minusDays(1))
                .build());

        // Create an overdue active attempt in STARTED status
        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .studentId(STUDENT_ID)
                .challengeId(challengeId)
                .challengeVersionId(version.getId())
                .courseId(COURSE_ID)
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .effectiveRetries(2)
                .rewardParametersSnapshot(AttemptParameterFixtures.rewardSnapshot())
                .status(AttemptStatus.STARTED)
                .authorizationRef("auth-" + attemptId)
                .correctionIdempotencyKey(attemptId.toString())
                .startedAt(BASE_TIME.minusHours(2))
                .expiresAt(BASE_TIME.minusMinutes(10))
                .createdBy(STUDENT_ID)
                .createdAt(BASE_TIME.minusHours(2))
                .build();
        attempts.saveAndFlush(attempt);

        // Act: execute timeout processing against real PostgreSQL
        long processed = processActiveTimeouts();

        // Assert: attempt is closed as EXPIRED without academic verdict
        assertThat(processed).isEqualTo(1L);
        AttemptEntity closed = attempts.findById(attemptId).orElseThrow();
        assertThat(closed.getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(closed.getClosureReason()).isEqualTo("EXPIRED");
        assertThat(closed.getCompletedAt()).isNotNull();
        assertThat(results.findByAttemptId(attemptId)).isEmpty();
    }

    /**
     * Verifies that when an active attempt expires under a challenge version configured with
     * {@link TimeLimitAction#SUBMIT}, the timeout sweep transitions the attempt from STARTED
     * to SUBMITTED, sets isLate to true, and records submittedAt matching scheduled expiresAt.
     */
    @Test
    void timeoutWithSubmitActionAutoSubmitsAttemptAndSetsIsLate() {
        // Arrange: persist a practical challenge version configured with SUBMIT action
        UUID challengeId = UUID.randomUUID();
        challenge(challengeId, ChallengeType.PRACTICAL, 1);
        ChallengeVersionEntity version = versions.saveAndFlush(ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challengeId)
                .versionNumber(1)
                .title("Timeout submit scenario")
                .difficulty(ChallengeDifficulty.BASIC)
                .retries(2)
                .approvalThreshold(60)
                .mandatory(true)
                .timeLimitMinutes(60)
                .onTimeLimit(TimeLimitAction.SUBMIT)
                .createdBy(AUTHOR_ID)
                .createdAt(BASE_TIME.minusDays(1))
                .build());

        // Create an overdue active attempt in STARTED status
        UUID attemptId = UUID.randomUUID();
        LocalDateTime expiresAt = BASE_TIME.minusMinutes(10);
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .studentId(STUDENT_ID)
                .challengeId(challengeId)
                .challengeVersionId(version.getId())
                .courseId(COURSE_ID)
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .effectiveRetries(2)
                .rewardParametersSnapshot(AttemptParameterFixtures.rewardSnapshot())
                .status(AttemptStatus.STARTED)
                .authorizationRef("auth-" + attemptId)
                .correctionIdempotencyKey(attemptId.toString())
                .startedAt(BASE_TIME.minusHours(2))
                .expiresAt(expiresAt)
                .isLate(false)
                .createdBy(STUDENT_ID)
                .createdAt(BASE_TIME.minusHours(2))
                .build();
        attempts.saveAndFlush(attempt);

        // Act: execute timeout processing
        long processed = processActiveTimeouts();

        // Assert: attempt is auto-submitted, flagged as late, and has resolution duration calculated
        assertThat(processed).isEqualTo(1L);
        AttemptEntity submitted = attempts.findById(attemptId).orElseThrow();
        assertThat(submitted.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(submitted.getIsLate()).isTrue();
        assertThat(submitted.getSubmittedAt()).isEqualTo(expiresAt);
        assertThat(submitted.getResolutionDurationSeconds()).isNotNull();
    }

    /**
     * Verifies that when an active attempt expires under a challenge version configured with
     * {@link TimeLimitAction#MARK_LATE}, the timeout sweep flags isLate to true while leaving
     * the attempt in STARTED status so work may continue. Subsequent runs remain idempotent.
     */
    @Test
    void timeoutWithMarkLateActionLeavesAttemptOpenAndSetsIsLate() {
        // Arrange: persist a practical challenge version configured with MARK_LATE action
        UUID challengeId = UUID.randomUUID();
        challenge(challengeId, ChallengeType.PRACTICAL, 1);
        ChallengeVersionEntity version = versions.saveAndFlush(ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challengeId)
                .versionNumber(1)
                .title("Timeout mark late scenario")
                .difficulty(ChallengeDifficulty.BASIC)
                .retries(2)
                .approvalThreshold(60)
                .mandatory(true)
                .timeLimitMinutes(60)
                .onTimeLimit(TimeLimitAction.MARK_LATE)
                .createdBy(AUTHOR_ID)
                .createdAt(BASE_TIME.minusDays(1))
                .build());

        // Create an overdue active attempt in STARTED status with isLate = false
        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .studentId(STUDENT_ID)
                .challengeId(challengeId)
                .challengeVersionId(version.getId())
                .courseId(COURSE_ID)
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .effectiveRetries(2)
                .rewardParametersSnapshot(AttemptParameterFixtures.rewardSnapshot())
                .status(AttemptStatus.STARTED)
                .authorizationRef("auth-" + attemptId)
                .correctionIdempotencyKey(attemptId.toString())
                .startedAt(BASE_TIME.minusHours(2))
                .expiresAt(BASE_TIME.minusMinutes(10))
                .isLate(false)
                .createdBy(STUDENT_ID)
                .createdAt(BASE_TIME.minusHours(2))
                .build();
        attempts.saveAndFlush(attempt);

        // Act: execute timeout processing
        long processed = processActiveTimeouts();

        // Assert: attempt remains STARTED but is marked late
        assertThat(processed).isEqualTo(1L);
        AttemptEntity marked = attempts.findById(attemptId).orElseThrow();
        assertThat(marked.getStatus()).isEqualTo(AttemptStatus.STARTED);
        assertThat(marked.getIsLate()).isTrue();

        // Assert idempotency: subsequent run finds no unprocessed overdue candidates
        long secondRun = processActiveTimeouts();
        assertThat(secondRun).isZero();
    }
}
