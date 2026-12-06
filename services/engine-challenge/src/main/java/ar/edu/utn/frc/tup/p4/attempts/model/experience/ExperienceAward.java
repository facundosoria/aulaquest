package ar.edu.utn.frc.tup.p4.attempts.model.experience;

import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown;

/** Awarded experience and the breakdown that explains it.
 * @param experience awarded points
 * @param breakdown rows and modifiers that explain the award
 */
public record ExperienceAward(Xp experience, ExperienceBreakdown breakdown) {

    /** An award that grants nothing.
     * @return the empty award
     */
    public static ExperienceAward none() {
        return new ExperienceAward(Xp.ZERO, ExperienceBreakdown.none());
    }
}
