package ar.edu.utn.frc.tup.p4.assessment.adjustment.domain;

/**
 * Who appended a grade revision: a professor (MANUAL), a bulk
 * recalculation of a challenge row (RECALCULATION, V128) or a retest
 * batch after the tests of the challenge changed (RETEST, V182) or the integrity sanction for a capture that
 * was proven disabled (INTEGRITY, V207) or the late answer of an AI item that
 * kept waiting after a provisional grade was published (AI_COMPLETION, V211).
 */
@SuppressWarnings("PMD.CommentSize")
public enum GradeAdjustmentOrigin {

    /** Confirmed by a professor for one attempt. */
    MANUAL,

    /** Appended by a bulk recalculation, which names it in {@code recalculationId}. */
    RECALCULATION,

    /** Appended by the confirmation of a retest batch. */
    RETEST,

    /** Appended by the platform as the 0.00 sanction for a capture proven disabled. */
    INTEGRITY,

    /** Appended by the platform when an AI item that was pending answers after the provisional grade was published. */
    AI_COMPLETION
}
