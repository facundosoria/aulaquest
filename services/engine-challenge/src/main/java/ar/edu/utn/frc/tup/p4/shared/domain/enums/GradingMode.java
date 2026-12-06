package ar.edu.utn.frc.tup.p4.shared.domain.enums;

/**
 * Who grades the attempts of a challenge (G09-HU37, applied in G09-HU40).
 */
public enum GradingMode {
    /** The corrector's score is final. */
    AUTOMATIC,
    /** The professor enters the score. */
    MANUAL,
    /** The corrector scores and the professor may adjust it. */
    MIXED
}
