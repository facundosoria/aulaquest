package ar.edu.utn.frc.tup.p4.services.restrictions;

import ar.edu.utn.frc.tup.p4.entities.RestrictionOnUnmet;

/**
 * Result of evaluating a section restriction for one student.
 * @param allowed whether access is granted
 * @param onUnmet presentation policy when access is denied
 * @param reason human-readable denial reason
 */
public record SectionAccessDecision(boolean allowed, RestrictionOnUnmet onUnmet,
                                    String reason) {

    /** Unrestricted decision. */
    public static SectionAccessDecision granted() {
        return new SectionAccessDecision(true, null, null);
    }
}
