package ar.edu.utn.frc.tup.p4.attempts.model.experience;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import java.math.BigDecimal;

/** Frozen academic facts of one experience award.
 * @param verdict academic result at closure
 * @param category attempt category
 * @param exam whether the attempt is an exam
 * @param score grade as a percentage of the rubric total
 * @param maximum non-negative maximum experience
 */
public record ExperienceGrade(AcademicResultStatus verdict, ChallengeCategory category, boolean exam,
                              BigDecimal score, Xp maximum) {
}
