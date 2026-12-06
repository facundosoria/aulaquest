package ar.edu.utn.frc.tup.p4.shared.integration.courses.dto;

import ar.edu.utn.frc.tup.p4.shared.domain.model.StreakSettings;
import ar.edu.utn.frc.tup.p4.shared.domain.model.StreakSettings.ChallengeStreak;
import ar.edu.utn.frc.tup.p4.shared.domain.model.StreakSettings.DailyGoal;
import ar.edu.utn.frc.tup.p4.shared.domain.model.StreakSettings.DailyStreak;
import ar.edu.utn.frc.tup.p4.shared.domain.model.StreakSettings.DayRule;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.DateTimeException;
import java.time.ZoneId;

/**
 * Daily goal and streak settings of a course cohort as sent by Courses.
 *
 * @param timezone IANA zone that closes each day
 * @param dailyGoal daily goal block
 * @param dailyStreak daily streak block
 * @param challengeStreak challenge streak block
 */
@SuppressWarnings("PMD.CommentSize")
public record CourseStreakSettingsResponse(
        String timezone,

        @JsonProperty("daily_goal")
        DailyGoalBlock dailyGoal,

        @JsonProperty("daily_streak")
        DailyStreakBlock dailyStreak,

        @JsonProperty("challenge_streak")
        ChallengeStreakBlock challengeStreak) {

    /**
     * Validates the response and converts it to domain settings.
     *
     * @return validated settings
     * @throws IllegalArgumentException when a block is missing or a value is out of range
     */
    public StreakSettings toSettings() {
        if (dailyGoal == null || dailyStreak == null || challengeStreak == null) {
            throw new IllegalArgumentException("Missing streak settings block");
        }
        DailyGoal goal = dailyGoal.toDomain();
        DailyStreak daily = dailyStreak.toDomain();
        ChallengeStreak challenges = challengeStreak.toDomain();
        return new StreakSettings(parseZone(timezone), goal, daily, challenges);
    }

    private static ZoneId parseZone(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Missing timezone");
        }
        try {
            return ZoneId.of(value);
        } catch (DateTimeException exception) {
            throw new IllegalArgumentException("Unknown timezone", exception);
        }
    }

    private static int atLeast(Integer value, int minimum) {
        if (value == null || value < minimum) {
            throw new IllegalArgumentException("Invalid streak setting value");
        }
        return value;
    }

    /**
     * Daily goal block.
     *
     * @param enabled whether the goal pays its bonus
     * @param targetChallenges challenges required in a day
     * @param bonusXp experience bonus
     * @param bonusCoins coin bonus
     */
    public record DailyGoalBlock(
            boolean enabled,

            @JsonProperty("target_challenges")
            Integer targetChallenges,

            @JsonProperty("bonus_xp")
            Integer bonusXp,

            @JsonProperty("bonus_coins")
            Integer bonusCoins) {

        DailyGoal toDomain() {
            return new DailyGoal(enabled, atLeast(targetChallenges, 1),
                    atLeast(bonusXp, 0), atLeast(bonusCoins, 0));
        }
    }

    /**
     * Daily streak block.
     *
     * @param enabled whether the streak is active
     * @param dayRule criterion for a valid day
     * @param minDays days needed before paying
     * @param bonusXp experience bonus
     * @param bonusCoins coin bonus
     * @param boostEveryDays days per boost step
     * @param boostStepPercent percentage per step
     * @param boostMaxPercent boost ceiling
     */
    public record DailyStreakBlock(
            boolean enabled,

            @JsonProperty("day_rule")
            String dayRule,

            @JsonProperty("min_days")
            Integer minDays,

            @JsonProperty("bonus_xp")
            Integer bonusXp,

            @JsonProperty("bonus_coins")
            Integer bonusCoins,

            @JsonProperty("boost_every_days")
            Integer boostEveryDays,

            @JsonProperty("boost_step_percent")
            Integer boostStepPercent,

            @JsonProperty("boost_max_percent")
            Integer boostMaxPercent) {

        DailyStreak toDomain() {
            return new DailyStreak(enabled, parseRule(dayRule), atLeast(minDays, 1),
                    atLeast(bonusXp, 0), atLeast(bonusCoins, 0),
                    atLeast(boostEveryDays, 1),
                    atLeast(boostStepPercent, 0),
                    atLeast(boostMaxPercent, 0));
        }

        private static DayRule parseRule(String value) {
            if (value == null) {
                throw new IllegalArgumentException("Missing day_rule");
            }
            try {
                return DayRule.valueOf(value);
            } catch (IllegalArgumentException exception) {
                throw new IllegalArgumentException("Unknown day_rule", exception);
            }
        }
    }

    /**
     * Challenge streak block.
     *
     * @param enabled whether the streak is active
     * @param minChallenges challenges needed before paying
     * @param bonusXp experience bonus
     * @param bonusCoins coin bonus
     * @param boostEveryChallenges challenges per boost step
     * @param boostStepPercent percentage per step
     * @param boostMaxPercent boost ceiling
     */
    public record ChallengeStreakBlock(
            boolean enabled,

            @JsonProperty("min_challenges")
            Integer minChallenges,

            @JsonProperty("bonus_xp")
            Integer bonusXp,

            @JsonProperty("bonus_coins")
            Integer bonusCoins,

            @JsonProperty("boost_every_challenges")
            Integer boostEveryChallenges,

            @JsonProperty("boost_step_percent")
            Integer boostStepPercent,

            @JsonProperty("boost_max_percent")
            Integer boostMaxPercent) {

        ChallengeStreak toDomain() {
            return new ChallengeStreak(enabled, atLeast(minChallenges, 1),
                    atLeast(bonusXp, 0), atLeast(bonusCoins, 0),
                    atLeast(boostEveryChallenges, 1),
                    atLeast(boostStepPercent, 0),
                    atLeast(boostMaxPercent, 0));
        }
    }
}
