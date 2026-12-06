package ar.edu.utn.frc.tup.p4.attempts;

import static ar.edu.utn.frc.tup.p4.attempts.fixtures.ReservedItemFixtures.sampleItems;
import static ar.edu.utn.frc.tup.p4.support.OutboxTestRows.businessEvents;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.fixtures.StreakTestSettings;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseStreakSettingsProvider;
import ar.edu.utn.frc.tup.p4.shared.domain.model.StreakSettings;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException;
import static org.mockito.Mockito.doReturn;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.ResultadoCorreccionRequest;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.events.ClosurePerformer;
import ar.edu.utn.frc.tup.p4.attempts.events.AttemptClosureEventAssembler;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptAnnulment;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptCompletionService;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptDeliveryRejection;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptExceptionalClosure;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptExpirationSweep;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptRewardFinalizer;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptRewardEligibility;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode;
import ar.edu.utn.frc.tup.p4.shared.domain.model.StreakSettings;
import com.jayway.jsonpath.JsonPath;
import java.util.List;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import java.math.BigDecimal;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.PracticalAttemptEventReceiptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.PracticalAttemptEventReceiptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.TimeLimitAction;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.mockito.ArgumentMatchers;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/** PostgreSQL parity scenarios for the dormant new closure implementation. */
@SpringBootTest(classes = {ClosureScenariosTest.Persistence.class,
        ClosureScenariosTest.NewServices.class})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ClosureScenariosTest extends ClosureScenarios {
    @Autowired ApplicationContext context;
    @Autowired AttemptCompletionService completion;
    @Autowired PracticalAttemptEventReceiptRepository correctionReceipts;
    @MockitoSpyBean AttemptExceptionalClosure closures;
    @Autowired AttemptAnnulment annulment;
    @Autowired AttemptDeliveryRejection delivery;
    @Autowired AttemptExpirationSweep expiration;
    @MockitoBean CourseAccessClient courseAccessClient;
    @MockitoSpyBean AttemptClosureEventAssembler eventAssembler;
    @MockitoSpyBean AttemptRewardFinalizer rewardFinalizer;
    @MockitoSpyBean AttemptRewardEligibility rewardEligibility;
    @MockitoSpyBean CourseStreakSettingsProvider streakSettings;

    @BeforeEach
    void authorizeEditingAssignment() {
        doReturn(true).when(courseAccessClient).isEditorOf(any(), any(), any());
    }

    @Override
    boolean complete(UUID attemptId, ResultadoCorreccionRequest request) {
        return completion.process(attemptId, request);
    }

    @Override
    boolean expire(UUID attemptId) {
        // Every scenario expires a submitted attempt: the correction deadline path with no cutoff.
        return closures.closeCorrectionAsExpired(attemptId, LocalDateTime.MAX);
    }

    @Override
    void annul(UUID challengeId, UUID attemptId, String reason, ClosurePerformer performer, UUID organizationId) {
        annulment.annul(challengeId, attemptId, reason, performer, TestOrganizations.TEST_ORGANIZATION);
    }

    @Override
    void rejectDelivery(UUID challengeId, UUID attemptId, UUID studentId) {
        delivery.reject(challengeId, attemptId, studentId, TestOrganizations.TEST_ORGANIZATION);
    }

    @Override
    void abandon(UUID attemptId) {
        closures.closeAsAbandoned(attemptId, BASE_TIME.minusHours(48));
    }

    @Override
    void cancel(UUID attemptId, String reason, ClosurePerformer performer) {
        closures.closeAsCancelled(attemptId, reason, performer);
    }

    @Override
    long expireOverdue() {
        return expiration.expireOverdueAttempts();
    }

    /**
     * Executes the active timeout sweep by delegating to {@link AttemptExpirationSweep#processActiveTimeouts()}.
     *
     * @return the number of attempts transitioned by the sweep
     */
    @Override
    long processActiveTimeouts() {
        return expiration.processActiveTimeouts();
    }

    @Override
    void makeEventAssemblyFail() {
        doThrow(new IllegalStateException("event assembly failed")).when(eventAssembler)
                .completed(ArgumentMatchers.any(), ArgumentMatchers.any(),
                        ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"AUTOMATIC", "MANUAL", "DEFERRED_AI"})
    void repeatedApprovalKeepsItsGradeButAwardsNothing(String closingPath) {
        StreakSettings disabled = StreakSettings.disabled();
        doReturn(new StreakSettings(disabled.timezone(),
                new StreakSettings.DailyGoal(true, 1, 50, 100),
                disabled.dailyStreak(), disabled.challengeStreak()))
                .when(streakSettings).settingsFor(COURSE_ID, TestOrganizations.TEST_ORGANIZATION);
        UUID challengeId = UUID.randomUUID();
        challenge(challengeId, ChallengeType.PRACTICAL, 2);
        ChallengeVersionEntity original = version(challengeId, 1, 60, ChallengeDifficulty.MEDIUM, false, 2);
        AttemptEntity first = attempts.saveAndFlush(submittedAttempt(UUID.randomUUID(), challengeId, original.getId()));
        assertThat(complete(first.getId(), correction(first, "80"))).isTrue();
        AttemptEntity rewarded = attempts.findById(first.getId()).orElseThrow();
        assertThat(rewarded.getExperience()).isPositive();
        assertThat(rewarded.getCoins()).isPositive();

        ChallengeVersionEntity next = version(challengeId, 2, 60, ChallengeDifficulty.ADVANCED, false, 2);
        if ("MANUAL".equals(closingPath)) {
            next.setGradingMode(GradingMode.MANUAL);
            versions.saveAndFlush(next);
        }
        AttemptEntity repeat = submittedAttempt(UUID.randomUUID(), challengeId, next.getId());
        repeat.setNodeId(UUID.randomUUID());
        repeat.setItemEffects("BOOST_XP,BOOST_COINS");
        repeat.setReservedItemSnapshot(sampleItems("BOOST_XP,BOOST_COINS"));
        if ("DEFERRED_AI".equals(closingPath)) {
            repeat.setAiEvaluationPending(true);
        }
        attempts.saveAndFlush(repeat);
        if ("MANUAL".equals(closingPath)) {
            manualGrading.grade(challengeId, repeat.getId(), new BigDecimal("100"),
                    AUTHOR_ID, true, TestOrganizations.TEST_ORGANIZATION);
        } else if ("DEFERRED_AI".equals(closingPath)) {
            results.saveAndFlush(AttemptResultEntity.builder().id(UUID.randomUUID()).attemptId(repeat.getId())
                    .status(AcademicResultStatus.PASSED).score(new BigDecimal("100"))
                    .idempotencyKey(repeat.getId().toString()).createdBy(STUDENT_ID).build());
            assertThat(rewardFinalizer.finalizePendingAttempt(repeat.getId(), true)).isTrue();
        } else {
            assertThat(complete(repeat.getId(), correction(repeat, "100"))).isTrue();
            assertThat(complete(repeat.getId(), correction(repeat, "100"))).isFalse();
        }

        AttemptEntity stored = attempts.findById(repeat.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(stored.isRewardsSuppressed()).isTrue();
        assertThat(stored.getCoins()).isZero();
        assertThat(stored.getExperience()).isZero();
        assertThat(results.findByAttemptId(repeat.getId()).orElseThrow().getScore()).isEqualByComparingTo("100");
        assertThat(businessEvents(outbox.findByAggregateId(repeat.getId()))).singleElement().satisfies(event -> {
            assertThat(JsonPath.<String>read(event.getPayload(), "$.payload.result.status")).isEqualTo("APPROVED");
            assertThat(JsonPath.<Number>read(event.getPayload(), "$.payload.resources.coins").doubleValue()).isZero();
            assertThat(JsonPath.<Integer>read(event.getPayload(), "$.payload.resources.xp")).isZero();
        });
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM student_streak_claim WHERE attempt_id = ?",
                Integer.class, repeat.getId())).isZero();
        assertThat(attempts.findGradedHistoryForStreaks(COURSE_ID, STUDENT_ID))
                .extracting(AttemptRepository.GradedAttemptHistoryItem::getAttemptId).containsExactly(first.getId());
        AttemptEntity unchanged = attempts.findById(first.getId()).orElseThrow();
        assertThat(unchanged.getCoins()).isEqualByComparingTo(rewarded.getCoins());
        assertThat(unchanged.getExperience()).isEqualTo(rewarded.getExperience());
    }

    @Test
    void aFailedRepeatOfAnApprovedChallengeSettlesNoLife() {
        UUID challengeId = UUID.randomUUID();
        challenge(challengeId, ChallengeType.PRACTICAL, 1);
        ChallengeVersionEntity version = version(challengeId, 1, 60, ChallengeDifficulty.MEDIUM, false, 1);
        AttemptEntity first = attempts.saveAndFlush(submittedAttempt(UUID.randomUUID(), challengeId, version.getId()));
        assertThat(complete(first.getId(), correction(first, "80"))).isTrue();

        AttemptEntity repeat = submittedAttempt(UUID.randomUUID(), challengeId, version.getId());
        assertThat(repeat.getLifeHoldId()).as("the opening rule reserves no life for a repeat").isNull();
        attempts.saveAndFlush(repeat);

        assertThat(complete(repeat.getId(), correction(repeat, "40"))).isTrue();

        AttemptEntity stored = attempts.findById(repeat.getId()).orElseThrow();
        assertThat(stored.isRewardsSuppressed()).isTrue();
        assertThat(stored.getCoins()).isZero();
        assertThat(stored.getExperience()).isZero();
        assertThat(businessEvents(outbox.findByAggregateId(repeat.getId()))).singleElement().satisfies(event -> {
            assertThat(JsonPath.<String>read(event.getPayload(), "$.payload.result.status"))
                    .isEqualTo("DISAPPROVE");
            assertThat(JsonPath.<Boolean>read(event.getPayload(), "$.payload.resources.subtract_live"))
                    .as("without a hold there is no life to settle")
                    .isFalse();
        });
    }

    @Test
    void aHoldTakenBeforeTheRuleStillSettlesTheLife() {
        // Accounting resolves the hold and settles CHALLENGE_FAILED; subtract_live is only audited.
        // The event keeps reporting the hold so the closure does not claim a release Accounting
        // never performed. Releasing these holds needs an agreement with Accounting.
        UUID challengeId = UUID.randomUUID();
        challenge(challengeId, ChallengeType.PRACTICAL, 1);
        ChallengeVersionEntity version = version(challengeId, 1, 60, ChallengeDifficulty.MEDIUM, false, 1);
        AttemptEntity first = attempts.saveAndFlush(submittedAttempt(UUID.randomUUID(), challengeId, version.getId()));
        assertThat(complete(first.getId(), correction(first, "80"))).isTrue();

        AttemptEntity repeat = submittedAttempt(UUID.randomUUID(), challengeId, version.getId());
        repeat.setLifeHoldId(UUID.randomUUID().toString());
        attempts.saveAndFlush(repeat);

        assertThat(complete(repeat.getId(), correction(repeat, "40"))).isTrue();

        AttemptEntity stored = attempts.findById(repeat.getId()).orElseThrow();
        assertThat(stored.isRewardsSuppressed()).isTrue();
        assertThat(businessEvents(outbox.findByAggregateId(repeat.getId()))).singleElement().satisfies(event ->
                assertThat(JsonPath.<Boolean>read(event.getPayload(), "$.payload.resources.subtract_live"))
                        .as("a hold already taken is settled by Accounting")
                        .isTrue());
    }

    @ParameterizedTest
    @ValueSource(strings = {"STUDENT", "COHORT"})
    void approvalsInAnotherStudentOrCohortDoNotSuppressRewards(String scope) {
        UUID challengeId = UUID.randomUUID();
        challenge(challengeId, ChallengeType.PRACTICAL, 1);
        ChallengeVersionEntity version = version(challengeId, 1, 60, ChallengeDifficulty.MEDIUM, false, 2);
        AttemptEntity first = attempts.saveAndFlush(submittedAttempt(UUID.randomUUID(), challengeId, version.getId()));
        complete(first.getId(), correction(first, "80"));
        AttemptEntity independent = submittedAttempt(UUID.randomUUID(), challengeId, version.getId());
        if ("STUDENT".equals(scope)) {
            independent.setStudentId(UUID.randomUUID());
        } else {
            independent.setCourseId(UUID.randomUUID());
        }
        attempts.saveAndFlush(independent);

        assertThat(complete(independent.getId(), correction(independent, "100"))).isTrue();

        AttemptEntity stored = attempts.findById(independent.getId()).orElseThrow();
        assertThat(stored.isRewardsSuppressed()).isFalse();
        assertThat(stored.getCoins()).isPositive();
        assertThat(stored.getExperience()).isPositive();
        assertThat(attempts.existsCompletedRewardApproval(UUID.randomUUID(), STUDENT_ID,
                challengeId, COURSE_ID, independent.getId())).isFalse();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void failedOrPreliminaryApprovalDoesNotSuppressTheFirstDefinitiveApproval(boolean preliminary) {
        UUID challengeId = UUID.randomUUID();
        challenge(challengeId, ChallengeType.PRACTICAL, 1);
        ChallengeVersionEntity version = version(challengeId, 1, 60, ChallengeDifficulty.MEDIUM, false, 2);
        AttemptEntity first = submittedAttempt(UUID.randomUUID(), challengeId, version.getId());
        first.setStatus(preliminary ? AttemptStatus.PENDING_MANUAL : AttemptStatus.COMPLETED);
        attempts.saveAndFlush(first);
        results.saveAndFlush(AttemptResultEntity.builder().id(UUID.randomUUID()).attemptId(first.getId())
                .status(preliminary ? AcademicResultStatus.PASSED : AcademicResultStatus.FAILED)
                .score(new BigDecimal(preliminary ? "80" : "40"))
                .idempotencyKey(first.getId().toString()).createdBy(STUDENT_ID).build());
        AttemptEntity next = attempts.saveAndFlush(submittedAttempt(UUID.randomUUID(), challengeId, version.getId()));

        assertThat(complete(next.getId(), correction(next, "100"))).isTrue();

        AttemptEntity stored = attempts.findById(next.getId()).orElseThrow();
        assertThat(stored.isRewardsSuppressed()).isFalse();
        assertThat(stored.getCoins()).isPositive();
        assertThat(stored.getExperience()).isPositive();
    }

    @Test
    void concurrentPassingClosuresAwardOnlyOneAttempt() throws Exception {
        UUID challengeId = UUID.randomUUID();
        challenge(challengeId, ChallengeType.PRACTICAL, 1);
        ChallengeVersionEntity version = version(challengeId, 1, 60, ChallengeDifficulty.MEDIUM, false, 2);
        AttemptEntity first = attempts.saveAndFlush(submittedAttempt(UUID.randomUUID(), challengeId, version.getId()));
        AttemptEntity second = attempts.saveAndFlush(submittedAttempt(UUID.randomUUID(), challengeId, version.getId()));
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch secondEntered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        doAnswer(invocation -> {
            locked.countDown();
            if (!release.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out holding the reward scope lock");
            }
            return invocation.callRealMethod();
        }).when(rewardSnapshotReader).decode(any());
        doAnswer(invocation -> {
            AttemptEntity current = invocation.getArgument(0);
            if (second.getId().equals(current.getId())) {
                secondEntered.countDown();
            }
            return invocation.callRealMethod();
        }).when(rewardEligibility).suppressRepeatRewards(any());
        try (var executor = Executors.newFixedThreadPool(2)) {
            var firstClosure = executor.submit(() -> complete(first.getId(), correction(first, "100")));
            try {
                assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
                var secondClosure = executor.submit(() -> complete(second.getId(), correction(second, "100")));
                assertThat(secondEntered.await(10, TimeUnit.SECONDS)).isTrue();
                release.countDown();
                assertThat(firstClosure.get(20, TimeUnit.SECONDS)).isTrue();
                assertThat(secondClosure.get(20, TimeUnit.SECONDS)).isTrue();
            } finally {
                release.countDown();
            }
        }
        List<AttemptEntity> stored = attempts.findAllById(List.of(first.getId(), second.getId()));
        assertThat(stored).filteredOn(attempt -> !attempt.isRewardsSuppressed()).singleElement()
                .satisfies(attempt -> assertThat(attempt.getExperience()).isPositive());
        assertThat(stored).filteredOn(AttemptEntity::isRewardsSuppressed).singleElement()
                .satisfies(attempt -> {
                    assertThat(attempt.getCoins()).isZero();
                    assertThat(attempt.getExperience()).isZero();
                });
        assertThat(businessEvents(outbox.findByAggregateId(first.getId()))).hasSize(1);
        assertThat(businessEvents(outbox.findByAggregateId(second.getId()))).hasSize(1);
    }

    private static ResultadoCorreccionRequest correction(AttemptEntity attempt, String score) {
        return new ResultadoCorreccionRequest(new BigDecimal(score), null,
                attempt.getCorrectionIdempotencyKey(), null);
    }

    @Test
    void closureSliceDoesNotRegisterSchedulersOrKafkaContainers() {
        assertThat(context.getBeansOfType(ScheduledAnnotationBeanPostProcessor.class)).isEmpty();
        context.getBeansOfType(KafkaListenerEndpointRegistry.class).values().forEach(registry ->
                assertThat(registry.getListenerContainers()).isEmpty());
    }

    @Test
    void staleActiveTimeoutDoesNotAbortCommittedDelivery() throws Exception {
        AttemptEntity attempt = timeoutCandidate(true);

        raceTimeoutAgainstCommittedChange(attempt, true, current -> {
            current.setStatus(AttemptStatus.SUBMITTED);
            current.setSubmittedAt(BASE_TIME);
        });

        AttemptEntity delivered = attempts.findById(attempt.getId()).orElseThrow();
        assertThat(delivered.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(delivered.getSubmittedAt()).isEqualTo(BASE_TIME);
        assertNoTimeoutClosure(attempt.getId());
    }

    @Test
    void staleActiveTimeoutRechecksExtendedDeadline() throws Exception {
        AttemptEntity attempt = timeoutCandidate(true);

        raceTimeoutAgainstCommittedChange(attempt, true,
                current -> current.setExpiresAt(BASE_TIME.plusHours(1)));

        assertThat(attempts.findById(attempt.getId()).orElseThrow().getStatus())
                .isEqualTo(AttemptStatus.STARTED);
        assertNoTimeoutClosure(attempt.getId());
    }

    @Test
    void coursesOutageRollsBackClosureAndRetryAwardsTheSameAttempt() {
        UUID challengeId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        challenge(challengeId, ChallengeType.THEORETICAL, 1);
        var version = version(challengeId, 1, 60, ChallengeDifficulty.BASIC, true, 2);
        attempts.saveAndFlush(submittedAttempt(attemptId, challengeId, version.getId()));
        var correction = new ResultadoCorreccionRequest(new BigDecimal("90"), null, attemptId.toString(), null);
        doThrow(new CourseServiceUnavailableException()).when(streakSettings)
                .settingsFor(COURSE_ID, TestOrganizations.TEST_ORGANIZATION);
        assertThatThrownBy(() -> completion.process(attemptId, correction))
                .isInstanceOf(CourseServiceUnavailableException.class);
        assertThat(attempts.findById(attemptId).orElseThrow().getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(results.findByAttemptId(attemptId)).isEmpty();
        assertThat(businessEvents(outbox.findByAggregateId(attemptId))).isEmpty();
        StreakSettings disabled = StreakSettings.disabled();
        doReturn(new StreakSettings(disabled.timezone(), new StreakSettings.DailyGoal(true, 1, 50, 100),
                disabled.dailyStreak(), disabled.challengeStreak())).when(streakSettings)
                .settingsFor(COURSE_ID, TestOrganizations.TEST_ORGANIZATION);
        assertThat(completion.process(attemptId, correction)).isTrue();
        assertThat(attempts.findById(attemptId).orElseThrow().getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(results.findByAttemptId(attemptId)).isPresent();
        assertThat(businessEvents(outbox.findByAggregateId(attemptId))).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM student_streak_claim WHERE attempt_id = ?",
                Integer.class, attemptId)).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void staleCorrectionTimeoutPreservesManualAndAiWaiting(boolean aiPending) throws Exception {
        AttemptEntity attempt = timeoutCandidate(false);

        raceTimeoutAgainstCommittedChange(attempt, false, current -> {
            current.setStatus(aiPending ? AttemptStatus.SUBMITTED : AttemptStatus.PENDING_MANUAL);
            current.setAiEvaluationPending(aiPending);
        });

        AttemptEntity waiting = attempts.findById(attempt.getId()).orElseThrow();
        assertThat(waiting.getStatus())
                .isEqualTo(aiPending ? AttemptStatus.SUBMITTED : AttemptStatus.PENDING_MANUAL);
        assertThat(waiting.getAiEvaluationPending()).isEqualTo(aiPending);
        assertNoTimeoutClosure(attempt.getId());
    }

    @Test
    void staleCorrectionTimeoutRechecksSubmissionDeadline() throws Exception {
        AttemptEntity attempt = timeoutCandidate(false);

        raceTimeoutAgainstCommittedChange(attempt, false,
                current -> current.setSubmittedAt(BASE_TIME));

        assertThat(attempts.findById(attempt.getId()).orElseThrow().getStatus())
                .isEqualTo(AttemptStatus.SUBMITTED);
        assertNoTimeoutClosure(attempt.getId());
    }

    @Test
    void staleAiTimeoutRechecksSubmissionDeadlineBeforeNeutralFinalization() throws Exception {
        AttemptEntity attempt = timeoutCandidate(false);
        attempt.setAiEvaluationPending(true);
        attempts.saveAndFlush(attempt);
        results.saveAndFlush(AttemptResultEntity.builder()
                .id(UUID.randomUUID()).attemptId(attempt.getId())
                .status(AcademicResultStatus.PASSED).score(new BigDecimal("80"))
                .idempotencyKey(attempt.getCorrectionIdempotencyKey())
                .evaluatedAt(BASE_TIME.minusHours(24)).createdBy(STUDENT_ID)
                .createdAt(BASE_TIME.minusHours(24)).build());

        raceTimeoutAgainstCommittedChange(attempt, false,
                current -> current.setSubmittedAt(BASE_TIME));

        AttemptEntity waiting = attempts.findById(attempt.getId()).orElseThrow();
        assertThat(waiting.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(waiting.getAiEvaluationPending()).isTrue();
        assertThat(waiting.getSubmittedAt()).isEqualTo(BASE_TIME);
        assertThat(waiting.getCompletedAt()).isNull();
        assertThat(waiting.getCoins()).isNull();
        assertThat(waiting.getExperience()).isNull();
        assertThat(results.findByAttemptId(attempt.getId())).get().satisfies(result -> {
            assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.PASSED);
            assertThat(result.getScore()).isEqualByComparingTo("80");
        });
        assertThat(businessEvents(outbox.findByAggregateId(attempt.getId()))).isEmpty();
        assertThat(projections.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION,
                STUDENT_ID, attempt.getChallengeId(), COURSE_ID)).isEmpty();
    }

    @Test
    void staleAbandonmentPreservesADeliveryCommittedAfterCandidateSelection() throws Exception {
        AttemptEntity candidate = timeoutCandidate(true);
        candidate.setIsLate(true);
        candidate.setUpdatedAt(BASE_TIME.minusHours(49));
        attempts.saveAndFlush(candidate);
        CountDownLatch selected = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        doAnswer(invocation -> {
            selected.countDown();
            if (!release.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out releasing abandonment candidate");
            }
            return invocation.callRealMethod();
        }).when(closures).closeAsAbandoned(eq(candidate.getId()), any());
        try (var executor = Executors.newSingleThreadExecutor()) {
            var sweep = executor.submit(() -> expiration.processAbandonedStartedAttempts());
            try {
                assertThat(selected.await(10, TimeUnit.SECONDS)).isTrue();
                new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                    AttemptEntity locked = attempts.findByIdForUpdate(candidate.getId()).orElseThrow();
                    locked.setStatus(AttemptStatus.SUBMITTED);
                    locked.setSubmittedAt(BASE_TIME);
                    locked.setUpdatedAt(BASE_TIME);
                    attempts.saveAndFlush(locked);
                });
                release.countDown();
                assertThat(sweep.get(20, TimeUnit.SECONDS)).isZero();
                assertThat(attempts.findById(candidate.getId()).orElseThrow().getStatus())
                        .isEqualTo(AttemptStatus.SUBMITTED);
                assertNoTimeoutClosure(candidate.getId());
            } finally {
                release.countDown();
            }
        }
    }

    @Test
    void expiredBeforeActivationClosesInsteadOfRetryingAnInvalidAutoSubmission() {
        AttemptEntity candidate = timeoutCandidate(true);
        ChallengeVersionEntity pinned = versions.findById(candidate.getChallengeVersionId()).orElseThrow();
        pinned.setOnTimeLimit(TimeLimitAction.SUBMIT);
        versions.saveAndFlush(pinned);
        candidate.setStartedAt(BASE_TIME);
        attempts.saveAndFlush(candidate);

        assertThat(expiration.processActiveTimeouts()).isEqualTo(1);
        assertThat(expiration.processActiveTimeouts()).isZero();

        AttemptEntity closed = attempts.findById(candidate.getId()).orElseThrow();
        assertThat(closed.getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(closed.getClosureReason()).isEqualTo("EXPIRED");
        assertThat(businessEvents(outbox.findByAggregateId(candidate.getId()))).singleElement()
                .extracting(event -> event.getEventType()).isEqualTo("CHALLENGE_ABORTED");
    }

    @Test
    void staleSynchronousProvisioningIsCancelledExactlyOnce() {
        AttemptEntity candidate = timeoutCandidate(true);
        candidate.setStatus(AttemptStatus.PROVISIONING);
        candidate.setStartedAt(null);
        candidate.setCountsTowardBudget(null);
        candidate.setCreatedAt(BASE_TIME.minusHours(2));
        attempts.saveAndFlush(candidate);

        assertThat(expiration.processStaleProvisioningAttempts()).isEqualTo(1);
        assertThat(expiration.processStaleProvisioningAttempts()).isZero();

        AttemptEntity closed = attempts.findById(candidate.getId()).orElseThrow();
        assertThat(closed.getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(closed.getClosureReason()).isEqualTo("CANCELLED");
        assertThat(closed.getActiveAttemptKey()).isNull();
        assertThat(businessEvents(outbox.findByAggregateId(candidate.getId()))).hasSize(1);
    }

    @Test
    void missingFinalizationAtTheCorrectionDeadlineKeepsTheAcknowledgedPartialGrade() {
        AttemptEntity candidate = timeoutCandidate(false);
        candidate.setFinalizationPending(true);
        attempts.saveAndFlush(candidate);
        UUID receiptId = UUID.randomUUID();
        correctionReceipts.saveAndFlush(new PracticalAttemptEventReceiptEntity(
                receiptId, candidate.getId(), AttemptCompletionService.CALLBACK_CORRECTED,
                false, "COMPLETED", new BigDecimal("70")));

        assertThat(closures.closeCorrectionAsExpired(candidate.getId(), BASE_TIME.minusHours(24))).isTrue();

        AttemptEntity closed = attempts.findById(candidate.getId()).orElseThrow();
        assertThat(closed.getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(closed.getClosureReason()).isEqualTo("EXPIRED");
        assertThat(closed.getFinalizationPending()).isFalse();
        assertThat(closed.getCoins()).isNull();
        assertThat(results.findByAttemptId(candidate.getId())).get().satisfies(result -> {
            assertThat(result.getScore()).isEqualByComparingTo("70");
            assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.FAILED);
        });
        assertThat(correctionReceipts.findById(receiptId).orElseThrow().isProcessed()).isTrue();
        assertThat(businessEvents(outbox.findByAggregateId(candidate.getId()))).hasSize(1);
    }

    private AttemptEntity timeoutCandidate(boolean active) {
        UUID challengeId = UUID.randomUUID();
        challenge(challengeId, ChallengeType.PRACTICAL, 1);
        ChallengeVersionEntity version = version(challengeId, 1, 60, ChallengeDifficulty.BASIC, true, 2);
        version.setOnTimeLimit(TimeLimitAction.CLOSE);
        versions.saveAndFlush(version);
        AttemptEntity attempt = submittedAttempt(UUID.randomUUID(), challengeId, version.getId());
        attempt.setStatus(active ? AttemptStatus.STARTED : AttemptStatus.SUBMITTED);
        attempt.setSubmittedAt(active ? null : BASE_TIME.minusHours(25));
        attempt.setExpiresAt(BASE_TIME.minusMinutes(1));
        return attempts.saveAndFlush(attempt);
    }

    private void raceTimeoutAgainstCommittedChange(
            AttemptEntity candidate, boolean active, Consumer<AttemptEntity> change) throws Exception {
        CountDownLatch selected = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        // The sweep selected its candidate, but the closure has not acquired its row lock yet.
        var gate = doAnswer(invocation -> {
            selected.countDown();
            if (!release.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out releasing stale timeout candidate");
            }
            return invocation.callRealMethod();
        });
        if (active) {
            gate.when(closures).closeActiveAsExpired(candidate.getId());
        } else if (Boolean.TRUE.equals(candidate.getAiEvaluationPending())) {
            gate.when(rewardFinalizer).finalizeOverdueAttempt(eq(candidate.getId()), any());
        } else {
            gate.when(closures).closeCorrectionAsExpired(eq(candidate.getId()), any());
        }
        try (var executor = Executors.newSingleThreadExecutor()) {
            var sweep = executor.submit(() -> active
                    ? expiration.processActiveTimeouts() : expiration.expireOverdueAttempts());
            try {
                assertThat(selected.await(10, TimeUnit.SECONDS)).isTrue();
                new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                    AttemptEntity locked = attempts.findByIdForUpdate(candidate.getId()).orElseThrow();
                    change.accept(locked);
                    attempts.saveAndFlush(locked);
                });
                release.countDown();
                assertThat(sweep.get(20, TimeUnit.SECONDS)).isZero();
            } finally {
                release.countDown();
            }
        }
    }

    private void assertNoTimeoutClosure(UUID attemptId) {
        AttemptEntity current = attempts.findById(attemptId).orElseThrow();
        assertThat(current.getCompletedAt()).isNull();
        assertThat(current.getClosureReason()).isNull();
        assertThat(results.findByAttemptId(attemptId)).isEmpty();
        assertThat(businessEvents(outbox.findByAggregateId(attemptId))).isEmpty();
        assertThat(projections.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION,
                STUDENT_ID, current.getChallengeId(), COURSE_ID)).isEmpty();
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses = ChallengeEntity.class)
    @EnableJpaRepositories(basePackageClasses = ChallengeRepository.class)
    @EnableTransactionManagement
    static class Persistence {
    }

    @TestConfiguration(proxyBeanMethods = false)
    @Import(AttemptClosureConfiguration.class)
    static class NewServices {
        @Bean
        Clock closureClock() {
            return Clock.fixed(BASE_TIME.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        }
        @Bean
        CourseStreakSettingsProvider streakSettingsProvider() {
            return StreakTestSettings.disabledProvider();
        }
    }
}
