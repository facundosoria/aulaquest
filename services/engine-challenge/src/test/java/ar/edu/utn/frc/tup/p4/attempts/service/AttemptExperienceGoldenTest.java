package ar.edu.utn.frc.tup.p4.attempts.service;

import static ar.edu.utn.frc.tup.p4.attempts.fixtures.ReservedItemFixtures.sampleItems;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown;
import ar.edu.utn.frc.tup.p4.attempts.model.StreakCounters;
import ar.edu.utn.frc.tup.p4.attempts.model.StreakRewards;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.XpSemantics;
import ar.edu.utn.frc.tup.p4.shared.domain.model.AttemptRewardParametersSnapshot;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Golden results of the XP award.
 *
 * <p>Each expectation is the award the engine produces today: the maximum scaled by the grade and PAR-05,
 * capped below the maximum for a non-perfect grade, with item effects applied before the final cap, and
 * the streak boosts and fixed bonuses added afterwards. They drive the shared entry points the closure
 * paths and the preview call, so a future ExperienceEngine has to reproduce them exactly.
 */
class AttemptExperienceGoldenTest {
    /** Experience maximum configured on the pinned version used by every case. */
    private static final int MAXIMUM = 200;
    /** PAR-05 percentage frozen in the reward parameters. */
    private static final int AI_BONUS_PENALTY_PERCENT = 20;
    /** Frozen default coins of a non-mandatory attempt. */
    private static final int OPTIONAL_COINS = 50;

    private static final AttemptRewardParametersSnapshot PARAMETERS = new AttemptRewardParametersSnapshot(
            Map.of("easy", 100, "medium", 250, "hard", 500),
            Map.of("low", 10, "medium", 20, "high", 30),
            15, AI_BONUS_PENALTY_PERCENT,
            Map.of("PAR-01", 1, "PAR-02", 1, "PAR-03", 1, "PAR-04", 1, "PAR-05", 1, "PAR-13", 1),
            Map.of("mandatory", 100, "optional", OPTIONAL_COINS),
            3, 0L, null, null);

    private final AttemptOutcomeCalculator calculator = new AttemptOutcomeCalculator(new AttemptRewardRules());
    private final AttemptRepository attempts = mock(AttemptRepository.class);
    private final AttemptRewardEligibility eligibility = new AttemptRewardEligibility(
            attempts, mock(StreakScopeLock.class));

    @ParameterizedTest
    @CsvSource({
            "100, 50,  NONE,     200",
            "99,  50,  NONE,     198",
            "81,  50,  NONE,     162",
            "50,  50,  NONE,     100",
            "100, 100, NONE,     200",
            "90,  0,   NONE,     144",
            "90,  50,  BOOST_XP, 199",
            "80,  100, BOOST_XP, 199"})
    void locksTheAwardedTotalOfTheSharedProportionalRule(String score, String aiUsage, String items, int expectedXp) {
        AttemptOutcomeCalculator.Outcome outcome = award(score, aiUsage, items);

        assertThat(outcome.experience()).isEqualTo(expectedXp);
        assertThat(outcome.coins()).isEqualByComparingTo("50.00");
        assertThat(explainedXp(outcome.experienceBreakdown())).isEqualByComparingTo(String.valueOf(expectedXp));
    }

    @Test
    void par05AdjustsTheAwardAndTheBreakdownExplainsTheAdjustment() {
        AttemptOutcomeCalculator.Outcome outcome = award("80", "100", null);

        assertThat(outcome.experience()).isEqualTo(192);
        assertThat(outcome.experienceBreakdown().rows()).containsExactly(
                new ExperienceBreakdown.Row(ExperienceBreakdown.BASE_ROW, new BigDecimal("160.00")));
        assertThat(outcome.experienceBreakdown().modifiers()).hasSize(1);
        ExperienceBreakdown.Modifier adjustment = outcome.experienceBreakdown().modifiers().get(0);
        assertThat(adjustment.type()).isEqualTo(ExperienceBreakdown.AI_ADJUSTMENT);
        assertThat(adjustment.aiUsageScore()).isEqualByComparingTo("100");
        assertThat(adjustment.bonusXp()).isEqualTo(32);
    }

