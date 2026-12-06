package ar.edu.utn.frc.tup.p4.attempts.service.experience;

import static ar.edu.utn.frc.tup.p4.attempts.fixtures.ReservedItemFixtures.sampleItems;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown;
import ar.edu.utn.frc.tup.p4.attempts.model.StreakCounters;
import ar.edu.utn.frc.tup.p4.attempts.model.StreakRewards;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.ExperienceAdjustment;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.ExperienceAward;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.ExperienceGrade;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.ExperienceInput;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.PenaltyHistory;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.Percent;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.RetryPenaltyPolicy;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.Xp;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Unit tests of the experience engine and its ledger. */
class ExperienceEngineTest {

    private static final int PAR_05 = 20;
    private static final String NO_AI_SCORE = "-1";

    @ParameterizedTest
    @CsvSource({
            "200, 100, -1, NONE,     200",
            "200, 99,  50, NONE,     198",
            "200, 81,  50, NONE,     162",
            "202, 88,  75, NONE,     196",
            "202, 88, 100, NONE,     201",
            "202, 100,  0, NONE,     162",
            "1,   99, 100, NONE,     0",
            "200, 90,  -1, BOOST_XP, 199",
            "200, 80, 100, BOOST_XP, 199"})
    void awardsTheProportionalRuleAndExplainsIt(int maximum, String score, String aiScore, String items, int expected) {
        ExperienceAward award = award(maximum, score, aiScore, items);

        assertThat(award.experience()).isEqualTo(Xp.of(expected));
        assertThat(award.breakdown().total()).isEqualTo(expected);
        assertThat(explainedXp(award.breakdown())).isEqualTo(expected);
    }

    @Test
    void clampsTheGradeToTheScoreScale() {
        assertThat(award(200, "500", null, null).experience()).isEqualTo(Xp.of(200));
        assertThat(award(200, "-5", null, null).experience()).isEqualTo(Xp.of(0));
    }

    @Test
    void aPerfectGradeKeepsTheMaximumAndTheCapExplainsTheTutorBonus() {
        ExperienceAward award = award(200, "100", "100", null);

        assertThat(award.breakdown().rows()).containsExactly(
                new ExperienceBreakdown.Row(ExperienceBreakdown.BASE_ROW, new BigDecimal("200.00")));
        assertThat(award.breakdown().modifiers())
                .extracting(ExperienceBreakdown.Modifier::type, ExperienceBreakdown.Modifier::bonusXp)
                .containsExactly(tuple(ExperienceBreakdown.AI_ADJUSTMENT, 40), tuple(ExperienceBreakdown.CAP, -40));
    }

    @Test
    void appliesTheItemBoostOnceAndCapsTheAwardAfterIt() {
        ExperienceAward award = award(200, "90", null, "BOOST_XP,BOOST_XP");

        assertThat(award.experience()).isEqualTo(Xp.of(199));
        assertThat(award.breakdown().modifiers()).singleElement().satisfies(modifier -> {
            assertThat(modifier.type()).isEqualTo(ExperienceBreakdown.ITEM_XP_BOOST);
            assertThat(modifier.multiplier()).isEqualByComparingTo("1.5");
            assertThat(modifier.bonusXp()).isEqualTo(19);
        });
    }

    @Test
    void keepsCoinsOutOfTheAwardAndItsBreakdown() {
        ExperienceAward award = award(200, "80", null, "BOOST_COINS");

        assertThat(award.experience()).isEqualTo(Xp.of(160));
        assertThat(award.breakdown().totalCoinsAwarded()).isNull();
        assertThat(award.breakdown().modifiers()).isEmpty();
    }

    @Test
    void appliesStreaksOnTopOfTheItemAdjustedAward() {
        StreakRewards streaks = new StreakRewards(new StreakCounters(2, 5, 3, 7, 7), List.of(
                new StreakRewards.Claim(StreakRewards.TYPE_DAILY_GOAL, 2, 20, 5),
                new StreakRewards.Claim(StreakRewards.TYPE_DAILY_STREAK, 5, 10, 2),
                new StreakRewards.Claim(StreakRewards.TYPE_CHALLENGE_STREAK, 3, 5, 1)));

        ExperienceAward award = award(200, "80", null, null, streaks);

        assertThat(award.experience()).isEqualTo(Xp.of(217));
        assertThat(award.breakdown().modifiers())
                .extracting(ExperienceBreakdown.Modifier::type, ExperienceBreakdown.Modifier::bonusXp)
                .containsExactly(
                        tuple(ExperienceBreakdown.DAILY_STREAK_BOOST, 11),
                        tuple(ExperienceBreakdown.CHALLENGE_STREAK_BOOST, 11),
                        tuple(ExperienceBreakdown.DAILY_GOAL, 20),
                        tuple(ExperienceBreakdown.DAILY_STREAK, 10),
                        tuple(ExperienceBreakdown.CHALLENGE_STREAK, 5));
        assertThat(explainedXp(award.breakdown())).isEqualTo(217);
    }

