package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown;
import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.progress.service.ProgressProjectionService;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.ResultadoCorreccionRequest;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.XpSemantics;
import ar.edu.utn.frc.tup.p4.shared.domain.model.AttemptRewardParametersSnapshot;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptAiEvaluationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptAiEvaluationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Black-box regression tests for the terminal AI resolution used by the correction callback.
 *
 * <p>Wires the real {@link AttemptRewardFinalizer} into the real
 * {@link AttemptCompletionService} over mocked persistence, so the tests observe the behavior
 * that reaches students: a stored terminal fact (with or without score) prevails over the
 * callback {@code score_uso_ia}, a deferred announcement only keeps the wait open when no
 * callback score arrives, and an unannounced correction closes with its own signal.
 */
class AttemptAiTerminalResolutionTest {

    private AttemptRepository attempts;
    private AttemptResultRepository results;
    private ChallengeVersionRepository versions;
    private ChallengeRepository challenges;
    private AttemptClosureOutbox closures;
    private ProgressProjectionService progress;
    private RewardSnapshotReader snapshots;
    private AttemptAiEvaluationRepository aiEvaluations;
    private AttemptCompletionService completion;
    private AttemptRewardFinalizer finalizer;
    private AttemptExperienceBreakdownStore experienceBreakdowns;
    private AttemptOutcomeCalculator outcomeCalculator;

    private UUID attemptId;
    private AttemptEntity attempt;
    private ChallengeVersionEntity version;
    private ChallengeEntity challenge;

    private static final String IDEMPOTENCY_KEY = "idem-ai-resolution";
    private static final AttemptRewardParametersSnapshot SNAPSHOT = new AttemptRewardParametersSnapshot(
            Map.of("easy", 100, "medium", 250, "hard", 500),
            Map.of("low", 10, "medium", 20, "high", 30),
            15, 20,
            Map.of("PAR-01", 1, "PAR-02", 1, "PAR-03", 1,
                    "PAR-04", 1, "PAR-05", 1, "PAR-13", 1),
            Map.of("mandatory", 100, "optional", 50),
            3, 0L, null, null);

    @BeforeEach
    void setUp() {
        attempts = mock(AttemptRepository.class);
        results = mock(AttemptResultRepository.class);
        versions = mock(ChallengeVersionRepository.class);
        challenges = mock(ChallengeRepository.class);
        closures = mock(AttemptClosureOutbox.class);
        progress = mock(ProgressProjectionService.class);
        snapshots = mock(RewardSnapshotReader.class);
        aiEvaluations = mock(AttemptAiEvaluationRepository.class);

        attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED)
                .category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .rewardParametersSnapshot("mock-snapshot")
                .build();

        version = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .approvalThreshold(60)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .mandatory(false)
                // Both reward modes apply the accepted AI score to the proportional base.
                .xp(250)
                .build();

        challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .type(ChallengeType.PRACTICAL)
                .build();

        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(results.findFirstByAttemptId(any())).thenReturn(Optional.empty());
        when(versions.findById(versionId)).thenReturn(Optional.of(version));
        when(challenges.findById(challengeId)).thenReturn(Optional.of(challenge));
        when(snapshots.decode(any())).thenReturn(SNAPSHOT);

