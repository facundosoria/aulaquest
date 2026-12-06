package ar.edu.utn.frc.tup.p4.attempts;

import static ar.edu.utn.frc.tup.p4.attempts.fixtures.ReservedItemFixtures.sampleItem;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ScoreRounding;
import ar.edu.utn.frc.tup.p4.shared.domain.model.AttemptRewardParametersSnapshot;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.ExperienceAdjustment;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.ExperienceGrade;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.ExperienceInput;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.PenaltyHistory;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.RetryPenaltyPolicy;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.Xp;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptRewardRules;
import ar.edu.utn.frc.tup.p4.attempts.service.experience.ExperienceEngine;
import ar.edu.utn.frc.tup.p4.attempts.service.experience.ExperienceItems;
import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeSettings;
import ar.edu.utn.frc.tup.p4.attempts.model.ItemEffect;
import ar.edu.utn.frc.tup.p4.attempts.model.ReservedItemSnapshot;
import ar.edu.utn.frc.tup.p4.attempts.model.LlmComplexity;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Pure parity tests for category reward rules. */
class AttemptRewardRulesTest {
    private final AttemptRewardRules rules = new AttemptRewardRules();

    @Test
    void computesCompatibilityCoinsSeparatelyFromXpAndRecoveryLifeRewards() {
        assertThat(rules.coins(AcademicResultStatus.PASSED, 50, ChallengeCategory.NORMAL, List.of()))
                .isEqualByComparingTo("50.00");
        assertThat(rules.coins(AcademicResultStatus.FAILED, 50, ChallengeCategory.NORMAL, List.of()))
                .isEqualByComparingTo("0.00");
        assertThat(rules.coins(AcademicResultStatus.PASSED, 100, ChallengeCategory.RECOVERY, List.of()))
                .isEqualByComparingTo("0.00");
        assertThat(rules.coins(AcademicResultStatus.PASSED, 100, ChallengeCategory.LLM, List.of()))
                .isEqualByComparingTo("0.00");
        assertThat(rules.grantsLife(ChallengeCategory.RECOVERY, AcademicResultStatus.PASSED)).isTrue();
        assertThat(rules.grantsLife(ChallengeCategory.RECOVERY, AcademicResultStatus.FAILED)).isFalse();
        assertThat(rules.costsLife(ChallengeCategory.NORMAL, AcademicResultStatus.FAILED, List.of())).isTrue();
        assertThat(rules.costsLife(ChallengeCategory.LLM, AcademicResultStatus.FAILED, List.of())).isFalse();
        assertThat(rules.costsLife(ChallengeCategory.LLM, AcademicResultStatus.PASSED, List.of())).isFalse();
        assertThat(rules.costsLife(ChallengeCategory.RECOVERY, AcademicResultStatus.FAILED, List.of())).isFalse();
    }

    @Test
    void difficultyMaximumUsesFrozenDifficultyXp() {
        AttemptRewardParametersSnapshot snapshot = snapshot(
                Map.of("easy", 11, "medium", 777, "hard", 999), Map.of(), 15, 20, Map.of());

        assertThat(rules.difficultyMaximum(snapshot,
                ChallengeCategory.NORMAL, ChallengeDifficulty.MEDIUM, null, null)).isEqualTo(777);
        assertThat(rules.difficultyMaximum(snapshot,
                ChallengeCategory.NORMAL, ChallengeDifficulty.ADVANCED, null, null)).isEqualTo(999);
        assertThat(rules.difficultyMaximum(snapshot,
                ChallengeCategory.NORMAL, null, null, null)).isEqualTo(11);
        assertThat(rules.difficultyMaximum(snapshot,
                ChallengeCategory.LLM, ChallengeDifficulty.ADVANCED, null, null)).isEqualTo(30);
    }

