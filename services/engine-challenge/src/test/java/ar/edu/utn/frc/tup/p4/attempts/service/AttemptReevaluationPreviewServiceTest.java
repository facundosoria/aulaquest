package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.model.StreakCounters;
import ar.edu.utn.frc.tup.p4.attempts.model.StreakRewards;
import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeSettings;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.progress.service.ProgressProjectionService;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeProgressStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.XpSemantics;
import ar.edu.utn.frc.tup.p4.shared.domain.model.AttemptRewardParametersSnapshot;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptResultConflictException;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;

/** Behavioral preview checks against a completed theoretical attempt. */
class AttemptReevaluationPreviewServiceTest {
    private final AttemptRepository attempts = mock(AttemptRepository.class);
    private final AttemptResultRepository results = mock(AttemptResultRepository.class);
    private final ChallengeVersionRepository versions = mock(ChallengeVersionRepository.class);
    private final ChallengeRepository challenges = mock(ChallengeRepository.class);
    private final RewardSnapshotReader snapshots = mock(RewardSnapshotReader.class);
    private final ProgressProjectionService progress = mock(ProgressProjectionService.class);
    private final LegacyDailyStreakClaims legacyDailyStreaks = mock(LegacyDailyStreakClaims.class);
    private final StreakService streaks = mock(StreakService.class);
    private final AttemptOutcomeCalculator calculator = new AttemptOutcomeCalculator(
            new AttemptRewardRules());
    private final AttemptReevaluationPreviewService preview = new AttemptReevaluationPreviewService(
            attempts, results, versions, challenges, snapshots, calculator, progress,
            legacyDailyStreaks, streaks,
            new AttemptRewardEligibility(attempts, mock(StreakScopeLock.class)));
    private final UUID attemptId = UUID.randomUUID();
    private final UUID challengeId = UUID.randomUUID();
    private final UUID versionId = UUID.randomUUID();
    private AttemptEntity attempt;
    private AttemptResultEntity result;
    private ChallengeVersionEntity version;
    private AttemptRewardParametersSnapshot parameters;

