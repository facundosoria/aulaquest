package ar.edu.utn.frc.tup.p4.attempts.service;

import static ar.edu.utn.frc.tup.p4.attempts.fixtures.ReservedItemFixtures.sampleItems;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeSettings;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.LatePolicy;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ScoreRounding;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.XpSemantics;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import ar.edu.utn.frc.tup.p4.shared.domain.model.AttemptRewardParametersSnapshot;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import java.math.BigDecimal;
import java.util.List;
import java.time.LocalDateTime;
import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown;
import ar.edu.utn.frc.tup.p4.attempts.model.StreakCounters;
import ar.edu.utn.frc.tup.p4.attempts.model.StreakRewards;
import ar.edu.utn.frc.tup.p4.attempts.model.ReservedItemSnapshot;
import java.util.UUID;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Reconstructed reward behavior for source-owned grade revisions. */
class AttemptOutcomeCalculatorTest {
    private final AttemptOutcomeCalculator calculator = new AttemptOutcomeCalculator(
            new AttemptRewardRules());
    private final AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
            .category(ChallengeCategory.NORMAL).build();
    private final ChallengeVersionEntity version = ChallengeVersionEntity.builder()
            .approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM).build();
    private final AttemptRewardParametersSnapshot parameters = new AttemptRewardParametersSnapshot(
            Map.of("easy", 100, "medium", 250, "hard", 500), Map.of("low", 10, "medium", 20, "high", 30), 15, 20,
            Map.of("PAR-01", 1, "PAR-02", 1, "PAR-03", 1, "PAR-04", 1, "PAR-05", 1, "PAR-13", 1),
            Map.of("mandatory", 100, "optional", 50), 3, 0L, null, null);

    @Test
    void suppressedRepeatKeepsItsGradeAndCannotRegainRewardsThroughARevision() {
        attempt.setRewardsSuppressed(true);
        attempt.setItemEffects("BOOST_XP,BOOST_COINS");
        attempt.setReservedItemSnapshot(sampleItems("BOOST_XP,BOOST_COINS"));

        var outcome = calculator.calculate(attempt, version, withXp(250), parameters,
                new AttemptOutcomeCalculator.RevisionInput(new BigDecimal("100"),
                        new BigDecimal("100"), 50, List.of()));

        assertThat(outcome.verdict()).isEqualTo(AcademicResultStatus.PASSED);
        assertThat(outcome.effectiveScore()).isEqualByComparingTo("100");
        assertThat(outcome.coins()).isZero();
        assertThat(outcome.experience()).isZero();
        assertThat(outcome.experienceBreakdown()).isEqualTo(ExperienceBreakdown.none());
    }

    @Test
    void usesAccountingFactorsAndExplainsFractionalCoinBonus() {
        attempt.setItemEffects("BOOST_XP,BOOST_COINS");
        attempt.setReservedItemSnapshot(List.of(
                new ReservedItemSnapshot(UUID.randomUUID(), "BOOST_XP", new BigDecimal("1.10")),
                new ReservedItemSnapshot(UUID.randomUUID(), "BOOST_COINS", new BigDecimal("2.75"))));
        var outcome = calculator.rewards(attempt, version, withXp(250), parameters,
                new AttemptOutcomeCalculator.RewardInput(new BigDecimal("70"), AcademicResultStatus.PASSED,
                        null, 51, null));

        assertThat(outcome.coins()).isEqualByComparingTo("140.25");
        assertThat(outcome.experience()).isEqualTo(193);
        assertThat(outcome.experienceBreakdown().modifiers()).hasSize(2);
        var xp = outcome.experienceBreakdown().modifiers().get(0);
        assertThat(xp.multiplier()).isEqualByComparingTo("1.10");
        assertThat(xp.bonusXp()).isEqualTo(18);
        var coins = outcome.experienceBreakdown().modifiers().get(1);
        assertThat(coins.type()).isEqualTo(ExperienceBreakdown.ITEM_COINS_BOOST);
        assertThat(coins.multiplier()).isEqualByComparingTo("2.75");
        assertThat(coins.bonusCoins()).isEqualByComparingTo("89.25");
        assertThat(coins.bonusXp()).isZero();

        var revised = calculator.calculate(attempt, version, withXp(250), parameters,
                new AttemptOutcomeCalculator.RevisionInput(new BigDecimal("80"), null, 51, List.of()));
        assertThat(revised.coins()).isEqualByComparingTo("140.25");
        assertThat(revised.experience()).isEqualTo(220);
    }

    @Test
    void historicalCoinBoostDoesNotBlockAnLlmAttemptThatAwardsNoCoins() {
        attempt.setItemEffects("BOOST_COINS");
        attempt.setCategory(ChallengeCategory.LLM);
        var outcome = calculator.rewards(attempt, version, withXp(250), parameters,
                new AttemptOutcomeCalculator.RewardInput(new BigDecimal("100"), AcademicResultStatus.PASSED,
                        null, 50, null));

        assertThat(outcome.coins()).isZero();
        assertThat(outcome.experience()).isEqualTo(20);
        assertThat(outcome.experienceBreakdown().modifiers()).isEmpty();
    }

    @Test
    void refusesToRecalculateHistoricalBoostsWithoutAccountingFactors() {
        attempt.setItemEffects("BOOST_COINS");
        assertThatThrownBy(() -> calculator.rewards(attempt, version, withXp(250), parameters,
                new AttemptOutcomeCalculator.RewardInput(new BigDecimal("100"), AcademicResultStatus.PASSED,
                        null, 50, null)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Accounting");
    }

    @ParameterizedTest
    @CsvSource({
            "FLAT, 88, 75, 242",
            "MAX_PROPORTIONAL, 88, 75, 242",
            "FLAT, 88, 100, 249",
            "MAX_PROPORTIONAL, 88, 100, 249",
            "FLAT, 100, 100, 250",
            "MAX_PROPORTIONAL, 100, 100, 250",
            "FLAT, 100, 0, 200",
            "MAX_PROPORTIONAL, 100, 0, 200",
            "FLAT, 99.99999999999, 50, 249",
            "MAX_PROPORTIONAL, 99.99999999999, 50, 249"})
    void bothModesShareProportionalAiAndCapRules(XpSemantics semantics, String score,
            String aiScore, int expectedXp) {
        ChallengeVersionEntity pinned = versionWith(semantics);
        AttemptOutcomeCalculator.Outcome outcome = calculator.rewards(attempt, pinned,
                withXp(250), parameters, new AttemptOutcomeCalculator.RewardInput(
                        new BigDecimal(score), AcademicResultStatus.PASSED, new BigDecimal(aiScore), 50, null));

        assertThat(outcome.experience()).isEqualTo(expectedXp);
        assertThat(calculator.experienceMaximum(attempt, pinned, withXp(250), parameters)).isEqualTo(250);
    }

    @Test
    void requiredMinimumVetoPreservesTheRoundedHighScoreAndPreventsRewards() {
        attempt.setRequiredMinimumsMet(false);
        var outcome = calculator.calculate(attempt, version, ChallengeSettings.defaults(),
                parameters, new AttemptOutcomeCalculator.RevisionInput(new BigDecimal("94.90"), null, 50, List.of()));
        assertThat(outcome.effectiveScore()).isEqualByComparingTo("95");
        assertThat(outcome.verdict()).isEqualTo(AcademicResultStatus.FAILED);
        assertThat(outcome.coins()).isZero();
        assertThat(outcome.experience()).isZero();
        var rectified = calculator.calculate(attempt, version, ChallengeSettings.defaults(),
                parameters, new AttemptOutcomeCalculator.RevisionInput(new BigDecimal("99"), null, 50, List.of()));
        assertThat(rectified.effectiveScore()).isEqualByComparingTo("99");
        assertThat(rectified.verdict()).isEqualTo(AcademicResultStatus.FAILED);
    }

    @Test
    void aWaiverTakesTheVerdictFromTheGradeAloneAndKeepsTheThreshold() {
        attempt.setRequiredMinimumsMet(false);
        var waived = calculator.calculate(attempt, version, ChallengeSettings.defaults(), parameters,
                new AttemptOutcomeCalculator.RevisionInput(new BigDecimal("94.90"), null, 50, List.of(), true));
        assertThat(waived.effectiveScore()).isEqualByComparingTo("95");
        assertThat(waived.verdict()).isEqualTo(AcademicResultStatus.PASSED);
        assertThat(waived.experience()).isPositive();
        var low = calculator.calculate(attempt, version, ChallengeSettings.defaults(), parameters,
                new AttemptOutcomeCalculator.RevisionInput(new BigDecimal("10"), null, 50, List.of(), true));
        assertThat(low.verdict()).isEqualTo(AcademicResultStatus.FAILED);
        assertThat(attempt.getRequiredMinimumsMet()).isFalse();
    }

    @Test
    void passingMinimumsDoNotReplaceTheInstitutionalThresholdAndLegacyIsUnchanged() {
        var legacy = calculator.grade(attempt, version, ChallengeSettings.defaults(), new BigDecimal("94.90"));
        attempt.setRequiredMinimumsMet(true);
        assertThat(calculator.grade(attempt, version, ChallengeSettings.defaults(), new BigDecimal("94.90"))).isEqualTo(legacy);
        assertThat(calculator.grade(attempt, version, ChallengeSettings.defaults(), new BigDecimal("40")).verdict())
                .isEqualTo(AcademicResultStatus.FAILED);
    }

    @Test
    void gradingUsesPinnedThresholdAfterChallengeThresholdChanges() {
        ChallengeVersionEntity pinned = ChallengeVersionEntity.builder()
                .approvalThreshold(60).thresholdInclusive(false).difficulty(ChallengeDifficulty.MEDIUM).build();
        ChallengeVersionEntity current = ChallengeVersionEntity.builder()
                .approvalThreshold(50).thresholdInclusive(true).difficulty(ChallengeDifficulty.MEDIUM).build();

        ChallengeSettings settings = ChallengeSettings.defaults();
        assertThat(calculator.grade(attempt, pinned, settings, new BigDecimal("59")).verdict())
                .isEqualTo(AcademicResultStatus.FAILED);
        assertThat(calculator.grade(attempt, pinned, settings, new BigDecimal("60")).verdict())
                .isEqualTo(AcademicResultStatus.PASSED);
        assertThat(calculator.grade(attempt, current, settings, new BigDecimal("59")).verdict())
                .isEqualTo(AcademicResultStatus.PASSED);
    }

    @Test
    void configuredPerformanceFlagsDetermineReconstructedExperience() {
        BigDecimal quality = new BigDecimal("95.00");
        BigDecimal aiUsage = new BigDecimal("100.00");
        ChallengeVersionEntity flatVersion = ChallengeVersionEntity.builder()
                .approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM)
                .xpSemantics(XpSemantics.FLAT).build();

        AttemptOutcomeCalculator.Outcome enabled = calculator.calculate(attempt, flatVersion,
                withFlagsAndXp(true, true, 250), parameters, new AttemptOutcomeCalculator.RevisionInput(quality, aiUsage, 50, List.of()));
        AttemptOutcomeCalculator.Outcome legacy = calculator.calculate(attempt, flatVersion,
                withFlagsAndXp(null, null, 250), parameters, new AttemptOutcomeCalculator.RevisionInput(quality, aiUsage, 50, List.of()));
        AttemptOutcomeCalculator.Outcome disabled = calculator.calculate(attempt, flatVersion,
                withFlagsAndXp(false, false, 250), parameters, new AttemptOutcomeCalculator.RevisionInput(quality, aiUsage, 50, List.of()));

        assertThat(enabled.verdict()).isEqualTo(AcademicResultStatus.PASSED);
        assertThat(enabled.coins()).isEqualByComparingTo("50.00");
        assertThat(legacy).isEqualTo(enabled);
        assertThat(disabled.experience()).isLessThan(enabled.experience());
        assertThat(disabled.effectiveScore()).isEqualByComparingTo(enabled.effectiveScore());
        assertThat(disabled.coins()).isEqualByComparingTo(enabled.coins());
    }

    @Test
    void flatVersionWithoutConfiguredXpScalesTheDifficultyMaximumByTheScore() {
        AttemptOutcomeCalculator.Outcome passed = calculator.calculate(attempt, version,
                ChallengeSettings.defaults(), parameters, new AttemptOutcomeCalculator.RevisionInput(new BigDecimal("88"), null, 50, List.of()));
        AttemptOutcomeCalculator.Outcome failed = calculator.calculate(attempt, version,
                ChallengeSettings.defaults(), parameters, new AttemptOutcomeCalculator.RevisionInput(new BigDecimal("55"), null, 50, List.of()));

        assertThat(passed.verdict()).isEqualTo(AcademicResultStatus.PASSED);
        assertThat(passed.experience()).isEqualTo(220);
        assertThat(failed.verdict()).isEqualTo(AcademicResultStatus.FAILED);
        assertThat(failed.experience()).isZero();
    }

    @Test
    void flatVersionWithoutConfiguredXpKeepsScalingOnTheConfiguredScoreScale() {
        ChallengeVersionEntity scaled = ChallengeVersionEntity.builder()
                .approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM).maxScore(200).build();

        AttemptOutcomeCalculator.Outcome outcome = calculator.calculate(attempt, scaled,
                withXpAndMaxScore(null, 200), parameters, new AttemptOutcomeCalculator.RevisionInput(new BigDecimal("80"), null, 50, List.of()));

        assertThat(outcome.effectiveScore()).isEqualByComparingTo("160");
        assertThat(outcome.experience()).isEqualTo(200);
    }

    @Test
    void flatVersionAppliesAiButNotQualityOrTimeAdjustments() {
        ChallengeVersionEntity timed = ChallengeVersionEntity.builder()
                .approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM).timeLimitMinutes(20).build();
        AttemptEntity fastAttempt = AttemptEntity.builder()
                .category(ChallengeCategory.NORMAL).resolutionDurationSeconds(1L).build();

        AttemptOutcomeCalculator.Outcome withAdjustments = calculator.rewards(fastAttempt, timed,
                withFlags(true, true), parameters,
                new AttemptOutcomeCalculator.RewardInput(new BigDecimal("88"), AcademicResultStatus.PASSED,
                        new BigDecimal("100"), 50, null));
        AttemptOutcomeCalculator.Outcome withoutAdjustments = calculator.rewards(fastAttempt, timed,
                withFlags(false, false), parameters,
                new AttemptOutcomeCalculator.RewardInput(new BigDecimal("88"), AcademicResultStatus.PASSED,
                        new BigDecimal("100"), 50, null));

        assertThat(withAdjustments.experience()).isEqualTo(249);
        assertThat(withoutAdjustments.experience()).isEqualTo(220);
    }

    @Test
    void flatVersionWithoutConfiguredXpScalesTheComplexityMaximumForLlmAttempts() {
        AttemptEntity llmAttempt = AttemptEntity.builder().category(ChallengeCategory.LLM).build();
        ChallengeVersionEntity highComplexity = ChallengeVersionEntity.builder()
                .approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM).llmComplexity("high").build();

        AttemptOutcomeCalculator.Outcome outcome = calculator.calculate(llmAttempt, highComplexity,
                AcademicVersions.definition(highComplexity).settings(), parameters, new AttemptOutcomeCalculator.RevisionInput(new BigDecimal("80"), null, 50, List.of()));

        assertThat(outcome.experience()).isEqualTo(24);
    }

    @Test
    void recoveryAttemptNeverEarnsScoreScaledExperience() {
        AttemptEntity recovery = AttemptEntity.builder().category(ChallengeCategory.RECOVERY).build();

        AttemptOutcomeCalculator.Outcome outcome = calculator.calculate(recovery, version,
                ChallengeSettings.defaults(), parameters, new AttemptOutcomeCalculator.RevisionInput(new BigDecimal("100"), null, 50, List.of()));

        assertThat(outcome.experience()).isZero();
        assertThat(outcome.coins()).isEqualByComparingTo("0.00");
    }

    @Test
    void legacyVersionWithoutMarkerUsesDifficultyInsteadOfConfiguredXp() {
        ChallengeVersionEntity legacy = ChallengeVersionEntity.builder()
                .approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM).xp(200)
                .qualityVariationEnabled(false).aiAdjustmentEnabled(false).build();

        AttemptOutcomeCalculator.Outcome outcome = calculator.rewards(attempt, legacy,
                AcademicVersions.definition(legacy).settings(), parameters,
                new AttemptOutcomeCalculator.RewardInput(new BigDecimal("50"), AcademicResultStatus.PASSED,
                        null, 50, null));

        assertThat(outcome.experience()).isEqualTo(125);
        assertThat(calculator.experienceMaximum(attempt, legacy,
                AcademicVersions.definition(legacy).settings(), parameters)).isEqualTo(250);
    }

    @Test
    void experienceMaximumAndRewardsHonorAttemptNodeDifficulty() {
        ChallengeVersionEntity basicVersion = ChallengeVersionEntity.builder()
                .approvalThreshold(60).difficulty(ChallengeDifficulty.BASIC).maxScore(100).build();
        AttemptEntity withNodeOverride = AttemptEntity.builder()
                .category(ChallengeCategory.NORMAL)
                .nodeDifficulty("hard")
                .build();

        // Without xp configured, nodeDifficulty "hard" yields 500 instead of BASIC's 100
        int maximum = calculator.experienceMaximum(withNodeOverride, basicVersion,
                AcademicVersions.definition(basicVersion).settings(), parameters);
        assertThat(maximum).isEqualTo(500);

        AttemptOutcomeCalculator.Outcome outcome = calculator.rewards(withNodeOverride, basicVersion,
                AcademicVersions.definition(basicVersion).settings(), parameters,
                new AttemptOutcomeCalculator.RewardInput(new BigDecimal("100"), AcademicResultStatus.PASSED,
                        null, 50, null));
        assertThat(outcome.experience()).isEqualTo(500);
    }

    @Test
    void maxProportionalVersionCapsAiAndItemsBelowMaximumForANonPerfectGrade() {
        ChallengeVersionEntity proportional = ChallengeVersionEntity.builder()
                .approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM)
                .xp(200).xpSemantics(XpSemantics.MAX_PROPORTIONAL).maxScore(100)
                .qualityVariationEnabled(true).aiAdjustmentEnabled(true).timeLimitMinutes(20).build();
        AttemptEntity fastAttempt = AttemptEntity.builder()
                .category(ChallengeCategory.NORMAL).resolutionDurationSeconds(1L)
                .itemEffects("BOOST_XP").reservedItemSnapshot(sampleItems("BOOST_XP")).build();

        AttemptOutcomeCalculator.Outcome outcome = calculator.rewards(fastAttempt, proportional,
                AcademicVersions.definition(proportional).settings(), parameters,
                new AttemptOutcomeCalculator.RewardInput(new BigDecimal("81"), AcademicResultStatus.PASSED,
                        new BigDecimal("100"), 50, null));

        assertThat(outcome.experience()).isEqualTo(199);
    }

    @Test
    void maxProportionalVersionConvertsChallengeScaleToRubricPercentageForExperience() {
        ChallengeVersionEntity proportional = ChallengeVersionEntity.builder()
                .approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM)
                .xp(200).xpSemantics(XpSemantics.MAX_PROPORTIONAL).maxScore(1000)
                .qualityVariationEnabled(false).aiAdjustmentEnabled(false).build();

        AttemptOutcomeCalculator.Outcome outcome = calculator.rewards(attempt, proportional,
                AcademicVersions.definition(proportional).settings(), parameters,
                new AttemptOutcomeCalculator.RewardInput(new BigDecimal("800"), AcademicResultStatus.PASSED,
                        null, 50, null));

        assertThat(outcome.experience()).isEqualTo(160);
    }

    @Test
    void maxProportionalVersionUsesTheRoundedEffectiveScore() {
        ChallengeVersionEntity proportional = ChallengeVersionEntity.builder()
                .approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM)
                .xp(200).xpSemantics(XpSemantics.MAX_PROPORTIONAL).maxScore(100)
                .scoreRounding(ScoreRounding.DOWN).build();

        AttemptOutcomeCalculator.Outcome outcome = calculator.calculate(attempt, proportional,
                AcademicVersions.definition(proportional).settings(), parameters, new AttemptOutcomeCalculator.RevisionInput(
                new BigDecimal("80.9"), null, 50, List.of()));

        assertThat(outcome.effectiveScore()).isEqualByComparingTo("80");
        assertThat(outcome.experience()).isEqualTo(160);
    }

    @Test
    void maxProportionalVersionUsesTheLatePenalizedChallengeScoreForVerdictAndExperience() {
        LocalDateTime deadline = LocalDateTime.of(2026, 10, 20, 12, 0);
        AttemptEntity lateAttempt = AttemptEntity.builder()
                .category(ChallengeCategory.NORMAL)
                .expiresAt(deadline)
                .submittedAt(deadline.plusMinutes(1))
                .build();
        ChallengeVersionEntity proportional = ChallengeVersionEntity.builder()
                .approvalThreshold(600).difficulty(ChallengeDifficulty.MEDIUM)
                .xp(200).xpSemantics(XpSemantics.MAX_PROPORTIONAL).maxScore(1000)
                .build();

        AttemptOutcomeCalculator.Outcome outcome = calculator.calculate(lateAttempt, proportional,
                withLatePenalty(1000, 25, 200), parameters, new AttemptOutcomeCalculator.RevisionInput(new BigDecimal("100.00"), null, 50, List.of()));

        assertThat(outcome.effectiveScore()).isEqualByComparingTo("750");
        assertThat(outcome.verdict()).isEqualTo(AcademicResultStatus.PASSED);
        assertThat(outcome.experience()).isEqualTo(150);
    }

    @Test
    void maxProportionalVersionAppliesItemEffectsAfterTheRoundedBaseExperience() {
        ChallengeVersionEntity proportional = ChallengeVersionEntity.builder()
                .approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM)
                .xp(10).xpSemantics(XpSemantics.MAX_PROPORTIONAL).maxScore(100)
                .build();
        AttemptEntity itemAttempt = AttemptEntity.builder()
                .category(ChallengeCategory.NORMAL)
                .itemEffects("BOOST_XP").reservedItemSnapshot(sampleItems("BOOST_XP")).build();

        AttemptOutcomeCalculator.Outcome outcome = calculator.rewards(itemAttempt, proportional,
                AcademicVersions.definition(proportional).settings(), parameters,
                new AttemptOutcomeCalculator.RewardInput(new BigDecimal("25"), AcademicResultStatus.PASSED,
                        null, 50, null));

        // 10 * 25% = 2.5 -> rounded base 3, then BOOST_XP 1.5x -> 4.5 -> 5.
        // Applying the item before the base rounding would yield 4 instead.
        assertThat(outcome.experience()).isEqualTo(5);
    }

    @Test
    void maxProportionalVersionRejectsAPassedAttemptWithoutConfiguredExperience() {
        ChallengeVersionEntity proportional = ChallengeVersionEntity.builder()
                .approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM)
                .xpSemantics(XpSemantics.MAX_PROPORTIONAL).maxScore(100).build();

        assertThatThrownBy(() -> calculator.rewards(attempt, proportional,
                AcademicVersions.definition(proportional).settings(), parameters,
                new AttemptOutcomeCalculator.RewardInput(new BigDecimal("80"), AcademicResultStatus.PASSED,
                        null, 50, null)))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("MAX_PROPORTIONAL requires");
    }

    @Test
    void missingSourceQualityCannotBeReconstructed() {
        assertThatThrownBy(() -> calculator.calculate(attempt, version, ChallengeSettings.defaults(),
                parameters, new AttemptOutcomeCalculator.RevisionInput(null, null, 50, List.of()))).isInstanceOf(NullPointerException.class)
                .hasMessage("sourceQuality");
    }

    @Test
    void legacyFirstCorrectionWithoutScoreKeepsTheExistingZeroGrade() {
        AttemptOutcomeCalculator.Grade grade = calculator.grade(attempt, version,
                ChallengeSettings.defaults(), null);

        assertThat(grade.effectiveScore()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(grade.verdict()).isEqualTo(AcademicResultStatus.FAILED);
        assertThat(grade.latePenaltyApplied()).isFalse();
    }

    @Test
    void appliesLatePenaltyFromTheAttemptTimerAndLateFlag() {
        LocalDateTime deadline = LocalDateTime.of(2026, 10, 20, 12, 0);
        attempt.setExpiresAt(deadline);
        attempt.setSubmittedAt(deadline.plusMinutes(1));
        ChallengeSettings settings = withLatePenalty();

        AttemptOutcomeCalculator.Grade afterTimer = calculator.grade(attempt, version,
                settings, new BigDecimal("80"));
        assertThat(afterTimer.effectiveScore()).isEqualByComparingTo("60");
        assertThat(afterTimer.latePenaltyApplied()).isTrue();

        attempt.setSubmittedAt(deadline.minusMinutes(1));
        attempt.setIsLate(true);
        AttemptOutcomeCalculator.Grade flagged = calculator.grade(attempt, version,
                settings, new BigDecimal("80"));
        assertThat(flagged.effectiveScore()).isEqualByComparingTo("60");
        assertThat(flagged.latePenaltyApplied()).isTrue();

        AttemptOutcomeCalculator.Grade zeroLate = calculator.grade(attempt, version,
                settings, BigDecimal.ZERO);
        assertThat(zeroLate.effectiveScore()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(zeroLate.latePenaltyApplied()).isFalse();
    }

    @Test
    void roundsPartialScoreWithoutApplyingLatePolicy() {
        assertThat(calculator.roundedPartialScore(new BigDecimal("75.49"), ChallengeSettings.defaults()))
                .isEqualByComparingTo("75");
        assertThat(calculator.roundedPartialScore(new BigDecimal("75.49"), null))
                .isEqualByComparingTo("75");
    }

    @Test
    void proportionalVersionScalesTheConfiguredMaximumByTheScore() {
        ChallengeVersionEntity proportional = versionWith(XpSemantics.MAX_PROPORTIONAL);

        AttemptOutcomeCalculator.Outcome passed = calculator.calculate(attempt, proportional,
                withXp(200), parameters, new AttemptOutcomeCalculator.RevisionInput(new BigDecimal("80"), null, 50, List.of()));
        AttemptOutcomeCalculator.Outcome failed = calculator.calculate(attempt, proportional,
                withXp(200), parameters, new AttemptOutcomeCalculator.RevisionInput(new BigDecimal("55"), null, 50, List.of()));

        assertThat(passed.verdict()).isEqualTo(AcademicResultStatus.PASSED);
        assertThat(passed.experience()).isEqualTo(160);
        assertThat(failed.verdict()).isEqualTo(AcademicResultStatus.FAILED);
        assertThat(failed.experience()).isZero();
    }

    @Test
    void versionsWithoutTheMarkerUseTheFrozenDifficultyMaximum() {
        AttemptOutcomeCalculator.Outcome historical = calculator.calculate(attempt, version,
                withXp(200), parameters, new AttemptOutcomeCalculator.RevisionInput(new BigDecimal("80"), null, 50, List.of()));
        AttemptOutcomeCalculator.Outcome flat = calculator.calculate(attempt, versionWith(XpSemantics.FLAT),
                withXp(200), parameters, new AttemptOutcomeCalculator.RevisionInput(new BigDecimal("80"), null, 50, List.of()));
        AttemptOutcomeCalculator.Outcome proportional = calculator.calculate(attempt,
                versionWith(XpSemantics.MAX_PROPORTIONAL), withXp(200), parameters, new AttemptOutcomeCalculator.RevisionInput(new BigDecimal("80"), null, 50, List.of()));

        assertThat(historical).isEqualTo(flat);
        assertThat(historical.experience()).isEqualTo(200);
        assertThat(proportional.experience()).isEqualTo(160);
    }

    @Test
    void proportionalVersionFallsBackToTheHundredPointRubricScaleWhenMaxScoreIsMissingOrNonPositive() {
        ChallengeVersionEntity proportional = versionWith(XpSemantics.MAX_PROPORTIONAL);

        AttemptOutcomeCalculator.Outcome missing = calculator.calculate(attempt, proportional,
                withXpAndMaxScore(200, null), parameters, new AttemptOutcomeCalculator.RevisionInput(new BigDecimal("80"), null, 50, List.of()));
        AttemptOutcomeCalculator.Outcome nonPositive = calculator.calculate(attempt, proportional,
                withXpAndMaxScore(200, 0), parameters, new AttemptOutcomeCalculator.RevisionInput(new BigDecimal("80"), null, 50, List.of()));

        assertThat(missing.experience()).isEqualTo(160);
        assertThat(nonPositive.experience()).isEqualTo(160);
    }

    @Test
    void reconstructsTheSameChallengeScoreForEveryRewardSemantics() {
        AttemptOutcomeCalculator.Outcome flat = calculator.calculate(attempt, versionWith(XpSemantics.FLAT),
                withXpAndMaxScore(200, 200), parameters, new AttemptOutcomeCalculator.RevisionInput(new BigDecimal("86.00"), null, 50, List.of()));
        AttemptOutcomeCalculator.Outcome proportional = calculator.calculate(attempt,
                versionWith(XpSemantics.MAX_PROPORTIONAL), withXpAndMaxScore(200, 200), parameters, new AttemptOutcomeCalculator.RevisionInput(
                new BigDecimal("86.00"), null, 50, List.of()));

        assertThat(flat.effectiveScore()).isEqualByComparingTo("172");
        assertThat(flat.verdict()).isEqualTo(AcademicResultStatus.PASSED);
        assertThat(proportional.effectiveScore()).isEqualByComparingTo("172");
    }

    @Test
    void versionWithoutMarkerNormalizesTheSourceGradeOntoTheChallengeScale() {
        AttemptOutcomeCalculator.Outcome outcome = calculator.calculate(attempt, version,
                withXpAndMaxScore(200, 200), parameters, new AttemptOutcomeCalculator.RevisionInput(new BigDecimal("86.00"), null, 50, List.of()));

        assertThat(outcome.effectiveScore()).isEqualByComparingTo("172");
        assertThat(outcome.verdict()).isEqualTo(AcademicResultStatus.PASSED);
    }

    @Test
    void hundredPointScaleKeepsTheSourceGrade() {
        AttemptOutcomeCalculator.Outcome outcome = calculator.calculate(attempt, versionWith(null),
                withXpAndMaxScore(200, 100), parameters, new AttemptOutcomeCalculator.RevisionInput(new BigDecimal("86.00"), null, 50, List.of()));

        assertThat(outcome.effectiveScore()).isEqualByComparingTo("86");
    }

    @Test
    void mapsAutomaticSourceGradesOnlyWhenBothInputsAreAvailable() {
        assertThat(calculator.challengeScoreFromRubricPercentage(null, withXpAndMaxScore(200, 200))).isNull();
        assertThat(calculator.challengeScoreFromRubricPercentage(new BigDecimal("86.00"), null))
                .isEqualByComparingTo("86");
        assertThat(calculator.challengeScoreFromRubricPercentage(new BigDecimal("86.00"), withXpAndMaxScore(200, 200)))
                .isEqualByComparingTo("172");
    }

    @Test
    void flatExperienceUsesTheSameQualityBandOnEveryChallengeScale() {
        AttemptOutcomeCalculator.Outcome hundredPoint = calculator.calculate(attempt, version,
                withXpAndMaxScore(200, 100), parameters, new AttemptOutcomeCalculator.RevisionInput(new BigDecimal("86.00"), null, 50, List.of()));
        AttemptOutcomeCalculator.Outcome twoHundredPoint = calculator.calculate(attempt, version,
                withXpAndMaxScore(200, 200), parameters, new AttemptOutcomeCalculator.RevisionInput(new BigDecimal("86.00"), null, 50, List.of()));

        assertThat(hundredPoint.effectiveScore()).isEqualByComparingTo("86");
        assertThat(twoHundredPoint.effectiveScore()).isEqualByComparingTo("172");
        assertThat(hundredPoint.verdict()).isEqualTo(AcademicResultStatus.PASSED);
        assertThat(twoHundredPoint.verdict()).isEqualTo(AcademicResultStatus.PASSED);
        assertThat(twoHundredPoint.experience()).isEqualTo(hundredPoint.experience());
    }

    @ParameterizedTest
    @CsvSource({"55.00, 6, PASSED", "50.00, 5, FAILED"})
    void convertedAndRoundedGradesUseTheMinimumOnTheChallengeScale(String source, String expectedScore,
            AcademicResultStatus expectedVerdict) {
        ChallengeVersionEntity tenPoint = ChallengeVersionEntity.builder()
                .approvalThreshold(6).difficulty(ChallengeDifficulty.MEDIUM).build();

        AttemptOutcomeCalculator.Outcome outcome = calculator.calculate(attempt, tenPoint,
                withXpAndMaxScore(null, 10), parameters,
                new AttemptOutcomeCalculator.RevisionInput(new BigDecimal(source), null, 50, List.of()));

        assertThat(outcome.effectiveScore()).isEqualByComparingTo(expectedScore);
        assertThat(outcome.verdict()).isEqualTo(expectedVerdict);
    }

    private ChallengeSettings withXpAndMaxScore(Integer xp, Integer maxScore) {
        ChallengeSettings defaults = ChallengeSettings.defaults();
        return new ChallengeSettings(defaults.latePolicy(), defaults.latePenaltyPercent(),
                defaults.timeLimitMinutes(), defaults.onTimeLimit(), defaults.cooldownMinutes(),
                defaults.gradingMode(), maxScore, defaults.thresholdInclusive(),
                defaults.scoreRounding(), defaults.countedAttempt(),
                defaults.coins(), xp, defaults.qualityVariationEnabled(),
                defaults.aiAdjustmentEnabled(), defaults.itemsAllowed(), defaults.allowedItemEffects(),
                defaults.maxItemsPerAttempt(), defaults.llmAllowed(), defaults.llmComplexity(),
                null,
                defaults.resultsVisibility(), defaults.correctionRelease());
    }

    private ChallengeVersionEntity versionWith(XpSemantics semantics) {
        return ChallengeVersionEntity.builder().approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM)
                .xpSemantics(semantics).build();
    }

    private ChallengeSettings withXp(Integer xp) {
        ChallengeSettings defaults = ChallengeSettings.defaults();
        return new ChallengeSettings(defaults.latePolicy(), defaults.latePenaltyPercent(),
                defaults.timeLimitMinutes(), defaults.onTimeLimit(), defaults.cooldownMinutes(),
                defaults.gradingMode(), defaults.maxScore(), defaults.thresholdInclusive(),
                defaults.scoreRounding(), defaults.countedAttempt(),
                defaults.coins(), xp, defaults.qualityVariationEnabled(),
                defaults.aiAdjustmentEnabled(), defaults.itemsAllowed(), defaults.allowedItemEffects(),
                defaults.maxItemsPerAttempt(), defaults.llmAllowed(), defaults.llmComplexity(),
                null,
                defaults.resultsVisibility(), defaults.correctionRelease());
    }

    private ChallengeSettings withLatePenalty() {
        return withLatePenalty(ChallengeSettings.DEFAULT_MAX_SCORE, 25, null);
    }

    private ChallengeSettings withLatePenalty(int maxScore, int penaltyPercent, Integer xp) {
        ChallengeSettings defaults = ChallengeSettings.defaults();
        return new ChallengeSettings(LatePolicy.ACCEPT_WITH_PENALTY, penaltyPercent,
                defaults.timeLimitMinutes(), defaults.onTimeLimit(), defaults.cooldownMinutes(),
                defaults.gradingMode(), maxScore, defaults.thresholdInclusive(),
                defaults.scoreRounding(), defaults.countedAttempt(),
                defaults.coins(), xp, defaults.qualityVariationEnabled(),
                defaults.aiAdjustmentEnabled(), defaults.itemsAllowed(), defaults.allowedItemEffects(),
                defaults.maxItemsPerAttempt(), defaults.llmAllowed(), defaults.llmComplexity(),
                null,
                defaults.resultsVisibility(), defaults.correctionRelease());
    }

    private ChallengeSettings withFlagsAndXp(Boolean qualityEnabled, Boolean aiEnabled, Integer xp) {
        ChallengeSettings defaults = ChallengeSettings.defaults();
        return new ChallengeSettings(defaults.latePolicy(), defaults.latePenaltyPercent(),
                defaults.timeLimitMinutes(), defaults.onTimeLimit(), defaults.cooldownMinutes(),
                defaults.gradingMode(), defaults.maxScore(), defaults.thresholdInclusive(),
                defaults.scoreRounding(), defaults.countedAttempt(),
                defaults.coins(), xp, qualityEnabled, aiEnabled,
                defaults.itemsAllowed(), defaults.allowedItemEffects(), defaults.maxItemsPerAttempt(),
                defaults.llmAllowed(), defaults.llmComplexity(), null, defaults.resultsVisibility(),
                defaults.correctionRelease());
    }

    private ChallengeSettings withFlags(Boolean qualityEnabled, Boolean aiEnabled) {
        ChallengeSettings defaults = ChallengeSettings.defaults();
        return new ChallengeSettings(defaults.latePolicy(), defaults.latePenaltyPercent(),
                defaults.timeLimitMinutes(), defaults.onTimeLimit(), defaults.cooldownMinutes(),
                defaults.gradingMode(), defaults.maxScore(), defaults.thresholdInclusive(),
                defaults.scoreRounding(), defaults.countedAttempt(),
                defaults.coins(), defaults.xp(), qualityEnabled, aiEnabled,
                defaults.itemsAllowed(), defaults.allowedItemEffects(), defaults.maxItemsPerAttempt(),
                defaults.llmAllowed(), defaults.llmComplexity(), null, defaults.resultsVisibility(),
                defaults.correctionRelease());
    }

    @Test
    void applyStreaksMaintainsExactModifierOrdering() {
        AttemptOutcomeCalculator.Outcome baseOutcome = new AttemptOutcomeCalculator.Outcome(
                new BigDecimal("80.00"),
                AcademicResultStatus.PASSED,
                new BigDecimal("10.00"),
                210,
                new ExperienceBreakdown(
                        210,
                        List.of(new ExperienceBreakdown.Row("base", new BigDecimal("200.00"))),
                        List.of(
                                new ExperienceBreakdown.Modifier(ExperienceBreakdown.AI_ADJUSTMENT, new BigDecimal("80"), null, null, 10),
                                new ExperienceBreakdown.Modifier(ExperienceBreakdown.CAP, null, null, null, -5),
                                new ExperienceBreakdown.Modifier(ExperienceBreakdown.ITEM_XP_BOOST, null, "BOOST_XP", new BigDecimal("1.1"), 5)
                        )
                )
        );

        StreakRewards rewards = new StreakRewards(
                new StreakCounters(3, 7, 4, 10, 5),
                List.of(
                        new StreakRewards.Claim(StreakRewards.TYPE_DAILY_GOAL, 3, 20, 5),
                        new StreakRewards.Claim(StreakRewards.TYPE_DAILY_STREAK, 7, 30, 10),
                        new StreakRewards.Claim(StreakRewards.TYPE_CHALLENGE_STREAK, 4, 15, 3)
                )
        );

        AttemptOutcomeCalculator.Outcome result = calculator.applyStreaks(baseOutcome, rewards);

        assertThat(result).isNotNull();
        List<ExperienceBreakdown.Modifier> modifiers = result.experienceBreakdown().modifiers();
        List<String> types = modifiers.stream().map(ExperienceBreakdown.Modifier::type).toList();
        assertThat(types).containsExactly(
                ExperienceBreakdown.AI_ADJUSTMENT,
                ExperienceBreakdown.CAP,
                ExperienceBreakdown.ITEM_XP_BOOST,
                ExperienceBreakdown.DAILY_STREAK_BOOST,
                ExperienceBreakdown.CHALLENGE_STREAK_BOOST,
                ExperienceBreakdown.DAILY_GOAL,
                ExperienceBreakdown.DAILY_STREAK,
                ExperienceBreakdown.CHALLENGE_STREAK
        );
    }

    @Test
    void applyStreaksCalculatesTwoSeparatelyRoundedBoostsOverPostItemXp() {
        AttemptOutcomeCalculator.Outcome baseOutcome = new AttemptOutcomeCalculator.Outcome(
                new BigDecimal("80.00"),
                AcademicResultStatus.PASSED,
                new BigDecimal("10.00"),
                210,
                new ExperienceBreakdown(
                        210,
                        List.of(new ExperienceBreakdown.Row("base", new BigDecimal("210.00"))),
                        List.of()
                )
        );

        StreakRewards rewards = new StreakRewards(
                new StreakCounters(2, 5, 3, 7, 7),
                List.of(
                        new StreakRewards.Claim(StreakRewards.TYPE_DAILY_GOAL, 2, 20, 5),
                        new StreakRewards.Claim(StreakRewards.TYPE_DAILY_STREAK, 5, 10, 2),
                        new StreakRewards.Claim(StreakRewards.TYPE_CHALLENGE_STREAK, 3, 5, 1)
                )
        );

        AttemptOutcomeCalculator.Outcome result = calculator.applyStreaks(baseOutcome, rewards);

        assertThat(result.experience()).isEqualTo(275);
        assertThat(result.coins()).isEqualByComparingTo("18.00");
        assertThat(result.experienceBreakdown().total()).isEqualTo(275);
        assertThat(result.experienceBreakdown().totalCoinsAwarded()).isEqualByComparingTo("18.00");
        assertThat(sum(result.experienceBreakdown())).isEqualTo(275);

        ExperienceBreakdown.Modifier dailyBoost = result.experienceBreakdown().modifiers().get(0);
        assertThat(dailyBoost.type()).isEqualTo(ExperienceBreakdown.DAILY_STREAK_BOOST);
        assertThat(dailyBoost.bonusXp()).isEqualTo(15);
        assertThat(dailyBoost.boostPercent()).isEqualTo(7);
        assertThat(dailyBoost.streakLength()).isEqualTo(5);

        ExperienceBreakdown.Modifier challengeBoost = result.experienceBreakdown().modifiers().get(1);
        assertThat(challengeBoost.type()).isEqualTo(ExperienceBreakdown.CHALLENGE_STREAK_BOOST);
        assertThat(challengeBoost.bonusXp()).isEqualTo(15);
        assertThat(challengeBoost.boostPercent()).isEqualTo(7);
        assertThat(challengeBoost.streakLength()).isEqualTo(3);
    }

    @Test
    void applyStreaksLetsBothBoostsExceedTheChallengeExperienceCap() {
        AttemptOutcomeCalculator.Outcome cappedBase = new AttemptOutcomeCalculator.Outcome(
                new BigDecimal("100.00"),
                AcademicResultStatus.PASSED,
                new BigDecimal("10.00"),
                250,
                new ExperienceBreakdown(
                        250,
                        List.of(new ExperienceBreakdown.Row("base", new BigDecimal("250.00"))),
                        List.of()
                )
        );
        StreakRewards rewards = new StreakRewards(
                new StreakCounters(3, 30, 20, 30, 20),
                List.of()
        );

        AttemptOutcomeCalculator.Outcome result = calculator.applyStreaks(cappedBase, rewards);

        assertThat(result.experience()).isEqualTo(375);
        assertThat(result.experienceBreakdown().modifiers())
                .extracting(ExperienceBreakdown.Modifier::bonusXp)
                .containsExactly(75, 50);
    }

    @Test
    void applyStreaksKeepsTheBreakdownIdentityForADailyStreakBonus() {
        AttemptOutcomeCalculator.Outcome baseOutcome = new AttemptOutcomeCalculator.Outcome(
                new BigDecimal("80.00"),
                AcademicResultStatus.PASSED,
                new BigDecimal("10.00"),
                200,
                new ExperienceBreakdown(
                        200,
                        List.of(new ExperienceBreakdown.Row("base", new BigDecimal("200.00"))),
                        List.of()
                )
        );
        StreakRewards rewards = new StreakRewards(
                new StreakCounters(2, 4, 3, 0, 0),
                List.of(new StreakRewards.Claim(StreakRewards.TYPE_DAILY_STREAK, 4, 30, 10))
        );

        AttemptOutcomeCalculator.Outcome result = calculator.applyStreaks(baseOutcome, rewards);

        assertThat(result.experience()).isEqualTo(230);
        assertThat(result.experienceBreakdown().modifiers())
                .extracting(ExperienceBreakdown.Modifier::type)
                .containsExactly(ExperienceBreakdown.DAILY_STREAK);
        assertThat(sum(result.experienceBreakdown())).isEqualTo(230);
    }

    @Test
    void revisionMinimumsOverrideReplacesOriginalAttemptVetoWithoutMutatingAttempt() {
        attempt.setRequiredMinimumsMet(Boolean.FALSE);

        var passedByRevision = calculator.calculate(attempt, version, ChallengeSettings.defaults(), parameters,
                new AttemptOutcomeCalculator.RevisionInput(
                        new BigDecimal("80.00"), null, 50, List.of(), false, Boolean.TRUE));
        assertThat(passedByRevision.verdict()).isEqualTo(AcademicResultStatus.PASSED);
        assertThat(passedByRevision.experience()).isPositive();
        assertThat(attempt.getRequiredMinimumsMet()).isFalse();

        var keptOriginalVeto = calculator.calculate(attempt, version, ChallengeSettings.defaults(), parameters,
                new AttemptOutcomeCalculator.RevisionInput(
                        new BigDecimal("80.00"), null, 50, List.of(), false, null));
        assertThat(keptOriginalVeto.verdict()).isEqualTo(AcademicResultStatus.FAILED);

        attempt.setRequiredMinimumsMet(Boolean.TRUE);
        var failedByRevision = calculator.calculate(attempt, version, ChallengeSettings.defaults(), parameters,
                new AttemptOutcomeCalculator.RevisionInput(
                        new BigDecimal("80.00"), null, 50, List.of(), false, Boolean.FALSE));
        assertThat(failedByRevision.verdict()).isEqualTo(AcademicResultStatus.FAILED);

        var waivedStillWins = calculator.calculate(attempt, version, ChallengeSettings.defaults(), parameters,
                new AttemptOutcomeCalculator.RevisionInput(
                        new BigDecimal("80.00"), null, 50, List.of(), true, Boolean.FALSE));
        assertThat(waivedStillWins.verdict()).isEqualTo(AcademicResultStatus.PASSED);
    }

    private static int sum(ExperienceBreakdown breakdown) {
        BigDecimal rows = breakdown.rows().stream()
                .map(ExperienceBreakdown.Row::xpAwarded)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal modifiers = breakdown.modifiers().stream()
                .map(modifier -> BigDecimal.valueOf(modifier.bonusXp()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return rows.add(modifiers).intValueExact();
    }
}