package ar.edu.utn.frc.tup.p4.shared.domain.enums;

/**
 * How a score is rounded before comparing it with the threshold (G09-HU37).
 * Applied in G09-HU40.
 */
public enum ScoreRounding {
    /** Round to the nearest integer, halves up. */
    HALF_UP,
    /** Truncate to the integer below. */
    DOWN,
    /** Keep the decimals. */
    NONE
}