    @Test
    void aPerfectGradeKeepsTheMaximumAndTheCapExplainsWhyTheTutorBonusIsNotPaid() {
        AttemptOutcomeCalculator.Outcome outcome = award("100", "100", null);

        assertThat(outcome.experience()).isEqualTo(MAXIMUM);
        assertThat(outcome.experienceBreakdown().rows()).containsExactly(
                new ExperienceBreakdown.Row(ExperienceBreakdown.BASE_ROW, new BigDecimal("200.00")));
        assertThat(outcome.experienceBreakdown().modifiers())
                .extracting(ExperienceBreakdown.Modifier::type, ExperienceBreakdown.Modifier::bonusXp)
                .containsExactly(tuple(ExperienceBreakdown.AI_ADJUSTMENT, 40), tuple(ExperienceBreakdown.CAP, -40));
    }

    @Test
    void anItemBoostIsAppliedToTheBaseAndThenHeldByTheCap() {
        AttemptOutcomeCalculator.Outcome outcome = award("90", null, "BOOST_XP");

        // 200 * 90% = 180 rows, BOOST_XP 1.5x = 270, capped at 199 because the grade is not perfect.
        assertThat(outcome.experience()).isEqualTo(199);
        assertThat(outcome.experienceBreakdown().rows()).containsExactly(
                new ExperienceBreakdown.Row(ExperienceBreakdown.BASE_ROW, new BigDecimal("180.00")));
        assertThat(outcome.experienceBreakdown().modifiers()).hasSize(1);
        ExperienceBreakdown.Modifier boost = outcome.experienceBreakdown().modifiers().get(0);
        assertThat(boost.type()).isEqualTo(ExperienceBreakdown.ITEM_XP_BOOST);
        assertThat(boost.multiplier()).isEqualByComparingTo("1.5");
        assertThat(boost.bonusXp()).isEqualTo(19);
    }

    @Test
    void experienceAndCoinItemsOnlyChangeTheirOwnAward() {
        AttemptOutcomeCalculator.Outcome outcome = award("80", null, "BOOST_XP,BOOST_COINS");

        assertThat(outcome.experience()).isEqualTo(199);
        assertThat(outcome.coins()).isEqualByComparingTo("100.00");
        assertThat(outcome.experienceBreakdown().totalCoinsAwarded()).isEqualByComparingTo("100.00");
        assertThat(outcome.experienceBreakdown().modifiers())
                .extracting(ExperienceBreakdown.Modifier::type, ExperienceBreakdown.Modifier::bonusXp)
                .containsExactly(tuple(ExperienceBreakdown.ITEM_XP_BOOST, 39),
                        tuple(ExperienceBreakdown.ITEM_COINS_BOOST, 0));
        ExperienceBreakdown.Modifier coins = outcome.experienceBreakdown().modifiers().get(1);
        assertThat(coins.bonusCoins()).isEqualByComparingTo("50.00");
    }

    @Test
    void streakBoostsAndFixedBonusesAreAddedOnTopOfTheItemAdjustedAward() {
        AttemptOutcomeCalculator.Outcome base = award("80", null, null);
        StreakRewards streaks = new StreakRewards(new StreakCounters(2, 5, 3, 7, 7), List.of(
                new StreakRewards.Claim(StreakRewards.TYPE_DAILY_GOAL, 2, 20, 5),
                new StreakRewards.Claim(StreakRewards.TYPE_DAILY_STREAK, 5, 10, 2),
                new StreakRewards.Claim(StreakRewards.TYPE_CHALLENGE_STREAK, 3, 5, 1)));

        AttemptOutcomeCalculator.Outcome outcome = calculator.applyStreaks(base, streaks);

        // 160 base, +11 and +11 for the two 7% boosts, +35 of fixed bonuses.
        assertThat(outcome.experience()).isEqualTo(217);
        assertThat(outcome.coins()).isEqualByComparingTo("58.00");
        assertThat(outcome.experienceBreakdown().modifiers())
                .extracting(ExperienceBreakdown.Modifier::type, ExperienceBreakdown.Modifier::bonusXp)
                .containsExactly(
                        tuple(ExperienceBreakdown.DAILY_STREAK_BOOST, 11),
                        tuple(ExperienceBreakdown.CHALLENGE_STREAK_BOOST, 11),
                        tuple(ExperienceBreakdown.DAILY_GOAL, 20),
                        tuple(ExperienceBreakdown.DAILY_STREAK, 10),
                        tuple(ExperienceBreakdown.CHALLENGE_STREAK, 5));
        assertThat(explainedXp(outcome.experienceBreakdown())).isEqualByComparingTo("217");
    }

