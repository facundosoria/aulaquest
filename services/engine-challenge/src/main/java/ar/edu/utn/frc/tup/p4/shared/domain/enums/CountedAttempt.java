package ar.edu.utn.frc.tup.p4.shared.domain.enums;

/**
 * Which attempt sets the result of a challenge (G09-HU37, applied in G09-HU41).
 */
public enum CountedAttempt {
    /** The attempt with the best result. */
    BEST,
    /** The latest closed attempt. */
    LAST,
    /** The first approved attempt. */
    FIRST_PASSED
}
