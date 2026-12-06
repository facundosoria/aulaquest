package ar.edu.utn.frc.tup.p4.inline.domain;

/**
 * How the blanks of a code completion challenge add up to its grade.
 */
public enum ScoringMode {

    /**
     * 100 when every blank is correct, 0 otherwise.
     */
    ALL_OR_NOTHING,

    /**
     * 100 times the share of correct blanks.
     */
    PROPORTIONAL
}