    @Test
    void appliesItemEffectsToCoinsWhenPassed() {
        assertThat(rules.coins(AcademicResultStatus.PASSED, 50, ChallengeCategory.NORMAL,
                List.of(sampleItem(ItemEffect.BOOST_COINS))))
                .isEqualByComparingTo("100.00");
        assertThat(rules.coins(AcademicResultStatus.PASSED, 50, ChallengeCategory.NORMAL,
                List.of(sampleItem(ItemEffect.BOOST_XP), sampleItem(ItemEffect.ABSORB_FAILURE), sampleItem(ItemEffect.NONE))))
                .isEqualByComparingTo("50.00");
    }

    @Test
    void appliesItemEffectsToExperienceWhenPassed() {
        assertThat(ExperienceItems.apply(Xp.of(250), List.of(sampleItem(ItemEffect.BOOST_XP))).points())
                .isEqualTo(375);
        assertThat(ExperienceItems.apply(Xp.of(250), List.of(sampleItem(ItemEffect.BOOST_COINS),
                sampleItem(ItemEffect.ABSORB_FAILURE), sampleItem(ItemEffect.NONE))).points())
                .isEqualTo(250);
    }

    @Test
    void itemEffectsHaveNoImpactOnFailedOrRecoveryAttempts() {
        List<ReservedItemSnapshot> effects = List.of(sampleItem(ItemEffect.BOOST_COINS),
                sampleItem(ItemEffect.BOOST_XP), sampleItem(ItemEffect.BOOST_COINS));

        assertThat(rules.coins(AcademicResultStatus.FAILED, 50, ChallengeCategory.NORMAL, effects))
                .isEqualByComparingTo("0.00");
        assertThat(rules.coins(AcademicResultStatus.PASSED, 50, ChallengeCategory.RECOVERY, effects))
                .isEqualByComparingTo("0.00");
    }

    @Test
    void itemEffectParsesRobustlyWithFallback() {
        assertThat(ItemEffect.fromString("boost_xp")).isEqualTo(ItemEffect.BOOST_XP);
        assertThat(ItemEffect.fromString("BOOST_COINS")).isEqualTo(ItemEffect.BOOST_COINS);
        assertThat(ItemEffect.fromString("ABSORB_FAILURE")).isEqualTo(ItemEffect.ABSORB_FAILURE);
        assertThat(ItemEffect.fromString("UNKNOWN_EFFECT_123")).isEqualTo(ItemEffect.NONE);
        assertThat(ItemEffect.fromString(null)).isEqualTo(ItemEffect.NONE);
        assertThat(ItemEffect.fromString("   ")).isEqualTo(ItemEffect.NONE);

        assertThat(ItemEffect.fromCommaSeparated("BOOST_XP, BOOST_COINS, ABSORB_FAILURE, UNKNOWN"))
                .containsExactly(ItemEffect.BOOST_XP, ItemEffect.BOOST_COINS, ItemEffect.ABSORB_FAILURE, ItemEffect.NONE);
        assertThat(ItemEffect.fromCommaSeparated(null)).isEmpty();
    }

    @Test
    void difficultyMaximumUsesLlmComplexityXp() {
        AttemptRewardParametersSnapshot snapshot = snapshot(
                Map.of("easy", 100, "medium", 250, "hard", 500),
                Map.of("low", 10, "medium", 20, "high", 30),
                15, 20, Map.of());

        assertThat(rules.difficultyMaximum(snapshot,
                ChallengeCategory.LLM, ChallengeDifficulty.BASIC, LlmComplexity.LOW, null))
                .isEqualTo(10);
        assertThat(rules.difficultyMaximum(snapshot,
                ChallengeCategory.LLM, ChallengeDifficulty.MEDIUM, LlmComplexity.MEDIUM, null))
                .isEqualTo(20);
        assertThat(rules.difficultyMaximum(snapshot,
                ChallengeCategory.LLM, ChallengeDifficulty.ADVANCED, LlmComplexity.HIGH, null))
                .isEqualTo(30);

        // Fallback stub inferring from difficulty when complexity is null
        assertThat(rules.difficultyMaximum(snapshot,
                ChallengeCategory.LLM, ChallengeDifficulty.BASIC, null, null))
                .isEqualTo(10);
        assertThat(rules.difficultyMaximum(snapshot,
                ChallengeCategory.LLM, ChallengeDifficulty.ADVANCED, null, null))
                .isEqualTo(30);
    }