    @Test
    void carriesThePenaltyInputsWithoutApplyingThemYet() {
        ExperienceAward withoutPenalty = award(200, "88", "100", "BOOST_XP");
        ExperienceAward withPenaltyInputs = ExperienceEngine.award(new ExperienceInput(
                new ExperienceGrade(AcademicResultStatus.PASSED, ChallengeCategory.NORMAL, true,
                        new BigDecimal("88"), Xp.of(200)),
                new ExperienceAdjustment(new BigDecimal("100"), PAR_05, sampleItems("BOOST_XP"), List.of()),
                null,
                new RetryPenaltyPolicy(true, Percent.of(BigDecimal.TEN), Percent.of(BigDecimal.TEN),
                        Percent.of(BigDecimal.TEN), Percent.of(BigDecimal.valueOf(70))),
                new PenaltyHistory(3, 1, 1)));

        assertThat(withPenaltyInputs).isEqualTo(withoutPenalty);
    }

    @Test
    void awardsNothingForFailedAndRecoveryAttempts() {
        assertThat(ExperienceEngine.award(input(AcademicResultStatus.FAILED, ChallengeCategory.NORMAL, null, null)))
                .isEqualTo(ExperienceAward.none());
        assertThat(ExperienceEngine.award(input(AcademicResultStatus.PASSED, ChallengeCategory.RECOVERY, null, null)))
                .isEqualTo(ExperienceAward.none());
    }

    @Test
    void rejectsAPassedAwardWithoutAUsableScoreOrMaximum() {
        assertThatThrownBy(() -> ExperienceEngine.award(input(AcademicResultStatus.PASSED,
                ChallengeCategory.NORMAL, null, null)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ExperienceEngine.award(input(AcademicResultStatus.PASSED,
                ChallengeCategory.NORMAL, new BigDecimal("50"), null)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ExperienceEngine.award(input(AcademicResultStatus.PASSED,
                ChallengeCategory.NORMAL, new BigDecimal("50"), Xp.of(-1))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aiDeltaInterpolatesAroundTheNeutralScore() {
        assertThat(ExperienceEngine.aiDelta(new BigDecimal("50"), 20)).isEqualByComparingTo("0.0000");
        assertThat(ExperienceEngine.aiDelta(new BigDecimal("100"), 20)).isEqualByComparingTo("0.2000");
        assertThat(ExperienceEngine.aiDelta(BigDecimal.ZERO, 20)).isEqualByComparingTo("-0.2000");
        assertThat(ExperienceEngine.aiDelta(null, 20)).isEqualByComparingTo("0.0000");
        assertThat(ExperienceEngine.aiDelta(new BigDecimal("100"), 0)).isEqualByComparingTo("0.0000");
    }

    private static ExperienceAward award(int maximum, String score, String aiScore, String items) {
        return award(maximum, score, aiScore, items, null);
    }

    private static ExperienceAward award(int maximum, String score, String aiScore, String items,
            StreakRewards streaks) {
        return ExperienceEngine.award(new ExperienceInput(
                new ExperienceGrade(AcademicResultStatus.PASSED, ChallengeCategory.NORMAL, false,
                        new BigDecimal(score), Xp.of(maximum)),
                new ExperienceAdjustment(aiScore(aiScore), PAR_05,
                        items == null ? null : sampleItems(items), List.of()),
                streaks, RetryPenaltyPolicy.disabled(), PenaltyHistory.none()));
    }

    private static ExperienceInput input(AcademicResultStatus verdict, ChallengeCategory category,
            BigDecimal score, Xp maximum) {
        return new ExperienceInput(
                new ExperienceGrade(verdict, category, false, score, maximum),
                new ExperienceAdjustment(null, PAR_05, null, List.of()),
                null, RetryPenaltyPolicy.disabled(), PenaltyHistory.none());
    }

    private static BigDecimal aiScore(String aiScore) {
        return aiScore == null || NO_AI_SCORE.equals(aiScore) ? null : new BigDecimal(aiScore);
    }

    private static int explainedXp(ExperienceBreakdown breakdown) {
        BigDecimal rows = breakdown.rows().stream().map(ExperienceBreakdown.Row::xpAwarded)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal modifiers = breakdown.modifiers().stream()
                .map(modifier -> BigDecimal.valueOf(modifier.bonusXp()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return rows.add(modifiers).intValueExact();
    }
}