    @BeforeEach
    void setUp() {
        parameters = new AttemptRewardParametersSnapshot(
                Map.of("easy", 100, "medium", 250, "hard", 500), Map.of("low", 10, "medium", 20, "high", 30), 15, 20,
                Map.of("PAR-01", 1, "PAR-02", 1, "PAR-03", 1, "PAR-04", 1, "PAR-05", 1, "PAR-13", 1),
            Map.of("mandatory", 100, "optional", 50), 3, 0L, null, null);
        attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(attemptId).challengeId(challengeId).challengeVersionId(versionId)
                .studentId(UUID.randomUUID()).courseId(UUID.randomUUID()).status(AttemptStatus.COMPLETED)
                .category(ChallengeCategory.NORMAL).build();
        version = ChallengeVersionEntity.builder().id(versionId).challengeId(challengeId)
                .approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM).mandatory(false).build();
        AttemptOutcomeCalculator.Outcome original = calculator.calculate(attempt, version,
                AcademicVersions.definition(version).settings(), parameters, new AttemptOutcomeCalculator.RevisionInput(new BigDecimal("80.00"), null, 50, List.of()));
        attempt.setCoins(original.coins());
        attempt.setExperience(original.experience());
        result = AttemptResultEntity.builder().attemptId(attemptId).score(original.effectiveScore())
                .status(original.verdict()).build();
        when(attempts.findById(attemptId)).thenReturn(Optional.of(attempt));
        when(results.findByAttemptId(attemptId)).thenReturn(Optional.of(result));
        when(versions.findById(versionId)).thenReturn(Optional.of(version));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.THEORETICAL)).thenReturn(true);
        when(snapshots.decode(null)).thenReturn(parameters);
        when(streaks.storedRewardsOf(attemptId)).thenReturn(Optional.empty());
        when(legacyDailyStreaks.mergeInto(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));
        when(streaks.simulate(any(), any())).thenReturn(StreakRewards.none());
        when(progress.previewResultChange(attempt.getOrganizationId(), attempt.getStudentId(), challengeId, attempt.getCourseId(), attemptId,
                new BigDecimal("40"), AcademicResultStatus.FAILED)).thenReturn(
                new ProgressProjectionService.ProgressPreview(ChallengeProgressStatus.COMPLETED,
                        ChallengeProgressStatus.FAILED, 1, 0));
    }

    @Test
    void previewsPassToFailWithoutChangingTheStoredAttempt() {
        BigDecimal originalCoins = attempt.getCoins();
        Integer originalExperience = attempt.getExperience();

        AttemptReevaluationPreviewService.Preview change = preview.previewTheoretical(attemptId,
                new BigDecimal("80.00"), new BigDecimal("40.00"));

        assertThat(change.previousVerdict()).isEqualTo(AcademicResultStatus.PASSED);
        assertThat(change.proposedVerdict()).isEqualTo(AcademicResultStatus.FAILED);
        assertThat(change.coinDifference()).isEqualByComparingTo(originalCoins.negate());
        assertThat(change.experienceDifference()).isEqualTo(-originalExperience);
        assertThat(change.previousProgress()).isEqualTo(ChallengeProgressStatus.COMPLETED);
        assertThat(change.proposedProgress()).isEqualTo(ChallengeProgressStatus.FAILED);
        assertThat(attempt.getCoins()).isEqualByComparingTo(originalCoins);
        assertThat(attempt.getExperience()).isEqualTo(originalExperience);
        assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.PASSED);
    }

    @Test
    void previewsTheGoldenXpOfTheSharedRuleWithoutChangingTheStoredAward() {
        when(progress.previewResultChange(attempt.getOrganizationId(), attempt.getStudentId(), challengeId,
                attempt.getCourseId(), attemptId, new BigDecimal("85"), AcademicResultStatus.PASSED)).thenReturn(
                new ProgressProjectionService.ProgressPreview(ChallengeProgressStatus.COMPLETED,
                        ChallengeProgressStatus.COMPLETED, 1, 1));

        AttemptReevaluationPreviewService.Preview change = preview.previewTheoretical(attemptId,
                new BigDecimal("80.00"), new BigDecimal("85.00"));

        // Golden: 250 * 80% = 200 XP closed; 250 * 85% = 212.5 rounds HALF_UP to 213 XP proposed.
        assertThat(change.previousExperience()).isEqualTo(200);
        assertThat(change.proposedExperience()).isEqualTo(213);
        assertThat(change.experienceDifference()).isEqualTo(13);
        assertThat(attempt.getExperience()).isEqualTo(200);
    }

    @Test
    void usesTheMandatoryFlagCapturedOnTheAttemptForCoinPreview() {
        attempt.setIsMandatory(true);
        attempt.setCoins(new BigDecimal("100"));

        AttemptReevaluationPreviewService.Preview change = preview.previewTheoretical(attemptId,
                new BigDecimal("80.00"), new BigDecimal("40.00"));

        assertThat(change.coinDifference()).isEqualByComparingTo("-100");
        assertThat(attempt.getCoins()).isEqualByComparingTo("100");
    }

    @Test
    void rejectsAnUnreproducibleHistoricalBaseline() {
        result.setScore(new BigDecimal("81"));

        assertThatThrownBy(() -> preview.previewTheoretical(attemptId, new BigDecimal("80.00"),
                new BigDecimal("40.00"))).isInstanceOf(AttemptResultConflictException.class)
                .hasMessageContaining("Historical grading inputs");
    }

    @ParameterizedTest
    @NullSource
    @EnumSource(value = XpSemantics.class, names = "FLAT")
    void acceptsLegacyRubricPercentageBaselineAndShowsRepairDelta(XpSemantics semantics) {
        ChallengeVersionEntity version = versionOnTwoHundredPointScale(semantics);
        when(versions.findById(versionId)).thenReturn(Optional.of(version));
        storeLegacyBaseline(version, new BigDecimal("86.00"));
        BigDecimal storedCoins = attempt.getCoins();
        Integer storedExperience = attempt.getExperience();
        when(progress.previewResultChange(attempt.getOrganizationId(), attempt.getStudentId(), challengeId, attempt.getCourseId(), attemptId,
                new BigDecimal("172"), AcademicResultStatus.PASSED)).thenReturn(
                new ProgressProjectionService.ProgressPreview(ChallengeProgressStatus.COMPLETED,
                        ChallengeProgressStatus.COMPLETED, 1, 1));

        AttemptReevaluationPreviewService.Preview change = preview.previewTheoretical(attemptId,
                new BigDecimal("86.00"), new BigDecimal("86.00"));

        assertThat(change.previousScore()).isEqualByComparingTo("86");
        assertThat(change.proposedScore()).isEqualByComparingTo("172");
        assertThat(change.previousVerdict()).isEqualTo(AcademicResultStatus.PASSED);
        assertThat(change.proposedVerdict()).isEqualTo(AcademicResultStatus.PASSED);
        assertThat(change.coinDifference()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(change.experienceDifference()).isPositive();
        assertThat(attempt.getCoins()).isEqualByComparingTo(storedCoins);
        assertThat(attempt.getExperience()).isEqualTo(storedExperience);
        assertThat(result.getScore()).isEqualByComparingTo("86");
    }

    @Test
    void acceptsPostFixFlatBaselineStoredOnTheChallengeScale() {
        ChallengeVersionEntity version = versionOnTwoHundredPointScale(XpSemantics.FLAT);
        when(versions.findById(versionId)).thenReturn(Optional.of(version));
        storeCorrectedBaseline(version, new BigDecimal("86.00"));
        when(progress.previewResultChange(attempt.getOrganizationId(), attempt.getStudentId(), challengeId, attempt.getCourseId(), attemptId,
                new BigDecimal("200"), AcademicResultStatus.PASSED)).thenReturn(
                new ProgressProjectionService.ProgressPreview(ChallengeProgressStatus.COMPLETED,
                        ChallengeProgressStatus.COMPLETED, 1, 1));

        AttemptReevaluationPreviewService.Preview change = preview.previewTheoretical(attemptId,
                new BigDecimal("86.00"), new BigDecimal("100.00"));

        assertThat(change.previousScore()).isEqualByComparingTo("172");
        assertThat(change.proposedScore()).isEqualByComparingTo("200");
        assertThat(change.proposedVerdict()).isEqualTo(AcademicResultStatus.PASSED);
    }

    @Test
    void rejectsUnreproducibleBaselineOnANonDefaultScale() {
        ChallengeVersionEntity version = versionOnTwoHundredPointScale(XpSemantics.FLAT);
        when(versions.findById(versionId)).thenReturn(Optional.of(version));
        storeLegacyBaseline(version, new BigDecimal("86.00"));
        result.setScore(new BigDecimal("171"));

        assertThatThrownBy(() -> preview.previewTheoretical(attemptId, new BigDecimal("86.00"),
                new BigDecimal("100.00"))).isInstanceOf(AttemptResultConflictException.class)
                .hasMessageContaining("Historical grading inputs");
        verifyNoInteractions(progress);
        assertThat(result.getScore()).isEqualByComparingTo("171");
    }

    @Test
    void rejectsAttemptClosedWithAiExperienceAdjustment() {
        // A proportional award with PAR-05 cannot be reproduced by the AI-neutral preview.
        ChallengeVersionEntity flatWithXp = ChallengeVersionEntity.builder().id(versionId)
                .challengeId(challengeId).approvalThreshold(60)
                .difficulty(ChallengeDifficulty.MEDIUM).xp(250).build();
        when(versions.findById(versionId)).thenReturn(Optional.of(flatWithXp));
        AttemptOutcomeCalculator.Outcome aiAdjusted = calculator.calculate(attempt, flatWithXp,
                AcademicVersions.definition(flatWithXp).settings(), snapshots.decode(null), new AttemptOutcomeCalculator.RevisionInput(
                new BigDecimal("80.00"), new BigDecimal("100.00"), 50, List.of()));
        attempt.setExperience(aiAdjusted.experience());
        assertThat(aiAdjusted.experience()).isEqualTo(240);

        assertThatThrownBy(() -> preview.previewTheoretical(attemptId, new BigDecimal("80.00"),
                new BigDecimal("40.00"))).isInstanceOf(AttemptResultConflictException.class)
                .hasMessageContaining("Historical grading inputs");
    }

    @Test
    void acceptsEquivalentSourceQualityWithTrailingZeroes() {
        AttemptReevaluationPreviewService.Preview change = preview.previewTheoretical(attemptId,
                new BigDecimal("80.000"), new BigDecimal("40.000"));

        assertThat(change.proposedScore()).isEqualByComparingTo("40");
    }

    @Test
    void rejectsInvalidSourceQualitiesBeforeReadingTheAttempt() {
        for (BigDecimal invalid : new BigDecimal[]{new BigDecimal("-0.01"),
                new BigDecimal("100.01"), new BigDecimal("2.001")}) {
            assertThatThrownBy(() -> preview.previewTheoretical(attemptId, invalid, BigDecimal.ONE))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> preview.previewTheoretical(attemptId, BigDecimal.ONE, invalid))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> preview.previewTheoretical(attemptId, null, BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> preview.previewTheoretical(attemptId, BigDecimal.ONE, null))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(attempts);
    }

    @Test
    void rejectsMissingAndIneligibleAttempts() {
        when(attempts.findById(attemptId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> preview.previewTheoretical(attemptId, BigDecimal.ONE, BigDecimal.TEN))
                .hasMessageContaining(attemptId.toString());

        when(attempts.findById(attemptId)).thenReturn(Optional.of(attempt));
        attempt.setStatus(AttemptStatus.STARTED);
        assertThatThrownBy(() -> preview.previewTheoretical(attemptId, BigDecimal.ONE, BigDecimal.TEN))
                .isInstanceOf(AttemptResultConflictException.class);
        attempt.setStatus(AttemptStatus.COMPLETED);
        attempt.setDeletedAt(LocalDateTime.now());
        assertThatThrownBy(() -> preview.previewTheoretical(attemptId, BigDecimal.ONE, BigDecimal.TEN))
                .isInstanceOf(AttemptResultConflictException.class);
        attempt.setDeletedAt(null);
        when(challenges.existsByIdAndType(challengeId, ChallengeType.THEORETICAL)).thenReturn(false);
        assertThatThrownBy(() -> preview.previewTheoretical(attemptId, BigDecimal.ONE, BigDecimal.TEN))
                .isInstanceOf(AttemptResultConflictException.class);
    }

    @Test
    void rejectsMissingResultAndPinnedVersion() {
        when(results.findByAttemptId(attemptId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> preview.previewTheoretical(attemptId, BigDecimal.ONE, BigDecimal.TEN))
                .isInstanceOf(AttemptResultConflictException.class)
                .hasMessageContaining("no academic result");

        when(results.findByAttemptId(attemptId)).thenReturn(Optional.of(result));
        when(versions.findById(versionId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> preview.previewTheoretical(attemptId, BigDecimal.ONE, BigDecimal.TEN))
                .hasMessageContaining("version");
    }

    @Test
    void rejectsEachUnreproducibleAwardComponent() {
        result.setStatus(AcademicResultStatus.FAILED);
        assertBaselineConflict();
        result.setStatus(AcademicResultStatus.PASSED);

        attempt.setCoins(attempt.getCoins().add(BigDecimal.ONE));
        assertBaselineConflict();
        attempt.setCoins(attempt.getCoins().subtract(BigDecimal.ONE));

        attempt.setExperience(attempt.getExperience() + 1);
        assertBaselineConflict();
        attempt.setExperience(attempt.getExperience() - 1);

        result.setScore(null);
        assertBaselineConflict();
        result.setScore(new BigDecimal("80"));

        BigDecimal coinsBefore = attempt.getCoins();
        attempt.setCoins(null);
        assertBaselineConflict();
        attempt.setCoins(coinsBefore);

        Integer experienceBefore = attempt.getExperience();
        attempt.setExperience(null);
        assertBaselineConflict();
        attempt.setExperience(experienceBefore);
    }

    private ChallengeVersionEntity versionOnTwoHundredPointScale(XpSemantics semantics) {
        return ChallengeVersionEntity.builder().id(versionId).challengeId(challengeId)
                .approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM).mandatory(false)
                .maxScore(200).xpSemantics(semantics).build();
    }

    private void storeLegacyBaseline(ChallengeVersionEntity version, BigDecimal quality) {
        ChallengeSettings settings = AcademicVersions.definition(version).settings();
        AttemptOutcomeCalculator.Grade legacy = calculator.grade(attempt, version, settings, quality);
        applyOutcome(calculator.rewards(attempt, version, settings, snapshots.decode(null),
                new AttemptOutcomeCalculator.RewardInput(legacy.effectiveScore(), legacy.verdict(), null,
                        snapshots.decode(null).coinsFor(Boolean.TRUE.equals(attempt.getIsMandatory())),
                        attempt.getCorrectionComplexity())));
    }

    private void storeCorrectedBaseline(ChallengeVersionEntity version, BigDecimal quality) {
        ChallengeSettings settings = AcademicVersions.definition(version).settings();
        applyOutcome(calculator.calculate(attempt, version, settings, snapshots.decode(null), new AttemptOutcomeCalculator.RevisionInput(quality, null,
                snapshots.decode(null).coinsFor(Boolean.TRUE.equals(attempt.getIsMandatory())), List.of())));
    }

    private void applyOutcome(AttemptOutcomeCalculator.Outcome outcome) {
        attempt.setCoins(outcome.coins());
        attempt.setExperience(outcome.experience());
        result = AttemptResultEntity.builder().attemptId(attemptId).score(outcome.effectiveScore())
                .status(outcome.verdict()).build();
        when(results.findByAttemptId(attemptId)).thenReturn(Optional.of(result));
    }

    private void assertBaselineConflict() {
        assertThatThrownBy(() -> preview.previewTheoretical(attemptId, new BigDecimal("80.00"),
                new BigDecimal("40.00"))).isInstanceOf(AttemptResultConflictException.class)
                .hasMessageContaining("Historical grading inputs");
    }

    @Test
    void storedStreakRewardsStillMatchTheBaseline() {
        StreakRewards rewards = new StreakRewards(new StreakCounters(3, 2, 4, 10, 5),
                List.of(new StreakRewards.Claim(StreakRewards.TYPE_DAILY_GOAL, 3, 50, 100)));
        storeStreakRewards(rewards);
        when(streaks.simulate(attempt, AcademicResultStatus.PASSED)).thenReturn(rewards);
        when(progress.previewResultChange(attempt.getOrganizationId(), attempt.getStudentId(), challengeId, attempt.getCourseId(), attemptId,
                new BigDecimal("80"), AcademicResultStatus.PASSED)).thenReturn(
                new ProgressProjectionService.ProgressPreview(ChallengeProgressStatus.COMPLETED,
                        ChallengeProgressStatus.COMPLETED, 1, 1));

        AttemptReevaluationPreviewService.Preview change = preview.previewTheoretical(attemptId,
                new BigDecimal("80.00"), new BigDecimal("80.00"));

        assertThat(change.coinDifference()).isEqualByComparingTo("0");
        assertThat(change.experienceDifference()).isZero();
        assertThat(change.proposedCoins()).isEqualByComparingTo(attempt.getCoins());
    }

    @Test
    void storedDailyStreakBonusStillMatchesTheBaseline() {
        StreakRewards rewards = new StreakRewards(new StreakCounters(2, 5, 4, 10, 5),
                List.of(new StreakRewards.Claim(StreakRewards.TYPE_DAILY_STREAK, 5, 30, 10)));
        storeStreakRewards(rewards);
        when(streaks.simulate(attempt, AcademicResultStatus.PASSED)).thenReturn(rewards);
        when(progress.previewResultChange(attempt.getOrganizationId(), attempt.getStudentId(), challengeId, attempt.getCourseId(), attemptId,
                new BigDecimal("80"), AcademicResultStatus.PASSED)).thenReturn(
                new ProgressProjectionService.ProgressPreview(ChallengeProgressStatus.COMPLETED,
                        ChallengeProgressStatus.COMPLETED, 1, 1));

        AttemptReevaluationPreviewService.Preview change = preview.previewTheoretical(attemptId,
                new BigDecimal("80.00"), new BigDecimal("80.00"));

        assertThat(change.coinDifference()).isEqualByComparingTo("0");
        assertThat(change.experienceDifference()).isZero();
        assertThat(change.proposedExperience()).isEqualTo(attempt.getExperience());
    }

    @Test
    void proposedRewardsDropStreakRewardsAfterAFailingRevision() {
        storeStreakRewards(new StreakRewards(new StreakCounters(3, 2, 4, 10, 5),
                List.of(new StreakRewards.Claim(StreakRewards.TYPE_DAILY_GOAL, 3, 50, 100))));

        AttemptReevaluationPreviewService.Preview change = preview.previewTheoretical(attemptId,
                new BigDecimal("80.00"), new BigDecimal("40.00"));

        assertThat(change.proposedCoins()).isEqualByComparingTo("0");
        assertThat(change.proposedExperience()).isZero();
    }

    @Test
    void storedRewardsWithoutTheirStreakRewardsAreAConflict() {
        when(streaks.storedRewardsOf(attemptId)).thenReturn(Optional.of(new StreakRewards(
                new StreakCounters(3, 2, 4, 10, 5),
                List.of(new StreakRewards.Claim(StreakRewards.TYPE_DAILY_GOAL, 3, 50, 100)))));

        assertThatThrownBy(() -> preview.previewTheoretical(attemptId, new BigDecimal("80.00"),
                new BigDecimal("40.00"))).isInstanceOf(AttemptResultConflictException.class);
    }

    private void storeStreakRewards(StreakRewards rewards) {
        AttemptOutcomeCalculator.Outcome base = calculator.calculate(attempt, version,
                AcademicVersions.definition(version).settings(), parameters, new AttemptOutcomeCalculator.RevisionInput(new BigDecimal("80.00"), null, 50, List.of()));
        AttemptOutcomeCalculator.Outcome withStreaks = calculator.applyStreaks(base, rewards);
        attempt.setCoins(withStreaks.coins());
        attempt.setExperience(withStreaks.experience());
        when(streaks.storedRewardsOf(attemptId)).thenReturn(Optional.of(rewards));
    }
}
