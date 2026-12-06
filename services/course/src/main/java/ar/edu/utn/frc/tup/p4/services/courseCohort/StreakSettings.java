package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.dtos.FieldValidationErrorCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.FieldValidationErrorDto;
import ar.edu.utn.frc.tup.p4.entities.StreakDayRule;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Streak settings of a cohort (issue #244): the daily goal, the streak of days
 * and the streak of challenges the challenge engine pays. Courses keeps them
 * and hands them over; the engine computes the streaks. Violations name the
 * fields as Bean Validation does in the rest of the API: dailyGoal.bonusXp.
 *
 * @param timezone IANA zone that decides the day of a submission
 * @param dailyGoal bonus for passing N distinct challenges in a day
 * @param dailyStreak streak of valid days in a row
 * @param challengeStreak streak of passed challenges in a row
 */
@SuppressWarnings("PMD.CommentSize")
public record StreakSettings(String timezone, DailyGoal dailyGoal, DailyStreak dailyStreak,
                             ChallengeStreak challengeStreak) {

    /** Longest zone identifier kept. */
    public static final int MAX_TIMEZONE_LENGTH = 64;

    /** Longest streak or count a rule may ask for (same as the settings screen). */
    public static final int MAX_LENGTH = 100;

    /** Highest XP or coins a bonus may pay (same as the settings screen). */
    public static final int MAX_REWARD = 10_000_000;

    /** Highest boost percentage (same as the settings screen). */
    public static final int MAX_BOOST_PERCENT = 1_000;

    /** Default distinct challenges passed in a day for the daily goal. */
    private static final int GOAL_TARGET = 3;
    /** Default XP of the daily goal. */
    private static final int GOAL_XP = 50;
    /** Default coins of the daily goal. */
    private static final int GOAL_COINS = 100;
    /** Default days in a row before the streak of days pays. */
    private static final int DAYS_MIN = 3;
    /** Default XP of a paid day. */
    private static final int DAYS_XP = 20;
    /** Default coins of a paid day. */
    private static final int DAYS_COINS = 40;
    /** Default days between two boost steps. */
    private static final int DAYS_BOOST_EVERY = 10;
    /** Default boost step of the streak of days. */
    private static final int DAYS_BOOST_STEP = 5;
    /** Default boost ceiling of the streak of days. */
    private static final int DAYS_BOOST_MAX = 30;
    /** Default passed challenges in a row before the streak of challenges pays. */
    private static final int CHALLENGES_MIN = 3;
    /** Default XP of a paid challenge. */
    private static final int CHALLENGES_XP = 5;
    /** Default coins of a paid challenge. */
    private static final int CHALLENGES_COINS = 10;
    /** Default challenges between two boost steps. */
    private static final int CHALLENGES_BOOST_EVERY = 5;
    /** Default boost step of the streak of challenges. */
    private static final int CHALLENGES_BOOST_STEP = 1;
    /** Default boost ceiling of the streak of challenges. */
    private static final int CHALLENGES_BOOST_MAX = 20;

    /**
     * Everything off, with the values of the contract preloaded, so the
     * teacher only turns on what they want.
     *
     * @param timezone zone of the cohort
     * @return the default settings
     */
    public static StreakSettings defaults(String timezone) {
        return new StreakSettings(timezone,
                new DailyGoal(false, GOAL_TARGET, new Bonus(GOAL_XP, GOAL_COINS)),
                new DailyStreak(false, StreakDayRule.ANY_PASSED, DAYS_MIN, new Bonus(DAYS_XP, DAYS_COINS),
                        new Boost(DAYS_BOOST_EVERY, DAYS_BOOST_STEP, DAYS_BOOST_MAX)),
                new ChallengeStreak(false, CHALLENGES_MIN, new Bonus(CHALLENGES_XP, CHALLENGES_COINS),
                        new Boost(CHALLENGES_BOOST_EVERY, CHALLENGES_BOOST_STEP, CHALLENGES_BOOST_MAX)));
    }

    /**
     * Every rule of the contract these settings break, in field order.
     *
     * @return the violations; empty when the settings are valid
     */
    public List<FieldValidationErrorDto> violations() {
        Violations found = new Violations();
        if (timezone == null || timezone.isBlank()) {
            found.required("timezone");
        } else if (!isZone(timezone)) {
            found.add("timezone", FieldValidationErrorCodeDto.INVALID_VALUE,
                    "must be an IANA time zone such as America/Argentina/Cordoba");
        }
        if (dailyGoal == null) {
            found.required("dailyGoal");
        } else {
            dailyGoal.check("dailyGoal", found);
        }
        if (dailyStreak == null) {
            found.required("dailyStreak");
        } else {
            dailyStreak.check("dailyStreak", found);
        }
        if (challengeStreak == null) {
            found.required("challengeStreak");
        } else {
            challengeStreak.check("challengeStreak", found);
        }
        return found.list();
    }

    private static boolean isZone(String value) {
        if (value.length() > MAX_TIMEZONE_LENGTH) {
            return false;
        }
        try {
            ZoneId.of(value);
            return true;
        } catch (DateTimeException invalid) {
            return false;
        }
    }

    /**
     * Daily goal: passing {@code targetChallenges} distinct challenges in a
     * day pays the bonus once that day. The streak of days uses the target
     * even when the goal pays nothing, so it is always above zero.
     *
     * @param enabled whether the bonus is paid
     * @param targetChallenges distinct challenges passed in the day
     * @param bonus what the goal pays
     */
    public record DailyGoal(Boolean enabled, Integer targetChallenges, Bonus bonus) {

        void check(String path, Violations found) {
            found.present(path + ".enabled", enabled);
            found.positive(path + ".targetChallenges", targetChallenges);
            Bonus.check(path, bonus, found);
        }
    }

    /**
     * Streak of valid days in a row; from {@code minDays} on it pays the bonus
     * once a day.
     *
     * @param enabled whether it is paid
     * @param dayRule what makes a day valid
     * @param minDays days in a row before the bonus starts
     * @param bonus what each paid day gives
     * @param boost XP boost that grows with the streak
     */
    public record DailyStreak(Boolean enabled, StreakDayRule dayRule, Integer minDays, Bonus bonus,
                              Boost boost) {

        void check(String path, Violations found) {
            found.present(path + ".enabled", enabled);
            found.present(path + ".dayRule", dayRule);
            found.positive(path + ".minDays", minDays);
            Bonus.check(path, bonus, found);
            Boost.check(path, "boostEveryDays", boost, found);
        }
    }

    /**
     * Streak of passed challenges in a row; any failed attempt resets it. From
     * {@code minChallenges} on it pays the bonus on every passed attempt.
     *
     * @param enabled whether it is paid
     * @param minChallenges passed challenges in a row before the bonus starts
     * @param bonus what each paid challenge gives
     * @param boost XP boost that grows with the streak
     */
    public record ChallengeStreak(Boolean enabled, Integer minChallenges, Bonus bonus, Boost boost) {

        void check(String path, Violations found) {
            found.present(path + ".enabled", enabled);
            found.positive(path + ".minChallenges", minChallenges);
            Bonus.check(path, bonus, found);
            Boost.check(path, "boostEveryChallenges", boost, found);
        }
    }

    /**
     * What a goal or a streak pays; XP only, coins only or both.
     *
     * @param xp experience points
     * @param coins coins
     */
    public record Bonus(Integer xp, Integer coins) {

        private static void check(String path, Bonus bonus, Violations found) {
            found.between(path + ".bonusXp", bonus == null ? null : bonus.xp(), 0, MAX_REWARD);
            found.between(path + ".bonusCoins", bonus == null ? null : bonus.coins(), 0, MAX_REWARD);
        }
    }

    /**
     * XP boost of a streak: {@code min(maxPercent,
     * floor(length / every) * stepPercent)}. A step or a
     * maximum of zero turns it off.
     *
     * @param every length of the streak between two steps
     * @param stepPercent percentage added on each step
     * @param maxPercent highest percentage
     */
    public record Boost(Integer every, Integer stepPercent, Integer maxPercent) {

        private static void check(String path, String everyField, Boost boost, Violations found) {
            found.positive(path + "." + everyField, boost == null ? null : boost.every());
            found.between(path + ".boostStepPercent", boost == null ? null : boost.stepPercent(),
                    0, MAX_BOOST_PERCENT);
            found.between(path + ".boostMaxPercent", boost == null ? null : boost.maxPercent(),
                    0, MAX_BOOST_PERCENT);
        }
    }

    /** Collects the violations with the codes and messages of the API. */
    private static final class Violations {

        /** Violations found so far, in field order. */
        private final List<FieldValidationErrorDto> found = new ArrayList<>();

        void required(String field) {
            add(field, FieldValidationErrorCodeDto.REQUIRED, "is required");
        }

        void present(String field, Object value) {
            if (value == null) {
                required(field);
            }
        }

        /**
         * A streak length or a count: from 1 to {@link StreakSettings#MAX_LENGTH}.
         * @param field wire field
         * @param value received value
         */
        void positive(String field, Integer value) {
            between(field, value, 1, MAX_LENGTH);
        }

        /**
         * Requires a value from {@code min} to {@code max}.
         * @param field wire field
         * @param value received value
         * @param min lowest accepted value
         * @param max highest accepted value
         */
        void between(String field, Integer value, int min, int max) {
            atLeast(field, value, min);
            if (value != null && value > max) {
                found.add(new FieldValidationErrorDto().field(field)
                        .code(FieldValidationErrorCodeDto.OUT_OF_RANGE)
                        .params(Map.of("min", min, "max", max))
                        .message("must be " + max + " or less"));
            }
        }

        private void atLeast(String field, Integer value, int min) {
            if (value == null) {
                required(field);
            } else if (value < min) {
                found.add(new FieldValidationErrorDto().field(field)
                        .code(FieldValidationErrorCodeDto.OUT_OF_RANGE)
                        .params(Map.of("min", min))
                        .message("must be " + min + " or more"));
            }
        }

        void add(String field, FieldValidationErrorCodeDto code, String message) {
            found.add(new FieldValidationErrorDto().field(field).code(code).params(Map.of()).message(message));
        }

        List<FieldValidationErrorDto> list() {
            return List.copyOf(found);
        }
    }
}
