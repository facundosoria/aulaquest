package ar.edu.utn.frc.tup.p4.assessment.retest.domain;

/**
 * Which rubric the attempts of a retest batch are graded with. It is chosen by the professor for the whole batch
 * and stored with it.
 */
@SuppressWarnings("PMD.CommentSize")
public enum RetestRubricMode {

    /** Each attempt keeps the rubric pinned to it when it started. This is the default. */
    PINNED,

    /**
     * Each attempt is graded with the rubric the challenge has now. It is an explicit exception to the rule that a
     * rubric is fixed when an attempt starts, and it applies only to attempts graded by the internal engine.
     */
    CURRENT
}
