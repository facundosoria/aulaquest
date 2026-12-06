package ar.edu.utn.frc.tup.p4.attempts.model.experience;

import ar.edu.utn.frc.tup.p4.attempts.model.StreakRewards;

/** Frozen inputs of one experience award.
 * @param grade academic facts of the attempt
 * @param adjustment AI, item, and rubric inputs of the award
 * @param streaks streak context, null when no streak rule applies
 * @param penaltyPolicy retry penalty configuration carried for the penalty step
 * @param penaltyHistory confirmed retry facts carried for the penalty step
 */
public record ExperienceInput(ExperienceGrade grade, ExperienceAdjustment adjustment, StreakRewards streaks,
                              RetryPenaltyPolicy penaltyPolicy, PenaltyHistory penaltyHistory) {
}
