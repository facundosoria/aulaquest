package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.attempts.model.StreakCounters;
import ar.edu.utn.frc.tup.p4.attempts.service.StreakCalculator.Boost;
import ar.edu.utn.frc.tup.p4.attempts.service.StreakCalculator.Entry;
import ar.edu.utn.frc.tup.p4.attempts.service.StreakCalculator.Outcome;
import ar.edu.utn.frc.tup.p4.attempts.service.StreakCalculator.Rules;
import ar.edu.utn.frc.tup.p4.shared.domain.model.StreakSettings;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class StreakCalculatorTest {

    private static final ZoneId CORDOBA = ZoneId.of("America/Argentina/Cordoba");
    private static final Instant D1 = Instant.parse("2026-10-01T15:00:00Z");
    private static final Boost DAILY_BOOST = new Boost(10, 5, 30);
    private static final Boost CHALLENGE_BOOST = new Boost(5, 1, 20);

    private int seq;

    private Entry entry(int challenge, Instant at, Outcome outcome) {
        return new Entry(new UUID(0, ++seq), new UUID(1, challenge), at, outcome, false);
    }

    private static Instant day(int offset) {
        return D1.plusSeconds(offset * 86_400L);
    }

    private static Rules rules(boolean requiresGoal, int target) {
        return new Rules(CORDOBA, target, true, requiresGoal, DAILY_BOOST, true, CHALLENGE_BOOST);
    }

    private StreakCounters calc(List<Entry> history, Entry current, Rules rules) {
        return StreakCalculator.calculate(history, current, rules);
    }

    @Test
    void dailyGoalIgnoresRepeatedChallenges() {
        Entry a = entry(1, D1, Outcome.PASSED);
        Entry a2 = entry(1, D1.plusSeconds(60), Outcome.PASSED);
        Entry b = entry(2, D1.plusSeconds(120), Outcome.PASSED);
        Entry current = entry(1, D1.plusSeconds(180), Outcome.PASSED);
        assertThat(calc(List.of(a, a2, b), current, rules(false, 3)).dailyPassedCount()).isEqualTo(2);
    }

    @Test
    void dayRuleAnyPassedNeedsOnePass() {
        Entry yesterday = entry(1, day(-1), Outcome.PASSED);
        Entry current = entry(2, D1, Outcome.PASSED);
        assertThat(calc(List.of(yesterday), current, rules(false, 3)).dailyStreakDays()).isEqualTo(2);
    }

    @Test
    void dayRuleDailyGoalNeedsTarget() {
        Entry y1 = entry(1, day(-1), Outcome.PASSED);
        Entry y2 = entry(2, day(-1).plusSeconds(60), Outcome.PASSED);
        Entry t1 = entry(1, D1, Outcome.PASSED);
        Entry current = entry(2, D1.plusSeconds(60), Outcome.PASSED);
        assertThat(calc(List.of(y1, y2, t1), current, rules(true, 2)).dailyStreakDays()).isEqualTo(2);
        assertThat(calc(List.of(y1, y2), current, rules(true, 2)).dailyStreakDays()).isZero();
        assertThat(calc(List.of(y1, t1), current, rules(true, 2)).dailyStreakDays()).isEqualTo(1);
    }

    @Test
    void skippedDayBreaksDailyStreak() {
        Entry old = entry(1, day(-2), Outcome.PASSED);
        Entry current = entry(2, D1, Outcome.PASSED);
        assertThat(calc(List.of(old), current, rules(false, 1)).dailyStreakDays()).isEqualTo(1);
    }

    @Test
    void failedCurrentDayWithoutPassIsNotValid() {
        Entry yesterday = entry(1, day(-1), Outcome.PASSED);
        Entry current = entry(2, D1, Outcome.FAILED);
        StreakCounters counters = calc(List.of(yesterday), current, rules(false, 1));
        assertThat(counters.dailyStreakDays()).isZero();
        assertThat(counters.dailyBoostPercent()).isZero();
    }

    @Test
    void failedBreaksChallengeStreak() {
        List<Entry> history = List.of(
                entry(1, day(0), Outcome.PASSED),
                entry(2, day(1), Outcome.FAILED),
                entry(3, day(2), Outcome.PASSED));
        Entry current = entry(4, day(3), Outcome.PASSED);
        assertThat(calc(history, current, rules(false, 1)).challengeStreakCount()).isEqualTo(2);
    }

    @Test
    void repeatedChallengeNeitherAddsNorBreaks() {
        List<Entry> history = List.of(
                entry(1, day(0), Outcome.PASSED),
                entry(2, day(1), Outcome.PASSED),
                entry(1, day(2), Outcome.PASSED));
        Entry current = entry(3, day(3), Outcome.PASSED);
        assertThat(calc(history, current, rules(false, 1)).challengeStreakCount()).isEqualTo(3);
    }

    @Test
    void failedCurrentResetsChallengeStreak() {
        Entry current = entry(2, day(1), Outcome.FAILED);
        StreakCounters counters = calc(List.of(entry(1, day(0), Outcome.PASSED)), current, rules(false, 1));
        assertThat(counters.challengeStreakCount()).isZero();
        assertThat(counters.challengeBoostPercent()).isZero();
    }

    @ParameterizedTest
    @CsvSource({"0,0", "9,0", "10,5", "19,5", "20,10", "59,25", "60,30", "100,30"})
    void dailyBoostThresholdsAndCap(int days, int expected) {
        List<Entry> history = new ArrayList<>();
        for (int i = days - 1; i >= 1; i--) {
            history.add(entry(1, day(-i), Outcome.PASSED));
        }
        Entry current = entry(1, D1, Outcome.PASSED);
        int streak = days == 0 ? 0 : days;
        if (days == 0) {
            current = entry(1, D1, Outcome.FAILED);
        }
        StreakCounters counters = calc(history, current, rules(false, 1));
        assertThat(counters.dailyStreakDays()).isEqualTo(days == 0 ? 0 : streak);
        assertThat(counters.dailyBoostPercent()).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({"1,0", "4,0", "5,1", "9,1", "10,2", "100,20", "200,20"})
    void challengeBoostThresholdsAndCap(int count, int expected) {
        List<Entry> history = new ArrayList<>();
        for (int i = 1; i < count; i++) {
            history.add(entry(i, day(-1000 + i), Outcome.PASSED));
        }
        Entry current = entry(count, day(0), Outcome.PASSED);
        StreakCounters counters = calc(history, current, rules(false, 1));
        assertThat(counters.challengeStreakCount()).isEqualTo(count);
        assertThat(counters.challengeBoostPercent()).isEqualTo(expected);
    }

    @Test
    void disabledStreaksAndZeroBoostGiveNoBoost() {
        List<Entry> history = new ArrayList<>();
        for (int i = 1; i < 12; i++) {
            history.add(entry(i, day(-i), Outcome.PASSED));
        }
        Entry current = entry(50, D1, Outcome.PASSED);
        Rules off = new Rules(CORDOBA, 1, false, false, DAILY_BOOST, false, CHALLENGE_BOOST);
        StreakCounters disabled = calc(history, current, off);
        assertThat(disabled.dailyBoostPercent()).isZero();
        assertThat(disabled.challengeBoostPercent()).isZero();
        assertThat(disabled.dailyStreakDays()).isEqualTo(12);
        Rules zero = new Rules(CORDOBA, 1, true, false, new Boost(1, 0, 30), true, new Boost(1, 5, 0));
        StreakCounters zeroed = calc(history, current, zero);
        assertThat(zeroed.dailyBoostPercent()).isZero();
        assertThat(zeroed.challengeBoostPercent()).isZero();
    }

    @Test
    void localDayUsesCohortZone() {
        // 01:30 UTC on Oct 2 is still Oct 1 22:30 in Cordoba (UTC-3).
        Entry late = entry(1, Instant.parse("2026-10-02T01:30:00Z"), Outcome.PASSED);
        Entry current = entry(2, Instant.parse("2026-10-01T20:00:00Z"), Outcome.PASSED);
        assertThat(calc(List.of(late), current, rules(false, 1)).dailyPassedCount()).isEqualTo(2);
        Rules utc = new Rules(ZoneId.of("UTC"), 1, true, false, DAILY_BOOST, true, CHALLENGE_BOOST);
        assertThat(calc(List.of(late), current, utc).dailyPassedCount()).isEqualTo(1);
    }

    @Test
    void daylightSavingShiftKeepsConsecutiveDays() {
        ZoneId newYork = ZoneId.of("America/New_York");
        Rules rules = new Rules(newYork, 1, true, false, DAILY_BOOST, true, CHALLENGE_BOOST);
        // DST ends 2026-11-01: Oct 31 23:30 local and Nov 1 23:30 local are 25h apart; Nov 2 is next day.
        Entry oct31 = entry(1, Instant.parse("2026-11-01T03:30:00Z"), Outcome.PASSED);
        Entry nov1 = entry(2, Instant.parse("2026-11-02T04:30:00Z"), Outcome.PASSED);
        Entry current = entry(3, Instant.parse("2026-11-03T04:30:00Z"), Outcome.PASSED);
        assertThat(calc(List.of(oct31, nov1), current, rules).dailyStreakDays()).isEqualTo(3);
    }

    @Test
    void orderFollowsSubmissionNotGrading() {
        // History listed in grading order; the later-submitted failure must not cut the earlier attempt.
        Entry submittedFirst = entry(1, day(0), Outcome.PASSED);
        Entry submittedLaterFailed = entry(2, day(5), Outcome.FAILED);
        Entry current = entry(3, day(1), Outcome.PASSED);
        StreakCounters counters = calc(List.of(submittedLaterFailed, submittedFirst), current, rules(false, 1));
        assertThat(counters.challengeStreakCount()).isEqualTo(2);
    }

    @Test
    void pendingAndRecoveryAttemptsAreIgnored() {
        Entry pending = entry(1, day(-1), Outcome.PENDING);
        Entry recovery = new Entry(new UUID(0, 999), new UUID(1, 77), day(-2), Outcome.FAILED, true);
        Entry passed = entry(2, day(-3), Outcome.PASSED);
        Entry current = entry(3, D1, Outcome.PASSED);
        StreakCounters counters = calc(List.of(pending, recovery, passed), current, rules(false, 1));
        assertThat(counters.challengeStreakCount()).isEqualTo(2);
        assertThat(counters.dailyStreakDays()).isEqualTo(1);
    }

    @Test
    void historyEntryOfCurrentAttemptIsReplaced() {
        Entry current = entry(1, D1, Outcome.PASSED);
        Entry stale = new Entry(current.attemptId(), current.challengeId(), D1, Outcome.FAILED, false);
        assertThat(calc(List.of(stale), current, rules(false, 1)).challengeStreakCount()).isEqualTo(1);
    }

    @Test
    void adaptsFromStreakSettings() {
        StreakSettings settings = StreakSettings.disabled();
        Entry current = entry(1, D1, Outcome.PASSED);
        StreakCounters counters = StreakCalculator.calculate(List.of(), current, settings);
        assertThat(counters.dailyPassedCount()).isEqualTo(1);
        assertThat(counters.dailyStreakDays()).isEqualTo(1);
        assertThat(counters.challengeStreakCount()).isEqualTo(1);
        assertThat(counters.dailyBoostPercent()).isZero();
        assertThat(counters.challengeBoostPercent()).isZero();
    }
}
