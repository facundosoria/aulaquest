package ar.edu.utn.frc.tup.p4.shared.domain.model;

import java.time.ZoneId;

/**
 * Daily goal and streak rules configured by Courses for one course cohort.
 *
 * @param timezone zone that decides which local day a submission belongs to
 * @param dailyGoal rule paying a bonus for passing enough challenges in one day
 * @param dailyStreak rule for consecutive valid days
 * @param challengeStreak rule for consecutive passed challenges
 */
@SuppressWarnings("PMD.CommentSize")
public record StreakSettings(
        ZoneId timezone,
        DailyGoal dailyGoal,
        DailyStreak dailyStreak,
        ChallengeStreak challengeStreak) {

    /** Zone used when a cohort has no configuration. */
    private static final ZoneId DEFAULT_ZONE = ZoneId.of("America/Argentina/Cordoba");
    /** Default daily challenge target and minimum streak lengths. */
    private static final int DEFAULT_MINIMUM = 3;
    /** Default daily goal XP bonus. */
    private static final int DEFAULT_GOAL_XP = 50;
    /** Default daily goal coin bonus. */
    private static final int DEFAULT_GOAL_COINS = 100;
    /** Default daily streak XP bonus. */
    private static final int DEFAULT_DAILY_XP = 20;
    /** Default daily streak coin bonus. */
    private static final int DEFAULT_DAILY_COINS = 40;
    /** Default daily streak boost interval in days. */
    private static final int DEFAULT_DAILY_BOOST_DAYS = 10;
    /** Default daily streak boost step percentage. */
    private static final int DEFAULT_DAILY_BOOST_STEP = 5;
    /** Default daily streak boost ceiling percentage. */
    private static final int DEFAULT_DAILY_BOOST_MAX = 30;
    /** Default challenge streak XP bonus. */
    private static final int DEFAULT_CHALLENGE_XP = 5;
    /** Default challenge streak coin bonus. */
    private static final int DEFAULT_CHALLENGE_COINS = 10;
    /** Default challenge streak boost interval in challenges. */
    private static final int DEFAULT_CHALLENGE_BOOST_EVERY = 5;
    /** Default challenge streak boost step percentage. */
    private static final int DEFAULT_CHALLENGE_BOOST_STEP = 1;
    /** Default challenge streak boost ceiling percentage. */
    private static final int DEFAULT_CHALLENGE_BOOST_MAX = 20;

    /**
     * Returns the default settings of an unconfigured cohort: everything off.
     *
     * @return disabled settings with the default values
     */
    public static StreakSettings disabled() {
        return new StreakSettings(
                DEFAULT_ZONE,
                new DailyGoal(false, DEFAULT_MINIMUM, DEFAULT_GOAL_XP, DEFAULT_GOAL_COINS),
                new DailyStreak(false, DayRule.ANY_PASSED, DEFAULT_MINIMUM,
                        DEFAULT_DAILY_XP, DEFAULT_DAILY_COINS,
                        DEFAULT_DAILY_BOOST_DAYS, DEFAULT_DAILY_BOOST_STEP, DEFAULT_DAILY_BOOST_MAX),
                new ChallengeStreak(false, DEFAULT_MINIMUM,
                        DEFAULT_CHALLENGE_XP, DEFAULT_CHALLENGE_COINS,
                        DEFAULT_CHALLENGE_BOOST_EVERY, DEFAULT_CHALLENGE_BOOST_STEP, DEFAULT_CHALLENGE_BOOST_MAX));
    }

    /**
     * Tells whether at least one rule is enabled.
     *
     * @return true when the goal or any streak is enabled
     */
    public boolean anyEnabled() {
        return dailyGoal.enabled() || dailyStreak.enabled() || challengeStreak.enabled();
    }

    /**
     * Returns the same rules with every coin bonus set to zero; the experience bonuses, the
     * targets and the boosts stay. An LLM attempt claims its streak bonuses with these rules,
     * because it grants experience only and never coins.
     *
     * @return the rules without coin bonuses
     */
    public StreakSettings withoutBonusCoins() {
        return new StreakSettings(
                timezone,
                new DailyGoal(dailyGoal.enabled(), dailyGoal.targetChallenges(), dailyGoal.bonusXp(), 0),
                new DailyStreak(dailyStreak.enabled(), dailyStreak.dayRule(), dailyStreak.minDays(),
                        dailyStreak.bonusXp(), 0, dailyStreak.boostEveryDays(),
                        dailyStreak.boostStepPercent(), dailyStreak.boostMaxPercent()),
                new ChallengeStreak(challengeStreak.enabled(), challengeStreak.minChallenges(),
                        challengeStreak.bonusXp(), 0, challengeStreak.boostEveryChallenges(),
                        challengeStreak.boostStepPercent(), challengeStreak.boostMaxPercent()));
    }

    /** Criterion that makes a local day count for the daily streak. */
    public enum DayRule {
        /** At least one challenge passed that day. */
        ANY_PASSED,
        /** The daily goal target was reached that day. */
        DAILY_GOAL
    }

    /**
     * Daily goal rule.
     *
     * @param enabled whether the goal pays its bonus
     * @param targetChallenges distinct passed challenges required in one day
     * @param bonusXp experience bonus
     * @param bonusCoins coin bonus
     */
    public record DailyGoal(boolean enabled, int targetChallenges, int bonusXp, int bonusCoins) {
    }

    /**
     * Daily streak rule.
     *
     * @param enabled whether the streak is active
     * @param dayRule criterion for a valid day
     * @param minDays days needed before the bonus is paid
     * @param bonusXp experience bonus
     * @param bonusCoins coin bonus
     * @param boostEveryDays days per boost step
     * @param boostStepPercent percentage added per step
     * @param boostMaxPercent boost ceiling
     */
    public record DailyStreak(
            boolean enabled,
            DayRule dayRule,
            int minDays,
            int bonusXp,
            int bonusCoins,
            int boostEveryDays,
            int boostStepPercent,
            int boostMaxPercent) {
    }

    /**
     * Challenge streak rule.
     *
     * @param enabled whether the streak is active
     * @param minChallenges challenges needed before the bonus is paid
     * @param bonusXp experience bonus
     * @param bonusCoins coin bonus
     * @param boostEveryChallenges challenges per boost step
     * @param boostStepPercent percentage added per step
     * @param boostMaxPercent boost ceiling
     */
    public record ChallengeStreak(
            boolean enabled,
            int minChallenges,
            int bonusXp,
            int bonusCoins,
            int boostEveryChallenges,
            int boostStepPercent,
            int boostMaxPercent) {
    }
}
