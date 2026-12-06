package ar.edu.utn.frc.tup.p4.attempts.model.experience;

import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown;
import ar.edu.utn.frc.tup.p4.attempts.model.ReservedItemSnapshot;
import java.math.BigDecimal;
import java.util.List;

/** Frozen reward inputs of one experience award.
 * @param aiUsageScore tutor usage score, null when none reached the engine
 * @param aiBonusPenaltyPercent frozen PAR-05 percentage
 * @param itemEffects equipped effects, each XP multiplier applied only once
 * @param shares rubric contributions that split the award, empty when none
 */
public record ExperienceAdjustment(BigDecimal aiUsageScore, int aiBonusPenaltyPercent,
                                   List<ReservedItemSnapshot> itemEffects,
                                   List<ExperienceBreakdown.CriterionShare> shares) {
}
