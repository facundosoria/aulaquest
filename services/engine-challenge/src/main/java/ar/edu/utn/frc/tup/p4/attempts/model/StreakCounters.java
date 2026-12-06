package ar.edu.utn.frc.tup.p4.attempts.model;

/**
 * Per-attempt streak counters computed from the graded history.
 *
 * @param dailyPassedCount distinct challenges passed on the attempt's local day
 * @param dailyStreakDays consecutive valid days ending on the attempt's local day
 * @param challengeStreakCount consecutive distinct passed challenges ending at the attempt
 * @param dailyBoostPercent XP boost granted by the daily streak, 0 when it does not apply
 * @param challengeBoostPercent XP boost granted by the challenge streak, 0 when it does not apply
 */
@SuppressWarnings("PMD.CommentSize")
public record StreakCounters(
        int dailyPassedCount,
        int dailyStreakDays,
        int challengeStreakCount,
        int dailyBoostPercent,
        int challengeBoostPercent) {
}
