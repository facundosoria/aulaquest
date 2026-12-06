package ar.edu.utn.frc.tup.p4.criteria.model;

/**
 * State of one criterion once a solution was evaluated.
 */
@SuppressWarnings("PMD.CommentSize")
public enum CriterionStatus {

    /** The criterion was scored; the score is final. */
    COMPLETED,

    /** The evaluator failed or did not finish. It is not zero, and it takes no weight from the others. */
    PENDING,

    /** The criterion does not apply to the language; it is left out of the block. */
    NOT_APPLICABLE,

    /** The criterion needs the confirmation of a teacher before it counts. */
    ADVISORY_PENDING
}