        AttemptRewardRules rewardRules = new AttemptRewardRules();
        experienceBreakdowns = mock(AttemptExperienceBreakdownStore.class);
        outcomeCalculator = new AttemptOutcomeCalculator(rewardRules);
        finalizer = new AttemptRewardFinalizer(attempts, results, versions, challenges,
                closures, progress, outcomeCalculator, snapshots, aiEvaluations,
                experienceBreakdowns, mock(StreakService.class),
                new AttemptRewardEligibility(attempts, mock(StreakScopeLock.class)));
        completion = new AttemptCompletionService(attempts, results, versions, challenges, closures, progress,
                outcomeCalculator, snapshots, finalizer, null,
                experienceBreakdowns, Clock.systemUTC(), mock(StreakService.class),
                new AttemptAiWaitProperties(true),
                new AttemptRewardEligibility(attempts, mock(StreakScopeLock.class)));
    }

    @Test
    void terminalNotEvaluatedPreexistingNeutralizesNonNullCallbackScore() {
        givenAiRows(aiRow(AiEvaluationStates.SCORE_NOT_EVALUATED, null));

        boolean applied = process(new BigDecimal("100"));

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getAiEvaluationPending()).isFalse();
        // 250 * 80% with neutral AI: the stored terminal fact prevails over callback 100.
        assertThat(attempt.getExperience()).isEqualTo(200);
        verify(closures).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void terminalNotEvaluatedPreexistingWithoutCallbackScoreClosesInsteadOfDeferring() {
        givenAiRows(aiRow(AiEvaluationStates.SCORE_NOT_EVALUATED, null));

        boolean applied = process(null);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getAiEvaluationPending()).isFalse();
        assertThat(attempt.getExperience()).isEqualTo(200);
        verify(closures).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void terminalRetryExhaustedPreexistingWithoutCallbackScoreClosesNeutrally() {
        givenAiRows(aiRow(AiEvaluationStates.SCORE_DEFERRED_RETRY_EXHAUSTED, null));

        boolean applied = process(null);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getExperience()).isEqualTo(200);
        verify(closures).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void terminalNeutralAfterDeferredAnnouncementWinsTheResolution() {
        givenAiRows(aiRow(AiEvaluationStates.SCORE_DEFERRED, null),
                aiRow(AiEvaluationStates.SCORE_NOT_EVALUATED, null));

        boolean applied = process(new BigDecimal("100"));

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getExperience()).isEqualTo(200);
        verify(closures).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void terminalScoreAfterDeferredAnnouncementWinsTheResolution() {
        givenAiRows(aiRow(AiEvaluationStates.SCORE_DEFERRED, null),
                aiRow(AiEvaluationStates.SCORE_CALCULATED, 100));

        boolean applied = process(null);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getExperience()).isEqualTo(240);
        verify(closures).saveCompletedClosure(any(), any(), any(), any());
    }

    @ParameterizedTest
    @EnumSource(XpSemantics.class)
    void terminalScorePreexistingPrevailsOverCallbackScore(XpSemantics semantics) {
        version.setXpSemantics(semantics);
        givenAiRows(aiRow(AiEvaluationStates.SCORE_CALCULATED, 100));

        boolean applied = process(BigDecimal.ZERO);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getExperience()).isEqualTo(240);
        verify(closures).saveCompletedClosure(any(), any(), any(), any());
    }

    @ParameterizedTest
    @EnumSource(XpSemantics.class)
    void deferredAnnouncementWithoutCallbackScoreKeepsWaiting(XpSemantics semantics) {
        version.setXpSemantics(semantics);
        givenAiRows(aiRow(AiEvaluationStates.SCORE_DEFERRED, null));

        boolean applied = process(null);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(attempt.getAiEvaluationPending()).isTrue();
        verify(closures, never()).saveCompletedClosure(any(), any(), any(), any());
    }

    @ParameterizedTest
    @EnumSource(XpSemantics.class)
    void deferredAnnouncementWithCallbackScoreClosesUsingThatScore(XpSemantics semantics) {
        version.setXpSemantics(semantics);
        givenAiRows(aiRow(AiEvaluationStates.SCORE_DEFERRED, null));

        boolean applied = process(new BigDecimal("100"));

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getExperience()).isEqualTo(240);
        verify(closures).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void unannouncedCorrectionWithoutCallbackScoreClosesNeutrally() {
        givenAiRows();

        boolean applied = process(null);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getExperience()).isEqualTo(200);
        verify(closures).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void unannouncedCorrectionWithCallbackScoreUsesThatScore() {
        givenAiRows();

        boolean applied = process(new BigDecimal("100"));

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getExperience()).isEqualTo(240);
        verify(closures).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void recoveryCategoryNeverWaitsForAi() {
        attempt.setCategory(ChallengeCategory.RECOVERY);
        givenAiRows(aiRow(AiEvaluationStates.SCORE_DEFERRED, null));

        boolean applied = process(null);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getAiEvaluationPending()).isFalse();
        assertThat(attempt.getExperience()).isZero();
        verify(closures).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void theoreticalChallengeNeverWaitsForAi() {
        challenge.setType(ChallengeType.THEORETICAL);
        givenAiRows(aiRow(AiEvaluationStates.SCORE_DEFERRED, null));

        boolean applied = process(null);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getExperience()).isEqualTo(200);
        verify(closures).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void disabledAiAdjustmentNeverWaitsForAi() {
        version.setAiAdjustmentEnabled(false);
        givenAiRows(aiRow(AiEvaluationStates.SCORE_DEFERRED, null));

        boolean applied = process(null);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getExperience()).isEqualTo(200);
        verify(closures).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void failedVerdictNeverWaitsForAi() {
        givenAiRows(aiRow(AiEvaluationStates.SCORE_DEFERRED, null));

        boolean applied = completion.process(attemptId, new ResultadoCorreccionRequest(
                new BigDecimal("40.00"), null, IDEMPOTENCY_KEY, OffsetDateTime.now(),
                null, null, null, null));

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getExperience()).isZero();
        verify(closures).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void manualGradingKeepsCorrectorComplexityForTheManualFallback() {
        version.setGradingMode(GradingMode.MANUAL);

        boolean applied = completion.process(attemptId, callback(null, "high"));

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.PENDING_MANUAL);
        assertThat(attempt.getCorrectionComplexity()).isEqualTo("high");
    }

    @Test
    void configuredComplexityWinsOverCorrectorComplexity() {
        attempt.setCategory(ChallengeCategory.LLM);
        version.setDifficulty(ChallengeDifficulty.BASIC);
        version.setLlmAllowed(true);
        version.setLlmComplexity("HIGH");
        version.setXp(null);

        boolean applied = completion.process(attemptId, callback(null, "low"));

        assertThat(applied).isTrue();
        assertThat(attempt.getExperience()).isEqualTo(24);
    }

    @Test
    void correctorComplexityAppliesWhenTheVersionDoesNotConfigureOne() {
        attempt.setCategory(ChallengeCategory.LLM);
        version.setDifficulty(ChallengeDifficulty.BASIC);
        version.setXp(null);

        boolean applied = completion.process(attemptId, callback(null, "high"));

        assertThat(applied).isTrue();
        assertThat(attempt.getExperience()).isEqualTo(24);
    }

    @Test
    void difficultyFallbackAppliesWhenNoCorrectorComplexityArrives() {
        attempt.setCategory(ChallengeCategory.LLM);
        version.setDifficulty(ChallengeDifficulty.ADVANCED);
        version.setXp(null);

        boolean applied = completion.process(attemptId, callback(null, null));

        assertThat(applied).isTrue();
        assertThat(attempt.getExperience()).isEqualTo(24);
    }

    @Test
    void tutorTrueWithCallbackBeforeFactRemainsSubmittedAwaitingAi() {
        attempt.setTutorEnabled(true);
        givenAiRows();

        boolean applied = process(null);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(attempt.getAiEvaluationPending()).isTrue();
        assertThat(attempt.getExperience()).isNull();
        verify(closures, never()).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void tutorTrueCallbackThenScoreCalculatedFinalizesWithAiAdjustmentBreakdown() {
        attempt.setTutorEnabled(true);
        givenAiRows();
        process(null);

        givenAiRows(aiRow(AiEvaluationStates.SCORE_CALCULATED, 100));
        when(results.findFirstByAttemptId(attemptId)).thenReturn(Optional.of(AttemptResultEntity.builder()
                .attemptId(attemptId)
                .status(AcademicResultStatus.PASSED)
                .score(new BigDecimal("80.00"))
                .build()));

        boolean finalized = finalizer.finalizePendingAttempt(attemptId);

        assertThat(finalized).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getAiEvaluationPending()).isFalse();
        assertThat(attempt.getExperience()).isEqualTo(240);
        verify(closures).saveCompletedClosure(any(), any(), any(), any());
        ArgumentCaptor<ExperienceBreakdown> captor = ArgumentCaptor.forClass(ExperienceBreakdown.class);
        verify(experienceBreakdowns).replace(eq(attemptId), captor.capture());
        assertThat(captor.getValue().modifiers())
                .anyMatch(m -> ExperienceBreakdown.AI_ADJUSTMENT.equals(m.type()));
    }

    @Test
    void tutorTrueCallbackThenScoreNotEvaluatedFinalizesNeutrally() {
        attempt.setTutorEnabled(true);
        givenAiRows();
        process(null);

        givenAiRows(aiRow(AiEvaluationStates.SCORE_NOT_EVALUATED, null));
        when(results.findFirstByAttemptId(attemptId)).thenReturn(Optional.of(AttemptResultEntity.builder()
                .attemptId(attemptId)
                .status(AcademicResultStatus.PASSED)
                .score(new BigDecimal("80.00"))
                .build()));

        boolean finalized = finalizer.finalizePendingAttempt(attemptId);

        assertThat(finalized).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getAiEvaluationPending()).isFalse();
        assertThat(attempt.getExperience()).isEqualTo(200);
        verify(closures).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void tutorTrueCallbackThenDeferredRetryExhaustedFinalizesNeutrally() {
        attempt.setTutorEnabled(true);
        givenAiRows();
        process(null);

        givenAiRows(aiRow(AiEvaluationStates.SCORE_DEFERRED_RETRY_EXHAUSTED, null));
        when(results.findFirstByAttemptId(attemptId)).thenReturn(Optional.of(AttemptResultEntity.builder()
                .attemptId(attemptId)
                .status(AcademicResultStatus.PASSED)
                .score(new BigDecimal("80.00"))
                .build()));

        boolean finalized = finalizer.finalizePendingAttempt(attemptId);

        assertThat(finalized).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getAiEvaluationPending()).isFalse();
        assertThat(attempt.getExperience()).isEqualTo(200);
        verify(closures).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void tutorTrueWithoutFactsFinalizesNeutrallyViaOverdueSweep() {
        attempt.setTutorEnabled(true);
        givenAiRows();
        process(null);

        LocalDateTime cutoff = LocalDateTime.now();
        attempt.setSubmittedAt(cutoff.minusMinutes(15));
        when(results.findFirstByAttemptId(attemptId)).thenReturn(Optional.of(AttemptResultEntity.builder()
                .attemptId(attemptId)
                .status(AcademicResultStatus.PASSED)
                .score(new BigDecimal("80.00"))
                .build()));

        boolean finalized = finalizer.finalizeOverdueAttempt(attemptId, cutoff);

        assertThat(finalized).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getAiEvaluationPending()).isFalse();
        assertThat(attempt.getExperience()).isEqualTo(200);
        verify(closures).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void tutorTrueWithCallbackScoreUsoIaClosesImmediately() {
        attempt.setTutorEnabled(true);
        givenAiRows();

        boolean applied = process(new BigDecimal("100"));

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getAiEvaluationPending()).isFalse();
        assertThat(attempt.getExperience()).isEqualTo(240);
        verify(closures).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void tutorFalseClosesNeutrallyImmediately() {
        attempt.setTutorEnabled(false);
        givenAiRows();

        boolean applied = process(null);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getExperience()).isEqualTo(200);
        verify(closures).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void tutorTrueWithAiAdjustmentDisabledNeverWaits() {
        attempt.setTutorEnabled(true);
        version.setAiAdjustmentEnabled(false);
        givenAiRows();

        boolean applied = process(null);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getExperience()).isEqualTo(200);
        verify(closures).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void tutorTrueWithFailedVerdictNeverWaits() {
        attempt.setTutorEnabled(true);
        givenAiRows();

        boolean applied = completion.process(attemptId, new ResultadoCorreccionRequest(
                new BigDecimal("40.00"), null, IDEMPOTENCY_KEY, OffsetDateTime.now(),
                null, null, null, null));

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getExperience()).isZero();
        verify(closures).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void tutorTrueWithRecoveryCategoryNeverWaits() {
        attempt.setTutorEnabled(true);
        attempt.setCategory(ChallengeCategory.RECOVERY);
        givenAiRows();

        boolean applied = process(null);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getExperience()).isZero();
        verify(closures).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void compilationFailureStillFailsAtAZeroThresholdWithoutWaitingForAi() {
        attempt.setTutorEnabled(true);
        version.setApprovalThreshold(0);
        givenAiRows();

        boolean applied = completion.completeCompilationFailure(attemptId, IDEMPOTENCY_KEY);

        assertThat(applied).isTrue();
        ArgumentCaptor<AttemptResultEntity> stored = ArgumentCaptor.forClass(AttemptResultEntity.class);
        verify(results).saveAndFlush(stored.capture());
        assertThat(stored.getValue().getScore()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(stored.getValue().getStatus()).isEqualTo(AcademicResultStatus.FAILED);
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getPracticalCorrectionReason()).isEqualTo("NO_COMPILE");
        verify(closures).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void tutorTrueWithGateDisabledClosesNeutrallyImmediately() {
        AttemptCompletionService disabledCompletion = new AttemptCompletionService(
                attempts, results, versions, challenges, closures, progress,
                outcomeCalculator, snapshots, finalizer, null,
                experienceBreakdowns, Clock.systemUTC(), mock(StreakService.class),
                new AttemptAiWaitProperties(false),
                new AttemptRewardEligibility(attempts, mock(StreakScopeLock.class)));
        attempt.setTutorEnabled(true);
        givenAiRows();

        boolean applied = disabledCompletion.process(attemptId, callback(null, null));

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getAiEvaluationPending()).isFalse();
        assertThat(attempt.getExperience()).isEqualTo(200);
        verify(closures).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void announcedDeferredPendingWithGateDisabledStillWaitsForAi() {
        AttemptCompletionService disabledCompletion = new AttemptCompletionService(
                attempts, results, versions, challenges, closures, progress,
                outcomeCalculator, snapshots, finalizer, null,
                experienceBreakdowns, Clock.systemUTC(), mock(StreakService.class),
                new AttemptAiWaitProperties(false),
                new AttemptRewardEligibility(attempts, mock(StreakScopeLock.class)));
        attempt.setTutorEnabled(true);
        givenAiRows(aiRow(AiEvaluationStates.SCORE_DEFERRED, null));

        boolean applied = disabledCompletion.process(attemptId, callback(null, null));

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(attempt.getAiEvaluationPending()).isTrue();
        assertThat(attempt.getExperience()).isNull();
        verify(closures, never()).saveCompletedClosure(any(), any(), any(), any());

        givenAiRows(aiRow(AiEvaluationStates.SCORE_CALCULATED, 100));
        when(results.findFirstByAttemptId(attemptId)).thenReturn(Optional.of(AttemptResultEntity.builder()
                .attemptId(attemptId)
                .status(AcademicResultStatus.PASSED)
                .score(new BigDecimal("80.00"))
                .build()));

        boolean finalized = finalizer.finalizePendingAttempt(attemptId);

        assertThat(finalized).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getAiEvaluationPending()).isFalse();
        assertThat(attempt.getExperience()).isEqualTo(240);
        verify(closures).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void announcedDeferredPendingWithGateDisabledTimeoutClosesNeutrally() {
        AttemptCompletionService disabledCompletion = new AttemptCompletionService(
                attempts, results, versions, challenges, closures, progress,
                outcomeCalculator, snapshots, finalizer, null,
                experienceBreakdowns, Clock.systemUTC(), mock(StreakService.class),
                new AttemptAiWaitProperties(false),
                new AttemptRewardEligibility(attempts, mock(StreakScopeLock.class)));
        attempt.setTutorEnabled(true);
        givenAiRows(aiRow(AiEvaluationStates.SCORE_DEFERRED, null));
        disabledCompletion.process(attemptId, callback(null, null));

        LocalDateTime cutoff = LocalDateTime.now();
        attempt.setSubmittedAt(cutoff.minusMinutes(15));
        when(results.findFirstByAttemptId(attemptId)).thenReturn(Optional.of(AttemptResultEntity.builder()
                .attemptId(attemptId)
                .status(AcademicResultStatus.PASSED)
                .score(new BigDecimal("80.00"))
                .build()));

        boolean finalized = finalizer.finalizeOverdueAttempt(attemptId, cutoff);

        assertThat(finalized).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getAiEvaluationPending()).isFalse();
        assertThat(attempt.getExperience()).isEqualTo(200);
        verify(closures).saveCompletedClosure(any(), any(), any(), any());
    }

    private boolean process(BigDecimal aiUsageScore) {
        return completion.process(attemptId, callback(aiUsageScore, null));
    }

    private ResultadoCorreccionRequest callback(BigDecimal aiUsageScore, String complexity) {
        return new ResultadoCorreccionRequest(
                new BigDecimal("80.00"), aiUsageScore, IDEMPOTENCY_KEY, OffsetDateTime.now(),
                null, null, null, complexity);
    }

    private AttemptAiEvaluationEntity aiRow(String sourceEventType, Integer score) {
        return AttemptAiEvaluationEntity.builder()
                .sourceEventId(UUID.randomUUID())
                .attemptId(attemptId)
                .sourceEventType(sourceEventType)
                .score(score)
                .courseCohortId(UUID.randomUUID())
                .learnerId(UUID.randomUUID())
                .build();
    }

    private void givenAiRows(AttemptAiEvaluationEntity... rows) {
        when(aiEvaluations.findByAttemptIdOrderByReceivedAtAsc(attemptId)).thenReturn(List.of(rows));
        when(aiEvaluations.findByAttemptId(attemptId)).thenReturn(List.of(rows));
    }
}
