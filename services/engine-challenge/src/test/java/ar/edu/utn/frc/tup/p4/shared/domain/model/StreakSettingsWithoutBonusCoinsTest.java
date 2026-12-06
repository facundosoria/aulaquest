package ar.edu.utn.frc.tup.p4.shared.domain.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZoneId;
import org.junit.jupiter.api.Test;

/** The streak rules an LLM attempt claims with: the same rules, without coin bonuses. */
class StreakSettingsWithoutBonusCoinsTest {

    private static final ZoneId ZONE = ZoneId.of("America/Argentina/Cordoba");

    private static final StreakSettings CONFIGURED = new StreakSettings(
            ZONE,
            new StreakSettings.DailyGoal(true, 2, 50, 100),
            new StreakSettings.DailyStreak(true, StreakSettings.DayRule.DAILY_GOAL, 3, 20, 40, 7, 5, 30),
            new StreakSettings.ChallengeStreak(true, 4, 5, 10, 6, 1, 20));

    @Test
    void zeroesTheCoinsOfEveryBonus() {
        StreakSettings withoutCoins = CONFIGURED.withoutBonusCoins();

        assertThat(withoutCoins.dailyGoal().bonusCoins()).isZero();
        assertThat(withoutCoins.dailyStreak().bonusCoins()).isZero();
        assertThat(withoutCoins.challengeStreak().bonusCoins()).isZero();
    }

    @Test
    void keepsTheExperienceOfEveryBonus() {
        StreakSettings withoutCoins = CONFIGURED.withoutBonusCoins();

        assertThat(withoutCoins.dailyGoal().bonusXp()).isEqualTo(50);
        assertThat(withoutCoins.dailyStreak().bonusXp()).isEqualTo(20);
        assertThat(withoutCoins.challengeStreak().bonusXp()).isEqualTo(5);
    }

    @Test
    void keepsTheDailyGoalRule() {
        StreakSettings.DailyGoal goal = CONFIGURED.withoutBonusCoins().dailyGoal();

        assertThat(goal.enabled()).isTrue();
        assertThat(goal.targetChallenges()).isEqualTo(2);
    }

    @Test
    void keepsTheDailyStreakRuleAndItsBoost() {
        StreakSettings.DailyStreak daily = CONFIGURED.withoutBonusCoins().dailyStreak();

        assertThat(daily.enabled()).isTrue();
        assertThat(daily.dayRule()).isEqualTo(StreakSettings.DayRule.DAILY_GOAL);
        assertThat(daily.minDays()).isEqualTo(3);
        assertThat(daily.boostEveryDays()).isEqualTo(7);
        assertThat(daily.boostStepPercent()).isEqualTo(5);
        assertThat(daily.boostMaxPercent()).isEqualTo(30);
    }

    @Test
    void keepsTheChallengeStreakRuleAndItsBoost() {
        StreakSettings.ChallengeStreak challenges = CONFIGURED.withoutBonusCoins().challengeStreak();

        assertThat(challenges.enabled()).isTrue();
        assertThat(challenges.minChallenges()).isEqualTo(4);
        assertThat(challenges.boostEveryChallenges()).isEqualTo(6);
        assertThat(challenges.boostStepPercent()).isEqualTo(1);
        assertThat(challenges.boostMaxPercent()).isEqualTo(20);
    }

    @Test
    void keepsTheTimezoneThatDecidesTheLocalDay() {
        assertThat(CONFIGURED.withoutBonusCoins().timezone()).isEqualTo(ZONE);
    }

    @Test
    void keepsDisabledRulesDisabled() {
        StreakSettings withoutCoins = StreakSettings.disabled().withoutBonusCoins();

        assertThat(withoutCoins.anyEnabled()).isFalse();
        assertThat(withoutCoins.dailyGoal().bonusCoins()).isZero();
    }

    @Test
    void leavesTheConfiguredRulesUntouched() {
        CONFIGURED.withoutBonusCoins();

        assertThat(CONFIGURED.dailyGoal().bonusCoins()).isEqualTo(100);
        assertThat(CONFIGURED.dailyStreak().bonusCoins()).isEqualTo(40);
        assertThat(CONFIGURED.challengeStreak().bonusCoins()).isEqualTo(10);
    }

    @Test
    void isTheSameWhenThereAreNoCoinsToRemove() {
        StreakSettings noCoins = new StreakSettings(ZONE,
                new StreakSettings.DailyGoal(true, 2, 50, 0),
                new StreakSettings.DailyStreak(true, StreakSettings.DayRule.ANY_PASSED, 3, 20, 0, 7, 5, 30),
                new StreakSettings.ChallengeStreak(true, 4, 5, 0, 6, 1, 20));

        assertThat(noCoins.withoutBonusCoins()).isEqualTo(noCoins);
    }
}
