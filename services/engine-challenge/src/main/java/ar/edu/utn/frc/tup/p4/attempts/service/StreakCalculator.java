package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.attempts.model.StreakCounters;
import ar.edu.utn.frc.tup.p4.shared.domain.model.StreakSettings;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Pure computation of daily-goal, daily-streak and challenge-streak counters. It has no database
 * access: callers pass the graded history and the rules already resolved from the cohort settings.
 */
@SuppressWarnings("PMD.CommentSize")
public final class StreakCalculator {

    /** Orders attempts chronologically by submission, using the attempt id as a stable tie-break. */
    private static final Comparator<Entry> CHRONOLOGICAL = Comparator
            .comparing(Entry::submittedAt)
            .thenComparing(Entry::attemptId);

    private StreakCalculator() {
    }

    /** Result of a graded attempt. */
    public enum Outcome {
        /** The attempt passed. */
        PASSED,
        /** The attempt failed. */
        FAILED,
        /** The attempt has no grade yet; it neither counts nor breaks streaks. */
        PENDING
    }

    /**
     * One attempt of the student history.
     *
     * @param attemptId attempt identity
     * @param challengeId challenge the attempt belongs to
     * @param submittedAt submission instant
     * @param outcome grading result
     * @param recovery whether the challenge is a RECOVERY challenge, which is always excluded
     */
    public record Entry(UUID attemptId, UUID challengeId, Instant submittedAt, Outcome outcome, boolean recovery) {

        /** Validates required fields. */
        public Entry {
            Objects.requireNonNull(attemptId, "attemptId");
            Objects.requireNonNull(challengeId, "challengeId");
            Objects.requireNonNull(submittedAt, "submittedAt");
            Objects.requireNonNull(outcome, "outcome");
        }

        private boolean counts() {
            return !recovery && outcome != Outcome.PENDING;
        }

        private boolean passed() {
            return counts() && outcome == Outcome.PASSED;
        }
    }

    /**
     * Percentage boost rule: {@code min(max, floor(length / every) * step)}.
     *
     * @param every length needed for each step
     * @param stepPercent percent added per step
     * @param maxPercent cap of the boost
     */
    public record Boost(int every, int stepPercent, int maxPercent) {

        /** @return a boost rule that never applies */
        public static Boost off() {
            return new Boost(1, 0, 0);
        }

        private int percentFor(int length) {
            if (every < 1 || stepPercent <= 0 || maxPercent <= 0) {
                return 0;
            }
            return Math.min(maxPercent, (length / every) * stepPercent);
        }
    }

    /**
     * Rules resolved from the cohort streak settings.
     *
     * @param zone cohort time zone used to define local days
     * @param dailyGoalTarget distinct challenges to pass in a day to meet the daily goal
     * @param dailyStreakEnabled whether the daily streak is active
     * @param dailyRequiresGoal true when a valid day needs the daily goal, false when one pass is enough
     * @param dailyBoost daily streak boost rule
     * @param challengeStreakEnabled whether the challenge streak is active
     * @param challengeBoost challenge streak boost rule
     */
    public record Rules(
            ZoneId zone,
            int dailyGoalTarget,
            boolean dailyStreakEnabled,
            boolean dailyRequiresGoal,
            Boost dailyBoost,
            boolean challengeStreakEnabled,
            Boost challengeBoost) {

        /** Validates required fields. */
        public Rules {
            Objects.requireNonNull(zone, "zone");
            Objects.requireNonNull(dailyBoost, "dailyBoost");
            Objects.requireNonNull(challengeBoost, "challengeBoost");
        }

        /**
         * Builds computation rules from the cohort streak settings.
         *
         * @param settings cohort settings
         * @return equivalent computation rules
         */
        public static Rules from(StreakSettings settings) {
            Objects.requireNonNull(settings, "settings");
            return new Rules(
                    settings.timezone(),
                    settings.dailyGoal().targetChallenges(),
                    settings.dailyStreak().enabled(),
                    settings.dailyStreak().dayRule() == StreakSettings.DayRule.DAILY_GOAL,
                    new Boost(
                            settings.dailyStreak().boostEveryDays(),
                            settings.dailyStreak().boostStepPercent(),
                            settings.dailyStreak().boostMaxPercent()),
                    settings.challengeStreak().enabled(),
                    new Boost(
                            settings.challengeStreak().boostEveryChallenges(),
                            settings.challengeStreak().boostStepPercent(),
                            settings.challengeStreak().boostMaxPercent()));
        }
    }

    /**
     * Computes the counters of {@code current} using the cohort settings.
     *
     * @param history graded attempts of the student in the cohort
     * @param current attempt being graded
     * @param settings cohort streak settings
     * @return the counters for the current attempt
     */
    public static StreakCounters calculate(List<Entry> history, Entry current, StreakSettings settings) {
        return calculate(history, current, Rules.from(settings));
    }

    /**
     * Computes the counters of {@code current}.
     *
     * @param history graded attempts of the student in the cohort; may include {@code current}, whose
     *                entry is replaced by the {@code current} argument
     * @param current attempt being graded, carrying its (possibly proposed) outcome
     * @param rules streak rules
     * @return the counters for the current attempt
     */
    public static StreakCounters calculate(List<Entry> history, Entry current, Rules rules) {
        List<Entry> all = history.stream()
                .filter(entry -> !entry.attemptId().equals(current.attemptId()))
                .filter(Entry::counts)
                .collect(Collectors.toCollection(ArrayList::new));
        if (current.counts()) {
            all.add(current);
        }
        all.sort(CHRONOLOGICAL);

        LocalDate today = localDay(current, rules);
        int dailyPassed = distinctPassed(all, today, rules).size();
        int days = current.counts() ? streakDays(all, today, rules) : 0;
        int challenges = challengeStreak(all, current);

        boolean passed = current.passed();
        int dailyBoost = passed && rules.dailyStreakEnabled() ? rules.dailyBoost().percentFor(days) : 0;
        int challengeBoost = passed && rules.challengeStreakEnabled()
                ? rules.challengeBoost().percentFor(challenges) : 0;
        return new StreakCounters(dailyPassed, days, challenges, dailyBoost, challengeBoost);
    }

    private static LocalDate localDay(Entry entry, Rules rules) {
        return entry.submittedAt().atZone(rules.zone()).toLocalDate();
    }

    private static Set<UUID> distinctPassed(List<Entry> all, LocalDate day, Rules rules) {
        Set<UUID> challenges = new HashSet<>();
        for (Entry entry : all) {
            if (entry.passed() && localDay(entry, rules).equals(day)) {
                challenges.add(entry.challengeId());
            }
        }
        return challenges;
    }

    private static int streakDays(List<Entry> all, LocalDate today, Rules rules) {
        int needed = rules.dailyRequiresGoal() ? Math.max(1, rules.dailyGoalTarget()) : 1;
        int days = 0;
        LocalDate day = today;
        while (distinctPassed(all, day, rules).size() >= needed) {
            days++;
            day = day.minusDays(1);
        }
        return days;
    }

    private static int challengeStreak(List<Entry> all, Entry current) {
        Set<UUID> counted = new HashSet<>();
        int index = all.indexOf(current);
        for (int i = index; i >= 0; i--) {
            Entry entry = all.get(i);
            if (entry.outcome() == Outcome.FAILED) {
                break;
            }
            counted.add(entry.challengeId());
        }
        return counted.size();
    }
}