    @Test
    void costsLifeConsidersProtectiveItemEffectsAndCategory() {
        assertThat(rules.costsLife(ChallengeCategory.NORMAL, AcademicResultStatus.FAILED,
                List.of(ItemEffect.ABSORB_FAILURE))).isFalse();
        assertThat(rules.costsLife(ChallengeCategory.NORMAL, AcademicResultStatus.FAILED,
                List.of(ItemEffect.BOOST_XP, ItemEffect.ABSORB_FAILURE))).isFalse();

        assertThat(rules.costsLife(ChallengeCategory.NORMAL, AcademicResultStatus.FAILED,
                List.of(ItemEffect.BOOST_XP))).isTrue();
        assertThat(rules.costsLife(ChallengeCategory.NORMAL, AcademicResultStatus.FAILED,
                List.of())).isTrue();
        assertThat(rules.costsLife(ChallengeCategory.NORMAL, AcademicResultStatus.FAILED,
                (List<ItemEffect>) null)).isTrue();

        assertThat(rules.costsLife(ChallengeCategory.NORMAL, AcademicResultStatus.PASSED,
                List.of())).isFalse();
        assertThat(rules.costsLife(ChallengeCategory.LLM, AcademicResultStatus.FAILED,
                List.of(ItemEffect.ABSORB_FAILURE))).isFalse();
        assertThat(rules.costsLife(ChallengeCategory.LLM, AcademicResultStatus.FAILED,
                List.of(ItemEffect.BOOST_XP))).isFalse();
        assertThat(rules.costsLife(ChallengeCategory.RECOVERY, AcademicResultStatus.FAILED,
                List.of())).isFalse();
    }

    // G09-HU42 tests

    @Test
    void usesConfiguredCoinsFromSettingsWhenPresent() {
        ChallengeSettings settingsWithCoins = settingsWithCoins(200);

        assertThat(rules.coins(AcademicResultStatus.PASSED, settingsWithCoins, 50,
                ChallengeCategory.NORMAL, List.of()))
                .isEqualByComparingTo("200.00");
    }

    @Test
    void usesFallbackCoinsWhenSettingsOrCoinsAreNull() {
        ChallengeSettings settingsNullCoins = settingsWithCoins(null);

        assertThat(rules.coins(AcademicResultStatus.PASSED, settingsNullCoins, 100,
                ChallengeCategory.NORMAL, List.of()))
                .isEqualByComparingTo("100.00");
        assertThat(rules.coins(AcademicResultStatus.PASSED, (ChallengeSettings) null, 50,
                ChallengeCategory.NORMAL, List.of()))
                .isEqualByComparingTo("50.00");
    }

    @Test
    void zeroCoinsConfiguredDoesNotUseFallback() {
        ChallengeSettings zeroCoins = settingsWithCoins(0);

        assertThat(rules.coins(AcademicResultStatus.PASSED, zeroCoins, 100,
                ChallengeCategory.NORMAL, List.of()))
                .isEqualByComparingTo("0.00");
    }

    @Test
    void appliesItemEffectsToConfiguredCoinsWhenPassed() {
        ChallengeSettings settings = settingsWithCoins(200);

        assertThat(rules.coins(AcademicResultStatus.PASSED, settings, 50,
                ChallengeCategory.NORMAL, List.of(sampleItem(ItemEffect.BOOST_COINS))))
                .isEqualByComparingTo("400.00");
    }

