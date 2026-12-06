package ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic;

/**
 * Dimensions a dynamic report can be grouped by (US-15). It is a closed
 * allow-list: there is no teacher dimension (no comparison between
 * teachers) and no per-student dimension.
 */
public enum ReportDimension {

    /** Calendar week of the activity. */
    WEEK,

    /** Challenge the activity belongs to. */
    CHALLENGE,

    /** Academic risk level of the student (GREEN, YELLOW or RED). */
    RISK_LEVEL,

    /** Course. A professor only gets the courses they teach. */
    COURSE
}
