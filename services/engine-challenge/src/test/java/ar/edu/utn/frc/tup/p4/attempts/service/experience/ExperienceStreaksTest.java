package ar.edu.utn.frc.tup.p4.attempts.service.experience;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown;
import ar.edu.utn.frc.tup.p4.attempts.model.StreakCounters;
import ar.edu.utn.frc.tup.p4.attempts.model.StreakRewards;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.ExperienceAward;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.Xp;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The streak step in isolation: shared boost base, HALF_UP rounding and published bonus order. */
class ExperienceStreaksTest {

    private static ExperienceAward awardOf(int xp) {
        return new ExperienceAward(Xp.of(xp), new ExperienceBreakdown(xp, List.of(), List.of()));
    }

    private static StreakRewards rewards(int dailyPercent, int challengePercent, StreakRewards.Claim... claims) {
        return new StreakRewards(new StreakCounters(0, 4, 6, dailyPercent, challengePercent), List.of(claims));
    }

    @Test
    void withoutStreakContextTheAwardIsReturnedUnchanged() {
        ExperienceAward award = awardOf(80);

        assertThat(ExperienceStreaks.apply(award, null)).isSameAs(award);
    }

    @Test
    void emptyRewardsAddNoModifierAndKeepTheTotal() {
        ExperienceAward result = ExperienceStreaks.apply(awardOf(80), StreakRewards.none());

        assertThat(result.experience()).isEqualTo(Xp.of(80));
        assertThat(result.breakdown().modifiers()).isEmpty();
    }

    @Test
    void bothBoostsArePercentagesOfTheSameBaseNotCompounded() {
        ExperienceAward result = ExperienceStreaks.apply(awardOf(80), rewards(25, 10));

        assertThat(result.breakdown().modifiers())
                .extracting(ExperienceBreakdown.Modifier::type, ExperienceBreakdown.Modifier::bonusXp,
                        ExperienceBreakdown.Modifier::boostPercent, ExperienceBreakdown.Modifier::streakLength)
                .containsExactly(
                        tuple(ExperienceBreakdown.DAILY_STREAK_BOOST, 20, 25, 4),
                        tuple(ExperienceBreakdown.CHALLENGE_STREAK_BOOST, 8, 10, 6));
        assertThat(result.experience()).isEqualTo(Xp.of(108));
        assertThat(result.breakdown().total()).isEqualTo(108);
    }

    @Test
    void aBoostRoundsHalfUpToWholePoints() {
        // 10% of 25 = 2.5 -> 3; 10% of 24 = 2.4 -> 2.
        assertThat(ExperienceStreaks.apply(awardOf(25), rewards(10, 0)).experience()).isEqualTo(Xp.of(28));
        assertThat(ExperienceStreaks.apply(awardOf(24), rewards(10, 0)).experience()).isEqualTo(Xp.of(26));
    }

    @Test
    void aZeroBasePaysNoBoostEvenWithAPositivePercentage() {
        ExperienceAward result = ExperienceStreaks.apply(awardOf(0), rewards(50, 50));

        assertThat(result.experience()).isEqualTo(Xp.ZERO);
        assertThat(result.breakdown().modifiers())
                .extracting(ExperienceBreakdown.Modifier::bonusXp)
                .containsExactly(0, 0);
    }

    @Test
    void aZeroPercentageAddsNoBoostModifier() {
        ExperienceAward result = ExperienceStreaks.apply(awardOf(80), rewards(0, 0));

        assertThat(result.breakdown().modifiers()).isEmpty();
    }

    @Test
    void fixedBonusesFollowTheBoostsInPublishedOrderAndCarryTheirCoins() {
        StreakRewards streaks = rewards(25, 0,
                new StreakRewards.Claim(StreakRewards.TYPE_CHALLENGE_STREAK, 6, 30, 3),
                new StreakRewards.Claim(StreakRewards.TYPE_DAILY_GOAL, 2, 10, 1),
                new StreakRewards.Claim(StreakRewards.TYPE_DAILY_STREAK, 4, 20, 2));

        ExperienceAward result = ExperienceStreaks.apply(awardOf(80), streaks);

        assertThat(result.breakdown().modifiers())
                .extracting(ExperienceBreakdown.Modifier::type, ExperienceBreakdown.Modifier::bonusXp,
                        modifier -> modifier.bonusCoins() == null ? null : modifier.bonusCoins().intValue())
                .containsExactly(
                        tuple(ExperienceBreakdown.DAILY_STREAK_BOOST, 20, null),
                        tuple(ExperienceBreakdown.DAILY_GOAL, 10, 1),
                        tuple(ExperienceBreakdown.DAILY_STREAK, 20, 2),
                        tuple(ExperienceBreakdown.CHALLENGE_STREAK, 30, 3));
        assertThat(result.experience()).isEqualTo(Xp.of(160));
    }

    @Test
    void theStepKeepsTheRowsAndModifiersOfTheAwardItContinues() {
        ExperienceBreakdown.Row row = new ExperienceBreakdown.Row("base", java.math.BigDecimal.valueOf(80));
        ExperienceBreakdown.Modifier earlier = new ExperienceBreakdown.Modifier(ExperienceBreakdown.CAP, null, null,
                null, -5);
        ExperienceAward before = new ExperienceAward(Xp.of(80),
                new ExperienceBreakdown(80, List.of(row), List.of(earlier)));

        ExperienceAward result = ExperienceStreaks.apply(before, rewards(25, 0));

        assertThat(result.breakdown().rows()).containsExactly(row);
        assertThat(result.breakdown().modifiers()).extracting(ExperienceBreakdown.Modifier::type)
                .containsExactly(ExperienceBreakdown.CAP, ExperienceBreakdown.DAILY_STREAK_BOOST);
    }
}