    @Test
    void configuredCoinsAreZeroWhenFailedOrRecoveryOrLlm() {
        ChallengeSettings settings = settingsWithCoins(200);

        assertThat(rules.coins(AcademicResultStatus.FAILED, settings, 50,
                ChallengeCategory.NORMAL, List.of(sampleItem(ItemEffect.BOOST_COINS))))
                .isEqualByComparingTo("0.00");
        assertThat(rules.coins(AcademicResultStatus.PASSED, settings, 50,
                ChallengeCategory.RECOVERY, List.of(sampleItem(ItemEffect.BOOST_COINS))))
                .isEqualByComparingTo("0.00");
        assertThat(rules.coins(AcademicResultStatus.PASSED, settings, 50,
                ChallengeCategory.LLM, List.of(sampleItem(ItemEffect.BOOST_COINS))))
                .isEqualByComparingTo("0.00");
    }

    private ChallengeSettings settingsWithCoins(Integer coins) {
        return new ChallengeSettings(
                null, null, null, null, null, null, null, null, null, null, coins, null, null, null, null, null, null, null, null,
                null,
                null, null);
    }

    @Test
    void nullRoundingRoundsHalfUpAndNullScoreIsZero() {
        assertThat(rules.roundedScore(new BigDecimal("60.50"), null)).isEqualByComparingTo(new BigDecimal("61"));
        assertThat(rules.roundedScore(null, null)).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void infersLlmComplexityFromDifficultyWhenMissing() {
        AttemptRewardParametersSnapshot snapshot = snapshot(
                Map.of("easy", 100, "medium", 250, "hard", 500),
                Map.of("low", 10, "medium", 20, "high", 30),
                15, 20, Map.of());

        // ADVANCED infers HIGH complexity and its 30 XP base.
        assertThat(rules.difficultyMaximum(snapshot, ChallengeCategory.LLM,
                ChallengeDifficulty.ADVANCED, null, null))
                .isEqualTo(30);
    }

    @Test
    void nullDifficultyFallsBackToEasy() {
        AttemptRewardParametersSnapshot snapshot = snapshot(
                Map.of("easy", 100, "medium", 250, "hard", 500),
                Map.of("low", 10, "medium", 20, "high", 30),
                15, 20, Map.of());

        assertThat(rules.difficultyMaximum(snapshot, ChallengeCategory.NORMAL, null, null, null))
                .isEqualTo(100);
    }

    @Test
    void nullParametersAreRejectedInsteadOfUsingLegacyDefaults() {
        assertThatThrownBy(() -> rules.difficultyMaximum(
                null, ChallengeCategory.NORMAL, ChallengeDifficulty.MEDIUM, null, null))
                .isInstanceOf(NullPointerException.class);
    }

    private static AttemptRewardParametersSnapshot snapshot(
            Map<String, Integer> xpByDifficulty,
            Map<String, Integer> personalizedXpByComplexity,
            int qualityVariationPercent,
            int aiBonusPenaltyPercent,
            Map<String, Integer> versions) {
        Map<String, Integer> effectiveXp = new HashMap<>(
                Map.of("easy", 100, "medium", 250, "hard", 500));
        effectiveXp.putAll(xpByDifficulty);
        Map<String, Integer> effectiveComplexity = new HashMap<>(
                Map.of("low", 10, "medium", 20, "high", 30));
        effectiveComplexity.putAll(personalizedXpByComplexity);
        Map<String, Integer> effectiveVersions = new HashMap<>(Map.of(
                "PAR-01", 1, "PAR-02", 1, "PAR-03", 1,
                "PAR-04", 1, "PAR-05", 1, "PAR-13", 1));
        effectiveVersions.putAll(versions);
        return new AttemptRewardParametersSnapshot(
                effectiveXp,
                effectiveComplexity,
                qualityVariationPercent,
                aiBonusPenaltyPercent,
                effectiveVersions,
                Map.of("mandatory", 100, "optional", 50),
                3,
                0L, null, null);
    }

    @Test
    void nullItemEffectsBehaveAsNoItems() {
        assertThat(rules.coins(AcademicResultStatus.PASSED, 100, ChallengeCategory.NORMAL, null))
                .isEqualByComparingTo("100.00");
        assertThat(rules.costsLife(ChallengeCategory.NORMAL, AcademicResultStatus.FAILED, null))
                .isTrue();
    }

    @Test
    void difficultyMaximumHonorsNodeDifficultyOverrideAndFallsBackSafely() {
        AttemptRewardParametersSnapshot parameters = snapshot(
                Map.of("expert", 750),
                Map.of(),
                0,
                0,
                Map.of());

        // Override with standard key
        assertThat(rules.difficultyMaximum(parameters, ChallengeCategory.NORMAL,
                ChallengeDifficulty.BASIC, null, "hard"))
                .isEqualTo(500);

        // Override with custom key
        assertThat(rules.difficultyMaximum(parameters, ChallengeCategory.NORMAL,
                ChallengeDifficulty.BASIC, null, "expert"))
                .isEqualTo(750);

        // Unknown key falls back to version difficulty
        assertThat(rules.difficultyMaximum(parameters, ChallengeCategory.NORMAL,
                ChallengeDifficulty.BASIC, null, "non_existent"))
                .isEqualTo(100);

        // Null override falls back to version difficulty
        assertThat(rules.difficultyMaximum(parameters, ChallengeCategory.NORMAL,
                ChallengeDifficulty.BASIC, null, null))
                .isEqualTo(100);
    }
    @Test
    void appliesDuplicateCoinMultiplierAtMostOnce() {
        List<ReservedItemSnapshot> effects = List.of(sampleItem(ItemEffect.BOOST_COINS), sampleItem(ItemEffect.BOOST_COINS));
        BigDecimal coins = rules.coins(AcademicResultStatus.PASSED, 50, ChallengeCategory.NORMAL, effects);
        assertThat(coins).isEqualByComparingTo("100.00");
    }

    @Test
    void toleratesNullElementsInItemEffectsListForCoins() {
        List<ReservedItemSnapshot> effects = new ArrayList<>();
        effects.add(null);
        effects.add(sampleItem(ItemEffect.BOOST_COINS));
        effects.add(null);
        BigDecimal coins = rules.coins(AcademicResultStatus.PASSED, 50, ChallengeCategory.NORMAL, effects);
        assertThat(coins).isEqualByComparingTo("100.00");
    }

    @Test
    void appliesMultipleIdenticalCoinMultipliersAtMostOnce() {
        List<ReservedItemSnapshot> effects = List.of(
                sampleItem(ItemEffect.BOOST_COINS),
                sampleItem(ItemEffect.BOOST_COINS),
                sampleItem(ItemEffect.BOOST_COINS),
                sampleItem(ItemEffect.BOOST_COINS));
        BigDecimal coins = rules.coins(AcademicResultStatus.PASSED, 50, ChallengeCategory.NORMAL, effects);
        assertThat(coins).isEqualByComparingTo("100.00");
    }

    @Test
    void appliesMultipleIdenticalExperienceMultipliersAtMostOnce() {
        List<ReservedItemSnapshot> effects = List.of(
                sampleItem(ItemEffect.BOOST_XP),
                sampleItem(ItemEffect.BOOST_XP),
                sampleItem(ItemEffect.BOOST_XP),
                sampleItem(ItemEffect.BOOST_XP));
        int xp = ExperienceItems.apply(Xp.of(200), effects).points();
        assertThat(xp).isEqualTo(300);
    }

    @Test
    void toleratesNullElementsInItemEffectsListForExperience() {
        java.util.List<ReservedItemSnapshot> effects = new java.util.ArrayList<>();
        effects.add(null);
        effects.add(sampleItem(ItemEffect.BOOST_XP));
        effects.add(null);
        int xp = ExperienceItems.apply(Xp.of(200), effects).points();
        assertThat(xp).isEqualTo(300);
    }

    @Test
    void appliesDuplicateExperienceMultiplierAtMostOnce() {
        List<ReservedItemSnapshot> effects = List.of(sampleItem(ItemEffect.BOOST_XP), sampleItem(ItemEffect.BOOST_XP));
        int xp = ExperienceItems.apply(Xp.of(200), effects).points();
        assertThat(xp).isEqualTo(300);
    }

    // Proportional XP rule

    @ParameterizedTest
    @CsvSource({
            "202, 88, 75, 196",
            "300, 88, 75, 290",
            "202, 88, 100, 201",
            "202, 100, 100, 202",
            "202, 100, 0, 162",
            "202, 99.999, 50, 201",
            "1, 99, 100, 0",
            "1, 100, 100, 1",
            "0, 100, 100, 0"})
    void proportionalAiRewardUsesOneBaseRoundingAndReservesMaximumForPerfectGrades(
            int maximum, String score, String aiScore, int expectedXp) {
        assertThat(proportionalExperience(AcademicResultStatus.PASSED, ChallengeCategory.NORMAL,
                new BigDecimal(score), maximum, List.of(), new BigDecimal(aiScore), 20))
                .isEqualTo(expectedXp);
    }

    @Test
    void proportionalExperienceScalesConfiguredMaximumByTheCallbackScore() {
        assertThat(proportionalExperience(AcademicResultStatus.PASSED, ChallengeCategory.NORMAL,
                new BigDecimal("81"), 200, List.of())).isEqualTo(162);
        assertThat(proportionalExperience(AcademicResultStatus.PASSED, ChallengeCategory.NORMAL,
                new BigDecimal("70"), 200, List.of())).isEqualTo(140);
        assertThat(proportionalExperience(AcademicResultStatus.PASSED, ChallengeCategory.NORMAL,
                new BigDecimal("7"), 200, List.of())).isEqualTo(14);
    }

    @Test
    void proportionalExperienceClampsScoreProportionAndHandlesScaleBoundaries() {
        assertThat(proportionalExperience(AcademicResultStatus.PASSED, ChallengeCategory.NORMAL,
                new BigDecimal("100"), 200, List.of())).isEqualTo(200);
        assertThat(proportionalExperience(AcademicResultStatus.PASSED, ChallengeCategory.NORMAL,
                new BigDecimal("500"), 200, List.of())).isEqualTo(200);
        assertThat(proportionalExperience(AcademicResultStatus.PASSED, ChallengeCategory.NORMAL,
                new BigDecimal("-5"), 200, List.of())).isZero();
        assertThat(proportionalExperience(AcademicResultStatus.PASSED, ChallengeCategory.NORMAL,
                BigDecimal.ZERO, 200, List.of())).isZero();
    }

    @Test
    void proportionalExperienceRoundsScaledXpHalfUpToWholeXp() {
        assertThat(proportionalExperience(AcademicResultStatus.PASSED, ChallengeCategory.NORMAL,
                new BigDecimal("60.5"), 100, List.of())).isEqualTo(61);
        assertThat(proportionalExperience(AcademicResultStatus.PASSED, ChallengeCategory.NORMAL,
                new BigDecimal("2.5"), 100, List.of())).isEqualTo(3);
        assertThat(proportionalExperience(AcademicResultStatus.PASSED, ChallengeCategory.NORMAL,
                new BigDecimal("50"), 1, List.of())).isZero();
    }

    @Test
    void proportionalExperienceReceivesAnAlreadyEffectiveScoreAndDoesNotRoundIt() {
        // 200 * 0.805 = 161 exactly; re-rounding the score HALF_UP to 81 would wrongly award 162.
        assertThat(proportionalExperience(AcademicResultStatus.PASSED, ChallengeCategory.NORMAL,
                new BigDecimal("80.5"), 200, List.of())).isEqualTo(161);
        assertThat(proportionalExperience(AcademicResultStatus.PASSED, ChallengeCategory.NORMAL,
                rules.roundedScore(new BigDecimal("80.5"), ScoreRounding.HALF_UP), 200, List.of()))
                .isEqualTo(162);
    }

    @Test
    void proportionalExperienceIsZeroWhenFailedRecoveryOrXpIsZero() {
        List<ReservedItemSnapshot> effects = List.of(sampleItem(ItemEffect.BOOST_XP), sampleItem(ItemEffect.BOOST_COINS));

        assertThat(proportionalExperience(AcademicResultStatus.FAILED, ChallengeCategory.NORMAL,
                new BigDecimal("100"), 200, effects)).isZero();
        assertThat(proportionalExperience(AcademicResultStatus.PASSED, ChallengeCategory.RECOVERY,
                new BigDecimal("100"), 200, effects)).isZero();
        assertThat(proportionalExperience(AcademicResultStatus.PASSED, ChallengeCategory.NORMAL,
                new BigDecimal("100"), 0, effects)).isZero();
    }

    @Test
    void proportionalExperienceAppliesItemsOnceAndCapsTheFinalAward() {
        // Even a full-score boost cannot exceed the configured maximum.
        assertThat(proportionalExperience(AcademicResultStatus.PASSED, ChallengeCategory.NORMAL,
                new BigDecimal("100"), 200, List.of(sampleItem(ItemEffect.BOOST_XP)))).isEqualTo(200);
        // Base 30, then the boost applies once even with the same effect repeated.
        assertThat(proportionalExperience(AcademicResultStatus.PASSED, ChallengeCategory.NORMAL,
                new BigDecimal("50"), 60,
                List.of(sampleItem(ItemEffect.BOOST_XP), sampleItem(ItemEffect.BOOST_XP)))).isEqualTo(45);
        // Coin, defensive and neutral items do not change XP.
        assertThat(proportionalExperience(AcademicResultStatus.PASSED, ChallengeCategory.NORMAL,
                new BigDecimal("50"), 200,
                List.of(sampleItem(ItemEffect.BOOST_COINS), sampleItem(ItemEffect.ABSORB_FAILURE),
                        sampleItem(ItemEffect.NONE)))).isEqualTo(100);
        assertThat(proportionalExperience(AcademicResultStatus.PASSED, null,
                new BigDecimal("50"), 200, (List<ReservedItemSnapshot>) null)).isEqualTo(100);
    }

    @Test
    void proportionalExperienceRejectsInvalidPassedInputs() {
        assertThatThrownBy(() -> proportionalExperience(AcademicResultStatus.PASSED,
                ChallengeCategory.NORMAL, null, 200, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> proportionalExperience(AcademicResultStatus.PASSED,
                ChallengeCategory.NORMAL, new BigDecimal("50"), null, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> proportionalExperience(AcademicResultStatus.PASSED,
                ChallengeCategory.NORMAL, new BigDecimal("50"), -1, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void failedAndRecoveryStayZeroEvenWithInvalidInputs() {
        assertThat(proportionalExperience(AcademicResultStatus.FAILED, ChallengeCategory.NORMAL,
                null, null, List.of())).isZero();
        assertThat(proportionalExperience(AcademicResultStatus.PASSED, ChallengeCategory.RECOVERY,
                null, -1, List.of())).isZero();
    }

    private int proportionalExperience(AcademicResultStatus verdict, ChallengeCategory category,
            BigDecimal score, Integer configuredXp, List<ReservedItemSnapshot> itemEffects) {
        return proportionalExperience(verdict, category, score, configuredXp, itemEffects, null, 0);
    }

    private int proportionalExperience(AcademicResultStatus verdict, ChallengeCategory category,
            BigDecimal score, Integer configuredXp, List<ReservedItemSnapshot> itemEffects,
            BigDecimal aiUsageScore, int aiBonusPenaltyPercent) {
        return ExperienceEngine.award(new ExperienceInput(
                new ExperienceGrade(verdict, category, false, score,
                        configuredXp == null ? null : Xp.of(configuredXp)),
                new ExperienceAdjustment(aiUsageScore, aiBonusPenaltyPercent, itemEffects, List.of()),
                null, RetryPenaltyPolicy.disabled(), PenaltyHistory.none())).experience().points();
    }
}