    @Test
    void onlyTheFirstApprovalOfAChallengePays() {
        AttemptEntity first = attempt(null);
        AttemptEntity repeat = attempt(null);
        when(attempts.existsCompletedRewardApproval(any(), any(), any(), any(), any())).thenReturn(false, true);

        eligibility.suppressRepeatRewards(first);
        AttemptOutcomeCalculator.Outcome paid = rewards(first, "80", null);
        eligibility.suppressRepeatRewards(repeat);
        AttemptOutcomeCalculator.Outcome suppressed = rewards(repeat, "90", null);

        assertThat(first.isRewardsSuppressed()).isFalse();
        assertThat(paid.experience()).isEqualTo(160);
        assertThat(paid.coins()).isEqualByComparingTo("50.00");
        assertThat(repeat.isRewardsSuppressed()).isTrue();
        assertThat(suppressed.effectiveScore()).isEqualByComparingTo("90");
        assertThat(suppressed.experience()).isZero();
        assertThat(suppressed.coins()).isEqualByComparingTo("0.00");
        assertThat(suppressed.experienceBreakdown()).isEqualTo(ExperienceBreakdown.none());
    }

    @Test
    void aRepeatAfterAnLlmApprovalIsSuppressedLikeANormalOne() {
        AttemptEntity first = attempt(null);
        first.setCategory(ChallengeCategory.LLM);
        AttemptEntity repeat = attempt(null);
        repeat.setCategory(ChallengeCategory.LLM);
        when(attempts.existsCompletedRewardApproval(any(), any(), any(), any(), any())).thenReturn(false, true);

        eligibility.suppressRepeatRewards(first);
        AttemptOutcomeCalculator.Outcome paid = rewards(first, "80", null);
        eligibility.suppressRepeatRewards(repeat);
        AttemptOutcomeCalculator.Outcome suppressed = rewards(repeat, "90", null);

        assertThat(paid.experience()).isPositive();
        assertThat(repeat.isRewardsSuppressed()).isTrue();
        assertThat(suppressed.experience()).isZero();
        assertThat(suppressed.coins()).isEqualByComparingTo("0.00");
    }

    @Test
    void aNormalRepeatAfterAnLlmApprovalEarnsNothing() {
        // The approval lookup answers for any NORMAL or LLM approval of the challenge.
        AttemptEntity normalRepeat = attempt(null);
        when(attempts.existsCompletedRewardApproval(any(), any(), any(), any(), any())).thenReturn(true);

        eligibility.suppressRepeatRewards(normalRepeat);
        AttemptOutcomeCalculator.Outcome suppressed = rewards(normalRepeat, "90", null);

        assertThat(normalRepeat.isRewardsSuppressed()).isTrue();
        assertThat(suppressed.experience()).isZero();
    }

    @Test
    void aRecoveryAttemptNeverLooksUpApprovalsNorIsSuppressed() {
        AttemptEntity recovery = attempt(null);
        recovery.setCategory(ChallengeCategory.RECOVERY);

        eligibility.suppressRepeatRewards(recovery);

        assertThat(recovery.isRewardsSuppressed()).isFalse();
        verify(attempts, never()).existsCompletedRewardApproval(any(), any(), any(), any(), any());
    }

    private AttemptOutcomeCalculator.Outcome award(String score, String aiUsage, String items) {
        return rewards(attempt(items), score, aiUsage);
    }

    private AttemptOutcomeCalculator.Outcome rewards(AttemptEntity attempt, String score, String aiUsage) {
        ChallengeVersionEntity version = version();
        return calculator.rewards(attempt, version, AcademicVersions.definition(version).settings(), PARAMETERS,
                new AttemptOutcomeCalculator.RewardInput(new BigDecimal(score), AcademicResultStatus.PASSED,
                        aiUsage == null ? null : new BigDecimal(aiUsage), OPTIONAL_COINS, null));
    }

    private static AttemptEntity attempt(String items) {
        return AttemptEntity.builder()
                .category(ChallengeCategory.NORMAL)
                .itemEffects(items)
                .reservedItemSnapshot(items == null ? null : sampleItems(items))
                .build();
    }

    private static ChallengeVersionEntity version() {
        return ChallengeVersionEntity.builder()
                .approvalThreshold(60)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .xp(MAXIMUM)
                .xpSemantics(XpSemantics.MAX_PROPORTIONAL)
                .maxScore(100)
                .build();
    }

    private static BigDecimal explainedXp(ExperienceBreakdown breakdown) {
        BigDecimal rows = breakdown.rows().stream().map(ExperienceBreakdown.Row::xpAwarded)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal modifiers = breakdown.modifiers().stream()
                .map(modifier -> BigDecimal.valueOf(modifier.bonusXp()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return rows.add(modifiers);
    }
}
