package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown;
import ar.edu.utn.frc.tup.p4.attempts.model.StreakCounters;
import ar.edu.utn.frc.tup.p4.attempts.model.StreakRewards;
import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.progress.service.ProgressProjectionService;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.XpSemantics;
import ar.edu.utn.frc.tup.p4.shared.domain.model.AttemptRewardParametersSnapshot;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeVersionUnavailableException;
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
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** Finalization tests for attempts awaiting their deferred AI evaluation (issue #245). */
class AttemptRewardFinalizerTest {

    private final StreakService streakService = mock(StreakService.class);
    private AttemptRepository attempts;
    private AttemptResultRepository results;
    private ChallengeVersionRepository versions;
    private ChallengeRepository challenges;
    private AttemptClosureOutbox closures;
    private ProgressProjectionService progress;
    private RewardSnapshotReader snapshots;
    private AttemptAiEvaluationRepository aiEvaluations;
    private AttemptExperienceBreakdownStore experienceBreakdowns;
    private AttemptRewardFinalizer finalizer;

    private UUID attemptId;
    private AttemptEntity attempt;
    private ChallengeVersionEntity version;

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
        experienceBreakdowns = mock(AttemptExperienceBreakdownStore.class);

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
                .correctionIdempotencyKey(attemptId.toString())
                .aiEvaluationPending(true)
                .rewardParametersSnapshot("mock-snapshot")
                .build();

        AttemptResultEntity result = AttemptResultEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(attemptId)
                .status(AcademicResultStatus.PASSED)
                .score(new BigDecimal("80.00"))
                .idempotencyKey(attemptId.toString())
                .createdBy(UUID.randomUUID())
                .build();

        version = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .approvalThreshold(60)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .mandatory(false)
                .build();

        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .type(ChallengeType.PRACTICAL)
                .build();

        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(results.findFirstByAttemptId(attemptId)).thenReturn(Optional.of(result));
        when(versions.findById(versionId)).thenReturn(Optional.of(version));
        when(challenges.findById(challengeId)).thenReturn(Optional.of(challenge));
        when(snapshots.decode(any())).thenReturn(SNAPSHOT);
        when(streakService.evaluateAndClaim(any(), any())).thenReturn(StreakRewards.none());

        finalizer = new AttemptRewardFinalizer(
                attempts, results, versions, challenges, closures, progress,
                new AttemptOutcomeCalculator(new AttemptRewardRules()), snapshots, aiEvaluations,
                experienceBreakdowns, streakService,
                new AttemptRewardEligibility(attempts, mock(StreakScopeLock.class)));
    }

    @Test
    void closesPendingAttemptApplyingTerminalScore() {
        givenStoredRows(List.of(calculatedRow(100)));

        boolean finalized = finalizer.finalizePendingAttempt(attemptId);

        assertThat(finalized).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getAiEvaluationPending()).isFalse();
        // 250 * 80% * 1.20 uses the accepted terminal AI score.
        assertThat(attempt.getExperience()).isEqualTo(240);
        assertThat(attempt.getCorrectionAiUsageScore()).isEqualByComparingTo("100");
        assertThat(attempt.getCoins()).isEqualByComparingTo("50.00");
        verify(closures).saveCompletedClosure(any(), any(), any(), any());
        verify(progress).updateOnAttemptClosed(any(), any(), any(), any());

        ArgumentCaptor<ExperienceBreakdown> captor = ArgumentCaptor.forClass(ExperienceBreakdown.class);
        verify(experienceBreakdowns).replace(eq(attemptId), captor.capture());
        ExperienceBreakdown breakdown = captor.getValue();
        // Golden: 250 * 80% = 200 rows, PAR-05 +40, still under the 249 cap of a non-perfect grade.
        assertThat(breakdown.total()).isEqualTo(240);
        assertThat(breakdown.rows()).containsExactly(
                new ExperienceBreakdown.Row(ExperienceBreakdown.BASE_ROW, new BigDecimal("200.00")));
        assertThat(breakdown.modifiers())
                .extracting(ExperienceBreakdown.Modifier::type, ExperienceBreakdown.Modifier::bonusXp)
                .containsExactly(tuple(ExperienceBreakdown.AI_ADJUSTMENT, 40));
    }

    @Test
    void terminalWithoutScoreClosesNeutrally() {
        AttemptAiEvaluationEntity row = calculatedRow(null);
        row.setSourceEventType(AiEvaluationStates.SCORE_NOT_EVALUATED);
        givenStoredRows(List.of(row));

        boolean finalized = finalizer.finalizePendingAttempt(attemptId);

        assertThat(finalized).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getExperience()).isEqualTo(200);
    }

    @Test
    void keepsWaitingWhileOnlyDeferred() {
        AttemptAiEvaluationEntity row = calculatedRow(null);
        row.setSourceEventType(AiEvaluationStates.SCORE_DEFERRED);
        givenStoredRows(List.of(row));

        boolean finalized = finalizer.finalizePendingAttempt(attemptId);

        assertThat(finalized).isFalse();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(attempt.getAiEvaluationPending()).isTrue();
        verifyNoInteractions(closures);
    }

    @Test
    void maxProportionalPendingAttemptKeepsWaitingForTerminalAi() {
        version.setXp(200);
        version.setXpSemantics(XpSemantics.MAX_PROPORTIONAL);
        version.setMaxScore(100);
        givenStoredRows(List.of(deferredRow()));

        boolean finalized = finalizer.finalizePendingAttempt(attemptId);

        assertThat(finalized).isFalse();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(attempt.getAiEvaluationPending()).isTrue();
        assertThat(attempt.getExperience()).isNull();
        verify(closures, never()).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void maxProportionalFinalizationAppliesATerminalAiScore() {
        version.setXp(200);
        version.setXpSemantics(XpSemantics.MAX_PROPORTIONAL);
        version.setMaxScore(100);
        givenStoredRows(List.of(calculatedRow(100)));

        boolean finalized = finalizer.finalizePendingAttempt(attemptId);

        assertThat(finalized).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getExperience()).isEqualTo(192);
        assertThat(attempt.getCorrectionAiUsageScore()).isEqualByComparingTo("100");
    }

    @Test
    void maxProportionalFinalizationScalesTheStoredChallengeScoreByItsMaximum() {
        version.setXp(200);
        version.setXpSemantics(XpSemantics.MAX_PROPORTIONAL);
        version.setMaxScore(1000);
        when(results.findFirstByAttemptId(attemptId)).thenReturn(Optional.of(
                AttemptResultEntity.builder()
                        .attemptId(attemptId)
                        .status(AcademicResultStatus.PASSED)
                        .score(new BigDecimal("800"))
                        .build()));
        givenStoredRows(List.of(calculatedRow(50)));

        boolean finalized = finalizer.finalizePendingAttempt(attemptId);

        assertThat(finalized).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getExperience()).isEqualTo(160);
        verify(closures).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void silentTimeoutRechecksAnAnnouncementCommittedBeforeTheLock() {
        LocalDateTime cutoff = LocalDateTime.of(2026, 10, 10, 12, 0);
        attempt.setSubmittedAt(cutoff.minusMinutes(5));
        AttemptAiEvaluationEntity row = calculatedRow(null);
        row.setSourceEventType(AiEvaluationStates.SCORE_DEFERRED);
        givenStoredRows(List.of(row));
        assertThat(finalizer.finalizeSilentWait(attemptId, cutoff)).isFalse();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(attempt.getAiEvaluationPending()).isTrue();
        verifyNoInteractions(closures);
    }

    @Test
    void timeoutNeutralizesStillPendingWait() {
        AttemptAiEvaluationEntity row = calculatedRow(null);
        row.setSourceEventType(AiEvaluationStates.SCORE_DEFERRED);
        givenStoredRows(List.of(row));

        boolean finalized = finalizer.finalizePendingAttempt(attemptId, true);

        assertThat(finalized).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getExperience()).isEqualTo(200);
    }

    @Test
    void ignoresAttemptWithoutPendingFlag() {
        attempt.setAiEvaluationPending(false);

        boolean finalized = finalizer.finalizePendingAttempt(attemptId);

        assertThat(finalized).isFalse();
        verify(attempts, never()).save(any());
        verifyNoInteractions(closures);
    }

    @Test
    void anAttemptAwaitingFinalizationIsNeverClosedByTheAiFinalizer() {
        attempt.setFinalizationPending(true);
        givenStoredRows(List.of(calculatedRow(100)));

        boolean finalized = finalizer.finalizePendingAttempt(attemptId);

        assertThat(finalized).isFalse();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(attempt.getAiEvaluationPending()).isTrue();
        assertThat(attempt.getFinalizationPending()).isTrue();
        verify(attempts, never()).save(any());
        verifyNoInteractions(closures);
    }

    @Test
    void overdueFinalizationNeverClosesAnAttemptAwaitingFinalization() {
        LocalDateTime cutoff = LocalDateTime.of(2026, 10, 10, 12, 0);
        attempt.setSubmittedAt(cutoff.minusMinutes(5));
        attempt.setFinalizationPending(true);
        givenStoredRows(List.of(calculatedRow(100)));

        boolean finalized = finalizer.finalizeOverdueAttempt(attemptId, cutoff);

        assertThat(finalized).isFalse();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(attempt.getAiEvaluationPending()).isTrue();
        assertThat(attempt.getFinalizationPending()).isTrue();
        verify(attempts, never()).save(any());
        verifyNoInteractions(closures);
    }

    @Test
    void anAttemptThatIsGoneIsQuietlySkipped() {
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.empty());

        boolean finalized = finalizer.finalizePendingAttempt(attemptId);

        assertThat(finalized).isFalse();
        verify(attempts, never()).save(any());
        verifyNoInteractions(closures);
    }

    @ParameterizedTest
    @EnumSource(value = AttemptStatus.class, names = {"COMPLETED", "FAILED"})
    void aClosedAttemptOnlyLosesItsStalePendingFlag(AttemptStatus closedStatus) {
        attempt.setStatus(closedStatus);

        boolean finalized = finalizer.finalizePendingAttempt(attemptId);

        assertThat(finalized).isFalse();
        assertThat(attempt.getAiEvaluationPending()).isFalse();
        verify(attempts).save(attempt);
        verifyNoInteractions(closures);
    }

    @Test
    void anAttemptThatIsNotWaitingForCorrectionIsSkipped() {
        attempt.setStatus(AttemptStatus.STARTED);

        boolean finalized = finalizer.finalizePendingAttempt(attemptId);

        assertThat(finalized).isFalse();
        assertThat(attempt.getAiEvaluationPending()).isTrue();
        verify(attempts, never()).save(any());
        verifyNoInteractions(closures);
    }

    @Test
    void aPendingAttemptWithoutStoredResultLosesTheFlagAndKeepsWaitingForCorrection() {
        givenStoredRows(List.of(calculatedRow(100)));
        when(results.findFirstByAttemptId(attemptId)).thenReturn(Optional.empty());

        boolean finalized = finalizer.finalizePendingAttempt(attemptId);

        assertThat(finalized).isFalse();
        assertThat(attempt.getAiEvaluationPending()).isFalse();
        verify(attempts).save(attempt);
        verifyNoInteractions(closures);
    }

    @Test
    void aMissingPinnedVersionRefusesToInventRewards() {
        givenStoredRows(List.of(calculatedRow(100)));
        when(versions.findById(attempt.getChallengeVersionId())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> finalizer.finalizePendingAttempt(attemptId))
                .isInstanceOf(ChallengeVersionUnavailableException.class);
        verifyNoInteractions(closures);
    }

    @Test
    void aMissingChallengeRefusesToBuildTheClosurePayload() {
        givenStoredRows(List.of(calculatedRow(100)));
        when(challenges.findById(attempt.getChallengeId())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> finalizer.finalizePendingAttempt(attemptId))
                .isInstanceOf(ChallengeNotFoundException.class);
        verifyNoInteractions(closures);
    }

    @Test
    void retryExhaustedTerminalClosesNeutrally() {
        AttemptAiEvaluationEntity row = calculatedRow(null);
        row.setSourceEventType(AiEvaluationStates.SCORE_DEFERRED_RETRY_EXHAUSTED);
        givenStoredRows(List.of(row));

        boolean finalized = finalizer.finalizePendingAttempt(attemptId);

        assertThat(finalized).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getExperience()).isEqualTo(200);
    }

    @Test
    void aTerminalFactWinsOverAnOlderDeferredRow() {
        AttemptAiEvaluationEntity deferred = calculatedRow(null);
        deferred.setSourceEventType(AiEvaluationStates.SCORE_DEFERRED);
        givenStoredRows(List.of(deferred, calculatedRow(100)));

        boolean finalized = finalizer.finalizePendingAttempt(attemptId);

        assertThat(finalized).isTrue();
        assertThat(attempt.getExperience()).isEqualTo(240);
    }

    @Test
    void anAttemptWithoutAnyAnnouncementKeepsWaiting() {
        givenStoredRows(List.of());

        boolean finalized = finalizer.finalizePendingAttempt(attemptId);

        assertThat(finalized).isFalse();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(attempt.getAiEvaluationPending()).isTrue();
        verifyNoInteractions(closures);
    }

    @Test
    void timeoutWithoutAnyAnnouncementClosesNeutrally() {
        givenStoredRows(List.of());

        boolean finalized = finalizer.finalizePendingAttempt(attemptId, true);

        assertThat(finalized).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getExperience()).isEqualTo(200);
    }

    @Test
    void storedCorrectorComplexityDrivesTheFinalizedLlmXp() {
        attempt.setCategory(ChallengeCategory.LLM);
        attempt.setCorrectionComplexity("high");
        version.setDifficulty(ChallengeDifficulty.BASIC);
        version.setAiAdjustmentEnabled(false);
        givenStoredRows(List.of(calculatedRow(100)));

        boolean finalized = finalizer.finalizePendingAttempt(attemptId);

        assertThat(finalized).isTrue();
        assertThat(attempt.getExperience()).isEqualTo(24);
    }

    @Test
    void configuredComplexityOverridesTheStoredCorrectorComplexity() {
        attempt.setCategory(ChallengeCategory.LLM);
        attempt.setCorrectionComplexity("low");
        version.setDifficulty(ChallengeDifficulty.BASIC);
        version.setLlmAllowed(true);
        version.setLlmComplexity("HIGH");
        version.setAiAdjustmentEnabled(false);
        givenStoredRows(List.of(calculatedRow(100)));

        boolean finalized = finalizer.finalizePendingAttempt(attemptId);

        assertThat(finalized).isTrue();
        assertThat(attempt.getExperience()).isEqualTo(24);
    }

    @Test
    void resolutionPrefersATerminalScoreOverTheCallback() {
        givenStoredRows(List.of(calculatedRow(90)));

        AttemptRewardFinalizer.AiInput input = finalizer.resolveAiInput(attemptId, new BigDecimal("10"));

        assertThat(input.state()).isEqualTo(AttemptRewardFinalizer.AiInputState.TERMINAL_SCORE);
        assertThat(input.score()).isEqualByComparingTo("90");
        assertThat(input.isTerminal()).isTrue();
    }

    @Test
    void resolutionTreatsATerminalFactWithoutScoreAsNeutralOverTheCallback() {
        AttemptAiEvaluationEntity row = calculatedRow(null);
        row.setSourceEventType(AiEvaluationStates.SCORE_NOT_EVALUATED);
        givenStoredRows(List.of(row));

        AttemptRewardFinalizer.AiInput input = finalizer.resolveAiInput(attemptId, new BigDecimal("90"));

        assertThat(input.state()).isEqualTo(AttemptRewardFinalizer.AiInputState.TERMINAL_NEUTRAL);
        assertThat(input.score()).isNull();
        assertThat(input.isTerminal()).isTrue();
    }

    @Test
    void resolutionKeepsTheCallbackScoreWhileOnlyDeferredFactsExist() {
        AttemptAiEvaluationEntity row = calculatedRow(null);
        row.setSourceEventType(AiEvaluationStates.SCORE_DEFERRED);
        givenStoredRows(List.of(row));

        AttemptRewardFinalizer.AiInput withCallback = finalizer.resolveAiInput(attemptId, new BigDecimal("55"));
        AttemptRewardFinalizer.AiInput withoutCallback = finalizer.resolveAiInput(attemptId, null);

        assertThat(withCallback.state()).isEqualTo(AttemptRewardFinalizer.AiInputState.PENDING);
        assertThat(withCallback.score()).isEqualByComparingTo("55");
        assertThat(withCallback.isTerminal()).isFalse();
        assertThat(withoutCallback.state()).isEqualTo(AttemptRewardFinalizer.AiInputState.PENDING);
        assertThat(withoutCallback.score()).isNull();
    }

    @Test
    void resolutionUsesTheCallbackScoreWhenNothingWasAnnounced() {
        givenStoredRows(List.of());

        AttemptRewardFinalizer.AiInput withCallback = finalizer.resolveAiInput(attemptId, new BigDecimal("70"));
        AttemptRewardFinalizer.AiInput withoutCallback = finalizer.resolveAiInput(attemptId, null);

        assertThat(withCallback.state()).isEqualTo(AttemptRewardFinalizer.AiInputState.UNANNOUNCED);
        assertThat(withCallback.score()).isEqualByComparingTo("70");
        assertThat(withoutCallback.state()).isEqualTo(AttemptRewardFinalizer.AiInputState.UNANNOUNCED);
        assertThat(withoutCallback.score()).isNull();
        assertThat(withoutCallback.isTerminal()).isFalse();
    }

    @Test
    void overdueFinalizationRejectsAnAttemptSubmittedAtOrAfterTheCutoff() {
        LocalDateTime cutoff = LocalDateTime.of(2026, 10, 10, 12, 0);
        attempt.setSubmittedAt(cutoff);
        givenStoredRows(List.of(deferredRow()));

        boolean finalized = finalizer.finalizeOverdueAttempt(attemptId, cutoff);

        assertThat(finalized).isFalse();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(attempt.getAiEvaluationPending()).isTrue();
        verifyNoInteractions(closures);
    }

    @Test
    void overdueFinalizationRejectsAnAttemptWithoutASubmissionTime() {
        LocalDateTime cutoff = LocalDateTime.of(2026, 10, 10, 12, 0);
        givenStoredRows(List.of(deferredRow()));

        boolean finalized = finalizer.finalizeOverdueAttempt(attemptId, cutoff);

        assertThat(finalized).isFalse();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(attempt.getAiEvaluationPending()).isTrue();
        verifyNoInteractions(closures);
    }

    @Test
    void overdueFinalizationNeutralizesAnAttemptSubmittedBeforeTheCutoff() {
        LocalDateTime cutoff = LocalDateTime.of(2026, 10, 10, 12, 0);
        attempt.setSubmittedAt(cutoff.minusMinutes(5));
        givenStoredRows(List.of(deferredRow()));

        boolean finalized = finalizer.finalizeOverdueAttempt(attemptId, cutoff);

        assertThat(finalized).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getExperience()).isEqualTo(200);
        verify(closures).saveCompletedClosure(any(), any(), any(), any());
    }

    private AttemptAiEvaluationEntity calculatedRow(Integer score) {
        return AttemptAiEvaluationEntity.builder()
                .sourceEventId(UUID.randomUUID())
                .attemptId(attemptId)
                .sourceEventType(AiEvaluationStates.SCORE_CALCULATED)
                .score(score)
                .courseCohortId(UUID.randomUUID())
                .learnerId(UUID.randomUUID())
                .build();
    }

    private AttemptAiEvaluationEntity deferredRow() {
        AttemptAiEvaluationEntity row = calculatedRow(null);
        row.setSourceEventType(AiEvaluationStates.SCORE_DEFERRED);
        return row;
    }

    private void givenStoredRows(List<AttemptAiEvaluationEntity> rows) {
        when(aiEvaluations.findByAttemptId(attemptId)).thenReturn(rows);
        when(aiEvaluations.findByAttemptIdOrderByReceivedAtAsc(attemptId)).thenReturn(rows);
    }

    @Test
    void finalizerPaysTheStreakBonusBeforeTheClosureEvent() {
        givenStoredRows(List.of(calculatedRow(100)));

        assertThat(finalizer.finalizePendingAttempt(attemptId)).isTrue();

        InOrder order = inOrder(streakService, closures);
        order.verify(streakService).evaluateAndClaim(eq(attempt), any());
        order.verify(closures).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void finalizerAddsTheStreakBonusToTheTerminalRewards() {
        givenStoredRows(List.of(calculatedRow(100)));





        when(streakService.evaluateAndClaim(any(), any())).thenReturn(
                new StreakRewards(new StreakCounters(3, 3, 3, 0, 0),
                        List.of(new StreakRewards.Claim(StreakRewards.TYPE_DAILY_GOAL, 3, 60, 8))));

        finalizer.finalizePendingAttempt(attemptId);

        assertThat(attempt.getExperience()).isEqualTo(300);
        assertThat(attempt.getCoins()).isEqualByComparingTo("58.00");
    }
}
